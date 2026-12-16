package org.ermaster2.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.ermaster2.edit.CategoryEdits
import org.ermaster2.edit.ClipboardEdits
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.ExistingColumnsRelationship
import org.ermaster2.format.NativeFormat
import org.ermaster2.render.DiagramLayout
import org.ermaster2.edit.History
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.postgres.ViewColumns
import java.nio.file.Path

private const val PASTE_OFFSET = 30

/** Palette tools. */
enum class Tool(val label: String, val hint: String) {
    SELECT("Auswahl", "Klicken wählt aus, Ziehen verschiebt, Shift-Klick erweitert die Auswahl"),
    TABLE("Tabelle", "Auf die Zeichenfläche klicken, um eine Tabelle anzulegen"),
    VIEW("View", "Auf die Zeichenfläche klicken, um eine View anzulegen"),
    NOTE("Notiz", "Auf die Zeichenfläche klicken, um eine Notiz anzulegen"),
    RELATIONSHIP("1:N-Beziehung", "Von der Eltern- zur Kindtabelle ziehen"),
    CATEGORY("Kategorie", "Rahmen um Tabellen und Notizen ziehen; daraus wird eine Kategorie"),
    NOTE_CONNECTION("Notiz verbinden", "Von einer Notiz zu einer Tabelle oder Notiz ziehen"),
    MANY_TO_MANY("N:M-Beziehung", "Von einer Tabelle zur anderen ziehen; dazwischen entsteht eine Verbindungstabelle"),
    EXISTING_COLUMNS_RELATIONSHIP("Beziehung über Spalten", "Von der Eltern- zur Kindtabelle ziehen, dann vorhandene Spalten zuordnen"),
    SELF_RELATIONSHIP("Selbstbeziehung", "Auf eine Tabelle klicken"),
}

/**
 * State of an open document: history (undo/redo), selection, tool and file location.
 * All diagram changes go through [edit] so that they can be undone.
 */
class EditorState(
    diagram: Diagram = Diagram(),
    /** Location in the native format; `null` = not saved yet (also after importing an .erm file). */
    path: Path? = null,
    /** Origin of an import, e.g. the .erm file. */
    val importedFrom: Path? = null,
    val importWarnings: List<String> = emptyList(),
) {
    var history by mutableStateOf(History(diagram))
        private set
    val diagram: Diagram get() = history.present

    /** Category whose tab is open; `null` = "Alle". */
    var activeCategoryId by mutableStateOf<String?>(null)
    /** What the canvas shows: the whole diagram or the open category. */
    val visibleDiagram: Diagram get() = CategoryEdits.view(diagram, activeCategoryId)

    var path by mutableStateOf(path)
        private set
    private var saved by mutableStateOf(if (path != null) diagram else Diagram())

    /** Directory for file dialogs: that of the saved or imported file. */
    val directory: java.nio.file.Path? get() = (path ?: importedFrom)?.toAbsolutePath()?.parent

    /** Unsaved changes; an imported diagram counts as unsaved. */
    val dirty: Boolean get() = path == null && importedFrom != null || diagram != saved

    val name: String
        get() = path?.fileName?.toString() ?: importedFrom?.fileName?.toString() ?: "Unbenannt"

    var selection by mutableStateOf(emptySet<String>())
    /** Column expanded in the properties panel. */
    var focusedColumnId by mutableStateOf<String?>(null)
    /** Index or constraint expanded in the properties panel. */
    var expandedItemId by mutableStateOf<String?>(null)
    var tool by mutableStateOf(Tool.SELECT)
    /** Parent and child table of a relationship over existing columns whose columns are being assigned. */
    var pendingRelationship by mutableStateOf<Pair<String, String>?>(null)
    var message by mutableStateOf<String?>(null)

    /**
     * Applies a change. Consecutive changes with the same [mergeKey] (e.g. typing
     * in the same field) are merged into one undo step.
     */
    fun edit(mergeKey: Any? = null, change: (Diagram) -> Diagram) {
        // view columns follow their queries (and the tables they read from)
        val next = ViewColumns.refresh(intoActiveCategory(diagram, change(diagram)), before = history.stepStart(mergeKey))
        history = history.push(next, mergeKey)
        cleanSelection()
    }

    /** Tables and notes created while a category tab is open become members of that category (in the same undo step). */
    private fun intoActiveCategory(before: Diagram, after: Diagram): Diagram {
        val category = activeCategoryId?.takeIf { id -> after.categories.any { it.id == id } } ?: return after
        val old = (before.tables.map { it.id } + before.notes.map { it.id }).toSet()
        val added = after.tables.map { it.id }.filter { it !in old } + after.notes.map { it.id }.filter { it !in old }
        return if (added.isEmpty()) after else CategoryEdits.setMembership(after, category, added, member = true)
    }

    fun undo() {
        history = history.undo()
        cleanSelection()
    }

    fun redo() {
        history = history.redo()
        cleanSelection()
    }

    fun markSaved(target: Path) {
        path = target
        saved = diagram
    }

    fun deleteSelection() {
        if (selection.isEmpty()) return
        val ids = selection
        edit { DiagramEdits.delete(it, ids) }
        selection = emptySet()
    }

    // ------------------------------------------------------------ Clipboard

    var clipboard: TextClipboard = SystemClipboard
    private var lastPasted: String? = null
    private var pasteCount = 0

    /** Copies the selected tables and notes (with relationships among them) to the clipboard in the native format. */
    fun copySelection(): Boolean {
        val fragment = ClipboardEdits.extract(diagram, selection)
        if (fragment.tables.isEmpty() && fragment.notes.isEmpty()) return false
        clipboard.text = NativeFormat.write(fragment)
        lastPasted = null
        message = "${fragment.tables.size} Tabelle(n), ${fragment.notes.size} Notiz(en) kopiert"
        return true
    }

    fun cutSelection() {
        if (copySelection()) deleteSelection()
    }

    /** Pastes the clipboard content; repeated pasting offsets each copy further. */
    fun paste() {
        val text = clipboard.text ?: return
        if (!text.contains("\"${NativeFormat.FORMAT}\"")) {
            message = "Die Zwischenablage enthält kein ERMaster2-Diagramm."
            return
        }
        val fragment = runCatching { NativeFormat.read(text) }.getOrElse {
            message = "Einfügen nicht möglich: ${it.message}"
            return
        }
        if (text != lastPasted) { lastPasted = text; pasteCount = 0 }
        pasteCount++
        insert(fragment, PASTE_OFFSET * pasteCount)
    }

    /** Duplicates the selected tables and notes without touching the clipboard. */
    fun duplicateSelection() {
        val fragment = ClipboardEdits.extract(diagram, selection)
        if (fragment.tables.isNotEmpty() || fragment.notes.isNotEmpty()) insert(fragment, PASTE_OFFSET)
    }

    private fun insert(fragment: Diagram, offset: Int) {
        var ids = emptySet<String>()
        edit { d -> ClipboardEdits.paste(d, fragment, offset, offset).also { ids = it.second }.first }
        selection = ids
        message = "${fragment.tables.size} Tabelle(n), ${fragment.notes.size} Notiz(en) eingefügt"
    }

    /** Orthogonal routing for a relationship between two different tables. */
    fun orthogonalize(relationshipId: String) {
        val r = diagram.relationships.firstOrNull { it.id == relationshipId } ?: return
        if (r.parentTableId == r.childTableId) return
        val layout = sharedRenderer.layout(diagram)
        val parent = layout.tables[r.parentTableId]?.rect ?: return
        val child = layout.tables[r.childTableId]?.rect ?: return
        val route = DiagramLayout.orthogonalRoute(parent, child)
        edit { DiagramEdits.setRoute(it, relationshipId, route.parentAnchor, route.childAnchor, route.bendpoints) }
    }

    /** Creates the pending relationship over existing columns with the assigned column pairs. */
    fun completePendingRelationship(pairs: List<ColumnPair>) {
        val (parent, child) = pendingRelationship ?: return
        var created: String? = null
        edit { d -> ExistingColumnsRelationship.add(d, parent, child, pairs)?.also { created = it.second }?.first ?: d }
        if (created == null) return
        selection = setOf(created!!)
        pendingRelationship = null
        tool = Tool.SELECT
        message = "Beziehung über ${pairs.size} vorhandene Spalte(n) angelegt"
    }

    fun cancelPendingRelationship() {
        pendingRelationship = null
        tool = Tool.SELECT
    }

    fun selectAll() {
        val d = visibleDiagram
        selection = (d.tables.map { it.id } + d.notes.map { it.id }).toSet()
    }

    /** Restricts the selection to elements that still exist (after undo, delete etc.). */
    private fun cleanSelection() {
        if (diagram.categories.none { it.id == activeCategoryId }) activeCategoryId = null
        val d = visibleDiagram
        val existing = d.tables.map { it.id } + d.notes.map { it.id } + d.relationships.map { it.id } + d.noteConnections.map { it.id } +
            d.categories.map { it.id }
        selection = selection.intersect(existing.toSet())
    }

    /** Opens a category tab (`null` = "Alle"); the selection is kept as far as it is visible there. */
    fun showCategory(categoryId: String?) {
        activeCategoryId = categoryId
        cleanSelection()
    }
}
