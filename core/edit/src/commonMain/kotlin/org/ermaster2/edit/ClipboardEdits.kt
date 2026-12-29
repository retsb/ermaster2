package org.ermaster2.edit

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.Diagram
import org.ermaster2.model.Point
import org.ermaster2.model.Table

/**
 * Copy and paste. A fragment is itself a [Diagram] (and can thus be exchanged via the
 * clipboard in the native format).
 */
object ClipboardEdits {

    /** Selected tables and notes plus the relationships and note connections whose two ends are both selected. */
    fun extract(d: Diagram, ids: Set<String>): Diagram {
        val tables = d.tables.filter { it.id in ids }
        val notes = d.notes.filter { it.id in ids }
        val tableIds = tables.map { it.id }.toSet()
        val nodeIds = tableIds + notes.map { it.id }
        return Diagram(
            tables = tables,
            notes = notes,
            relationships = d.relationships.filter { it.parentTableId in tableIds && it.childTableId in tableIds },
            noteConnections = d.noteConnections.filter { it.noteId in nodeIds && it.targetId in nodeIds },
            // what the names without a schema mean
            database = d.database, defaultSchema = d.defaultSchema,
        )
    }

    /**
     * The schema a table of [fragment] gets in [d], so that it stays in the schema it was in: its own or the
     * fragment's default one, `null` where that is the default of [d]. Between databases, the usual schema of one
     * (`public`, `dbo`) becomes that of the other, as in [DatabaseConversion]; as a default one it says nothing there.
     */
    private fun pastedSchema(d: Diagram, fragment: Diagram, t: Table): String? {
        val config = DialectConfig.of(d.database)
        if (!config.features.schemas) return t.schema
        val usual = DialectConfig.of(fragment.database).identifiers.defaultSchema
        var schema = fragment.schemaOf(t)?.ifBlank { null }
        if (d.database != fragment.database && schema == usual) schema = if (t.schema.isNullOrBlank()) null else config.identifiers.defaultSchema
        return schema?.takeUnless { it.equals(d.defaultSchema, ignoreCase = config.identifiers.caseInsensitive) }
    }

    /** Pastes [fragment] so that its top left element lies at ([x], [y]). */
    fun pasteAt(d: Diagram, fragment: Diagram, x: Int, y: Int): Pair<Diagram, Set<String>> {
        val xs = fragment.tables.map { it.bounds.x } + fragment.notes.map { it.bounds.x }
        val ys = fragment.tables.map { it.bounds.y } + fragment.notes.map { it.bounds.y }
        return paste(d, fragment, x - (xs.minOrNull() ?: x), y - (ys.minOrNull() ?: y))
    }

    /**
     * Inserts [fragment] offset by ([dx], [dy]). All elements get new IDs; table names and
     * schema-wide unique names (indexes, primary key and unique constraints) get `_2`, `_3` … appended if needed.
     * Returns the new diagram and the IDs of the inserted tables and notes.
     */
    fun paste(d: Diagram, fragment: Diagram, dx: Int, dy: Int): Pair<Diagram, Set<String>> {
        val tableNames = d.tables.map { it.name.lowercase() }.toMutableSet()
        // in PostgreSQL, indexes and unique/primary key constraints share the schema's namespace
        val schemaNames = d.tables.flatMap { t ->
            t.indexes.map { it.name } + t.uniqueConstraints.mapNotNull { it.name } + listOfNotNull(t.primaryKeyName) + t.columns.mapNotNull { it.uniqueName }
        }.map { it.lowercase() }.toMutableSet()
        fun unique(name: String, taken: MutableSet<String>): String {
            var candidate = name
            var n = 2
            while (candidate.lowercase() in taken) candidate = "${name}_${n++}"
            taken += candidate.lowercase()
            return candidate
        }
        fun uniqueOrNull(name: String?) = name?.let { unique(it, schemaNames) }

        val tableIds = fragment.tables.associate { it.id to DiagramEdits.newId("t") }
        val columnIds = fragment.tables.associate { t -> t.id to t.columns.associate { it.id to DiagramEdits.newId("c") } }

        val tables = fragment.tables.map { t ->
            val cols = columnIds.getValue(t.id)
            t.copy(
                id = tableIds.getValue(t.id),
                name = unique(t.name, tableNames),
                schema = pastedSchema(d, fragment, t),
                bounds = t.bounds.copy(x = t.bounds.x + dx, y = t.bounds.y + dy),
                columns = t.columns.map { c -> c.copy(id = cols.getValue(c.id), uniqueName = uniqueOrNull(c.uniqueName)) },
                primaryKeyName = uniqueOrNull(t.primaryKeyName),
                indexes = t.indexes.map { i ->
                    i.copy(
                        id = DiagramEdits.newId("i"), name = unique(i.name, schemaNames),
                        columns = i.columns.map { ic -> ic.copy(columnId = ic.columnId?.let { cols[it] }) },
                        includeColumnIds = i.includeColumnIds.mapNotNull { cols[it] },
                    )
                },
                uniqueConstraints = t.uniqueConstraints.map { u ->
                    u.copy(id = DiagramEdits.newId("u"), name = uniqueOrNull(u.name), columnIds = u.columnIds.mapNotNull { cols[it] })
                },
                checkConstraints = t.checkConstraints.map { it.copy(id = DiagramEdits.newId("k")) },
                rowSecurity = t.rowSecurity.copy(policies = t.rowSecurity.policies.map { it.copy(id = DiagramEdits.newId("p")) }),
            )
        }
        val noteIds = fragment.notes.associate { it.id to DiagramEdits.newId("n") }
        val notes = fragment.notes.map { n ->
            n.copy(id = noteIds.getValue(n.id), bounds = n.bounds.copy(x = n.bounds.x + dx, y = n.bounds.y + dy))
        }
        val nodeIds = tableIds + noteIds
        val noteConnections = fragment.noteConnections.mapNotNull { c ->
            val note = noteIds[c.noteId] ?: return@mapNotNull null
            val target = nodeIds[c.targetId] ?: return@mapNotNull null
            c.copy(id = DiagramEdits.newId("nc"), noteId = note, targetId = target)
        }
        val relationships = fragment.relationships.mapNotNull { r ->
            val parent = tableIds[r.parentTableId] ?: return@mapNotNull null
            val child = tableIds[r.childTableId] ?: return@mapNotNull null
            r.copy(
                id = DiagramEdits.newId("r"), parentTableId = parent, childTableId = child,
                columns = r.columns.mapNotNull { p ->
                    val c = columnIds.getValue(r.childTableId)[p.childColumnId] ?: return@mapNotNull null
                    val pc = columnIds.getValue(r.parentTableId)[p.parentColumnId] ?: return@mapNotNull null
                    p.copy(childColumnId = c, parentColumnId = pc)
                },
                bendpoints = r.bendpoints.map { Point(it.x + dx, it.y + dy) },
            )
        }
        val result = d.copy(
            tables = d.tables + tables, notes = d.notes + notes, relationships = d.relationships + relationships,
            noteConnections = d.noteConnections + noteConnections,
        )
        return result to (tables.map { it.id } + notes.map { it.id }).toSet()
    }
}
