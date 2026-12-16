package org.ermaster2.edit

import org.ermaster2.model.Anchor
import org.ermaster2.model.Bounds
import org.ermaster2.model.Cardinality
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Note
import org.ermaster2.model.Point
import org.ermaster2.model.Relationship
import org.ermaster2.model.Rgb
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import java.util.UUID

/**
 * Bearbeitungsschritte als reine Funktionen: Diagramm rein, neues Diagramm raus.
 * Abhängige Elemente (FK-Paare, Indizes, Unique-Constraints, Kategorien) werden mitgepflegt,
 * damit das Modell nie auf Gelöschtes verweist.
 */
object DiagramEdits {

    fun newId(prefix: String): String = prefix + UUID.randomUUID().toString().replace("-", "").take(12)

    // ------------------------------------------------------------ Tabellen und Notizen

    /** Neue Tabelle mit Primärschlüssel `id` (Identity) an der Position; liefert Diagramm und ID. */
    fun addTable(d: Diagram, x: Int, y: Int): Pair<Diagram, String> {
        val name = uniqueName("table", d.tables.map { it.name })
        val table = Table(
            id = newId("t"), name = name, bounds = Bounds(x, y),
            columns = listOf(Column(newId("c"), "id", "bigint", notNull = true, primaryKey = true, identity = Identity.BY_DEFAULT)),
        )
        return d.copy(tables = d.tables + table) to table.id
    }

    fun addNote(d: Diagram, x: Int, y: Int, text: String = "Notiz"): Pair<Diagram, String> {
        val note = Note(newId("n"), text, Bounds(x, y))
        return d.copy(notes = d.notes + note) to note.id
    }

    fun updateTable(d: Diagram, tableId: String, change: (Table) -> Table): Diagram =
        d.copy(tables = d.tables.map { if (it.id == tableId) change(it) else it })

    fun updateNote(d: Diagram, noteId: String, change: (Note) -> Note): Diagram =
        d.copy(notes = d.notes.map { if (it.id == noteId) change(it) else it })

    fun updateRelationship(d: Diagram, relationshipId: String, change: (Relationship) -> Relationship): Diagram =
        d.copy(relationships = d.relationships.map { if (it.id == relationshipId) change(it) else it })

    /** Verschiebt Tabellen und Notizen; Knickpunkte wandern mit, wenn beide Enden der Linie mitwandern. */
    fun moveNodes(d: Diagram, ids: Set<String>, dx: Int, dy: Int): Diagram {
        if (ids.isEmpty() || (dx == 0 && dy == 0)) return d
        fun Bounds.moved() = copy(x = x + dx, y = y + dy)
        return d.copy(
            tables = d.tables.map { if (it.id in ids) it.copy(bounds = it.bounds.moved()) else it },
            notes = d.notes.map { if (it.id in ids) it.copy(bounds = it.bounds.moved()) else it },
            relationships = d.relationships.map { r ->
                if (r.bendpoints.isNotEmpty() && r.parentTableId in ids && r.childTableId in ids)
                    r.copy(bendpoints = r.bendpoints.map { Point(it.x + dx, it.y + dy) })
                else r
            },
        )
    }

    /** Farbe für Tabellen (Kopfzeile) und Notizen; `null` = Standardfarbe. */
    fun setColor(d: Diagram, ids: Set<String>, color: Rgb?): Diagram = d.copy(
        tables = d.tables.map { if (it.id in ids) it.copy(color = color) else it },
        notes = d.notes.map { if (it.id in ids) it.copy(color = color) else it },
    )

    /**
     * Größe ändern: bei Tabellen nur die Breite (die Höhe ergibt sich aus den Spalten),
     * bei Notizen Breite und Höhe. Werte unter [minSize] werden angehoben.
     */
    fun resize(d: Diagram, id: String, width: Int, height: Int, minSize: Int = 40): Diagram {
        val w = maxOf(width, minSize)
        val h = maxOf(height, minSize)
        return d.copy(
            tables = d.tables.map { if (it.id == id) it.copy(bounds = it.bounds.copy(width = w)) else it },
            notes = d.notes.map { if (it.id == id) it.copy(bounds = it.bounds.copy(width = w, height = h)) else it },
        )
    }

    /**
     * Löscht Tabellen, Notizen und Beziehungen. Beziehungen an gelöschten Tabellen entfallen ebenfalls;
     * ihre FK-Spalten in verbleibenden Tabellen werden wie bei [deleteRelationship] entfernt.
     */
    fun delete(d: Diagram, ids: Set<String>): Diagram {
        val relationships = d.relationships.filter { it.id in ids || it.parentTableId in ids || it.childTableId in ids }
        var result = relationships.fold(d) { acc, r -> deleteRelationship(acc, r.id) }
        result = result.copy(
            tables = result.tables.filter { it.id !in ids },
            notes = result.notes.filter { it.id !in ids },
            categories = result.categories.map { c -> c.copy(nodeIds = c.nodeIds.filter { it !in ids }) },
        )
        return result
    }

    // ------------------------------------------------------------ Spalten

    /** Neue Spalte hinter [afterColumnId] (oder am Ende); liefert Diagramm und ID. */
    fun addColumn(d: Diagram, tableId: String, afterColumnId: String? = null): Pair<Diagram, String> {
        val id = newId("c")
        val result = updateTable(d, tableId) { t ->
            val column = Column(id, uniqueName("column", t.columns.map { it.name }), "text")
            val at = t.columns.indexOfFirst { it.id == afterColumnId }.let { if (it < 0) t.columns.size else it + 1 }
            t.copy(columns = t.columns.take(at) + column + t.columns.drop(at))
        }
        return result to id
    }

    fun updateColumn(d: Diagram, tableId: String, columnId: String, change: (Column) -> Column): Diagram =
        updateTable(d, tableId) { t -> t.copy(columns = t.columns.map { if (it.id == columnId) change(it) else it }) }

    /** Verschiebt eine Spalte um [delta] Positionen innerhalb der Tabelle. */
    fun moveColumn(d: Diagram, tableId: String, columnId: String, delta: Int): Diagram = updateTable(d, tableId) { t ->
        val from = t.columns.indexOfFirst { it.id == columnId }
        val to = (from + delta).coerceIn(0, t.columns.lastIndex)
        if (from < 0 || from == to) t
        else t.copy(columns = t.columns.toMutableList().apply { add(to, removeAt(from)) })
    }

    /** Löscht Spalten und räumt Indizes, Unique-Constraints und Fremdschlüsselpaare auf. */
    fun deleteColumns(d: Diagram, tableId: String, columnIds: Set<String>): Diagram {
        if (columnIds.isEmpty()) return d
        val tables = d.tables.map { t ->
            if (t.id != tableId) t
            else t.copy(
                columns = t.columns.filter { it.id !in columnIds },
                indexes = t.indexes.map { i ->
                    i.copy(
                        columns = i.columns.filter { it.columnId == null || it.columnId !in columnIds },
                        includeColumnIds = i.includeColumnIds.filter { it !in columnIds },
                    )
                }.filter { it.columns.isNotEmpty() },
                uniqueConstraints = t.uniqueConstraints.map { u -> u.copy(columnIds = u.columnIds.filter { it !in columnIds }) }
                    .filter { it.columnIds.isNotEmpty() },
            )
        }
        val relationships = d.relationships.map { r ->
            r.copy(columns = r.columns.filterNot {
                (r.childTableId == tableId && it.childColumnId in columnIds) ||
                    (r.parentTableId == tableId && it.parentColumnId in columnIds)
            })
        }.filter { it.columns.isNotEmpty() }
        return d.copy(tables = tables, relationships = relationships)
    }

    // ------------------------------------------------------------ Indizes und Constraints

    /** Neuer Index über die angegebenen Spalten; Name `<tabelle>_idx…`, eindeutig im Diagramm. */
    fun addIndex(d: Diagram, tableId: String, columnIds: List<String> = emptyList()): Pair<Diagram, String> {
        val table = d.table(tableId) ?: return d to ""
        val name = uniqueName("${table.name}_idx", d.tables.flatMap { t -> t.indexes.map { it.name } }, firstPlain = true)
        val index = Index(newId("i"), name, columns = columnIds.map { IndexColumn(it) })
        return updateTable(d, tableId) { it.copy(indexes = it.indexes + index) } to index.id
    }

    fun updateIndex(d: Diagram, tableId: String, indexId: String, change: (Index) -> Index): Diagram =
        updateTable(d, tableId) { t -> t.copy(indexes = t.indexes.map { if (it.id == indexId) change(it) else it }) }

    fun addUniqueConstraint(d: Diagram, tableId: String, columnIds: List<String> = emptyList()): Pair<Diagram, String> {
        val u = UniqueConstraint(newId("u"), columnIds = columnIds)
        return updateTable(d, tableId) { it.copy(uniqueConstraints = it.uniqueConstraints + u) } to u.id
    }

    fun updateUniqueConstraint(d: Diagram, tableId: String, id: String, change: (UniqueConstraint) -> UniqueConstraint): Diagram =
        updateTable(d, tableId) { t -> t.copy(uniqueConstraints = t.uniqueConstraints.map { if (it.id == id) change(it) else it }) }

    fun addCheckConstraint(d: Diagram, tableId: String, expression: String = ""): Pair<Diagram, String> {
        val c = CheckConstraint(newId("k"), expression = expression)
        return updateTable(d, tableId) { it.copy(checkConstraints = it.checkConstraints + c) } to c.id
    }

    fun updateCheckConstraint(d: Diagram, tableId: String, id: String, change: (CheckConstraint) -> CheckConstraint): Diagram =
        updateTable(d, tableId) { t -> t.copy(checkConstraints = t.checkConstraints.map { if (it.id == id) change(it) else it }) }

    /** Entfernt einen Index, Unique- oder Check-Constraint der Tabelle. */
    fun deleteTableItem(d: Diagram, tableId: String, itemId: String): Diagram = updateTable(d, tableId) { t ->
        t.copy(
            indexes = t.indexes.filter { it.id != itemId },
            uniqueConstraints = t.uniqueConstraints.filter { it.id != itemId },
            checkConstraints = t.checkConstraints.filter { it.id != itemId },
        )
    }

    /** Verschiebt ein Element einer Liste um [delta] Positionen. */
    fun <T> List<T>.moved(index: Int, delta: Int): List<T> {
        val to = (index + delta).coerceIn(0, lastIndex)
        if (index !in indices || index == to) return this
        return toMutableList().apply { add(to, removeAt(index)) }
    }

    // ------------------------------------------------------------ Beziehungen

    /**
     * 1:N-Beziehung wie in ERMaster: Für jede Primärschlüsselspalte der Elterntabelle wird in der
     * Kindtabelle eine FK-Spalte angelegt (Name `<eltern>_<spalte>`, Typ ohne serial/Identity).
     * Liefert `null`, wenn die Elterntabelle keinen Primärschlüssel hat.
     */
    fun addRelationship(d: Diagram, parentId: String, childId: String): Pair<Diagram, String>? {
        val parent = d.table(parentId) ?: return null
        val child = d.table(childId) ?: return null
        if (parent.primaryKey.isEmpty()) return null
        val self = parentId == childId
        val names = child.columns.map { it.name }.toMutableList()
        val pairs = mutableListOf<ColumnPair>()
        val fkColumns = parent.primaryKey.map { pk ->
            val name = uniqueName(if (self) "parent_${pk.name}" else "${parent.name}_${pk.name}", names, firstPlain = true)
            names += name
            Column(newId("c"), name, foreignKeyType(pk.type), notNull = !self).also { pairs += ColumnPair(it.id, pk.id) }
        }
        val relationship = Relationship(
            id = newId("r"), parentTableId = parentId, childTableId = childId, columns = pairs,
            parentCardinality = if (self) Cardinality.ZERO_OR_ONE else Cardinality.ONE,
        )
        val withColumns = updateTable(d, childId) { t ->
            val at = t.columns.indexOfLast { it.primaryKey } + 1
            t.copy(columns = t.columns.take(at) + fkColumns + t.columns.drop(at))
        }
        return withColumns.copy(relationships = withColumns.relationships + relationship) to relationship.id
    }

    /** Neuer Knickpunkt an Position [index] der Knickpunktliste. */
    fun insertBendpoint(d: Diagram, relationshipId: String, index: Int, p: Point): Diagram = updateRelationship(d, relationshipId) { r ->
        val at = index.coerceIn(0, r.bendpoints.size)
        r.copy(bendpoints = r.bendpoints.take(at) + p + r.bendpoints.drop(at))
    }

    fun moveBendpoint(d: Diagram, relationshipId: String, index: Int, p: Point): Diagram = updateRelationship(d, relationshipId) { r ->
        if (index !in r.bendpoints.indices) r else r.copy(bendpoints = r.bendpoints.toMutableList().apply { set(index, p) })
    }

    fun removeBendpoint(d: Diagram, relationshipId: String, index: Int): Diagram = updateRelationship(d, relationshipId) { r ->
        r.copy(bendpoints = r.bendpoints.filterIndexed { i, _ -> i != index })
    }

    /** Linienführung festlegen (z. B. rechtwinklig berechnet); `null`-Andockpunkte = automatisch. */
    fun setRoute(d: Diagram, relationshipId: String, parentAnchor: Anchor?, childAnchor: Anchor?, bendpoints: List<Point>): Diagram =
        updateRelationship(d, relationshipId) { it.copy(parentAnchor = parentAnchor, childAnchor = childAnchor, bendpoints = bendpoints) }

    /** Zurück zur geraden Verbindung von Mitte zu Mitte. */
    fun resetRoute(d: Diagram, relationshipId: String): Diagram = setRoute(d, relationshipId, null, null, emptyList())

    /** Löscht die Beziehung samt ihren FK-Spalten, sofern keine andere Beziehung sie nutzt. */
    fun deleteRelationship(d: Diagram, relationshipId: String): Diagram {
        val r = d.relationships.firstOrNull { it.id == relationshipId } ?: return d
        val rest = d.copy(relationships = d.relationships.filter { it.id != relationshipId })
        val stillUsed = rest.relationships.filter { it.childTableId == r.childTableId }.flatMap { o -> o.columns.map { it.childColumnId } }.toSet()
        return deleteColumns(rest, r.childTableId, r.columns.map { it.childColumnId }.filter { it !in stillUsed }.toSet())
    }

    /** Typ einer FK-Spalte: serial-Typen werden zum Basistyp. */
    fun foreignKeyType(type: String): String = when (type.trim().lowercase()) {
        "smallserial", "serial2" -> "smallint"
        "serial", "serial4" -> "integer"
        "bigserial", "serial8" -> "bigint"
        else -> type
    }

    private fun uniqueName(base: String, existing: List<String>, firstPlain: Boolean = false): String {
        val taken = existing.map { it.lowercase() }.toSet()
        if (firstPlain && base.lowercase() !in taken) return base
        return generateSequence(1) { it + 1 }.map { "$base$it" }.first { it.lowercase() !in taken }
    }
}
