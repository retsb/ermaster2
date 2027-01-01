package org.ermaster2.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.edit.DatabaseConversion
import org.ermaster2.edit.DiagramValidator
import org.ermaster2.erm.ErmImporter
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Txt
import org.ermaster2.render.ImageExport
import org.ermaster2.render.svg
import kotlin.coroutines.cancellation.CancellationException

/** Dialogs of the page besides those of the editor. */
enum class PageDialog { NEW_MODEL, PASTE_SQL, SQL_FILE, INSERT_TABLES, SQL_EXPORT, CONVERT, MIGRATION, NOTES, ABOUT }

/** The web editor: one document, and what the menu does with it. Files and settings come from the [host]. */
class PageState(val host: PageHost, private val scope: CoroutineScope) {
    val settings = PageSettings(host)
    val menus = PageMenus()

    var editor by mutableStateOf(EditorState(Diagram(database = settings.database)).apply { say { Txt.webMain.openFileDropHere } })
        private set
    var dialog by mutableStateOf<PageDialog?>(null)
    var question by mutableStateOf<Question?>(null)
        private set

    init {
        host.askBeforeLeaving { editor.losesWork || editor.losesTracking }
    }

    // ------------------------------------------------------------ Questions

    /** A question over the page; the first of the [options] is the main one, the last one cancels. [preselected] is the one Enter takes. With [name] the user types a text as well. */
    class Question(val title: String, val text: String, val options: List<String>, val preselected: Int = 0, name: String? = null) {
        var name by mutableStateOf(name)
        internal val answer = CompletableDeferred<Int>()

        /** Ends the question with option [index]. */
        fun answer(index: Int) {
            answer.complete(index)
        }

        fun cancel() = answer(options.lastIndex)
    }

    /** One question at a time: the next one waits. */
    private val asking = Mutex()

    private suspend fun ask(question: Question): Int = asking.withLock {
        this.question = question
        try {
            question.answer.await()
        } finally {
            this.question = null
            // a dialog below the question gets the focus back by itself
            if (dialog == null) editor.focusCanvas()
        }
    }

    private suspend fun showError(message: String) {
        ask(Question(Txt.common.error, message, listOf(Txt.common.ok)))
    }

    // ------------------------------------------------------------ Files

    /** A dialog is open: it has to end before the document can be replaced. */
    private val busy: Boolean get() = dialog != null || linkedSql != null || question != null || editor.dialog != null || editor.pendingRelationship != null

    fun newModel() {
        scope.launch { if (confirmDiscard()) dialog = PageDialog.NEW_MODEL }
    }

    fun create(database: Database) {
        settings.database = database
        dialog = null
        editor = EditorState(Diagram(database = database))
    }

    /** Lets the user choose a file. Only then asks about unsaved changes: a browser shows one file dialog per click, and saving may need it. */
    fun open() = choose { replace(it) }

    /** Calls [then] with the file the user chooses. */
    private fun choose(onlyModels: Boolean = false, then: suspend (PageDocument) -> Unit) {
        choosing?.cancel()
        choosing = scope.launch {
            val document = try {
                host.open(onlyModels)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch showError(Txt.appMain.fileCouldNotOpened(message = e.message))
            } finally {
                choosing = null // from here on it is no longer cancelled
            }
            if (document != null) then(document)
        }
    }

    /** The dialog for opening is shown; asked for again, only the newer one counts (a browser may have shown none without a word). */
    private var choosing: Job? = null

    /** Opens [document], which was dropped onto the page. */
    fun open(document: PageDocument) {
        if (dialog == PageDialog.PASTE_SQL && question == null && document.isSql) {
            PasteTarget.add?.invoke(document.text)
            return
        }
        if (busy) return
        scope.launch { replace(document) }
    }

    /** Opens [document], which the address of the page names; it may arrive while a dialog is open. */
    fun openLinked(document: PageDocument, database: Database? = null) {
        // a model names its database itself
        if (database != null && document.text.trimStart('\uFEFF', ' ', '\t', '\r', '\n').firstOrNull() !in listOf('{', '<')) return openSql(document.text, database, document.file)
        scope.launch {
            snapshotFlow { busy }.first { !it }
            replace(document)
        }
    }

    /** SQL the page was opened with; [importLinkedSql] reads it once the page is on the screen. Without a [database] it is recognized. */
    class LinkedSql(val text: String, val database: Database?, val file: FilePath?)

    var linkedSql by mutableStateOf<LinkedSql?>(null)
        private set

    /** Makes a model of [sql] without asking for the database, if it is given or recognized: SQL from the website or of a link. */
    fun openSql(sql: String, database: Database?, file: FilePath? = null) {
        scope.launch {
            snapshotFlow { busy }.first { !it }
            if (!confirmDiscard()) return@launch
            linkedSql = LinkedSql(sql, database, file)
            editor.say { Txt.sqlImport.reading }
        }
    }

    /** If it fails, the dialog is open with the SQL, for another database or a correction. */
    fun importLinkedSql() {
        val linked = linkedSql ?: return
        linkedSql = null
        linkedDatabase = linked.database
        editor.message = null
        if (linked.file != null) {
            sqlFile = PageDocument(linked.file, linked.text)
            dialog = PageDialog.SQL_FILE
        } else {
            pastedSql = linked.text
            dialog = PageDialog.PASTE_SQL
        }
        (linked.database ?: guessDatabase(linked.text))?.let { importSql(linked.text, it, linked.file) }
    }

    fun openFailed(message: String) {
        scope.launch { showError(message) }
    }

    /** An SQL file, waiting for the user to say which database it is written for ([PageDialog.SQL_FILE]). */
    var sqlFile by mutableStateOf<PageDocument?>(null)
        private set

    /** The database that came with SQL the page was opened with, for the dialog when the import failed. */
    var linkedDatabase: Database? = null
        private set

    /** What the dialog for pasting starts with. */
    var pastedSql = ""
        private set

    fun pasteSql() {
        scope.launch {
            if (!confirmDiscard()) return@launch
            pastedSql = ""
            linkedDatabase = null
            dialog = PageDialog.PASTE_SQL
        }
    }

    /** Makes a model of [sql], which was pasted or is the content of [file]. The dialog stays open if there is no table in it. */
    fun importSql(sql: String, database: Database, file: FilePath? = null) {
        val name = file?.displayName ?: Txt.editorState.untitled
        val result = try {
            DdlImporter.import(sql, database)
        } catch (e: Exception) {
            return openFailed(Txt.pageState.cannotOpen(name = name, message = e.message))
        }
        if (result.diagram.tables.isEmpty()) {
            // the first notes say what the importer saw instead
            return openFailed((listOf(Txt.pageState.noTables(database = DialectConfig.of(database).name)) + result.warnings.take(3)).joinToString("\n"))
        }
        val imported = try {
            importedEditor(result, name, name, file, fromSqlFile = true)
        } catch (e: Exception) {
            return openFailed(Txt.pageState.cannotOpen(name = name, message = e.message))
        }
        closeSqlDialog()
        editor = imported.apply {
            val tables = diagram.tables.count { !it.isView }
            val relationships = diagram.relationships.size
            val notes = result.warnings.size
            say {
                if (notes == 0) Txt.pageState.sqlImported(tables = tables, relationships = relationships)
                else Txt.pageState.sqlImportedWithNotes(tables = tables, relationships = relationships, count = notes)
            }
        }
    }

    fun closeSqlDialog() {
        dialog = null
        sqlFile = null
    }

    private suspend fun replace(document: PageDocument) {
        if (document.isSql) {
            if (!confirmDiscard()) return
            sqlFile = document
            linkedDatabase = null
            dialog = PageDialog.SQL_FILE
            return
        }
        val opened = try {
            read(document)
        } catch (e: Exception) {
            return showError(Txt.pageState.cannotOpen(name = document.file.displayName, message = e.message))
        }
        if (!confirmDiscard()) return
        opened.view(ViewCommand.FIT_ALL)
        editor = opened
    }

    /** Only the name tells SQL from a damaged model. */
    private val PageDocument.isSql get() = file.displayName.substringAfterLast('.', "").lowercase() in listOf("sql", "ddl")

    private fun read(document: PageDocument): EditorState {
        val file = document.file
        val name = file.displayName
        // .erm is XML, .erm2 is JSON; the name says little, for example in the address of a download
        if (document.text.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("<")) {
            val result = ErmImporter.import(document.text)
            val notes = result.warnings.size
            return EditorState(ViewColumns.refresh(result.diagram), importedFrom = file, importWarnings = result.warnings).apply {
                say { if (notes == 0) Txt.pageState.opened(name = name) else Txt.pageState.openedWithNotes(name = name, count = notes) }
            }
        }
        // a file written by hand or by an AI may contain dangling references: repaired and reported, as in the app
        val stored = NativeFormat.read(document.text)
        val result = DiagramValidator.repair(stored)
        val problems = result.problems.size
        return EditorState(ViewColumns.refresh(result.diagram), path = file, importWarnings = result.problems.map { it.message }, fileDiagram = stored).apply {
            say { if (problems == 0) Txt.pageState.opened(name = name) else Txt.appMain.problemFoundWhileLoadingSee(problemsCount = problems) }
        }
    }

    private val EditorState.losesTracking: Boolean get() = comparison?.wouldLose(diagram) == true

    /** Asks before the start of tracked changes is lost, unless their script was saved or copied; `true` = continue. */
    private suspend fun confirmEndTracking(editor: EditorState): Boolean {
        if (!editor.losesTracking) return true
        val options = listOf(Txt.appMain.endTracking, Txt.common.cancel)
        return ask(Question(Txt.appMain.trackedChanges, Txt.appMain.endTrackingQuestion, options, preselected = options.lastIndex)) == 0
    }

    /** Asks about tracked and unsaved changes, the latter again if somebody went on working while they were saved; `true` = continue. */
    private suspend fun confirmDiscard(): Boolean {
        if (!confirmEndTracking(editor)) return false
        while (editor.losesWork) {
            val options = listOf(Txt.appMain.save, Txt.appMain.discard, Txt.common.cancel)
            when (ask(Question(Txt.appMain.unsavedChanges, Txt.appMain.saveChanges(editorName = editor.name), options))) {
                0 -> if (!write(editor)) return false
                1 -> return true
                else -> return false
            }
        }
        return true
    }

    fun save(choose: Boolean = false) {
        val editor = editor
        scope.launch { write(editor, choose) }
    }

    /** One after the other, so that an older state never lands on top of a newer one. */
    private val saving = Mutex()

    /** Saves the model of [editor], with [choose] at a new place; `true` on success. */
    private suspend fun write(editor: EditorState, choose: Boolean = false): Boolean = saving.withLock {
        if (!confirmDespiteErrors(editor, Txt.appMain.saveAnywayQuestion, Txt.appMain.saveAnywayButton)) return false
        val file = editor.path.takeUnless { choose }
        var name = withExtension(file?.displayName ?: editor.name.substringBeforeLast('.'))
        if (file == null && !host.asksWhere) name = askName(name) ?: return false
        // what is written, also if somebody goes on working meanwhile
        val diagram = editor.diagram
        val text = NativeFormat.write(diagram)
        val shownName = file?.displayName ?: name
        var result = host.save(file, name, text)
        if (result == SaveResult.ChangedOutside) {
            val options = listOf(Txt.editorPage.overwrite, Txt.common.cancel)
            if (ask(Question(Txt.appMain.save, Txt.editorPage.changedOutside(name = shownName), options, preselected = options.lastIndex)) != 0) return false
            result = host.save(file, name, text, overwrite = true)
        }
        when (result) {
            is SaveResult.Saved -> {
                editor.markSaved(result.file, diagram)
                val target = result.file.displayName
                val warnings = editor.issues.size
                editor.say {
                    when {
                        warnings > 0 -> Txt.appMain.savedWithWarnings(target = target, warnings = warnings)
                        result.downloaded -> Txt.editorPage.downloaded(name = target)
                        else -> Txt.appMain.saved(target = target)
                    }
                }
                return true
            }

            is SaveResult.Failed -> showError(Txt.appMain.savingFailed(message = result.message))
            SaveResult.Refused -> showError(Txt.editorPage.writingRefused(name = shownName))
            SaveResult.Cancelled, SaveResult.ChangedOutside, is SaveResult.Excluded -> {}
        }
        return false
    }

    /** Name for a file that lands in the downloads; `null` when cancelled. */
    private suspend fun askName(suggested: String): String? {
        val question = Question(Txt.appMain.saveAsTitle, "", listOf(Txt.appMain.save, Txt.common.cancel), name = suggested)
        if (ask(question) != 0) return null
        return withExtension(question.name.orEmpty().trim().ifEmpty { suggested })
    }

    private fun withExtension(name: String) = if (name.endsWith("." + NativeFormat.EXTENSION, ignoreCase = true)) name else name + "." + NativeFormat.EXTENSION

    /** With errors in the model asks whether to go on anyway ([proceed]), to show the first one or to cancel. */
    private suspend fun confirmDespiteErrors(editor: EditorState, question: String, proceed: String): Boolean {
        val errors = editor.errors
        if (errors.isEmpty()) return true
        val options = listOf(proceed, Txt.appMain.goFirstError, Txt.common.cancel)
        val choice = ask(Question(Txt.appMain.invalidInput, editor.errorsText(question), options, preselected = options.lastIndex))
        if (choice == 0) return true
        if (choice == 1) {
            dialog = null // it would cover the element
            editor.showIssue(errors.first())
        }
        editor.say { Txt.appMain.cancelledErrorModel(errorsCount = errors.size) }
        return false
    }

    // ------------------------------------------------------------ Other versions

    /** Lists what changed since the older version the user chooses. As with [open], the browser's dialog comes first. */
    fun compareOlder() {
        choose(onlyModels = true) { document ->
            val editor = editor // another one may have been opened meanwhile
            val older = try {
                OlderVersion.read(document.file, document.text, editor.diagram.database)
            } catch (e: Exception) {
                return@choose showError(Txt.pageState.cannotOpen(name = document.file.displayName, message = e.message))
            }
            if (confirmEndTracking(editor)) editor.comparison = older
        }
    }

    /** Lists what changes from now on. */
    fun trackChanges() {
        val editor = editor
        scope.launch { if (confirmEndTracking(editor)) editor.comparison = OlderVersion.now(editor.diagram) }
    }

    fun endComparison() {
        val editor = editor
        scope.launch { if (confirmEndTracking(editor)) editor.comparison = null }
    }

    fun showMigration() {
        scope.launch {
            if (confirmDespiteErrors(editor, Txt.appMain.exportAnywayQuestion, Txt.appMain.exportAnywayButton) && editor.comparison != null) dialog = PageDialog.MIGRATION
        }
    }

    fun saveMigration(older: OlderVersion, sql: String) {
        val diagram = editor.diagram
        export("sql", sql.encodeToByteArray(), SQL_TYPE, suffix = "-migration")
        older.scriptTaken = diagram
    }

    /** Saves the model converted for [target] as a file of its own and offers to open it; the open model stays as it is. */
    fun saveConverted(target: Database, choices: Map<String, Int>, result: DatabaseConversion.Result) {
        if (!saving.tryLock()) return // a second click
        settings.keepConvert(target, choices)
        val editor = editor
        scope.launch {
            val text = NativeFormat.write(result.diagram)
            val file = try {
                writeConverted(editor, target, text)
            } finally {
                saving.unlock()
            } ?: return@launch
            dialog = null
            val name = DialectConfig.of(target).name
            editor.say { Txt.appMain.savedFor(name = name, file = file.displayName) }
            val options = listOf(Txt.appMain.openButton, Txt.appMain.doNotOpen)
            val open = ask(Question(Txt.appMain.savedAnotherDatabase, Txt.appMain.modelSavedOpenNow(ofName = name, file = file.displayName), options)) == 0
            if (open) replace(PageDocument(file, text))
        }
    }

    /** The new file; `null` if there is none. */
    private suspend fun writeConverted(editor: EditorState, target: Database, text: String): FilePath? {
        var name = NativeFormat.fileNameFor(editor.name, target)
        if (!host.asksWhere) name = askName(name) ?: return null
        when (val result = host.save(null, name, text, not = editor.path)) {
            is SaveResult.Saved -> return result.file
            is SaveResult.Failed -> showError(Txt.appMain.savingFailed(message = result.message))
            SaveResult.Refused -> showError(Txt.editorPage.writingRefused(name = name))
            is SaveResult.Excluded -> {
                val own = Txt.appMain.modelNeedsFileOwnOpen(name = DialectConfig.of(target).name)
                if (result.file != null) {
                    editor.fileRestored(result.file)
                    showError(own)
                } else {
                    editor.markFileLost()
                    showError(Txt.editorPage.fileLost(name = editor.name))
                }
            }
            SaveResult.Cancelled, SaveResult.ChangedOutside -> {}
        }
        return null
    }

    // ------------------------------------------------------------ Export

    val canExport: Boolean get() = editor.diagram.run { tables.isNotEmpty() || notes.isNotEmpty() }

    /** As in the app, an export always shows a saved state. */
    private suspend fun saveBeforeExport(): Boolean {
        if (!editor.unsavedContent) return confirmDespiteErrors(editor, Txt.appMain.exportAnywayQuestion, Txt.appMain.exportAnywayButton)
        // again if somebody went on working while it was saved
        while (editor.unsavedContent) {
            val options = listOf(Txt.appMain.saveExport, Txt.common.cancel)
            if (ask(Question(Txt.appMain.unsavedChanges, Txt.appMain.mustSavedBeforeExporting(editorName = editor.name), options)) != 0) {
                editor.say { Txt.appMain.exportCancelledUnsavedChanges }
                return false
            }
            if (!write(editor)) return false
        }
        return true
    }

    // the shared renderer is the light one, also in the dark theme
    fun exportPng() = exportImage("png", "image/png") { ImageExport.png(it, scale = 2f, renderer = sharedRenderer) }
    fun exportSvg() = exportImage("svg", "image/svg+xml") { ImageExport.svg(it, sharedRenderer) }

    private fun exportImage(extension: String, type: String, image: (Diagram) -> ByteArray) {
        if (!canExport) return
        scope.launch {
            if (!saveBeforeExport()) return@launch
            try {
                export(extension, image(editor.visibleDiagram), type)
            } catch (e: Exception) {
                showError(Txt.appMain.exportFailed(message = e.message))
            }
        }
    }

    fun exportSql() {
        if (!canExport) return
        scope.launch { if (saveBeforeExport()) dialog = PageDialog.SQL_EXPORT }
    }

    fun saveSql(sql: String) = export("sql", sql.encodeToByteArray(), SQL_TYPE)

    private fun export(extension: String, bytes: ByteArray, type: String, suffix: String = "") {
        val name = editor.name.substringBeforeLast('.') + suffix + "." + extension
        host.export(name, bytes, type)
        editor.say { Txt.editorPage.downloaded(name = name) }
    }

    /** What Ctrl with [key] does for files and export; `null` = nothing. */
    fun shortcut(key: String, shift: Boolean): (() -> Unit)? = when {
        !host.ownsFiles -> null
        key == "o" && !shift -> ::open
        key == "s" -> { -> save(choose = shift) }
        key == "e" && shift -> ::exportSql
        else -> null
    }

    private companion object {
        const val SQL_TYPE = "text/plain;charset=utf-8"
    }
}

/** The settings of the page, kept by its [host]. */
class PageSettings(private val host: PageHost) : EditorSettings {
    private val values = mutableStateMapOf<String, String>()

    private fun read(key: String): String? = values[key] ?: host.setting(key)
    private fun keep(key: String, value: String) {
        values[key] = value
        host.keepSetting(key, value)
    }

    override var snapping: Boolean
        get() = read("snapping") != "false"
        set(value) = keep("snapping", value.toString())
    override var propertiesInDialogs: Boolean
        get() = read("properties-in-dialogs") == "true"
        set(value) = keep("properties-in-dialogs", value.toString())
    override var language: LanguageSetting
        get() = read("language").let { key -> LanguageSetting.entries.firstOrNull { it.key == key } } ?: LanguageSetting.SYSTEM
        set(value) = keep("language", value.key)
    override var theme: ThemeSetting
        get() = read("theme").let { key -> ThemeSetting.entries.firstOrNull { it.key == key } } ?: ThemeSetting.SYSTEM
        set(value) = keep("theme", value.key)

    /** Database for new models: the one chosen last. */
    var database: Database
        get() = read("database").let { id -> Database.entries.firstOrNull { it.id == id } } ?: Database.POSTGRESQL
        set(value) = keep("database", value.id)

    /** Target last chosen in "Save for another database"; a database other than [source]. */
    fun convertTarget(source: Database): Database = Database.entries.firstOrNull { it.id == read("convert-target") && it != source } ?: Database.entries.first { it != source }

    /** Choices per rule of the conversion to [target] (rule key → option). */
    fun convertChoices(target: Database): Map<String, Int> = read("convert-${target.id}").orEmpty().lines().mapNotNull { line ->
        line.substringAfterLast('=').toIntOrNull()?.let { line.substringBeforeLast('=') to it }
    }.toMap()

    fun keepConvert(target: Database, choices: Map<String, Int>) {
        keep("convert-target", target.id)
        keep("convert-${target.id}", choices.entries.joinToString("\n") { (rule, option) -> "$rule=$option" })
    }

    var panelWidths: PanelWidths
        get() = PanelWidths(width("palette-width", PanelWidths.PALETTE), width("properties-width", PanelWidths.PROPERTIES))
        set(value) {
            keep("palette-width", value.palette.toString())
            keep("properties-width", value.properties.toString())
        }

    private fun width(key: String, usual: Float) = read(key)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: usual

    /** The browser prefers dark. */
    var systemDark by mutableStateOf(false)
        private set

    init {
        host.followDark { systemDark = it }
    }

    val dark: Boolean get() = when (theme) {
        ThemeSetting.SYSTEM -> systemDark
        ThemeSetting.LIGHT -> false
        ThemeSetting.DARK -> true
    }
}
