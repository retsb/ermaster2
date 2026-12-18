package org.ermaster2.app

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.mcp.STDIO_OPTION
import org.ermaster2.mcp.StdioServer
import org.ermaster2.model.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import org.ermaster2.edit.AlignEdits
import org.ermaster2.edit.DiagramValidator
import org.ermaster2.dbimport.DbImportResult
import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.edit.TsvTables
import org.ermaster2.dbimport.JdbcDriver
import org.ermaster2.dbimport.JdbcDrivers
import org.ermaster2.dbimport.SqliteImporter
import org.ermaster2.erm.ErmImporter
import org.ermaster2.render.AutoArrange
import org.ermaster2.edit.DatabaseConversion
import org.ermaster2.format.NativeFormat
import org.ermaster2.format.read
import org.ermaster2.format.write
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import org.ermaster2.render.ImageExport
import org.ermaster2.render.svg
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
                runCatching { open(Path.of(arg)) }.getOrElse { EditorState().apply { say { tr("Öffnen fehlgeschlagen: ${it.message}", "Opening failed: ${it.message}") } } }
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
    var snapping by remember { mutableStateOf(AppSettings.loadSnapping()) }
    editor.snapping = snapping
    // export options are remembered per database
    val database = editor.diagram.database
    var sqlOptions by remember(database) { mutableStateOf(AppSettings.loadDdlOptions(database)) }

    // The window is only known inside the content, but the close confirmation needs it here already
    val windowRef = remember { arrayOfNulls<FrameWindowScope>(1) }
    Window(
        onCloseRequest = { if (windowRef[0]?.confirmDiscard(editor) != false) { mcp.stop(); exitApplication() } },
        title = "ERMaster2 – ${editor.name}" + if (editor.dirty) " *" else "",
        state = rememberWindowState(width = 1400.dp, height = 860.dp),
        icon = AppIcon.painter,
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
                                editor.say { tr("Datei von außen geändert, aber nicht lesbar: ${it.message}", "File changed outside but not readable: ${it.message}") }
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
                    window.window.showError(tr("Die Datei konnte nicht geöffnet werden:\n${e.message}", "The file could not be opened:\n${e.message}"))
                }
            }
            fun replace(next: () -> EditorState?) {
                if (!window.confirmDiscard(editor)) return
                load(next)
            }
            /** Asks for the JDBC driver unless this session has it already; [then] runs with it. */
            fun withDriver(driver: JdbcDriver, then: (java.sql.Driver) -> Unit) {
                JdbcDrivers.available(driver)?.let(then) ?: run { driverRequest = driver to then }
            }
            MenuBar {
                Menu(tr("Datei", "File")) {
                    Item(tr("Neu…", "New…"), shortcut = KeyShortcut(Key.N, ctrl = true)) { if (window.confirmDiscard(editor)) showNewModel = true }
                    Item(tr("Öffnen…", "Open…"), shortcut = KeyShortcut(Key.O, ctrl = true)) { replace { window.window.chooseOpen(editor)?.let(::open) } }
                    Menu(tr("Importieren", "Import")) {
                        Item(tr("SQLite-Datenbank…", "SQLite database…")) {
                            if (window.confirmDiscard(editor)) withDriver(JdbcDriver.SQLITE) { driver ->
                                load { window.window.chooseSqlite(editor)?.let { importSqlite(it, driver) } }
                            }
                        }
                        SERVER_IMPORTS.forEach { (database, driver) ->
                            val name = DialectConfig.of(database).name
                            Item(tr("$name-Datenbank…", "$name database…")) {
                                if (window.confirmDiscard(editor)) withDriver(driver) { serverImport = database to it }
                            }
                        }
                        Item(tr("SQL-Datei (DDL)…", "SQL file (DDL)…")) {
                            if (window.confirmDiscard(editor)) load { window.window.chooseSql(editor)?.let { sqlImport = SqlFile.read(it) }; null }
                        }
                    }
                    Separator()
                    Item(tr("Speichern", "Save"), shortcut = KeyShortcut(Key.S, ctrl = true)) { window.save(editor) }
                    Item(tr("Speichern unter…", "Save As…"), shortcut = KeyShortcut(Key.S, ctrl = true, shift = true)) { window.save(editor, choose = true) }
                    Item(tr("Für andere Datenbank speichern…", "Save for another database…"), enabled = editor.diagram.tables.isNotEmpty()) { showConvert = true }
                    Separator()
                    Item(tr("Beenden", "Exit")) { if (window.confirmDiscard(editor)) { mcp.stop(); exitApplication() } }
                }
                Menu(tr("Bearbeiten", "Edit")) {
                    Item(tr("Rückgängig", "Undo"), enabled = editor.history.canUndo, shortcut = KeyShortcut(Key.Z, ctrl = true)) { editor.undo() }
                    Item(tr("Wiederholen", "Redo"), enabled = editor.history.canRedo, shortcut = KeyShortcut(Key.Y, ctrl = true)) { editor.redo() }
                    Separator()
                    // shortcuts only in the label so that Ctrl+C/V keep copying text in text fields
                    Item(tr("Ausschneiden (Strg+X)", "Cut (Ctrl+X)"), enabled = editor.selection.isNotEmpty()) { editor.cutSelection() }
                    Item(tr("Kopieren (Strg+C)", "Copy (Ctrl+C)"), enabled = editor.selection.isNotEmpty()) { editor.copySelection() }
                    Item(tr("Einfügen (Strg+V)", "Paste (Ctrl+V)")) { editor.paste() }
                    Item(tr("Duplizieren (Strg+D)", "Duplicate (Ctrl+D)"), enabled = editor.selection.isNotEmpty()) { editor.duplicateSelection() }
                    Separator()
                    Item(tr("Löschen (Entf)", "Delete (Del)"), enabled = editor.selection.isNotEmpty()) { editor.deleteSelection() }
                    Item(tr("Alles auswählen (Strg+A)", "Select All (Ctrl+A)")) { editor.selectAll() }
                    Menu(tr("Ausrichten", "Align"), enabled = editor.alignableCount >= 2) {
                        Item(tr("Links", "Left")) { editor.align(AlignEdits.Alignment.LEFT) }
                        Item(tr("Zentriert", "Center")) { editor.align(AlignEdits.Alignment.CENTER) }
                        Item(tr("Rechts", "Right")) { editor.align(AlignEdits.Alignment.RIGHT) }
                        Separator()
                        Item(tr("Oben", "Top")) { editor.align(AlignEdits.Alignment.TOP) }
                        Item(tr("Mittig", "Middle")) { editor.align(AlignEdits.Alignment.MIDDLE) }
                        Item(tr("Unten", "Bottom")) { editor.align(AlignEdits.Alignment.BOTTOM) }
                        Separator()
                        Item(tr("Gleiche Breite", "Same width")) { editor.sameWidth() }
                        Item(tr("Waagerecht verteilen", "Distribute horizontally"), enabled = editor.alignableCount >= 3) { editor.distribute(horizontal = true) }
                        Item(tr("Senkrecht verteilen", "Distribute vertically"), enabled = editor.alignableCount >= 3) { editor.distribute(horizontal = false) }
                    }
                    Separator()
                    Item(tr("Tabellen aus Tabellenkalkulation einfügen…", "Insert tables from a spreadsheet…")) { showTsv = true }
                    Item(tr("Alles automatisch anordnen", "Arrange all automatically"), enabled = editor.diagram.tables.isNotEmpty()) {
                        editor.edit { AutoArrange.arrange(it, sharedRenderer.style) }
                        editor.view(ViewCommand.FIT_ALL)
                        editor.say { tr("Tabellen neu angeordnet (Strg+Z nimmt es zurück)", "Tables arranged anew (Ctrl+Z undoes it)") }
                    }
                    Item(tr("Suchen…", "Find…"), shortcut = KeyShortcut(Key.F, ctrl = true)) { editor.openSearch() }
                }
                Menu(tr("Ansicht", "View")) {
                    Item(tr("Alles anzeigen", "Show everything"), shortcut = KeyShortcut(Key.Zero, ctrl = true)) { editor.view(ViewCommand.FIT_ALL) }
                    Item(tr("Originalgröße (100 %)", "Actual size (100 %)"), shortcut = KeyShortcut(Key.One, ctrl = true)) { editor.view(ViewCommand.ACTUAL_SIZE) }
                }
                Menu("Export", enabled = editor.diagram.tables.isNotEmpty() || editor.diagram.notes.isNotEmpty()) {
                    // exports always reflect a saved state: unsaved changes are saved first (or the export is cancelled)
                    Item(tr("Bild (PNG)…", "Image (PNG)…")) { if (window.saveBeforeExport(editor)) window.window.exportTo(editor, "png") { ImageExport.png(it, scale = 2f) } }
                    Item(tr("Bild (SVG)…", "Image (SVG)…")) { if (window.saveBeforeExport(editor)) window.window.exportTo(editor, "svg") { ImageExport.svg(it) } }
                    Item("SQL (${DialectConfig.of(editor.diagram.database).name})…", shortcut = KeyShortcut(Key.E, ctrl = true, shift = true)) { if (window.saveBeforeExport(editor)) showSqlExport = true }
                }
                Menu(tr("Einstellungen", "Settings")) {
                    CheckboxItem(tr("Beim Ziehen einrasten", "Snap while dragging"), checked = snapping) {
                        snapping = it
                        AppSettings.saveSnapping(it)
                    }
                    Menu(tr("Sprache", "Language")) {
                        fun choose(setting: LanguageSetting) {
                            languageSetting = setting
                            AppSettings.saveLanguage(setting)
                        }
                        val system = if (LanguageSetting.SYSTEM.resolve() == Language.GERMAN) "Deutsch" else "English"
                        RadioButtonItem(tr("Systemsprache ($system)", "System language ($system)"), selected = languageSetting == LanguageSetting.SYSTEM) {
                            choose(LanguageSetting.SYSTEM)
                        }
                        // language names in their own language, so that they can be found in either UI language
                        RadioButtonItem("Deutsch", selected = languageSetting == LanguageSetting.GERMAN) { choose(LanguageSetting.GERMAN) }
                        RadioButtonItem("English", selected = languageSetting == LanguageSetting.ENGLISH) { choose(LanguageSetting.ENGLISH) }
                    }
                    Menu(tr("Darstellung", "Appearance")) {
                        fun choose(setting: ThemeSetting) {
                            themeSetting = setting
                            AppSettings.saveTheme(setting)
                        }
                        val system = if (systemDark) tr("dunkel", "dark") else tr("hell", "light")
                        RadioButtonItem(tr("Wie das System ($system)", "Like the system ($system)"), selected = themeSetting == ThemeSetting.SYSTEM) {
                            choose(ThemeSetting.SYSTEM)
                        }
                        RadioButtonItem(tr("Hell", "Light"), selected = themeSetting == ThemeSetting.LIGHT) { choose(ThemeSetting.LIGHT) }
                        RadioButtonItem(tr("Dunkel", "Dark"), selected = themeSetting == ThemeSetting.DARK) { choose(ThemeSetting.DARK) }
                    }
                    Separator()
                    CheckboxItem(tr("KI-Schnittstelle (MCP) aktiv", "AI interface (MCP) on"), checked = mcp.settings.enabled) { on ->
                        mcp.update(mcp.settings.copy(enabled = on))
                        if (on) showMcp = true
                    }
                    Item(tr("KI-Schnittstelle (MCP) einrichten…", "Set up AI interface (MCP)…")) { showMcp = true }
                }
                Menu(tr("Hilfe", "Help")) {
                    Item(tr("Handbuch (im Browser)", "Manual (in the browser)")) {
                        if (!AppInfo.browse(AppInfo.manualUrl)) editor.message = AppInfo.manualUrl
                    }
                    Separator()
                    Item(tr("Über ERMaster2…", "About ERMaster2…")) { showAbout = true }
                }
            }
            if (showAbout) AboutDialog(onClose = { showAbout = false })
            if (showMcp) McpDialog(mcp, onClose = { showMcp = false })
            if (showConvert) {
                ConvertDialog(
                    editor.diagram,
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
                    diagram = editor.diagram,
                    issues = editor.issues,
                    onShowIssue = { editor.showIssue(it); showSqlExport = false },
                    unsaved = editor.dirty,
                    onSaveModel = { window.save(editor) },
                    options = sqlOptions,
                    onOptionsChange = { sqlOptions = it; AppSettings.saveDdlOptions(database, it) },
                    onSave = { sql, owner -> owner.exportTo(editor, "sql") { sql.encodeToByteArray() } },
                    onClose = { showSqlExport = false },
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
                    MainLayout(editor, onShowWarnings = { window.showWarnings(editor) })
                }
            }
        }
    }
}

/** Empty model for [database]. */
private fun newEditor(database: Database) = EditorState(Diagram(database = database))

/** Opens a file in the native format or imports an ERMaster file (.erm, read-only). */
private fun open(path: Path): EditorState =
    if (path.extension.equals(NativeFormat.EXTENSION, ignoreCase = true)) {
        // a file written by hand or by an AI may contain dangling references: repaired and reported
        val file = NativeFormat.read(path)
        val result = DiagramValidator.repair(file)
        EditorState(
            ViewColumns.refresh(result.diagram), path = path, importWarnings = result.problems.map { it.message }, fileDiagram = file,
        ).apply {
            if (result.problems.isNotEmpty()) {
                say { tr("Beim Laden ${result.problems.size} Problem(e) gefunden, siehe Hinweise.", "${result.problems.size} problem(s) found while loading, see notes.") }
            }
        }
    } else {
        val result = ErmImporter.import(path)
        EditorState(ViewColumns.refresh(result.diagram), importedFrom = path, importWarnings = result.warnings).apply {
            say { tr("„${path.fileName}“ importiert. Speichern legt eine .${NativeFormat.EXTENSION}-Datei an, die .erm bleibt unverändert.", "“${path.fileName}” imported. Saving creates a .${NativeFormat.EXTENSION} file; the .erm stays unchanged.") }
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
        say { tr(
            "„$source“ importiert: $tables Tabellen, ${diagram.relationships.size} Beziehungen. Speichern legt eine .${NativeFormat.EXTENSION}-Datei an, " +
                if (fromSqlFile) "die SQL-Datei bleibt unverändert." else "die Datenbank bleibt unverändert.",
            "“$source” imported: $tables tables, ${diagram.relationships.size} relationships. Saving creates a .${NativeFormat.EXTENSION} file; " +
                if (fromSqlFile) "the SQL file stays unchanged." else "the database stays unchanged.",
        ) }
    }
}

@Composable
internal fun MainLayout(editor: EditorState, onShowWarnings: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.weight(1f)) {
            Palette(editor, Modifier.width(196.dp).fillMaxHeight())
            VerticalDivider()
            Column(Modifier.weight(1f).fillMaxHeight()) {
                ExternalChangeBar(editor)
                SearchBar(editor)
                DiagramCanvas(editor, Modifier.weight(1f).fillMaxWidth())
                HorizontalDivider()
                CategoryTabs(editor)
            }
            VerticalDivider()
            PropertiesPanel(editor, Modifier.width(400.dp).fillMaxHeight())
        }
        HorizontalDivider()
        StatusBar(editor, onShowWarnings)
    }
    ExistingColumnsDialog(editor)
}

@Composable
private fun StatusBar(editor: EditorState, onShowWarnings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(editor.message ?: editor.tool.hint, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        if (editor.importWarnings.isNotEmpty()) {
            TextButton(onClick = onShowWarnings) { Text(
                if (editor.imported) tr("${editor.importWarnings.size} Import-Hinweise", "${editor.importWarnings.size} import notes")
                else tr("${editor.importWarnings.size} Hinweise", "${editor.importWarnings.size} notes"),
            ) }
        }
        Spacer(Modifier.width(8.dp))
        Text(DialectConfig.of(editor.diagram.database).name, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("status-database"))
        Spacer(Modifier.width(8.dp))
    }
}

// ------------------------------------------------------------ Files

/** Asks about unsaved changes; `true` = continue. */
private fun FrameWindowScope.confirmDiscard(editor: EditorState): Boolean {
    if (!editor.dirty || editor.diagram == Diagram(database = editor.diagram.database)) return true
    val options = arrayOf(tr("Speichern", "Save"), tr("Verwerfen", "Discard"), tr("Abbrechen", "Cancel"))
    val choice = JOptionPane.showOptionDialog(
        window, tr("Änderungen an „${editor.name}“ speichern?", "Save changes to “${editor.name}”?"), tr("Ungespeicherte Änderungen", "Unsaved changes"),
        JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0],
    )
    return when (choice) {
        0 -> save(editor)
        1 -> true
        else -> false
    }
}

/**
 * Before an export the model must be saved: with unsaved changes asks to save now. `true` = export may run.
 * Errors are confirmed once: while saving, or here if the saved model has errors (e.g. a file written outside the app).
 */
private fun FrameWindowScope.saveBeforeExport(editor: EditorState): Boolean {
    if (!editor.dirty) {
        return window.confirmDespiteErrors(editor, tr("Trotzdem exportieren?", "Export anyway?"), tr("Trotzdem exportieren", "Export anyway"))
    }
    val options = arrayOf(tr("Speichern und exportieren", "Save and export"), tr("Abbrechen", "Cancel"))
    val choice = JOptionPane.showOptionDialog(
        window, tr("Vor dem Exportieren muss „${editor.name}“ gespeichert sein.", "“${editor.name}” must be saved before exporting."),
        tr("Ungespeicherte Änderungen", "Unsaved changes"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0],
    )
    if (choice != 0) {
        editor.say { tr("Export abgebrochen: ungespeicherte Änderungen", "Export cancelled: unsaved changes") }
        return false
    }
    return save(editor)
}

/** Saves in the native format; `true` on success. An imported .erm is never overwritten. */
private fun FrameWindowScope.save(editor: EditorState, choose: Boolean = false): Boolean {
    if (!window.confirmDespiteErrors(editor, tr("Trotzdem speichern?", "Save anyway?"), tr("Trotzdem speichern", "Save anyway"))) return false
    val target = editor.path.takeUnless { choose } ?: run {
        val base = editor.name.substringBeforeLast('.')
        val chosen = FileChooser.save(
            window, tr("Speichern unter", "Save As"), editor.directory, "$base.${NativeFormat.EXTENSION}", listOf(NativeFormat.EXTENSION),
        ) ?: return false
        if (chosen.extension.equals(NativeFormat.EXTENSION, ignoreCase = true)) chosen
        else chosen.resolveSibling("${chosen.fileName}.${NativeFormat.EXTENSION}")
    }
    return try {
        NativeFormat.write(editor.diagram, target)
        editor.markSaved(target)
        val warnings = editor.issues.size
        editor.say { tr("Gespeichert: $target", "Saved: $target") +
            if (warnings > 0) tr(" ($warnings Warnung(en), siehe Übersicht)", " ($warnings warning(s), see overview)") else "" }
        true
    } catch (e: Exception) {
        window.showError(tr("Speichern fehlgeschlagen:\n${e.message}", "Saving failed:\n${e.message}"))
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
        window, tr("Für $name speichern", "Save for $name"), editor.directory, NativeFormat.fileNameFor(editor.name, target), listOf(NativeFormat.EXTENSION),
    ) ?: return null
    val appended = !chosen.extension.equals(NativeFormat.EXTENSION, ignoreCase = true)
    val file = if (appended) chosen.resolveSibling("${chosen.fileName}.${NativeFormat.EXTENSION}") else chosen
    val open = editor.path
    if (open != null && (file.toAbsolutePath().normalize() == open.toAbsolutePath().normalize() ||
            (Files.exists(file) && Files.exists(open) && Files.isSameFile(file, open)))) {
        window.showError(tr("Das Modell für $name braucht eine eigene Datei; die geöffnete bleibt unverändert.", "The model for $name needs a file of its own; the open one stays unchanged."))
        return null
    }
    // the file dialog asked about the name without the extension only
    if (appended && Files.exists(file) && JOptionPane.showConfirmDialog(
            window, tr("$file gibt es schon. Ersetzen?", "$file exists already. Replace it?"), tr("Für $name speichern", "Save for $name"), JOptionPane.YES_NO_OPTION,
        ) != JOptionPane.YES_OPTION
    ) return null
    return try {
        NativeFormat.write(result.diagram, file)
        editor.say { tr("Für $name gespeichert: $file", "Saved for $name: $file") }
        file
    } catch (e: Exception) {
        window.showError(tr("Speichern fehlgeschlagen:\n${e.message}", "Saving failed:\n${e.message}"))
        null
    }
}

/** Asks whether to open the model just saved for [target]. */
private fun FrameWindowScope.askOpenConverted(file: Path, target: Database): Boolean {
    val options = arrayOf(tr("Öffnen", "Open"), tr("Nicht öffnen", "Don't open"))
    return JOptionPane.showOptionDialog(
        window, tr("Das Modell für ${DialectConfig.of(target).name} ist gespeichert:\n$file\n\nJetzt öffnen?", "The model for ${DialectConfig.of(target).name} is saved:\n$file\n\nOpen it now?"),
        tr("Für andere Datenbank gespeichert", "Saved for another database"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0],
    ) == 0
}

private fun Window.chooseSqlite(editor: EditorState): Path? = FileChooser.open(
    this, tr("SQLite-Datenbank importieren", "Import SQLite database"), editor.directory, extensions = emptyList(),
)

private fun Window.chooseSql(editor: EditorState): Path? = FileChooser.open(
    this, tr("SQL-Datei (DDL) importieren", "Import SQL file (DDL)"), editor.directory, listOf("sql", "ddl"),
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
    editor.say { tr(
        "Eingefügt: ${counted(plan.newTables, plan.newColumns)} (Strg+Z nimmt es zurück)",
        "Inserted: ${counted(plan.newTables, plan.newColumns)} (Ctrl+Z undoes it)",
    ) }
}

internal fun importSql(file: SqlFile, database: org.ermaster2.model.Database): EditorState =
    importedEditor(DdlImporter.import(file.text, database), file.path.fileName.toString(), file.path.fileName.toString(), file.path, fromSqlFile = true)

private fun Window.chooseOpen(editor: EditorState): Path? = FileChooser.open(
    this, tr("Öffnen (.${NativeFormat.EXTENSION} oder ERMaster .erm)", "Open (.${NativeFormat.EXTENSION} or ERMaster .erm)"), editor.directory,
    listOf(NativeFormat.EXTENSION, "erm"),
)


/**
 * Exports the diagram to a file chosen by the user; the dialog is owned by the calling window
 * (main window or e.g. the SQL export window).
 */
private fun Window.exportTo(editor: EditorState, extension: String, export: (Diagram) -> ByteArray) {
    val suggested = editor.name.substringBeforeLast('.') + "." + extension
    FileChooser.save(this, tr("Exportieren als $extension", "Export as $extension"), editor.directory, suggested, listOf(extension))?.let { target ->
        try {
            // exports what the canvas shows: the whole diagram or the open category
            Files.write(target, export(editor.visibleDiagram))
            editor.say { tr("Exportiert: $target", "Exported: $target") }
        } catch (e: Exception) {
            showError(tr("Export fehlgeschlagen:\n${e.message}", "Export failed:\n${e.message}"))
        }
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
        if (errors.size > 15) tr("\n… und ${errors.size - 15} weitere", "\n… and ${errors.size - 15} more") else ""
    val options = arrayOf(proceed, tr("Zum ersten Fehler", "Go to first error"), tr("Abbrechen", "Cancel"))
    val choice = JOptionPane.showOptionDialog(
        this,
        tr("Das Modell enthält ${errors.size} Fehler:\n\n", "The model contains ${errors.size} error(s):\n\n") + shown + "\n\n" + question,
        tr("Ungültige Eingaben", "Invalid input"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[2],
    )
    if (choice == 0) return true
    if (choice == 1) editor.showIssue(errors.first())
    editor.say { tr("Abgebrochen: ${errors.size} Fehler im Modell", "Cancelled: ${errors.size} error(s) in the model") }
    return false
}

private fun Window.showError(message: String) =
    JOptionPane.showMessageDialog(this, message, tr("Fehler", "Error"), JOptionPane.ERROR_MESSAGE)

private fun FrameWindowScope.showWarnings(editor: EditorState) {
    val text = JTextArea(editor.importWarnings.joinToString("\n"), 20, 80).apply { isEditable = false; lineWrap = true; wrapStyleWord = true }
    val title = if (editor.imported) tr("Hinweise beim Import von „${editor.name}“", "Notes from importing “${editor.name}”")
    else tr("Hinweise zu „${editor.name}“", "Notes on “${editor.name}”")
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
                if (change.fromAi) tr("Änderung durch die KI: ${change.diff.summary}", "Change by the AI: ${change.diff.summary}")
                else tr("Datei von außen geändert: ${change.diff.summary}", "File changed outside: ${change.diff.summary}"),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            if (change.problems.isNotEmpty()) {
                Text(
                    tr("Repariert/gefunden: ", "Repaired/found: ") + change.problems.joinToString("; ") { it.message },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 2,
                )
            }
        }
        TextButton(onClick = editor::keepExternalChange) { Text(tr("Behalten", "Keep")) }
        TextButton(onClick = editor::discardExternalChange) { Text(tr("Verwerfen", "Discard")) }
    }
}
