package org.ermaster2.edit

import org.ermaster2.model.Cardinality
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table

/** A key of the parent table that a foreign key may reference. */
data class ReferenceKey(val kind: Kind, val columnIds: List<String>, val name: String? = null) {
    enum class Kind { PRIMARY_KEY, UNIQUE_CONSTRAINT, UNIQUE_COLUMN, UNIQUE_INDEX }
}

/** Why a column assignment cannot become a relationship. */
enum class ColumnPairProblem { INCOMPLETE, UNKNOWN_COLUMN, DUPLICATE_COLUMN, SAME_COLUMN, ALREADY_EXISTS, VIEW }

/**
 * Relationship over columns that already exist in the child table (ERMaster's "relation by existing columns").
 * Unlike [DiagramEdits.addRelationship] no columns are created, and deleting the relationship keeps them.
 */
object ExistingColumnsRelationship {

    /**
     * Keys of [parent] that PostgreSQL accepts as the target of a foreign key: primary key,
     * non-deferrable unique constraints, unique columns and unique indexes without expressions or WHERE.
     * Keys with the same column set appear once (the first one wins, the primary key first). Views have none.
     */
    fun referenceKeys(parent: Table): List<ReferenceKey> {
        if (parent.isView) return emptyList()
        val keys = buildList {
            if (parent.primaryKey.isNotEmpty()) add(ReferenceKey(ReferenceKey.Kind.PRIMARY_KEY, parent.primaryKey.map { it.id }, parent.primaryKeyName))
            parent.uniqueConstraints.filter { !it.deferrable && it.columnIds.isNotEmpty() && it.columnIds.all { id -> parent.column(id) != null } }
                .forEach { add(ReferenceKey(ReferenceKey.Kind.UNIQUE_CONSTRAINT, it.columnIds, it.name)) }
            parent.columns.filter { it.unique }.forEach { add(ReferenceKey(ReferenceKey.Kind.UNIQUE_COLUMN, listOf(it.id), it.uniqueName)) }
            parent.indexes.filter { i ->
                i.unique && i.where.isNullOrBlank() && i.columns.isNotEmpty() &&
                    i.columns.all { it.expression.isNullOrBlank() && it.columnId != null && parent.column(it.columnId!!) != null }
            }.forEach { i -> add(ReferenceKey(ReferenceKey.Kind.UNIQUE_INDEX, i.columns.map { it.columnId!! }, i.name)) }
        }
        return keys.distinctBy { it.columnIds.toSet() }
    }

    /**
     * Suggests a child column for each column of [key], by name: `<parent>_<column>` (also without
     * underscores, e.g. `projectId`), then the same name unless that column belongs to the child's primary key.
     * Among equal names a column with the matching type wins. A column is suggested at most once;
     * `null` where nothing fits.
     */
    fun suggest(d: Diagram, parentId: String, childId: String, key: List<String>): List<String?> {
        val parent = d.table(parentId) ?: return key.map { null }
        val child = d.table(childId) ?: return key.map { null }
        val used = mutableSetOf<String>()
        fun norm(s: String) = s.lowercase().replace("_", "")
        return key.map { parentColumnId ->
            val pc = parent.column(parentColumnId) ?: return@map null
            val candidates = child.columns.filter { it.id !in used && !(parentId == childId && it.id == parentColumnId) }
            val prefixed = candidates.filter { norm(it.name) == norm("${parent.name}_${pc.name}") }
            val sameName = candidates.filter { it.name.equals(pc.name, ignoreCase = true) && !it.primaryKey }
            val type = DiagramEdits.foreignKeyType(pc.type).lowercase()
            val match = (prefixed.ifEmpty { sameName }).sortedByDescending { it.type.trim().lowercase() == type }.firstOrNull()
            match?.id?.also { used += it }
        }
    }

    /** Checks an assignment of child columns ([ColumnPair.childColumnId]) to parent columns; `null` = fine. */
    fun problem(d: Diagram, parentId: String, childId: String, pairs: List<ColumnPair>): ColumnPairProblem? {
        val parent = d.table(parentId) ?: return ColumnPairProblem.UNKNOWN_COLUMN
        val child = d.table(childId) ?: return ColumnPairProblem.UNKNOWN_COLUMN
        if (parent.isView || child.isView) return ColumnPairProblem.VIEW
        if (pairs.isEmpty() || pairs.any { it.childColumnId.isEmpty() }) return ColumnPairProblem.INCOMPLETE
        if (pairs.any { child.column(it.childColumnId) == null || parent.column(it.parentColumnId) == null }) return ColumnPairProblem.UNKNOWN_COLUMN
        if (pairs.map { it.childColumnId }.toSet().size < pairs.size) return ColumnPairProblem.DUPLICATE_COLUMN
        if (parentId == childId && pairs.any { it.childColumnId == it.parentColumnId }) return ColumnPairProblem.SAME_COLUMN
        val exists = d.relationships.any { r ->
            r.parentTableId == parentId && r.childTableId == childId && r.columns.toSet() == pairs.toSet()
        }
        return if (exists) ColumnPairProblem.ALREADY_EXISTS else null
    }

    /** Child columns whose type differs from the referenced column (serial counts as its base type). */
    fun typeMismatches(d: Diagram, parentId: String, childId: String, pairs: List<ColumnPair>): List<ColumnPair> {
        val parent = d.table(parentId) ?: return emptyList()
        val child = d.table(childId) ?: return emptyList()
        return pairs.filter { p ->
            val c = child.column(p.childColumnId) ?: return@filter false
            val pc = parent.column(p.parentColumnId) ?: return@filter false
            normalizeType(DiagramEdits.foreignKeyType(c.type)) != normalizeType(DiagramEdits.foreignKeyType(pc.type))
        }
    }

    /**
     * Creates the relationship; returns `null` if [problem] reports something. The parent side is
     * mandatory (1) when all FK columns are NOT NULL, otherwise optional (0..1); the child side is
     * 0..1 when the FK columns are unique in the child table (primary key or unique), otherwise 0..n.
     */
    fun add(d: Diagram, parentId: String, childId: String, pairs: List<ColumnPair>): Pair<Diagram, String>? {
        if (problem(d, parentId, childId, pairs) != null) return null
        val child = d.table(childId)!!
        val fkColumns = pairs.map { child.column(it.childColumnId)!! }
        val fkIds = fkColumns.map { it.id }.toSet()
        val unique = (child.primaryKey.isNotEmpty() && child.primaryKey.map { it.id }.toSet() == fkIds) ||
            (fkIds.size == 1 && fkColumns.single().unique) ||
            child.uniqueConstraints.any { it.columnIds.toSet() == fkIds }
        val relationship = Relationship(
            id = DiagramEdits.newId("r"), parentTableId = parentId, childTableId = childId, columns = pairs,
            parentCardinality = if (fkColumns.all { it.notNull }) Cardinality.ONE else Cardinality.ZERO_OR_ONE,
            childCardinality = if (unique) Cardinality.ZERO_OR_ONE else Cardinality.ZERO_OR_MANY,
            ownsColumns = false,
        )
        return d.copy(relationships = d.relationships + relationship) to relationship.id
    }

    /** Spelling variants that PostgreSQL treats as the same type. */
    private fun normalizeType(type: String): String {
        val t = type.trim().lowercase().replace(Regex("\\s+"), " ")
        return when (t) {
            "int", "int4" -> "integer"
            "int8" -> "bigint"
            "int2" -> "smallint"
            "bool" -> "boolean"
            else -> t.replace(Regex("^varchar\\b"), "character varying").replace(Regex("^char\\b"), "character")
        }
    }
}
