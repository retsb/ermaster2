package org.ermaster2.app

import org.ermaster2.model.Texts
import org.ermaster2.model.Language
import org.ermaster2.model.tr
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.ermaster2.edit.AlignEdits
import org.ermaster2.edit.CategoryEdits
import org.ermaster2.edit.DiagramDiff
import org.ermaster2.edit.DiagramSearch
import org.ermaster2.edit.DiagramValidator
import org.ermaster2.edit.ClipboardEdits
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.ExistingColumnsRelationship
import org.ermaster2.format.NativeFormat
import org.ermaster2.render.DiagramLayout
import org.ermaster2.edit.History
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Point
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.ViewColumns
import java.nio.file.Path
import kotlin.math.roundToInt

private const val PASTE_OFFSET = 30

/** Commands of the menu "Ansicht" for the canvas. */
enum class ViewCommand { FIT_ALL, ACTUAL_SIZE }

/** Palette tools. */
enum class Tool(private val labelDe: String, private val labelEn: String, private val hintDe: String, private val hintEn: String) {
    SELECT("Auswahl", "Select", "Klicken wählt aus, Ziehen verschiebt, Shift-Klick erweitert die Auswahl",
        "Click selects, drag moves, Shift+click extends the selection"),
    TABLE("Tabelle", "Table", "Auf die Zeichenfläche klicken, um eine Tabelle anzulegen", "Click on the canvas to create a table"),
    VIEW("View", "View", "Auf die Zeichenfläche klicken, um eine View anzulegen", "Click on the canvas to create a view"),
    NOTE("Notiz", "Note", "Auf die Zeichenfläche klicken, um eine Notiz anzulegen", "Click on the canvas to create a note"),
    RELATIONSHIP("1:N-Beziehung", "1:N relationship", "Elterntabelle, dann Kindtabelle anklicken (oder von der einen zur anderen ziehen)", "Click the parent table, then the child table (or drag from one to the other)"),
    CATEGORY("Kategorie", "Category", "Rahmen um Tabellen und Notizen ziehen; daraus wird eine Kategorie",
        "Drag a frame around tables and notes; it becomes a category"),
    NOTE_CONNECTION("Notiz verbinden", "Connect note", "Notiz, dann Tabelle oder Notiz anklicken (oder ziehen)",
        "Click a note, then a table or note (or drag)"),
    MANY_TO_MANY("N:M-Beziehung", "N:M relationship", "Eine Tabelle, dann die andere anklicken (oder ziehen); dazwischen entsteht eine Verbindungstabelle",
        "Click one table, then the other (or drag); a junction table is created between them"),
    EXISTING_COLUMNS_RELATIONSHIP("Beziehung über Spalten", "Relationship over columns",
        "Elterntabelle, dann Kindtabelle anklicken (oder ziehen), dann vorhandene Spalten zuordnen",
        "Click the parent table, then the child table (or drag), then assign existing columns"),
    SELF_RELATIONSHIP("Selbstbeziehung", "Self relationship", "Auf eine Tabelle klicken", "Click on a table"),
    ;

    val label: String get() = tr(labelDe, labelEn)
    val hint: String get() = tr(hintDe, hintEn)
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
    /** Name of an import source without a file, e.g. the database of a PostgreSQL import. */
    val importedName: String? = null,
    /** Content of the file when it differs from [diagram] (repaired on loading): then the document counts as changed. */
    fileDiagram: Diagram? = null,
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
    private var saved by mutableStateOf(fileDiagram ?: if (path != null) diagram else Diagram())

    /** Directory for file dialogs: that of the saved or imported file. */
    val directory: java.nio.file.Path? get() = (path ?: importedFrom)?.toAbsolutePath()?.parent

    /** Unsaved changes; an imported diagram counts as unsaved. */
    val dirty: Boolean get() = path == null && imported || diagram != saved

    /** The diagram comes from an import (file or database). */
    val imported: Boolean get() = importedFrom != null || importedName != null

    val name: String
        get() = path?.fileName?.toString() ?: importedFrom?.fileName?.toString() ?: importedName ?: tr("Unbenannt", "Untitled")

    var selection by mutableStateOf(emptySet<String>())
    /** New column whose name field should get the keyboard focus (set by "+ Spalte", cleared by the field). */
    var focusColumnName by mutableStateOf<String?>(null)
    /** Column expanded in the properties panel. */
    var focusedColumnId by mutableStateOf<String?>(null)
    /** Index or constraint expanded in the properties panel. */
    var expandedItemId by mutableStateOf<String?>(null)
    var tool by mutableStateOf(Tool.SELECT)
    /** Parent and child table of a relationship over existing columns whose columns are being assigned. */
    var pendingRelationship by mutableStateOf<Pair<String, String>?>(null)
    // kept in both languages, so that it follows a language switch
    private var messageTexts by mutableStateOf<Pair<String, String>?>(null)
    /** Status message in the current language; a plain string here stays as it is, [say] translates. */
    var message: String?
        get() = messageTexts?.let { (de, en) -> tr(de, en) }
        set(value) {
            messageTexts = value?.let { it to it }
        }

    /** Shows a status message that follows a language switch: [text] is evaluated in both languages right away. */
    fun say(text: () -> String) {
        messageTexts = Texts.inBothLanguages(text)
    }

    /**
     * Applies a change. Consecutive changes with the same [mergeKey] (e.g. typing
     * in the same field) are merged into one undo step.
     */
    fun edit(mergeKey: Any? = null, change: (Diagram) -> Diagram) {
        externalChange = null // editing on keeps an external change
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
        externalChange = null
        history = history.undo()
        cleanSelection()
    }

    fun redo() {
        externalChange = null
        history = history.redo()
        cleanSelection()
    }

    /**
     * Change from outside, adopted as the last undo step and highlighted: the open file was changed (e.g. by an AI
     * editing the file) or an AI client called a tool of the MCP server ([fromAi]). [diff] compares with [before],
     * the state before the change (for an AI, before its first call of the round).
     */
    class ExternalChange(
        val diff: DiagramDiff,
        val problems: List<DiagramValidator.Problem>,
        val applied: Diagram,
        val fromAi: Boolean = false,
        val before: Diagram? = null,
        /** Undo merge key of an AI round: its calls form one undo step until the change is kept, discarded or edited on. */
        internal val round: Any? = null,
    )

    var externalChange by mutableStateOf<ExternalChange?>(null)
        private set

    /**
     * The open file was changed outside the app. The new content is checked and repaired ([DiagramValidator]) and
     * becomes one undo step; [keepExternalChange] or [discardExternalChange] end the highlighting.
     * The app's own saving (same content as saved) is ignored.
     */
    fun onFileChanged(file: Diagram) {
        if (file == saved) return
        val result = DiagramValidator.repair(file)
        val next = ViewColumns.refresh(result.diagram)
        val diff = DiagramDiff.of(diagram, next)
        saved = file
        if (diff.isEmpty) {
            externalChange = null
            return
        }
        val before = diagram
        history = history.push(next)
        externalChange = ExternalChange(diff, result.problems, next, before = before)
        say { tr("Datei von außen geändert: ${diff.summary}", "File changed outside: ${diff.summary}") }
        cleanSelection()
    }

    /**
     * Change by an AI client (MCP tool call): [change] works on the current model and either returns the new state or
     * throws (then nothing changes). Consecutive calls form one highlighted undo step, compared with the state before
     * the first of them, until the change is kept, discarded or the model is edited by hand. Returns the report for the AI.
     */
    fun applyAiChange(change: (Diagram) -> Pair<Diagram, String>): String {
        val current = externalChange?.takeIf { it.fromAi && it.applied == diagram }
        val round = current?.round ?: Any()
        val before = current?.before ?: diagram
        val (changed, report) = change(diagram)
        val next = ViewColumns.refresh(intoActiveCategory(diagram, changed), before = history.stepStart(round))
        history = history.push(next, round)
        val diff = DiagramDiff.of(before, next)
        externalChange = if (diff.isEmpty) null else ExternalChange(diff, emptyList(), next, fromAi = true, before = before, round = round)
        if (!diff.isEmpty) say { tr("Änderung durch die KI: ${diff.summary}", "Change by the AI: ${diff.summary}") }
        cleanSelection()
        return report
    }

    /** The external change stays; saving confirms it in the file (only needed after repairs). */
    fun keepExternalChange() {
        externalChange = null
    }

    /** Back to the state before the external change; after a file change, saving then overwrites the file. */
    fun discardExternalChange() {
        val change = externalChange ?: return
        if (diagram == change.applied) history = history.undo()
        externalChange = null
        if (change.fromAi) say { tr("Änderung der KI verworfen.", "Change by the AI discarded.") }
        else say { tr("Externe Änderung verworfen; Speichern überschreibt die Datei.", "External change discarded; saving overwrites the file.") }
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
        say { tr("${fragment.tables.size} Tabelle(n), ${fragment.notes.size} Notiz(en) kopiert", "${fragment.tables.size} table(s), ${fragment.notes.size} note(s) copied") }
        return true
    }

    fun cutSelection() {
        if (copySelection()) deleteSelection()
    }

    /** Whether the clipboard holds an ERMaster2 diagram. */
    val canPaste: Boolean get() = clipboard.text?.contains("\"${NativeFormat.FORMAT}\"") == true

    /**
     * Pastes the clipboard content; repeated pasting offsets each copy further.
     * With [at] (model coordinates, from the context menu) the top left element lands there.
     */
    fun paste(at: Point? = null) {
        val text = clipboard.text ?: return
        if (!text.contains("\"${NativeFormat.FORMAT}\"")) {
            say { tr("Die Zwischenablage enthält kein ERMaster2-Diagramm.", "The clipboard contains no ERMaster2 diagram.") }
            return
        }
        val fragment = runCatching { NativeFormat.read(text) }.getOrElse {
            say { tr("Einfügen nicht möglich: ${it.message}", "Cannot paste: ${it.message}") }
            return
        }
        if (at != null) {
            var ids = emptySet<String>()
            edit { d -> ClipboardEdits.pasteAt(d, fragment, at.x, at.y).also { ids = it.second }.first }
            inserted(fragment, ids)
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
        inserted(fragment, ids)
    }

    private fun inserted(fragment: Diagram, ids: Set<String>) {
        selection = ids
        say { tr("${fragment.tables.size} Tabelle(n), ${fragment.notes.size} Notiz(en) eingefügt", "${fragment.tables.size} table(s), ${fragment.notes.size} note(s) pasted") }
    }

    /** Orthogonal routing for a relationship between two different tables: squares the line as it is drawn now. */
    fun orthogonalize(relationshipId: String) {
        val r = diagram.relationships.firstOrNull { it.id == relationshipId } ?: return
        if (r.parentTableId == r.childTableId) return
        val layout = sharedRenderer.layout(diagram)
        val parent = layout.tables[r.parentTableId]?.rect ?: return
        val child = layout.tables[r.childTableId]?.rect ?: return
        val line = layout.relationships.firstOrNull { it.relationship.id == relationshipId } ?: return
        val route = DiagramLayout.orthogonalize(line.points, parent, child)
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
        say { tr("Beziehung über ${pairs.size} vorhandene Spalte(n) angelegt", "Relationship over ${pairs.size} existing column(s) created") }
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

    // ------------------------------------------------------------ Search and navigation

    /** Text of the search bar; `null` = search bar closed. */
    var searchQuery by mutableStateOf<String?>(null)
    /** Position of the current hit in [searchMatches]. */
    var searchIndex by mutableStateOf(0)
        private set
    /** Counts requests to focus the search field (Ctrl+F again while the bar is open). */
    var searchFocusRequests by mutableStateOf(0)
        private set
    val searchMatches: List<DiagramSearch.Match> get() = searchQuery?.let { DiagramSearch.find(diagram, it) }.orEmpty()

    /** Last command of the menu "Ansicht"; the counter repeats the same command. */
    var viewRequest by mutableStateOf<Pair<ViewCommand, Int>?>(null)
        private set

    fun view(command: ViewCommand) {
        viewRequest = command to ((viewRequest?.second ?: 0) + 1)
    }

    /** Element the canvas scrolls into view; the counter repeats a request for the same element. */
    var revealRequest by mutableStateOf<Pair<String, Int>?>(null)
        private set

    fun openSearch() {
        if (searchQuery == null) searchQuery = ""
        searchFocusRequests++
    }

    fun closeSearch() {
        searchQuery = null
        searchIndex = 0
    }

    /** New search text: jumps to the first hit. */
    fun search(query: String) {
        searchQuery = query
        showMatch(0)
    }

    /** Selects hit [index] (wrapping around), expands a found column and scrolls the hit into view. */
    fun showMatch(index: Int) {
        val matches = searchMatches
        if (matches.isEmpty()) {
            searchIndex = 0
            return
        }
        searchIndex = Math.floorMod(index, matches.size)
        val match = matches[searchIndex]
        reveal(match.elementId)
        if (match.columnId != null) focusedColumnId = match.columnId
    }

    /** Selects an element and scrolls it into view; opens "Alle" if the open category does not contain it. */
    fun reveal(elementId: String) {
        fun Diagram.has(id: String) = tables.any { it.id == id } || notes.any { it.id == id } || relationships.any { it.id == id }
        if (activeCategoryId != null && !visibleDiagram.has(elementId)) activeCategoryId = null
        selection = setOf(elementId)
        revealRequest = elementId to ((revealRequest?.second ?: 0) + 1)
    }

    // ------------------------------------------------------------ Model check

    // the diagram is immutable: the findings are computed once per state (and language, since they are texts)
    private var issuesCache: Triple<Diagram, Language, List<ModelCheck.Issue>>? = null
    /** Findings of [ModelCheck] for the current diagram; with errors, saving and exporting ask first. */
    val issues: List<ModelCheck.Issue>
        get() {
            val d = diagram
            val language = Texts.language
            issuesCache?.let { (cached, lang, found) -> if (cached === d && lang == language) return found }
            return ModelCheck.check(d).also { issuesCache = Triple(d, language, it) }
        }
    val errors: List<ModelCheck.Issue> get() = issues.filter { it.isError }

    /** Selects the element of a finding, scrolls it into view and expands the affected column. */
    fun showIssue(issue: ModelCheck.Issue) {
        reveal(issue.elementId)
        if (issue.columnId != null) focusedColumnId = issue.columnId
    }

    // ------------------------------------------------------------ Aligning

    /** Snap to other tables and notes while dragging (setting of the app, Ctrl while dragging suspends it). */
    var snapping = true

    /** Element clicked last (also with Shift/Ctrl); reference for aligning. Marquee selection clears it. */
    var anchorId by mutableStateOf<String?>(null)

    /** Selected tables and notes with their drawn boxes (sizes from the layout). */
    private fun selectedBoxes(): Map<String, AlignEdits.Box> {
        val layout = sharedRenderer.layout(visibleDiagram)
        return selection.mapNotNull { id ->
            layout.nodeRect(id)?.let { r -> id to AlignEdits.Box(r.left.roundToInt(), r.top.roundToInt(), r.width.roundToInt(), r.height.roundToInt()) }
        }.toMap()
    }

    /** Selected tables and notes; aligning needs at least two. */
    val alignableCount: Int get() = selection.count { id -> diagram.table(id) != null || diagram.notes.any { it.id == id } }

    /** Reference for aligning: the element clicked last if it is part of the selection, else `null` (= whole selection). */
    val alignReference: String? get() = anchorId?.takeIf { it in selection && (diagram.table(it) != null || diagram.notes.any { n -> n.id == it }) }

    fun align(alignment: AlignEdits.Alignment) {
        val boxes = selectedBoxes()
        edit { AlignEdits.align(it, boxes, alignReference, alignment) }
    }

    fun sameWidth() {
        val boxes = selectedBoxes()
        edit { AlignEdits.sameWidth(it, boxes, alignReference) }
    }

    fun distribute(horizontal: Boolean) {
        val boxes = selectedBoxes()
        edit { AlignEdits.distribute(it, boxes, horizontal) }
    }
}
