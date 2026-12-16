package org.ermaster2.app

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
import androidx.compose.runtime.getValue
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
import org.ermaster2.erm.ErmImporter
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.Diagram
import org.ermaster2.render.ImageExport
import java.awt.FileDialog
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.JOptionPane
import javax.swing.JScrollPane
import javax.swing.JTextArea
import kotlin.io.path.extension

fun main(args: Array<String>) = application {
    var editor by remember {
        mutableStateOf(
            args.firstOrNull()?.let { arg ->
                runCatching { open(Path.of(arg)) }.getOrElse { EditorState().apply { message = "Öffnen fehlgeschlagen: ${it.message}" } }
            } ?: EditorState()
        )
    }

    var showSqlExport by remember { mutableStateOf(false) }
    var sqlOptions by remember { mutableStateOf(AppSettings.loadDdlOptions()) }

    // Das Fenster ist erst im Inhalt bekannt, die Rückfrage beim Schließen braucht es aber schon hier
    val windowRef = remember { arrayOfNulls<FrameWindowScope>(1) }
    Window(
        onCloseRequest = { if (windowRef[0]?.confirmDiscard(editor) != false) exitApplication() },
        title = "ERMaster2 – ${editor.name}" + if (editor.dirty) " *" else "",
        state = rememberWindowState(width = 1400.dp, height = 860.dp),
    ) {
        val window = this
        windowRef[0] = this
        fun replace(next: () -> EditorState?) {
            if (!window.confirmDiscard(editor)) return
            try {
                next()?.let { editor = it }
            } catch (e: Exception) {
                window.showError("Die Datei konnte nicht geöffnet werden:\n${e.message}")
            }
        }
        MenuBar {
            Menu("Datei") {
                Item("Neu", shortcut = KeyShortcut(Key.N, ctrl = true)) { replace { EditorState() } }
                Item("Öffnen…", shortcut = KeyShortcut(Key.O, ctrl = true)) { replace { window.chooseOpen()?.let(::open) } }
                Separator()
                Item("Speichern", shortcut = KeyShortcut(Key.S, ctrl = true)) { window.save(editor) }
                Item("Speichern unter…", shortcut = KeyShortcut(Key.S, ctrl = true, shift = true)) { window.save(editor, choose = true) }
                Separator()
                Item("Beenden") { if (window.confirmDiscard(editor)) exitApplication() }
            }
            Menu("Bearbeiten") {
                Item("Rückgängig", enabled = editor.history.canUndo, shortcut = KeyShortcut(Key.Z, ctrl = true)) { editor.undo() }
                Item("Wiederholen", enabled = editor.history.canRedo, shortcut = KeyShortcut(Key.Y, ctrl = true)) { editor.redo() }
                Separator()
                // Kürzel nur im Text, damit Strg+C/V in Textfeldern weiter Text kopiert
                Item("Ausschneiden (Strg+X)", enabled = editor.selection.isNotEmpty()) { editor.cutSelection() }
                Item("Kopieren (Strg+C)", enabled = editor.selection.isNotEmpty()) { editor.copySelection() }
                Item("Einfügen (Strg+V)") { editor.paste() }
                Item("Duplizieren (Strg+D)", enabled = editor.selection.isNotEmpty()) { editor.duplicateSelection() }
                Separator()
                Item("Löschen (Entf)", enabled = editor.selection.isNotEmpty()) { editor.deleteSelection() }
                Item("Alles auswählen (Strg+A)") { editor.selectAll() }
            }
            Menu("Export", enabled = editor.diagram.tables.isNotEmpty() || editor.diagram.notes.isNotEmpty()) {
                Item("Bild (PNG)…") { window.exportTo(editor, "png") { ImageExport.png(it, scale = 2f) } }
                Item("Bild (SVG)…") { window.exportTo(editor, "svg") { ImageExport.svg(it) } }
                Item("SQL (PostgreSQL)…", shortcut = KeyShortcut(Key.E, ctrl = true, shift = true)) { showSqlExport = true }
            }
        }
        if (showSqlExport) {
            SqlExportDialog(
                diagram = editor.diagram,
                options = sqlOptions,
                onOptionsChange = { sqlOptions = it; AppSettings.saveDdlOptions(it) },
                onSave = { sql -> window.exportTo(editor, "sql") { sql.encodeToByteArray() } },
                onClose = { showSqlExport = false },
            )
        }
        MaterialTheme {
            Surface(Modifier.fillMaxSize()) {
                MainLayout(editor, onShowWarnings = { window.showWarnings(editor) })
            }
        }
    }
}

/** Öffnet eine Datei im eigenen Format oder importiert eine ERMaster-Datei (.erm, nur lesend). */
private fun open(path: Path): EditorState =
    if (path.extension.equals(NativeFormat.EXTENSION, ignoreCase = true)) {
        EditorState(NativeFormat.read(path), path = path)
    } else {
        val result = ErmImporter.import(path)
        EditorState(result.diagram, importedFrom = path, importWarnings = result.warnings).apply {
            message = "„${path.fileName}“ importiert. Speichern legt eine .${NativeFormat.EXTENSION}-Datei an, die .erm bleibt unverändert."
        }
    }

@Composable
internal fun MainLayout(editor: EditorState, onShowWarnings: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.weight(1f)) {
            Palette(editor, Modifier.width(170.dp).fillMaxHeight())
            VerticalDivider()
            DiagramCanvas(editor, Modifier.weight(1f).fillMaxHeight())
            VerticalDivider()
            PropertiesPanel(editor, Modifier.width(400.dp).fillMaxHeight())
        }
        HorizontalDivider()
        StatusBar(editor, onShowWarnings)
    }
}

@Composable
private fun StatusBar(editor: EditorState, onShowWarnings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(editor.message ?: editor.tool.hint, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        if (editor.importWarnings.isNotEmpty()) {
            TextButton(onClick = onShowWarnings) { Text("${editor.importWarnings.size} Import-Hinweise") }
        }
        Spacer(Modifier.width(8.dp))
    }
}

// ------------------------------------------------------------ Dateien

/** Fragt bei ungespeicherten Änderungen nach; `true` = fortfahren. */
private fun FrameWindowScope.confirmDiscard(editor: EditorState): Boolean {
    if (!editor.dirty || editor.diagram == Diagram()) return true
    val options = arrayOf("Speichern", "Verwerfen", "Abbrechen")
    val choice = JOptionPane.showOptionDialog(
        window, "Änderungen an „${editor.name}“ speichern?", "Ungespeicherte Änderungen",
        JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0],
    )
    return when (choice) {
        0 -> save(editor)
        1 -> true
        else -> false
    }
}

/** Speichert im eigenen Format; `true` bei Erfolg. Eine importierte .erm wird nie überschrieben. */
private fun FrameWindowScope.save(editor: EditorState, choose: Boolean = false): Boolean {
    val target = editor.path.takeUnless { choose } ?: run {
        val base = editor.name.substringBeforeLast('.')
        val chosen = chooseFile(FileDialog.SAVE, "Speichern unter", "$base.${NativeFormat.EXTENSION}") ?: return false
        if (chosen.extension.equals(NativeFormat.EXTENSION, ignoreCase = true)) chosen
        else chosen.resolveSibling("${chosen.fileName}.${NativeFormat.EXTENSION}")
    }
    return try {
        NativeFormat.write(editor.diagram, target)
        editor.markSaved(target)
        editor.message = "Gespeichert: $target"
        true
    } catch (e: Exception) {
        showError("Speichern fehlgeschlagen:\n${e.message}")
        false
    }
}

private fun FrameWindowScope.chooseOpen(): Path? {
    val dialog = FileDialog(window, "Öffnen (.${NativeFormat.EXTENSION} oder ERMaster .erm)", FileDialog.LOAD)
    dialog.setFilenameFilter { _, name -> name.endsWith(".${NativeFormat.EXTENSION}", true) || name.endsWith(".erm", true) }
    if (System.getProperty("os.name").startsWith("Windows")) dialog.file = "*.${NativeFormat.EXTENSION};*.erm"
    dialog.isVisible = true
    return dialog.file?.let { Path.of(dialog.directory, it) }
}

private fun FrameWindowScope.exportTo(editor: EditorState, extension: String, export: (Diagram) -> ByteArray) {
    val suggested = editor.name.substringBeforeLast('.') + "." + extension
    chooseFile(FileDialog.SAVE, "Exportieren als $extension", suggested)?.let { target ->
        try {
            Files.write(target, export(editor.diagram))
            editor.message = "Exportiert: $target"
        } catch (e: Exception) {
            showError("Export fehlgeschlagen:\n${e.message}")
        }
    }
}

private fun FrameWindowScope.chooseFile(mode: Int, title: String, file: String): Path? {
    val dialog = FileDialog(window, title, mode).apply { this.file = file; isVisible = true }
    return dialog.file?.let { Path.of(dialog.directory, it) }
}

private fun FrameWindowScope.showError(message: String) =
    JOptionPane.showMessageDialog(window, message, "Fehler", JOptionPane.ERROR_MESSAGE)

private fun FrameWindowScope.showWarnings(editor: EditorState) {
    val text = JTextArea(editor.importWarnings.joinToString("\n"), 20, 80).apply { isEditable = false; lineWrap = true; wrapStyleWord = true }
    JOptionPane.showMessageDialog(window, JScrollPane(text), "Hinweise beim Import von „${editor.importedFrom?.fileName}“", JOptionPane.INFORMATION_MESSAGE)
}
