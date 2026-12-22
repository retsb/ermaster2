package org.ermaster2.edit

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.Txt

/**
 * Foreign keys without a supporting index. PostgreSQL and SQLite do not index FK columns by themselves; without an index,
 * every delete or key change in the parent table scans the whole child table, and joins over the FK are slow. MySQL
 * creates the index itself (`features.foreignKeyIndexes`): no hints there.
 */
object ForeignKeyIndexes {

    /** Relationships whose FK columns are not the leading columns of an index, the primary key or a unique constraint. */
    fun missing(d: Diagram): List<Relationship> = missing(d, d.relationships)

    private fun missing(d: Diagram, among: List<Relationship>): List<Relationship> = if (DialectConfig.of(d.database).features.foreignKeyIndexes) emptyList() else among.filter { r ->
        val child = d.table(r.childTableId) ?: return@filter false
        val columns = r.columns.map { it.childColumnId }.toSet()
        columns.isNotEmpty() && !child.isView && !covered(d, child, columns)
    }

    /** Missing indexes of the FKs in [tableId] (as child table). */
    fun missing(d: Diagram, tableId: String): List<Relationship> = missing(d, setOf(tableId))

    /** Missing indexes of the FKs in [tableIds] (as child tables). */
    fun missing(d: Diagram, tableIds: Set<String>): List<Relationship> = missing(d, d.relationships.filter { it.childTableId in tableIds })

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
        return Txt.foreignKeyIndexes.noIndexForeignKeyColumns(target = target)
    }

    /** Adds a B-tree index on the FK columns of [relationshipId], named `<table>_<columns>_idx`; `null` if not found. */
    fun addIndex(d: Diagram, relationshipId: String): Pair<Diagram, String>? {
        val r = d.relationships.firstOrNull { it.id == relationshipId } ?: return null
        val child = d.table(r.childTableId) ?: return null
        val columns = r.columns.map { it.childColumnId }
        if (columns.isEmpty()) return null
        return DiagramEdits.addIndex(d, child.id, columns, baseName = indexName(child, columns))
    }

    private fun indexName(child: Table, columnIds: List<String>): String =
        (listOf(child.name) + columnIds.mapNotNull { child.column(it)?.name } + "idx").joinToString("_")

    /** Adds the missing indexes of all foreign keys; FKs over the same columns get one index. */
    fun addAll(d: Diagram): Diagram = addAll(d, missing(d))

    /** Adds the indexes of [missing]; FKs over the same columns get one index. */
    fun addAll(d: Diagram, missing: List<Relationship>): Diagram {
        val taken = d.tables.flatMapTo(mutableSetOf()) { t -> t.indexes.map { it.name.lowercase() } }
        val byTable = missing.groupBy { it.childTableId }
        return d.copy(
            tables = d.tables.map { table ->
                byTable[table.id].orEmpty().fold(table) { t, r ->
                    val columns = r.columns.map { it.childColumnId }
                    if (columns.isEmpty() || covered(d, t, columns.toSet())) return@fold t
                    val name = DiagramEdits.uniqueName(indexName(t, columns), taken, firstPlain = true)
                    taken += name.lowercase()
                    t.copy(indexes = t.indexes + Index(DiagramEdits.newId("i"), name, columns = columns.map { IndexColumn(it) }))
                }
            },
        )
    }
}
