package org.ermaster2.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import org.ermaster2.aiops.AiOpException
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.edit.AlignEdits
import org.ermaster2.edit.CategoryEdits
import org.ermaster2.edit.ClipboardEdits
import org.ermaster2.edit.DiagramDiff
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.DiagramSearch
import org.ermaster2.edit.DiagramValidator
import org.ermaster2.edit.ExistingColumnsRelationship
import org.ermaster2.edit.ForeignKeyIndexes
import org.ermaster2.edit.History
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Language
import org.ermaster2.model.Point
import org.ermaster2.model.Relationship
import org.ermaster2.model.Texts
import org.ermaster2.model.Translated
import org.ermaster2.model.Txt
import org.ermaster2.render.DiagramLayout
import kotlin.math.roundToInt

private const val PASTE_OFFSET = 30

/** Commands of the menu "Ansicht" for the canvas. */
enum class ViewCommand { FIT_ALL, ACTUAL_SIZE, ZOOM_IN, ZOOM_OUT }

/** Palette tools, chosen with [key] (its letter: [keyLabel]) while the canvas has the focus; [labelText] and [hintText] are read on every use, so that they follow a language switch. */
enum class Tool(val key: Key, val keyLabel: String, private val labelText: () -> String, private val hintText: () -> String) {
    SELECT(Key.V, "V", { Txt.editorState.select }, { Txt.editorState.selectHint }),
    TABLE(Key.T, "T", { Txt.common.table }, { Txt.editorState.tableHint }),
    VIEW(Key.W, "W", { Txt.common.view }, { Txt.editorState.viewHint }),
    NOTE(Key.N, "N", { Txt.common.note }, { Txt.editorState.noteHint }),
    RELATIONSHIP(Key.R, "R", { Txt.editorState.oneToManyRelationship }, { Txt.editorState.relationshipHint }),
    CATEGORY(Key.K, "K", { Txt.common.category }, { Txt.editorState.categoryHint }),
    NOTE_CONNECTION(Key.C, "C", { Txt.editorState.connectNote }, { Txt.editorState.noteConnectionHint }),
    MANY_TO_MANY(Key.M, "M", { Txt.editorState.manyToManyRelationship }, { Txt.editorState.manyToManyHint }),
    EXISTING_COLUMNS_RELATIONSHIP(Key.E, "E", { Txt.editorState.relationshipOverColumns }, { Txt.editorState.existingColumnsRelationshipHint }),
    SELF_RELATIONSHIP(Key.S, "S", { Txt.editorState.selfRelationship }, { Txt.editorState.selfRelationshipHint }),
    ;

    val label: String get() = labelText()
    val hint: String get() = hintText()
}

/**
 * State of an open document: history (undo/redo), selection, tool and file location.
 * All diagram changes go through [edit] so that they can be undone.
 */
class EditorState(
    diagram: Diagram = Diagram(),
    /** Location in the native format; `null` = not saved yet (also after importing an .erm file). */
    path: FilePath? = null,
    /** Origin of an import, e.g. the .erm file. */
    val importedFrom: FilePath? = null,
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

    /** Unsaved changes; an imported diagram counts as unsaved. */
    val dirty: Boolean get() = fileLost || (path == null && imported) || diagram != saved

    /** Unsaved changes other than the options of the SQL export: only these keep an export waiting for saving. */
    val unsavedContent: Boolean get() = fileLost || (path == null && imported) || diagram.copy(exportOptions = saved.exportOptions) != saved

    /** Work would be lost with this document; an empty model that belongs to no file is none. */
    val losesWork: Boolean get() = dirty && (path != null || imported || diagram != Diagram(database = diagram.database))

    /** The diagram comes from an import (file or database). */
    val imported: Boolean get() = importedFrom != null || importedName != null

    val name: String
        get() = path?.displayName ?: importedFrom?.displayName ?: importedName ?: Txt.editorState.untitled

    var selection by mutableStateOf(emptySet<String>())

    /** New column whose name field should get the keyboard focus (set by "+ Spalte", cleared by the field). */
    var focusColumnName by mutableStateOf<String?>(null)

    /** New block of own SQL whose name field should get the keyboard focus (cleared by the field). */
    var focusSqlBlockName by mutableStateOf<String?>(null)

    /** The default schema should get the keyboard focus (a finding about it was clicked, properties in dialogs; cleared by the field). */
    var focusDefaultSchema by mutableStateOf(false)

    /** Column whose type field should get the keyboard focus (a finding about it was clicked). */
    var focusColumnType by mutableStateOf<String?>(null)

    /** Name being edited on the canvas ([InlineNameField]); `null` = none. */
    var inlineEdit by mutableStateOf<InlineEdit?>(null)

    /** Counts requests to give the keyboard focus to the canvas. */
    var canvasFocusRequests by mutableStateOf(0)
        private set

    /**
     * Gives the keyboard focus to the canvas, so that its keys (tools, Esc, Del …) work. A clicked control takes the focus:
     * whatever acts on the diagram or the view calls this afterwards, and so does a button that
     * disappears with its click (the focus would be nowhere); fields, check boxes and lists of the panel keep it.
     */
    fun focusCanvas() {
        canvasFocusRequests++
    }

    /** The canvas has the keyboard focus, and not a field; in the browser it keeps it behind a dialog. */
    var canvasFocused = false

    // ------------------------------------------------------------ Properties in dialogs

    /** The properties open in dialogs, there is no panel beside the canvas (setting of the app). */
    var propertiesInDialogs: Boolean
        get() = inDialogs
        set(value) {
            // a name field left open would take the double clicks that are to open a dialog
            if (value != inDialogs && inlineEdit != null) {
                inlineEdit = null
                focusCanvas()
            }
            inDialogs = value
        }
    private var inDialogs by mutableStateOf(false)

    /** Dialog with the properties of [targets] (none: the model); its changes work at once, [start] is the state to go back to. */
    class PropertiesDialog internal constructor(val targets: Set<String>, internal val start: History<Diagram>, internal val external: ExternalChange?)

    var dialog by mutableStateOf<PropertiesDialog?>(null)
        private set

    /** Opens the properties of [targets] (none: the model) in a dialog, those of a table with the cursor in its column [columnId]. */
    fun openDialog(targets: Set<String>, columnId: String? = focusedColumnId) {
        acceptDialog()
        inlineEdit = null
        // own SQL belongs to the model: its dialog opens with the block
        val block = targets.singleOrNull()?.takeIf(::isSqlBlock)
        val shown = if (block == null) targets else emptySet()
        selection = shown
        expandedItemId = block
        focusDefaultSchema = false
        val table = shown.singleOrNull()?.let { diagram.table(it) }
        val column = columnId?.takeIf { table?.column(it) != null }
        focusedColumnId = column
        focusColumnName = column.takeIf { table?.isView == false }
        dialog = PropertiesDialog(shown, history, externalChange)
    }

    private fun isSqlBlock(id: String) = diagram.sqlBlocks.any { it.id == id }

    /** OK: everything done in the dialog becomes one undo step. */
    fun acceptDialog() = endDialog { it.start.push(diagram) }

    /** Cancel: back to the state before; redo brings the changes back (instead of what it led to before the dialog). */
    fun cancelDialog() = endDialog {
        say { Txt.editorState.dialogChangesDiscarded }
        it.start.withRedo(diagram)
    }

    private fun endDialog(result: (PropertiesDialog) -> History<Diagram>) {
        val ended = dialog ?: return
        dialog = null
        focusedColumnId = null // the next dialog begins anew
        val changed = diagram != ended.start.present
        history = if (changed) result(ended) else ended.start
        if (diagram == ended.start.present) externalChange = ended.external
        cleanSelection()
        focusCanvas()
    }

    /** Edits the name of a table, view, note or category on the canvas, or the one of the table's column [columnId]. */
    fun editName(elementId: String, columnId: String? = null) {
        val d = diagram
        val table = d.table(elementId)
        if (table == null && d.notes.none { it.id == elementId } && d.categories.none { it.id == elementId }) return
        selection = setOf(elementId)
        // the columns of a view follow its query
        inlineEdit = InlineEdit(elementId, columnId.takeIf { table != null && !table.isView })
    }

    /** Column expanded in the properties panel. */
    var focusedColumnId by mutableStateOf<String?>(null)

    /** Index or constraint expanded in the properties panel. */
    var expandedItemId by mutableStateOf<String?>(null)
    var tool by mutableStateOf(Tool.SELECT)

    /** Parent and child table of a relationship over existing columns whose columns are being assigned. */
    var pendingRelationship by mutableStateOf<Pair<String, String>?>(null)

    // kept in every language, so that it follows a language switch
    private var messageTexts by mutableStateOf<Translated?>(null)

    /** Status message in the current language; a plain string here stays as it is, [say] translates. */
    var message: String?
        get() = messageTexts?.text
        set(value) {
            messageTexts = value?.let { Translated.same(it) }
        }

    /** Shows a status message that follows a language switch: [text] is evaluated in every language right away. */
    fun say(text: () -> String) {
        messageTexts = Translated.of(text)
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
        acceptDialog() // its changes stay a step of their own, below the one of the file
        val before = diagram
        history = history.push(next)
        externalChange = ExternalChange(diff, result.problems, next, before = before)
        say { Txt.common.fileChangedOutside(summary = diff.summary) }
        cleanSelection()
    }

    /**
     * Change by an AI client (MCP tool call): [change] works on the current model and either returns the new state or
     * throws (then nothing changes). Consecutive calls form one highlighted undo step, compared with the state before
     * the first of them, until the change is kept, discarded or the model is edited by hand. Returns the report for the AI.
     * Refused while a dialog with properties is open: Cancel would take the change back without a word to the AI.
     */
    fun applyAiChange(change: (Diagram) -> Pair<Diagram, String>): String {
        if (dialog != null) throw AiOpException("Nothing was changed: the user is editing properties in a dialog of the app. Try again after the dialog is closed.")
        val current = externalChange?.takeIf { it.fromAi && it.applied == diagram }
        val round = current?.round ?: Any()
        val before = current?.before ?: diagram
        val (changed, report) = change(diagram)
        val next = ViewColumns.refresh(intoActiveCategory(diagram, changed), before = history.stepStart(round))
        history = history.push(next, round)
        val diff = DiagramDiff.of(before, next)
        externalChange = if (diff.isEmpty) null else ExternalChange(diff, emptyList(), next, fromAi = true, before = before, round = round)
        if (!diff.isEmpty) say { Txt.common.changeAi(summary = diff.summary) }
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
        if (change.fromAi) say { Txt.editorState.changeAiDiscarded }
        else say { Txt.editorState.externalChangeDiscardedSavingOverwrites }
        cleanSelection()
    }

    /** The file no longer holds the model, though nobody changed it here: it counts as unsaved until it is written again. */
    private var fileLost by mutableStateOf(false)

    fun markFileLost() {
        fileLost = true
    }

    /** The file is as it was, but the page knows more about it now, such as its time. */
    fun fileRestored(file: FilePath) {
        path = file
    }

    /** [target] holds [written], which is older than the model if somebody went on working while it was written. */
    fun markSaved(target: FilePath, written: Diagram = diagram) {
        path = target
        saved = written
        fileLost = false
    }

    fun deleteSelection() {
        if (selection.isEmpty()) return
        // own SQL found by the search shows nowhere without the panel: only its dialog deletes it
        val ids = if (propertiesInDialogs && dialog == null) selection - diagram.sqlBlocks.map { it.id }.toSet() else selection
        edit { DiagramEdits.delete(it, ids) }
        selection = emptySet()
        focusCanvas() // a button of the panel went with the selection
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
        say { Txt.editorState.tableNoteCopied(tablesCount = fragment.tables.size, notesCount = fragment.notes.size) }
        return true
    }

    fun cutSelection() {
        if (copySelection()) deleteSelection()
    }

    /** Whether the clipboard holds an ERMaster2 diagram, or may hold one. */
    val canPaste: Boolean get() = !clipboard.current || clipboard.text?.contains("\"${NativeFormat.FORMAT}\"") == true

    /**
     * Pastes the clipboard content; repeated pasting offsets each copy further.
     * With [at] (model coordinates, from the context menu) the top left element lands there.
     */
    fun paste(at: Point? = null) {
        val text = clipboard.text.orEmpty()
        if (!text.contains("\"${NativeFormat.FORMAT}\"")) {
            say { Txt.editorState.clipboardContainsNoErmaster2Diagram }
            return
        }
        val fragment = runCatching { NativeFormat.read(text) }.getOrElse {
            say { Txt.editorState.cannotPaste(message = it.message) }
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
        focusCanvas()
        say { Txt.editorState.tableNotePasted(tablesCount = fragment.tables.size, notesCount = fragment.notes.size) }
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
        say { Txt.editorState.relationshipOverExistingColumnCreated(pairsCount = pairs.size) }
    }

    fun cancelPendingRelationship() {
        pendingRelationship = null
        tool = Tool.SELECT
    }

    fun selectAll() {
        val d = visibleDiagram
        selection = (d.tables.map { it.id } + d.notes.map { it.id }).toSet()
        focusCanvas()
    }

    /** Restricts the selection to elements that still exist (after undo, delete etc.). */
    private fun cleanSelection() {
        if (diagram.categories.none { it.id == activeCategoryId }) activeCategoryId = null
        // a dialog keeps its element, also when that leaves the open category
        val d = if (dialog != null) diagram else visibleDiagram
        val existing = d.tables.map { it.id } + d.notes.map { it.id } + d.relationships.map { it.id } + d.noteConnections.map { it.id } +
            d.categories.map { it.id } + d.sqlBlocks.map { it.id }
        selection = selection.intersect(existing.toSet())
        // deleted in its own dialog
        dialog?.targets?.let { if (it.isNotEmpty() && it.none(existing::contains)) acceptDialog() }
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
    private var viewRequests = 0
        private set

    fun view(command: ViewCommand) {
        viewRequest = command to ++viewRequests
    }

    /** Zoom of the canvas, which keeps it up to date; 1 = actual size. */
    var zoom by mutableStateOf(1f)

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
        focusCanvas()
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
        searchIndex = index.mod(matches.size)
        val match = matches[searchIndex]
        reveal(match.elementId)
        if (match.columnId != null) focusedColumnId = match.columnId
        scrollTo(match.elementId, match.columnId)
    }

    /** Opens the current hit in a dialog, whatever has been selected since. */
    fun openMatch() {
        val match = searchMatches.let { it.getOrNull(searchIndex.coerceAtMost(it.lastIndex)) } ?: return
        reveal(match.elementId)
        openDialog(setOf(match.elementId), match.columnId)
    }

    /** Selects an element and scrolls it into view; opens "Alle" if the open category does not contain it. */
    fun reveal(elementId: String) {
        fun Diagram.has(id: String) = tables.any { it.id == id } || notes.any { it.id == id } || relationships.any { it.id == id } || sqlBlocks.any { it.id == id }
        if (activeCategoryId != null && !visibleDiagram.has(elementId)) activeCategoryId = null
        selection = setOf(elementId)
        revealRequest = elementId to ((revealRequest?.second ?: 0) + 1)
    }

    /** An older version of the model, whose differences are listed beside the canvas; `null` = no comparison. */
    var comparison: OlderVersion?
        // the open file may be replaced by one for another database, and undo leads back
        get() = olderVersion?.takeIf { it.diagram.database == diagram.database }
        set(value) { olderVersion = value }
    private var olderVersion by mutableStateOf<OlderVersion?>(null)

    /** Column, index, constraint or policy the panel should scroll to; cleared by its row. */
    var scrollToPart by mutableStateOf<String?>(null)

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

    /** The [errors] as a text for the question whether to go on in spite of them, which ends with [question]. */
    fun errorsText(question: String): String {
        val errors = errors
        val shown = errors.take(15).joinToString("\n") { "• ${it.message}" } +
            if (errors.size > 15) Txt.appMain.more(count = errors.size - 15) else ""
        return Txt.appMain.modelContainsError(errorsCount = errors.size) + shown + "\n\n" + question
    }

    private var missingIndexesCache: Pair<Diagram, List<Relationship>>? = null

    /** Foreign keys without an index, a hint besides the [issues]. */
    val missingForeignKeyIndexes: List<Relationship>
        get() {
            val d = diagram
            missingIndexesCache?.let { (cached, found) -> if (cached === d) return found }
            return ForeignKeyIndexes.missing(d).also { missingIndexesCache = d to it }
        }

    /** The overview should scroll to its hints; cleared by it. */
    var hintsRequested by mutableStateOf(false)

    /** The overview, which shows when nothing is selected and no category is open. */
    fun showOverview() {
        showCategory(null)
        selection = emptySet()
        focusCanvas()
    }

    /** Opens the list of all hints: the overview, which shows when nothing is selected and no category is open. */
    fun showHints() {
        hintsRequested = true
        if (propertiesInDialogs) return openDialog(emptySet())
        showCategory(null)
        selection = emptySet()
    }

    /** Selects the element of a finding, scrolls it into view and expands the affected column. */
    fun showIssue(issue: ModelCheck.Issue) {
        // a finding about the diagram itself (its default schema) belongs to no element
        if (issue.elementId.isEmpty()) {
            if (propertiesInDialogs) {
                if (dialog == null || selection.isNotEmpty()) openDialog(emptySet())
                focusDefaultSchema = true
                return
            }
            selection = emptySet()
            focusCanvas()
            return
        }
        if (dialog?.targets?.isEmpty() == true && isSqlBlock(issue.elementId)) { expandedItemId = issue.elementId; return }
        // a hint in the element's own dialog only leads into the field; from elsewhere (the hints of the model) its dialog opens
        val here = dialog != null && selection == setOf(issue.elementId)
        if (!here) reveal(issue.elementId)
        if (!here && propertiesInDialogs) showElements(setOf(issue.elementId))
        if (issue.columnId != null) focusedColumnId = issue.columnId
        // straight into the field, where there is one (the columns of a view follow its query)
        val inColumn = issue.columnId != null && diagram.table(issue.elementId)?.isView == false
        when {
            issue.columnId == null && issue.field == ModelCheck.Field.NAME && !propertiesInDialogs -> editName(issue.elementId)
            inColumn && issue.field == ModelCheck.Field.NAME -> focusColumnName = issue.columnId
            inColumn && issue.field == ModelCheck.Field.TYPE -> focusColumnType = issue.columnId
            else -> focusCanvas()
        }
    }

    /**
     * Leads to the table, view, relationship or own SQL [elementId], in the panel to its column, index, constraint or policy [partId].
     * With properties in dialogs only what has no place on the canvas opens one, as in the search: a dialog would cover the list the user comes from.
     */
    fun showPart(elementId: String, partId: String?) {
        if (propertiesInDialogs && isSqlBlock(elementId)) return openDialog(setOf(elementId))
        reveal(elementId)
        focusedColumnId = partId?.takeIf { diagram.table(elementId)?.column(it) != null }
        expandedItemId = partId.takeIf { focusedColumnId == null }
        scrollTo(elementId, partId)
        focusCanvas()
    }

    /** Only the panel has rows to scroll to, and it lists no columns of a view. */
    private fun scrollTo(elementId: String, partId: String?) {
        scrollToPart = partId.takeIf { !propertiesInDialogs && diagram.table(elementId)?.isView == false }
    }

    /** Selects [ids] and, with properties in dialogs, opens theirs; an open dialog (the one of the model) ends and keeps its changes. */
    fun showElements(ids: Set<String>) {
        acceptDialog()
        selection = ids
        if (propertiesInDialogs) openDialog(ids, columnId = null) else focusCanvas()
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
        focusCanvas()
    }

    fun sameWidth() {
        val boxes = selectedBoxes()
        edit { AlignEdits.sameWidth(it, boxes, alignReference) }
        focusCanvas()
    }

    fun distribute(horizontal: Boolean) {
        val boxes = selectedBoxes()
        edit { AlignEdits.distribute(it, boxes, horizontal) }
        focusCanvas()
    }
}
