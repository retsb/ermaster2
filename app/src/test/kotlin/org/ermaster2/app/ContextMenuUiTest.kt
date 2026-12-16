package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.model.Bounds
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Right click on the canvas: entries depend on what lies under the mouse. Model (0, 0) is at (20, 20) on the canvas. */
@OptIn(ExperimentalTestApi::class)
class ContextMenuUiTest {

    private fun editor(): EditorState {
        val base = Diagram(
            tables = listOf(
                Table("t1", "project", Bounds(0, 0, 300), columns = listOf(Column("c1", "id", "bigint", notNull = true, primaryKey = true))),
                Table("t2", "task", Bounds(0, 200), columns = listOf(Column("c2", "id", "bigint", notNull = true, primaryKey = true))),
            ),
            categories = listOf(Category("g1", "Planning", listOf("t2"), Bounds(0, 170, 500, 150))),
        )
        return EditorState(DiagramEdits.addRelationship(base, "t1", "t2")!!.first).also { it.clipboard = MemoryClipboard() }
    }

    private fun screen(x: Int, y: Int) = Offset(20f + x, 20f + y)

    @Test
    fun `context menu on a table, a relationship and the free area`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        val canvas = onNodeWithTag("diagram")

        // table: selects it first; fit size, category membership, missing FK index of the child table
        canvas.performMouseInput { rightClick(screen(20, 210)) }
        waitForIdle()
        assertEquals(setOf("t2"), editor.selection)
        onNodeWithText("Kopieren").assertExists()
        onNodeWithText("Fehlende FK-Indizes anlegen (1)").assertExists()
        val layers = onAllNodes(isRoot()).fetchSemanticsNodes().indices.map { onAllNodes(isRoot())[it].captureToImage().toAwtImage() }
        val image = BufferedImage(layers[0].width, layers[0].height, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply { layers.forEach { drawImage(it, 0, 0, null) }; dispose() }
        ImageIO.write(image, "png", Files.createDirectories(Path.of("build/test-output")).resolve("context-menu.png").toFile())

        onNode(hasText("Kategorien") and hasAnyAncestor(hasTestTag("context-menu"))).performClick()
        onNodeWithText("✓ Planning").performClick()
        waitForIdle()
        assertTrue(editor.diagram.categories.single().nodeIds.isEmpty())
        onNodeWithTag("context-menu").assertDoesNotExist()

        canvas.performMouseInput { rightClick(screen(20, 10)) }
        onNodeWithText("Größe an Inhalt anpassen").performClick()
        waitForIdle()
        assertEquals(Bounds(0, 0), editor.diagram.tables.first { it.id == "t1" }.bounds)

        // relationship line between the tables
        val line = editor.diagram.relationships.single().id
        val (a, b) = sharedRenderer.layout(editor.diagram).relationships.single().points.let { it.first() to it.last() }
        canvas.performMouseInput { rightClick(screen((a.x + b.x).toInt() / 2, (a.y + b.y).toInt() / 2)) }
        waitForIdle()
        assertEquals(setOf(line), editor.selection)
        fun menuEntry(text: String) = onNode(hasText(text) and hasAnyAncestor(hasTestTag("context-menu")))
        menuEntry("Index anlegen").performClick()
        waitForIdle()
        assertEquals(1, editor.diagram.tables.first { it.id == "t2" }.indexes.size)

        // free area: copy first, then paste at the clicked point and create a table there
        editor.selection = setOf("t1")
        editor.copySelection()
        canvas.performMouseInput { rightClick(screen(600, 300)) }
        menuEntry("Hier einfügen").performClick()
        waitForIdle()
        val pasted = editor.diagram.tables.first { it.id in editor.selection }
        assertEquals(600 to 300, pasted.bounds.x to pasted.bounds.y)

        canvas.performMouseInput { rightClick(screen(600, 500)) }
        menuEntry("Neue Tabelle hier").performClick()
        waitForIdle()
        val created = editor.diagram.tables.first { it.id in editor.selection }
        assertEquals(600 to 500, created.bounds.x to created.bounds.y)
    }
}
