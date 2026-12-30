package org.ermaster2.erm

import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram

/** Two versions of a model for the tests of the migration scripts. */
object MigrationCases {
    /** [model] with IDs as the app gives them, which always count, unlike the counted ones of an import. */
    fun withAppIds(model: Diagram): Diagram {
        fun id(old: String) = "app-$old"
        return model.copy(
            tables = model.tables.map { t ->
                t.copy(
                    id = id(t.id), columns = t.columns.map { it.copy(id = id(it.id)) },
                    indexes = t.indexes.map { i -> i.copy(columns = i.columns.map { c -> c.copy(columnId = c.columnId?.let(::id)) }, includeColumnIds = i.includeColumnIds.map(::id)) },
                    uniqueConstraints = t.uniqueConstraints.map { u -> u.copy(columnIds = u.columnIds.map(::id)) },
                )
            },
            relationships = model.relationships.map { r -> r.copy(parentTableId = id(r.parentTableId), childTableId = id(r.childTableId), columns = r.columns.map { ColumnPair(id(it.childColumnId), id(it.parentColumnId)) }) },
        )
    }

    /** Both versions with the tables that differ and those they are related to: the others only cost time in a database. */
    fun onlyChanged(before: Diagram, after: Diagram): Pair<Diagram, Diagram> {
        val old = before.tables.associateBy { it.id }
        val new = after.tables.associateBy { it.id }
        val changed = (old.keys + new.keys).filterTo(HashSet()) { old[it] != new[it] }
        val relationships = (before.relationships.toSet() - after.relationships.toSet()) + (after.relationships.toSet() - before.relationships.toSet())
        relationships.forEach { changed += it.childTableId; changed += it.parentTableId }
        val names = changed.mapNotNullTo(HashSet()) { old[it]?.name?.lowercase() } + changed.mapNotNull { new[it]?.name?.lowercase() }
        val wanted = changed + (before.relationships + after.relationships).filter { it.childTableId in changed || it.parentTableId in changed }.flatMap { listOf(it.childTableId, it.parentTableId) } +
            (before.tables + after.tables).filter { it.isView || it.name.lowercase() in names }.map { it.id }
        fun part(d: Diagram) = d.copy(tables = d.tables.filter { it.id in wanted }, relationships = d.relationships.filter { it.childTableId in wanted && it.parentTableId in wanted })
        return part(before) to part(after)
    }
}
