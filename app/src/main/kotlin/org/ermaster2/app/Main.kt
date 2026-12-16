package org.ermaster2.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import org.ermaster2.erm.ErmImporter
import org.ermaster2.model.Diagram
import org.ermaster2.postgres.PostgresDdlGenerator
import org.ermaster2.render.DiagramRenderer
import org.ermaster2.render.ImageExport
import java.awt.FileDialog
import java.nio.file.Files
import java.nio.file.Path

fun main(args: Array<String>) = application {
    val initial = args.firstOrNull()?.let { Path.of(it) }
    var document by remember { mutableStateOf(initial?.let(::load)) }

    Window(
        onCloseRequest = ::exitApplication,
        title = "ERMaster2" + (document?.let { " – ${it.path.fileName}" } ?: ""),
        state = rememberWindowState(width = 1280.dp, height = 800.dp),
    ) {
        MainMenu(
            document = document,
            onOpen = { path -> document = load(path) },
            onExit = ::exitApplication,
        )
        MaterialTheme {
            Surface(Modifier.fillMaxSize()) {
                MainLayout(document?.diagram ?: Diagram())
            }
        }
    }
}

/** Ein geöffnetes Dokument. Später mit Undo-Historie und Änderungsstatus. */
data class Document(val path: Path, val diagram: Diagram)

private fun load(path: Path) = Document(path, ErmImporter.import(path).diagram)

@Composable
private fun FrameWindowScope.MainMenu(document: Document?, onOpen: (Path) -> Unit, onExit: () -> Unit) {
    MenuBar {
        Menu("Datei") {
            Item("Öffnen…", shortcut = KeyShortcut(Key.O, ctrl = true)) {
                chooseFile(FileDialog.LOAD, "ERMaster-Datei öffnen", "*.erm")?.let(onOpen)
            }
            Separator()
            Item("Beenden", onClick = onExit)
        }
        Menu("Export", enabled = document != null) {
            Item("Bild (PNG)…") { exportTo(document, "png") { ImageExport.png(it, scale = 2f) } }
            Item("Bild (SVG)…") { exportTo(document, "svg") { ImageExport.svg(it) } }
            Item("SQL (PostgreSQL)…") { exportTo(document, "sql") { PostgresDdlGenerator.generate(it).encodeToByteArray() } }
        }
    }
}

private fun FrameWindowScope.exportTo(document: Document?, extension: String, export: (Diagram) -> ByteArray) {
    document ?: return
    val suggested = document.path.fileName.toString().substringBeforeLast('.') + "." + extension
    chooseFile(FileDialog.SAVE, "Exportieren als $extension", suggested)?.let { target ->
        Files.write(target, export(document.diagram))
    }
}

private fun FrameWindowScope.chooseFile(mode: Int, title: String, file: String): Path? {
    val dialog = FileDialog(window, title, mode).apply { this.file = file; isVisible = true }
    return dialog.file?.let { Path.of(dialog.directory, it) }
}

@Composable
private fun MainLayout(diagram: Diagram) {
    Row(Modifier.fillMaxSize()) {
        Palette(Modifier.width(150.dp).fillMaxHeight())
        VerticalDivider()
        DiagramCanvas(diagram, Modifier.weight(1f).fillMaxHeight())
        VerticalDivider()
        PropertiesPanel(diagram, Modifier.width(280.dp).fillMaxHeight())
    }
}

@Composable
private fun Palette(modifier: Modifier) {
    // Werkzeuge nach ERMaster-Vorbild; noch ohne Funktion
    val groups = listOf(
        listOf("Auswahl"),
        listOf("Tabelle", "View"),
        listOf("1:N-Beziehung", "Beziehung über Spalten", "N:M-Beziehung", "Selbstbeziehung"),
        listOf("Notiz", "Notiz verbinden"),
        listOf("Kategorie"),
    )
    Column(modifier.padding(4.dp)) {
        groups.forEachIndexed { i, tools ->
            if (i > 0) HorizontalDivider(Modifier.padding(vertical = 4.dp))
            tools.forEach { TextButton(onClick = {}, Modifier.fillMaxWidth()) { Text(it, Modifier.fillMaxWidth()) } }
        }
    }
}

private const val MARGIN = 20f

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DiagramCanvas(diagram: Diagram, modifier: Modifier) {
    val renderer = remember { DiagramRenderer() }
    // Beim Öffnen eines anderen Diagramms den Ausschnitt auf den Inhalt setzen
    val layout = remember(diagram) { renderer.layout(diagram) }
    val start = remember(layout) { layout.bounds?.let { Offset(MARGIN - it.left, MARGIN - it.top) } ?: Offset.Zero }
    var offset by remember(diagram) { mutableStateOf(start) }
    var zoom by remember(diagram) { mutableFloatStateOf(1f) }

    Canvas(
        modifier
            .clipToBounds()
            .background(Color(0xFFF7F8FC))
            .pointerInput(Unit) { detectDragGestures { _, drag -> offset += drag } }
            .onPointerEvent(PointerEventType.Scroll) { event ->
                val change = event.changes.first()
                val factor = if (change.scrollDelta.y < 0) 1.1f else 1 / 1.1f
                val newZoom = (zoom * factor).coerceIn(0.1f, 5f)
                // um den Mauszeiger herum zoomen
                offset = change.position - (change.position - offset) * (newZoom / zoom)
                zoom = newZoom
            }
    ) {
        drawIntoCanvas { canvas ->
            val skia = canvas.skiaCanvas
            skia.save()
            skia.translate(offset.x, offset.y)
            skia.scale(zoom, zoom)
            renderer.render(layout, skia)
            skia.restore()
        }
    }
}

@Composable
private fun PropertiesPanel(diagram: Diagram, modifier: Modifier) {
    Column(modifier.padding(12.dp)) {
        Text("Eigenschaften", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text("Tabellen: ${diagram.tables.size}")
        Text("Notizen: ${diagram.notes.size}")
        Spacer(Modifier.height(16.dp))
        Text(
            "Datei → Öffnen… lädt eine .erm-Datei.\nZiehen verschiebt, Mausrad zoomt.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
