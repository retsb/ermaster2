package org.ermaster2.model

/**
 * Fachmodell eines ER-Diagramms. Unveränderlich: Änderungen erzeugen eine neue Instanz,
 * Undo/Redo arbeitet mit Zuständen.
 *
 * Erster Entwurf für das Projektgerüst; Spalten, Indizes, Beziehungen usw. folgen
 * mit dem .erm-Importer.
 */
data class Diagram(
    val tables: List<Table> = emptyList(),
    val notes: List<Note> = emptyList(),
)

data class Table(
    val id: String,
    val name: String,
    val bounds: Bounds,
    val comment: String = "",
)

data class Note(
    val id: String,
    val text: String,
    val bounds: Bounds,
)

/** Position und Größe auf der Zeichenfläche. Breite/Höhe `null` = automatisch aus dem Inhalt. */
data class Bounds(
    val x: Int,
    val y: Int,
    val width: Int? = null,
    val height: Int? = null,
)
