package org.ermaster2.edit

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.Diagram
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.tr

/**
 * Foreign keys without a supporting index. PostgreSQL and SQLite do not index FK columns by themselves; without an index,
 * every delete or key change in the parent table scans the whole child table, and joins over the FK are slow. MySQL
 * creates the index itself (`features.foreignKeyIndexes`): no hints there.
 */
object ForeignKeyIndexes {

    /** Relationships whose FK columns are not the leading columns of an index, the primary key or a unique constraint. */
    fun missing(d: Diagram): List<Relationship> = if (DialectConfig.of(d.database).features.foreignKeyIndexes) emptyList() else d.relationships.filter { r ->
        val child = d.table(r.childTableId) ?: return@filter false
        val columns = r.columns.map { it.childColumnId }.toSet()
        columns.isNotEmpty() && !child.isView && !covered(d, child, columns)
    }

    /** Missing indexes of the FKs in [tableId] (as child table). */
    fun missing(d: Diagram, tableId: String): List<Relationship> = missing(d).filter { it.childTableId == tableId }

    /**
     * An index serves the FK if its first columns are exactly the FK columns (in any order). Partial indexes and
     * expressions do not count; the methods come from the database configuration (PostgreSQL: B-tree, and a
     * single-column hash index).
     */
    fun covered(d: Diagram, table: Table, columnIds: Set<String>): Boolean {
        val methods = DialectConfig.of(d.database).indexMethods
        val candidates = listOf(table.primaryKey.map { it.id }) +
            table.uniqueConstraints.map { it.columnIds } +
            table.columns.filter { it.unique }.map { listOf(it.id) } +
            table.indexes.filter { i ->
                i.where.isNullOrBlank() && when (methods.foreignKey[i.method?.lowercase() ?: methods.default]) {
                    "any" -> true
                    "single" -> i.columns.size == 1
                    else -> methods.all.isEmpty() // without methods every index counts
                }
            }.map { i -> i.columns.map { c -> c.columnId.takeIf { c.expression.isNullOrBlank() } } }
        return candidates.any { lead -> lead.size >= columnIds.size && lead.take(columnIds.size).toSet() == columnIds }
    }

    /** Hint text for a relationship without index, e.g. "order(customer_id) → customer: kein Index …". */
    fun message(d: Diagram, r: Relationship): String {
        val child = d.table(r.childTableId)
        val parent = d.table(r.parentTableId)
        val columns = r.columns.joinToString(", ") { p -> child?.column(p.childColumnId)?.name ?: "?" }
        val target = "${child?.name}($columns) → ${parent?.name}"
        return tr("$target: kein Index auf den Fremdschlüsselspalten", "$target: no index on the foreign key columns")
    }

    /** Adds a B-tree index on the FK columns of [relationshipId], named `<table>_<columns>_idx`; `null` if not found. */
    fun addIndex(d: Diagram, relationshipId: String): Pair<Diagram, String>? {
        val r = d.relationships.firstOrNull { it.id == relationshipId } ?: return null
        val child = d.table(r.childTableId) ?: return null
        val columns = r.columns.map { it.childColumnId }
        if (columns.isEmpty()) return null
        val name = (listOf(child.name) + columns.mapNotNull { child.column(it)?.name } + "idx").joinToString("_")
        return DiagramEdits.addIndex(d, child.id, columns, baseName = name)
    }

    /** Adds the missing indexes of all foreign keys; FKs over the same columns get one index. */
    fun addAll(d: Diagram): Diagram = missing(d).fold(d) { acc, r ->
        if (missing(acc).any { it.id == r.id }) addIndex(acc, r.id)?.first ?: acc else acc
    }
}
