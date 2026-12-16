package org.ermaster2.edit

import org.ermaster2.model.Diagram
import org.ermaster2.model.Point

/**
 * Kopieren und Einfügen. Ein Ausschnitt ist selbst ein [Diagram] (und lässt sich so im eigenen Format
 * über die Zwischenablage austauschen).
 */
object ClipboardEdits {

    /** Markierte Tabellen und Notizen samt den Beziehungen, deren beide Tabellen markiert sind. */
    fun extract(d: Diagram, ids: Set<String>): Diagram {
        val tables = d.tables.filter { it.id in ids }
        val tableIds = tables.map { it.id }.toSet()
        return Diagram(
            tables = tables,
            notes = d.notes.filter { it.id in ids },
            relationships = d.relationships.filter { it.parentTableId in tableIds && it.childTableId in tableIds },
        )
    }

    /**
     * Fügt [fragment] um ([dx], [dy]) versetzt ein. Alle Elemente bekommen neue IDs; Tabellennamen sowie
     * schemaweit eindeutige Namen (Indizes, Primär- und Unique-Constraints) werden bei Bedarf mit `_2`, `_3` … ergänzt.
     * Liefert das neue Diagramm und die IDs der eingefügten Tabellen und Notizen.
     */
    fun paste(d: Diagram, fragment: Diagram, dx: Int, dy: Int): Pair<Diagram, Set<String>> {
        val tableNames = d.tables.map { it.name.lowercase() }.toMutableSet()
        // Indizes und Unique-/Primärschlüssel-Constraints teilen sich in PostgreSQL den Namensraum des Schemas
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
            )
        }
        val notes = fragment.notes.map { n ->
            n.copy(id = DiagramEdits.newId("n"), bounds = n.bounds.copy(x = n.bounds.x + dx, y = n.bounds.y + dy))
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
        val result = d.copy(tables = d.tables + tables, notes = d.notes + notes, relationships = d.relationships + relationships)
        return result to (tables.map { it.id } + notes.map { it.id }).toSet()
    }
}
