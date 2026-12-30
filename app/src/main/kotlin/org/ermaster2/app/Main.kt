package org.ermaster2.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import org.ermaster2.dbimport.DbImportResult
import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.dbimport.JdbcDriver
import org.ermaster2.dbimport.JdbcDrivers
import org.ermaster2.dbimport.SqliteImporter
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.edit.AlignEdits
import org.ermaster2.edit.DatabaseConversion
import org.ermaster2.edit.DiagramValidator
import org.ermaster2.edit.TsvTables
import org.ermaster2.erm.ErmImporter
import org.ermaster2.erm.import
import org.ermaster2.format.NativeFormat
import org.ermaster2.format.read
import org.ermaster2.format.write
import org.ermaster2.mcp.STDIO_OPTION
import org.ermaster2.mcp.StdioServer
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import org.ermaster2.model.Txt
import org.ermaster2.render.AutoArrange
import org.ermaster2.render.ImageExport
import org.ermaster2.render.svg
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.awt.Window
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.JOptionPane
import javax.swing.JScrollPane
import javax.swing.JTextArea
import javax.swing.SwingUtilities
import kotlin.io.path.extension

fun main(args: Array<String>) {
    // AI clients start the installed program as a stdio MCP server: no window, the tools work on .erm2 files
    if (args.firstOrNull() == STDIO_OPTION) return StdioServer.run(args.drop(1))
    Texts.language = AppSettings.loadLanguage().resolve()
    orderQuestionButtons()
    app(args)
}

private fun app(args: Array<String>) = application {
    var languageSetting by remember { mutableStateOf(AppSettings.loadLanguage()) }
    val language = languageSetting.resolve()
    Texts.language = language
    var themeSetting by remember { mutableStateOf(AppSettings.loadTheme()) }

    var editor by remember {
        mutableStateOf(
            args.firstOrNull()?.let { arg ->
                runCatching { open(Path.of(arg)) }.getOrElse { EditorState().apply { say { Txt.appMain.openingFailed(message = it.message) } } }
            } ?: newEditor(AppSettings.loadDatabase())
        )
    }
    var showNewModel by remember { mutableStateOf(false) }
    var showTsv by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showMcp by remember { mutableStateOf(false) }
    var showConvert by remember { mutableStateOf(false) }
    // MCP server for AI clients: always works on the editor that is open at the time of a call
    val editorRef = remember { arrayOfNulls<EditorState>(1) }
    editorRef[0] = editor
    val mcp = remember { McpService { editorRef[0]!! }.also { it.startIfEnabled() } }

    /** SQL file waiting for the choice of its database. */
    var sqlImport by remember { mutableStateOf<SqlFile?>(null) }

    /** Driver for the PostgreSQL import dialog; `null` = dialog closed. */
    var serverImport by remember { mutableStateOf<Pair<Database, java.sql.Driver>?>(null) }

    /** A database import waiting for its JDBC driver. */
    var driverRequest by remember { mutableStateOf<Pair<JdbcDriver, (java.sql.Driver) -> Unit>?>(null) }

    var showSqlExport by remember { mutableStateOf(false) }
    var showMigration by remember { mutableStateOf(false) }
    var snapping by remember { mutableStateOf(AppSettings.loadSnapping()) }
    editor.snapping = snapping
    var propertiesInDialogs by remember { mutableStateOf(AppSettings.loadPropertiesInDialogs()) }
    editor.propertiesInDialogs = propertiesInDialogs

    // The window is only known inside the content, but the close confirmation needs it here already
    val windowRef = remember { arrayOfNulls<FrameWindowScope>(1) }
    val savedSize = remember {
        val screen = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        AppSettings.loadWindowSize().fitted(screen.width.toFloat(), screen.height.toFloat())
    }
    val windowState = rememberWindowState(
        placement = if (savedSize.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
        width = savedSize.width.dp, height = savedSize.height.dp,
    )
    fun saveWindowSize() = AppSettings.saveWindowSize(
        AppSettings.loadWindowSize().changed(windowState.size.width.value, windowState.size.height.value, windowState.placement != WindowPlacement.Floating),
    )
    LaunchedEffect(windowState) {
        snapshotFlow { windowState.placement to windowState.size }.drop(1).collectLatest {
            delay(500) // while the window is being resized
            saveWindowSize()
        }
    }
    Window(
        onCloseRequest = { if (windowRef[0]?.confirmDiscard(editor) != false) { saveWindowSize(); mcp.stop(); exitApplication() } },
        title = "ERMaster2 – ${editor.name}" + if (editor.dirty) " *" else "",
        state = windowState,
        icon = AppIcon.painter,
        onPreviewKeyEvent = { zoomByKey(editor, it) },
    ) {
        val window = this
        windowRef[0] = this
        // the system's answer is only known inside a window; dialog windows follow Appearance
        val systemDark = systemPrefersDark()
        Appearance.dark = when (themeSetting) {
            ThemeSetting.SYSTEM -> systemDark
            ThemeSetting.LIGHT -> false
            ThemeSetting.DARK -> true
        }
        // changes of the open file from outside (e.g. by an AI) appear as a highlighted undo step
        val watchedPath = editor.path
        DisposableEffect(editor, watchedPath) {
            val watcher = watchedPath?.let { p ->
                runCatching {
                    FileWatcher(p) { text ->
                        val parsed = runCatching { NativeFormat.read(text) }
                        SwingUtilities.invokeLater {
                            parsed.onSuccess(editor::onFileChanged).onFailure {
                                editor.say { Txt.appMain.fileChangedOutsideButNot(message = it.message) }
                            }
                        }
                    }
                }.getOrNull()
            }
            onDispose { watcher?.close() }
        }
        // all texts are read during composition: a language change recreates the window content
        key(language) {
            /** Opens or imports without asking about unsaved changes; errors are shown. */
            fun load(next: () -> EditorState?) {
                try {
                    next()?.let { editor = it }
                } catch (e: Exception) {
                    window.window.showError(Txt.appMain.fileCouldNotOpened(message = e.message))
                }
            }
            fun replace(next: () -> EditorState?) {
                if (!window.confirmDiscard(editor)) return
                load(next)
            }

            DisposableEffect(Unit) {
                onSystemOpen { path ->
                    window.window.toFront()
                    // the menu is out of reach behind a modal dialog, this event is not
                    if (modalDialogOpen()) Toolkit.getDefaultToolkit().beep()
                    else if (!isSameFile(editor.path, path)) replace { open(path) }
                }
                onDispose { }
            }

            /** Asks for the JDBC driver unless this session has it already; [then] runs with it. */
            fun withDriver(driver: JdbcDriver, then: (java.sql.Driver) -> Unit) {
                JdbcDrivers.available(driver)?.let(then) ?: run { driverRequest = driver to then }
            }
            MenuBar {
                Menu(Txt.common.file) {
                    Item(Txt.appMain.new, shortcut = KeyShortcut(Key.N, ctrl = true)) { if (window.confirmDiscard(editor)) showNewModel = true }
                    Item(Txt.appMain.open, shortcut = KeyShortcut(Key.O, ctrl = true)) { replace { window.window.chooseOpen(editor)?.let(::open) } }
                    Menu(Txt.common.import) {
                        Item(Txt.appMain.sqliteDatabase) {
                            if (window.confirmDiscard(editor)) withDriver(JdbcDriver.SQLITE) { driver ->
                                load { window.window.chooseSqlite(editor)?.let { importSqlite(it, driver) } }
                            }
                        }
                        SERVER_IMPORTS.forEach { (database, driver) ->
                            val name = DialectConfig.of(database).name
                            Item(Txt.appMain.database(name = name)) {
                                if (window.confirmDiscard(editor)) withDriver(driver) { serverImport = database to it }
                            }
                        }
                        Item(Txt.appMain.sqlFileDdl) {
                            if (window.confirmDiscard(editor)) load { window.window.chooseSql(editor)?.let { sqlImport = SqlFile.read(it) }; null }
                        }
                    }
                    Separator()
                    Item(Txt.appMain.save, shortcut = KeyShortcut(Key.S, ctrl = true)) { window.save(editor) }
                    Item(Txt.common.saveAs, shortcut = KeyShortcut(Key.S, ctrl = true, shift = true)) { window.save(editor, choose = true) }
                    Item(Txt.appMain.saveAnotherDatabase, enabled = editor.diagram.tables.isNotEmpty()) { showConvert = true }
                    Item(Txt.appMain.compareOlder) {
                        if (window.window.confirmEndTracking(editor)) window.window.chooseOlder(editor)?.let { editor.comparison = it }
                    }
                    Item(Txt.appMain.trackChanges) { if (window.window.confirmEndTracking(editor)) editor.comparison = OlderVersion.now(editor.diagram) }
                    Separator()
                    Item(Txt.appMain.exit) { if (window.confirmDiscard(editor)) { mcp.stop(); exitApplication() } }
                }
                Menu(Txt.appMain.edit) {
                    Item(Txt.common.undo, enabled = editor.history.canUndo, shortcut = KeyShortcut(Key.Z, ctrl = true)) { editor.undo() }
                    Item(Txt.common.redo, enabled = editor.history.canRedo, shortcut = KeyShortcut(Key.Y, ctrl = true)) { editor.redo() }
                    Separator()
                    // shortcuts only in the label so that Ctrl+C/V keep copying text in text fields
                    Item(Txt.appMain.cutCtrlX, enabled = editor.selection.isNotEmpty()) { editor.cutSelection() }
                    Item(Txt.appMain.copyCtrlC, enabled = editor.selection.isNotEmpty()) { editor.copySelection() }
                    Item(Txt.appMain.pasteCtrlV) { editor.paste() }
                    Item(Txt.appMain.duplicateCtrlD, enabled = editor.selection.isNotEmpty()) { editor.duplicateSelection() }
                    Separator()
                    Item(Txt.appMain.deleteDel, enabled = editor.selection.isNotEmpty()) { editor.deleteSelection() }
                    Item(Txt.appMain.selectAllCtrl) { editor.selectAll() }
                    Menu(Txt.common.align, enabled = editor.alignableCount >= 2) {
                        Item(Txt.common.left) { editor.align(AlignEdits.Alignment.LEFT) }
                        Item(Txt.common.center) { editor.align(AlignEdits.Alignment.CENTER) }
                        Item(Txt.common.right) { editor.align(AlignEdits.Alignment.RIGHT) }
                        Separator()
                        Item(Txt.common.top) { editor.align(AlignEdits.Alignment.TOP) }
                        Item(Txt.common.middle) { editor.align(AlignEdits.Alignment.MIDDLE) }
                        Item(Txt.common.bottom) { editor.align(AlignEdits.Alignment.BOTTOM) }
                        Separator()
                        Item(Txt.common.sameWidth) { editor.sameWidth() }
                        Item(Txt.common.distributeHorizontally, enabled = editor.alignableCount >= 3) { editor.distribute(horizontal = true) }
                        Item(Txt.common.distributeVertically, enabled = editor.alignableCount >= 3) { editor.distribute(horizontal = false) }
                    }
                    Separator()
                    if (editor.propertiesInDialogs) Item(Txt.common.properties) { editor.openDialog(editor.selection) }
                    Item(Txt.appMain.insertTablesSpreadsheet) { showTsv = true }
                    Item(Txt.appMain.arrangeAllAutomatically, enabled = editor.diagram.tables.isNotEmpty()) {
                        editor.edit { AutoArrange.arrange(it, sharedRenderer.style) }
                        editor.view(ViewCommand.FIT_ALL)
                        editor.say { Txt.appMain.tablesArrangedAnewCtrlZ }
                    }
                    Item(Txt.appMain.find, shortcut = KeyShortcut(Key.F, ctrl = true)) { editor.openSearch() }
                }
                Menu(Txt.appMain.view) {
                    Item(Txt.common.showEverything, shortcut = KeyShortcut(Key.Zero, ctrl = true)) { editor.view(ViewCommand.FIT_ALL) }
                    Item(Txt.appMain.actualSize100, shortcut = KeyShortcut(Key.One, ctrl = true)) { editor.view(ViewCommand.ACTUAL_SIZE) }
                    // shortcuts only in the label, see zoomByKey
                    Item(Txt.appMain.zoomIn) { editor.view(ViewCommand.ZOOM_IN) }
                    Item(Txt.appMain.zoomOut) { editor.view(ViewCommand.ZOOM_OUT) }
                }
                Menu(Txt.common.export, enabled = editor.diagram.tables.isNotEmpty() || editor.diagram.notes.isNotEmpty()) {
                    // exports always reflect a saved state: unsaved changes are saved first (or the export is cancelled)
                    Item(Txt.appMain.imagePng) { if (window.saveBeforeExport(editor)) window.window.exportTo(editor, "png") { ImageExport.png(it, scale = 2f) } }
                    Item(Txt.appMain.imageSvg) { if (window.saveBeforeExport(editor)) window.window.exportTo(editor, "svg") { ImageExport.svg(it) } }
                    Item("SQL (${DialectConfig.of(editor.diagram.database).name})…", shortcut = KeyShortcut(Key.E, ctrl = true, shift = true)) { if (window.saveBeforeExport(editor)) showSqlExport = true }
                }
                Menu(Txt.appMain.settings) {
                    CheckboxItem(Txt.appMain.snapWhileDragging, checked = snapping) {
                        snapping = it
                        AppSettings.saveSnapping(it)
                    }
                    Menu(Txt.appMain.editPropertiesIn) {
                        fun choose(dialogs: Boolean) {
                            propertiesInDialogs = dialogs
                            AppSettings.savePropertiesInDialogs(dialogs)
                        }
                        RadioButtonItem(Txt.appMain.sidePanel, selected = !propertiesInDialogs) { choose(false) }
                        RadioButtonItem(Txt.appMain.dialogs, selected = propertiesInDialogs) { choose(true) }
                    }
                    Menu(Txt.appMain.language) {
                        fun choose(setting: LanguageSetting) {
                            languageSetting = setting
                            AppSettings.saveLanguage(setting)
                        }
                        val system = LanguageSetting.SYSTEM.resolve().nativeName
                        RadioButtonItem(Txt.appMain.systemLanguage(system = system), selected = languageSetting == LanguageSetting.SYSTEM) {
                            choose(LanguageSetting.SYSTEM)
                        }
                        // language names in their own language, so that they can be found in either UI language
                        RadioButtonItem("Deutsch", selected = languageSetting == LanguageSetting.GERMAN) { choose(LanguageSetting.GERMAN) }
                        RadioButtonItem("English", selected = languageSetting == LanguageSetting.ENGLISH) { choose(LanguageSetting.ENGLISH) }
                        RadioButtonItem(Language.JAPANESE.nativeName, selected = languageSetting == LanguageSetting.JAPANESE) { choose(LanguageSetting.JAPANESE) }
                    }
                    Menu(Txt.common.appearance) {
                        fun choose(setting: ThemeSetting) {
                            themeSetting = setting
                            AppSettings.saveTheme(setting)
                        }
                        val system = if (systemDark) Txt.common.darkNow else Txt.common.lightNow
                        RadioButtonItem(Txt.appMain.likeSystem(system = system), selected = themeSetting == ThemeSetting.SYSTEM) {
                            choose(ThemeSetting.SYSTEM)
                        }
                        RadioButtonItem(Txt.common.lightTheme, selected = themeSetting == ThemeSetting.LIGHT) { choose(ThemeSetting.LIGHT) }
                        RadioButtonItem(Txt.common.darkTheme, selected = themeSetting == ThemeSetting.DARK) { choose(ThemeSetting.DARK) }
                    }
                    Separator()
                    CheckboxItem(Txt.appMain.aiInterfaceMcp, checked = mcp.settings.enabled) { on ->
                        mcp.update(mcp.settings.copy(enabled = on))
                        if (on) showMcp = true
                    }
                    Item(Txt.appMain.setUpAiInterfaceMcp) { showMcp = true }
                }
                Menu(Txt.appMain.help) {
                    Item(Txt.appMain.manualBrowser) {
                        if (!AppInfo.browse(AppInfo.manualUrl)) editor.message = AppInfo.manualUrl
                    }
                    Separator()
                    Item(Txt.appMain.about) { showAbout = true }
                }
            }
            editor.dialog?.let { key(it) { PropertiesDialogWindow(editor) } }
            if (showAbout) AboutDialog(onClose = { showAbout = false })
            if (showMcp) McpDialog(mcp, onClose = { showMcp = false })
            if (showConvert) {
                ConvertDialog(
                    editor.diagram, AppSettings.loadConvertTarget(editor.diagram.database), AppSettings::loadConvertChoices,
                    onSave = { target, choices, result ->
                        AppSettings.saveConvert(target, choices)
                        val saved = window.saveConverted(editor, target, result)
                        if (saved != null) {
                            showConvert = false
                            if (window.askOpenConverted(saved, target)) replace { open(saved) }
                        }
                    },
                    onClose = { showConvert = false },
                )
            }
            if (showSqlExport) {
                SqlExportDialog(
                    editor,
                    onSaveModel = { window.save(editor) },
                    onSave = { sql, owner -> owner.exportTo(editor, "sql") { sql.encodeToByteArray() } },
                    onClose = { showSqlExport = false },
                )
            }
            if (showMigration) {
                // another model may have been opened meanwhile
                val older = editor.comparison
                if (older == null) showMigration = false
                else MigrationDialog(
                    editor, older,
                    onSave = { sql, owner ->
                        val diagram = editor.diagram
                        if (owner.exportTo(editor, "sql", suffix = "-migration") { sql.encodeToByteArray() }) older.scriptTaken = diagram
                    },
                    onClose = { showMigration = false },
                )
            }
            driverRequest?.let { (driver, then) ->
                DriverDialog(driver, onReady = { driverRequest = null; then(it) }, onClose = { driverRequest = null })
            }
            serverImport?.let { (database, driver) ->
                ServerImportDialog(
                    database, driver,
                    onImported = { connection, result ->
                        editor = if (connection.host.isEmpty()) {
                            // an H2 database file: named after the file without H2's .mv.db
                            val file = Path.of(connection.database).fileName.toString()
                            importedEditor(result, file.removeSuffix(".mv.db"), file)
                        } else importedEditor(result, connection.database, "${connection.database}@${connection.host}")
                        serverImport = null
                    },
                    onClose = { serverImport = null },
                )
            }
            if (showTsv) {
                val selected = editor.diagram.tables.filter { it.id in editor.selection && !it.isView }.singleOrNull()
                TsvDialog(
                    editor.diagram, selected?.let { t -> t.schema?.let { "$it.${t.name}" } ?: t.name }.orEmpty(),
                    onApply = { plan ->
                        showTsv = false
                        insertTsv(editor, plan)
                    },
                    onClose = { showTsv = false },
                )
            }
            sqlImport?.let { file ->
                SqlImportDialog(
                    file.path.fileName.toString(), DdlImporter.guessDatabase(file.text), AppSettings.loadDatabase(),
                    onImport = { db ->
                        sqlImport = null
                        load { importSql(file, db) }
                    },
                    onClose = { sqlImport = null },
                )
            }
            if (showNewModel) {
                NewModelDialog(
                    AppSettings.loadDatabase(),
                    onCreate = { db ->
                        AppSettings.saveDatabase(db)
                        editor = newEditor(db)
                        showNewModel = false
                    },
                    onClose = { showNewModel = false },
                )
            }
            AppTheme {
                Surface(Modifier.fillMaxSize()) {
                    MainLayout(editor, remember { AppSettings.loadPanelWidths() }, AppSettings::savePanelWidths, onShowScript = {
                        if (window.window.confirmDespiteErrors(editor, Txt.appMain.exportAnywayQuestion, Txt.appMain.exportAnywayButton)) showMigration = true
                    }, onEndComparison = { if (window.window.confirmEndTracking(editor)) editor.comparison = null }) { window.showWarnings(editor) }
                }
            }
        }
    }
}

/** Empty model for [database]. */
private fun newEditor(database: Database) = EditorState(Diagram(database = database))

/** Opens a file in the native format or imports an ERMaster file (.erm, read-only). */
internal fun open(path: Path): EditorState =
    if (path.extension.equals(NativeFormat.EXTENSION, ignoreCase = true)) {
        // a file written by hand or by an AI may contain dangling references: repaired and reported
        val file = NativeFormat.read(path)
        val result = DiagramValidator.repair(file)
        EditorState(
            ViewColumns.refresh(result.diagram), path = path, importWarnings = result.problems.map { it.message }, fileDiagram = file,
        ).apply {
            if (result.problems.isNotEmpty()) {
                say { Txt.appMain.problemFoundWhileLoadingSee(problemsCount = result.problems.size) }
            }
        }
    } else {
        val result = ErmImporter.import(path)
        EditorState(ViewColumns.refresh(result.diagram), importedFrom = path, importWarnings = result.warnings).apply {
            say { Txt.appMain.importedSavingCreatesFileErm(fileName = path.fileName, extension = NativeFormat.EXTENSION) }
        }
    }

/** Reads the schema of a SQLite database file into a new SQLite model and arranges its tables. */
internal fun importSqlite(path: Path, driver: java.sql.Driver): EditorState =
    importedEditor(SqliteImporter.import(path, driver), path.fileName.toString(), path.fileName.toString(), path)

/** Editor for a model read from a database: tables arranged, whole diagram in view, counted in the status bar. */
internal fun importedEditor(result: DbImportResult, name: String, source: String, file: Path? = null, fromSqlFile: Boolean = false): EditorState {
    val diagram = AutoArrange.arrange(ViewColumns.refresh(result.diagram), sharedRenderer.style)
    val tables = diagram.tables.count { !it.isView }
    return EditorState(diagram, importedFrom = file, importedName = name.takeIf { file == null }, importWarnings = result.warnings).apply {
        view(ViewCommand.FIT_ALL)
        say {
            val relationships = diagram.relationships.size
            if (fromSqlFile) Txt.appMain.importedFromSqlFile(source = source, tables = tables, relationships = relationships, extension = NativeFormat.EXTENSION)
            else Txt.appMain.importedFromDatabase(source = source, tables = tables, relationships = relationships, extension = NativeFormat.EXTENSION)
        }
    }
}

/** Width of the comparison with an older version, with its line. */
private const val COMPARE_WIDTH = 330f
private const val MIN_COMPARE_WIDTH = 200f

@Composable
internal fun MainLayout(editor: EditorState, initialWidths: PanelWidths = PanelWidths(), onWidths: (PanelWidths) -> Unit = {}, onShowScript: () -> Unit = {}, onEndComparison: () -> Unit = { editor.comparison = null }, onShowWarnings: () -> Unit) {
    var widths by remember { mutableStateOf(initialWidths) }
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.weight(1f)) {
            val comparison = editor.comparison
            // in a narrow window the canvas keeps some room
            val compareWidth = if (comparison == null) 0f else (maxWidth.value - PanelWidths.NARROWEST).coerceIn(MIN_COMPARE_WIDTH, COMPARE_WIDTH)
            val total = maxWidth.value - compareWidth
            val fitted = widths.fitted(total)
            fun resize(palette: Dp = 0.dp, properties: Dp = 0.dp) {
                val now = widths.fitted(total)
                val next = PanelWidths(now.palette + palette.value, now.properties + properties.value).fitted(total)
                // the other one keeps the width it has with more room
                widths = PanelWidths(if (palette == 0.dp) widths.palette else next.palette, if (properties == 0.dp) widths.properties else next.properties)
            }
            Row(Modifier.fillMaxSize()) {
                Palette(editor, Modifier.width(fitted.palette.dp).fillMaxHeight())
                Splitter("splitter-palette", { resize(palette = it) }, { widths = widths.copy(palette = PanelWidths.PALETTE); onWidths(widths) }) { onWidths(widths) }
                if (comparison != null) {
                    ComparePanel(editor, comparison, Modifier.width((compareWidth - 1).dp).fillMaxHeight(), onShowScript, onEndComparison)
                    VerticalDivider()
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    ExternalChangeBar(editor)
                    SearchBar(editor)
                    DiagramCanvas(editor, Modifier.weight(1f).fillMaxWidth())
                    HorizontalDivider()
                    CategoryTabs(editor)
                }
                if (!editor.propertiesInDialogs) Splitter("splitter-properties", { resize(properties = -it) }, { widths = widths.copy(properties = PanelWidths.PROPERTIES); onWidths(widths) }) { onWidths(widths) }
                if (!editor.propertiesInDialogs) PropertiesPanel(editor, Modifier.width(fitted.properties.dp).fillMaxHeight())
            }
        }
        HorizontalDivider()
        StatusBar(editor, onShowWarnings)
    }
    ExistingColumnsDialog(editor)
}

// ------------------------------------------------------------ Files

/** Asks before the start of tracked changes is lost, unless their script was saved or copied; `true` = continue. */
private fun Window.confirmEndTracking(editor: EditorState): Boolean {
    if (editor.comparison?.wouldLose(editor.diagram) != true) return true
    val options = arrayOf(Txt.appMain.endTracking, Txt.common.cancel)
    return JOptionPane.showOptionDialog(
        this, Txt.appMain.endTrackingQuestion, Txt.appMain.trackedChanges,
        JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[1],
    ) == 0
}

/** Asks about tracked and unsaved changes; `true` = continue. */
private fun FrameWindowScope.confirmDiscard(editor: EditorState): Boolean {
    if (!window.confirmEndTracking(editor)) return false
    if (!editor.dirty || editor.diagram == Diagram(database = editor.diagram.database)) return true
    val options = arrayOf(Txt.appMain.save, Txt.appMain.discard, Txt.common.cancel)
    val choice = JOptionPane.showOptionDialog(
        window, Txt.appMain.saveChanges(editorName = editor.name), Txt.appMain.unsavedChanges,
        JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0],
    )
    return when (choice) {
        0 -> save(editor)
        1 -> true
        else -> false
    }
}

/**
 * Before an export the model must be saved: with unsaved changes (other than the export options) asks to save now. `true` = export may run.
 * Errors are confirmed once: while saving, or here if the saved model has errors (e.g. a file written outside the app).
 */
private fun FrameWindowScope.saveBeforeExport(editor: EditorState): Boolean {
    if (!editor.unsavedContent) {
        return window.confirmDespiteErrors(editor, Txt.appMain.exportAnywayQuestion, Txt.appMain.exportAnywayButton)
    }
    val options = arrayOf(Txt.appMain.saveExport, Txt.common.cancel)
    val choice = JOptionPane.showOptionDialog(
        window, Txt.appMain.mustSavedBeforeExporting(editorName = editor.name),
        Txt.appMain.unsavedChanges, JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0],
    )
    if (choice != 0) {
        editor.say { Txt.appMain.exportCancelledUnsavedChanges }
        return false
    }
    return save(editor)
}

/** Saves in the native format; `true` on success. An imported .erm is never overwritten. */
private fun FrameWindowScope.save(editor: EditorState, choose: Boolean = false): Boolean {
    if (!window.confirmDespiteErrors(editor, Txt.appMain.saveAnywayQuestion, Txt.appMain.saveAnywayButton)) return false
    val target = editor.path.takeUnless { choose } ?: run {
        val base = editor.name.substringBeforeLast('.')
        val chosen = FileChooser.save(
            window, Txt.appMain.saveAsTitle, editor.directory, "$base.${NativeFormat.EXTENSION}", listOf(NativeFormat.EXTENSION),
        ) ?: return false
        if (chosen.extension.equals(NativeFormat.EXTENSION, ignoreCase = true)) chosen
        else chosen.resolveSibling("${chosen.fileName}.${NativeFormat.EXTENSION}")
    }
    return try {
        NativeFormat.write(editor.diagram, target)
        editor.markSaved(target)
        val warnings = editor.issues.size
        editor.say { if (warnings > 0) Txt.appMain.savedWithWarnings(target = target, warnings = warnings) else Txt.appMain.saved(target = target) }
        true
    } catch (e: Exception) {
        window.showError(Txt.appMain.savingFailed(message = e.message))
        false
    }
}

/**
 * Writes the model converted for [target] to a file the user picks (proposed: `<name>-<database>.erm2` next to the
 * open file); the open model stays as it is. Returns the file, `null` if cancelled or failed.
 */
private fun FrameWindowScope.saveConverted(editor: EditorState, target: Database, result: DatabaseConversion.Result): Path? {
    val name = DialectConfig.of(target).name
    val chosen = FileChooser.save(
        window, Txt.appMain.saveForTitle(name = name), editor.directory, NativeFormat.fileNameFor(editor.name, target), listOf(NativeFormat.EXTENSION),
    ) ?: return null
    val appended = !chosen.extension.equals(NativeFormat.EXTENSION, ignoreCase = true)
    val file = if (appended) chosen.resolveSibling("${chosen.fileName}.${NativeFormat.EXTENSION}") else chosen
    val open = editor.path
    if (open != null && (file.toAbsolutePath().normalize() == open.toAbsolutePath().normalize() ||
            (Files.exists(file) && Files.exists(open) && Files.isSameFile(file, open)))) {
        window.showError(Txt.appMain.modelNeedsFileOwnOpen(name = name))
        return null
    }
    // the file dialog asked about the name without the extension only
    if (appended && Files.exists(file) && JOptionPane.showConfirmDialog(
            window, Txt.appMain.existsAlreadyReplace(file = file), Txt.appMain.saveForTitle(name = name), JOptionPane.YES_NO_OPTION,
        ) != JOptionPane.YES_OPTION
    ) return null
    return try {
        NativeFormat.write(result.diagram, file)
        editor.say { Txt.appMain.savedFor(name = name, file = file) }
        file
    } catch (e: Exception) {
        window.showError(Txt.appMain.savingFailed(message = e.message))
        null
    }
}

/** Asks whether to open the model just saved for [target]. */
private fun FrameWindowScope.askOpenConverted(file: Path, target: Database): Boolean {
    val options = arrayOf(Txt.appMain.openButton, Txt.appMain.doNotOpen)
    return JOptionPane.showOptionDialog(
        window, Txt.appMain.modelSavedOpenNow(ofName = DialectConfig.of(target).name, file = file),
        Txt.appMain.savedAnotherDatabase, JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0],
    ) == 0
}

private fun Window.chooseSqlite(editor: EditorState): Path? = FileChooser.open(
    this, Txt.appMain.importSqliteDatabase, editor.directory, extensions = emptyList(),
)

private fun Window.chooseSql(editor: EditorState): Path? = FileChooser.open(
    this, Txt.appMain.importSqlFileDdl, editor.directory, listOf("sql", "ddl"),
)

/** An SQL file read for the import: UTF-8, or Windows-1252 if it is not valid UTF-8. */
internal class SqlFile(val path: Path, val text: String) {
    companion object {
        fun read(path: Path): SqlFile {
            val bytes = java.nio.file.Files.readAllBytes(path)
            val text = runCatching {
                Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
            }.getOrElse { String(bytes, charset("windows-1252")) }
            return SqlFile(path, text.removePrefix("\uFEFF"))
        }
    }
}

/** Inserts what [plan] describes (one undo step) and selects the tables it touched. */
internal fun insertTsv(editor: EditorState, plan: TsvTables.Plan) {
    var touched = emptySet<String>()
    editor.edit { d -> TsvTables.apply(d, plan).also { touched = it.second }.first }
    editor.selection = touched
    editor.view(ViewCommand.FIT_ALL)
    editor.say { Txt.appMain.insertedCtrlZUndoes(what = counted(plan.newTables, plan.newColumns)) }
}

internal fun importSql(file: SqlFile, database: org.ermaster2.model.Database): EditorState =
    importedEditor(DdlImporter.import(file.text, database), file.path.fileName.toString(), file.path.fileName.toString(), file.path, fromSqlFile = true)

/** Asks for the file of an older version of the open model and reads it; errors are shown. */
private fun Window.chooseOlder(editor: EditorState): OlderVersion? {
    val file = FileChooser.open(this, Txt.appMain.chooseOlder, editor.directory, listOf(NativeFormat.EXTENSION)) ?: return null
    return try {
        OlderVersion.read(file, editor.diagram.database)
    } catch (e: Exception) {
        showError(Txt.appMain.fileCouldNotOpened(message = e.message))
        null
    }
}

private fun Window.chooseOpen(editor: EditorState): Path? = FileChooser.open(
    this, Txt.appMain.openErmasterErm(extension = NativeFormat.EXTENSION), editor.directory,
    listOf(NativeFormat.EXTENSION, "erm"),
)

/**
 * Exports the diagram to a file chosen by the user; the dialog is owned by the calling window
 * (main window or e.g. the SQL export window). `true` if the file was written.
 */
private fun Window.exportTo(editor: EditorState, extension: String, suffix: String = "", export: (Diagram) -> ByteArray): Boolean {
    val suggested = editor.name.substringBeforeLast('.') + suffix + "." + extension
    val target = FileChooser.save(this, Txt.appMain.export(extension = extension), editor.directory, suggested, listOf(extension)) ?: return false
    return try {
        // exports what the canvas shows: the whole diagram or the open category
        Files.write(target, export(editor.visibleDiagram))
        editor.say { Txt.appMain.exported(target = target) }
        true
    } catch (e: Exception) {
        showError(Txt.appMain.exportFailed(message = e.message))
        false
    }
}

/**
 * Errors of the model check: lists them and asks whether to go on anyway ([proceed], e.g. "Trotzdem speichern"),
 * to show the first error or to cancel. `true` = go on (also when there are no errors).
 */
internal fun Window.confirmDespiteErrors(editor: EditorState, question: String, proceed: String): Boolean {
    val errors = editor.errors
    if (errors.isEmpty()) return true
    val shown = errors.take(15).joinToString("\n") { "• ${it.message}" } +
        if (errors.size > 15) Txt.appMain.more(count = errors.size - 15) else ""
    val options = arrayOf(proceed, Txt.appMain.goFirstError, Txt.common.cancel)
    val choice = JOptionPane.showOptionDialog(
        this,
        Txt.appMain.modelContainsError(errorsCount = errors.size) + shown + "\n\n" + question,
        Txt.appMain.invalidInput, JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[2],
    )
    if (choice == 0) return true
    if (choice == 1) editor.showIssue(errors.first())
    editor.say { Txt.appMain.cancelledErrorModel(errorsCount = errors.size) }
    return false
}

private fun Window.showError(message: String) =
    JOptionPane.showMessageDialog(this, message, Txt.common.error, JOptionPane.ERROR_MESSAGE)

private fun FrameWindowScope.showWarnings(editor: EditorState) {
    val text = JTextArea(editor.importWarnings.joinToString("\n"), 20, 80).apply { isEditable = false; lineWrap = true; wrapStyleWord = true }
    val title = if (editor.imported) Txt.appMain.notesImporting(editorName = editor.name)
    else Txt.appMain.notesTitle(editorName = editor.name)
    JOptionPane.showMessageDialog(window, JScrollPane(text), title, JOptionPane.INFORMATION_MESSAGE)
}

/** Bar above the canvas after the open file was changed outside or an AI changed the model: summary, problems, keep or discard. */
@Composable
internal fun ExternalChangeBar(editor: EditorState) {
    val change = editor.externalChange ?: return
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer).padding(horizontal = 12.dp, vertical = 4.dp).testTag("external-change"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (change.fromAi) Txt.common.changeAi(summary = change.diff.summary)
                else Txt.common.fileChangedOutside(summary = change.diff.summary),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            if (change.problems.isNotEmpty()) {
                HintText(isError = false, Txt.appMain.repairedFound(problems = change.problems.joinToString("; ") { it.message }), maxLines = 2)
            }
        }
        TextButton(onClick = { editor.keepExternalChange(); editor.focusCanvas() }) { Text(Txt.appMain.keep) }
        TextButton(onClick = { editor.discardExternalChange(); editor.focusCanvas() }) { Text(Txt.appMain.discard) }
    }
}
