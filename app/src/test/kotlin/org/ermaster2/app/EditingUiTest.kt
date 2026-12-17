package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Note
import org.ermaster2.model.Point
import org.ermaster2.model.Rgb
import org.ermaster2.model.Table
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Copy/paste, color, size and bendpoints via the UI (model (0, 0) is at (20, 20)). */
@OptIn(ExperimentalTestApi::class)
class EditingUiTest {

    private fun editor(): EditorState {
        val base = Diagram(
            tables = listOf(
                Table("t1", "project", Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint", notNull = true, primaryKey = true))),
                Table("t2", "task", Bounds(400, 200), columns = listOf(Column("c2", "id", "bigint", notNull = true, primaryKey = true))),
            ),
            notes = listOf(Note("n1", "Hinweis", Bounds(0, 300, 100, 60))),
        )
        return EditorState(DiagramEdits.addRelationship(base, "t1", "t2")!!.first).also { it.clipboard = MemoryClipboard() }
    }

    private fun screen(x: Float, y: Float) = Offset(20f + x, 20f + y)
    private fun layout(e: EditorState) = sharedRenderer.layout(e.diagram)

    @Test
    fun `copy and paste twice, then duplicate`() = runComposeUiTest {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }

        editor.selection = setOf("t1", "t2")
        val diagram = onNodeWithTag("diagram")
        diagram.performMouseInput { click(screen(-10f, 500f)) } // focus the canvas
        editor.selection = setOf("t1", "t2")
        diagram.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        diagram.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.V) } }
        diagram.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.V) } }
        waitForIdle()
        assertEquals(listOf("project", "task", "project_2", "task_2", "project_3", "task_3"), editor.diagram.tables.map { it.name })
        assertEquals(Bounds(60, 60), editor.diagram.tables[4].bounds) // second paste is offset further
        assertEquals(3, editor.diagram.relationships.size)
        assertEquals(2, editor.selection.size)

        editor.undo(); editor.undo()
        editor.selection = setOf("n1")
        diagram.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.D) } }
        waitForIdle()
        assertEquals(listOf(Bounds(0, 300, 100, 60), Bounds(30, 330, 100, 60)), editor.diagram.notes.map { it.bounds })

        // foreign text in the clipboard is not pasted
        editor.clipboard.text = "hallo"
        editor.paste()
        assertEquals(2, editor.diagram.notes.size)
        assertTrue(editor.message!!.contains("kein ERMaster2-Diagramm"))
    }

    @Test
    fun `color via the properties panel`() = runComposeUiTest {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t1", "n1")
        waitForIdle()
        onNodeWithTag("color-#b3ccff").performClick()
        waitForIdle()
        assertEquals(Rgb(0xB3, 0xCC, 0xFF), editor.diagram.table("t1")!!.color)
        assertEquals(Rgb(0xB3, 0xCC, 0xFF), editor.diagram.notes.single().color)
        onNodeWithTag("color-Standard").performClick()
        waitForIdle()
        assertEquals(null, editor.diagram.table("t1")!!.color)
    }

    @Test
    fun `resize with the handles`() = runComposeUiTest {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        val t = layout(editor).tables.getValue("t1").rect
        editor.selection = setOf("t1")
        waitForIdle()
        onNodeWithTag("diagram").performMouseInput {
            val y = (t.top + t.bottom) / 2
            moveTo(screen(t.right, y)); press(); moveTo(screen(t.right + 40, y)); moveTo(screen(t.right + 80, y)); release()
        }
        waitForIdle()
        assertEquals((t.width + 80).toInt(), editor.diagram.table("t1")!!.bounds.width)
        assertEquals(Bounds(0, 0), editor.diagram.table("t1")!!.bounds.copy(width = null)) // not moved

        editor.selection = setOf("n1")
        waitForIdle()
        onNodeWithTag("diagram").performMouseInput {
            moveTo(screen(100f, 360f)); press(); moveTo(screen(150f, 380f)); moveTo(screen(200f, 400f)); release()
        }
        waitForIdle()
        assertEquals(Bounds(0, 300, 200, 100), editor.diagram.notes.single().bounds)
        editor.undo()
        assertEquals(Bounds(0, 300, 100, 60), editor.diagram.notes.single().bounds)
    }

    @Test
    fun `drag, move and double-click-remove a bendpoint, orthogonal routing`() = runDesktopComposeUiTest(width = 1300, height = 800) {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        val rid = editor.diagram.relationships.single().id
        editor.selection = setOf(rid)
        waitForIdle()
        val (a, b) = layout(editor).relationships.single().points
        val mid = Offset((a.x + b.x) / 2, (a.y + b.y) / 2)
        val diagram = onNodeWithTag("diagram")
        diagram.performMouseInput {
            moveTo(screen(mid.x, mid.y)); press(); moveTo(screen(mid.x, mid.y + 30)); moveTo(screen(300f, 40f)); release()
        }
        waitForIdle()
        assertEquals(listOf(Point(300, 40)), editor.diagram.relationships.single().bendpoints)

        diagram.performMouseInput { moveTo(screen(300f, 40f)); press(); moveTo(screen(310f, 60f)); moveTo(screen(320f, 80f)); release() }
        waitForIdle()
        assertEquals(listOf(Point(320, 80)), editor.diagram.relationships.single().bendpoints)

        diagram.performMouseInput { doubleClick(screen(320f, 80f)) }
        waitForIdle()
        assertEquals(emptyList(), editor.diagram.relationships.single().bendpoints)
        assertEquals(setOf(rid), editor.selection)

        onNodeWithText("Rechtwinklig").performScrollTo().performClick()
        waitForIdle()
        val r = editor.diagram.relationships.single()
        assertNotNull(r.parentAnchor)
        assertEquals(2, r.bendpoints.size)
        layout(editor).relationships.single().points.zipWithNext().forEach { (p, q) ->
            assertTrue(abs(p.x - q.x) < 0.01f || abs(p.y - q.y) < 0.01f, "segment $p → $q is diagonal")
        }
        val dir = Files.createDirectories(Path.of("build/test-output"))
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("orthogonal.png").toFile())

        onNodeWithText("Zurücksetzen").performClick()
        waitForIdle()
        assertEquals(2, layout(editor).relationships.single().points.size)
    }

    @Test
    fun `drag the corner of a self relationship loop, two loops of one table`() = runDesktopComposeUiTest(width = 1300, height = 800) {
        val base = Diagram(
            tables = listOf(Table("t1", "employee", Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint", notNull = true, primaryKey = true)))),
        )
        val (one, first) = DiagramEdits.addRelationship(base, "t1", "t1")!!
        val (two, second) = DiagramEdits.addRelationship(one, "t1", "t1")!!
        val editor = EditorState(two)
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        val diagram = onNodeWithTag("diagram")

        // the two loops are nested: a click on the outer one selects the second relationship
        val (inner, outer) = layout(editor).relationships.map { it.points }
        diagram.performMouseInput { click(screen(outer[2].x, (outer[1].y + outer[2].y) / 2)) }
        waitForIdle()
        assertEquals(setOf(second), editor.selection)
        diagram.performMouseInput { click(screen(inner[2].x, (inner[1].y + inner[2].y) / 2)) }
        waitForIdle()
        assertEquals(setOf(first), editor.selection)

        // drag its corner further out: the loop becomes larger
        val c = inner[2]
        diagram.performMouseInput { moveTo(screen(c.x, c.y)); press(); moveTo(screen(c.x + 20, c.y + 20)); moveTo(screen(c.x + 80f, c.y + 60f)); release() }
        waitForIdle()
        val corner = Point((c.x + 80f).toInt(), (c.y + 60f).toInt())
        assertEquals(listOf(corner), editor.diagram.relationships.first { it.id == first }.bendpoints)
        assertEquals(corner.x.toFloat(), layout(editor).relationships.first { it.relationship.id == first }.points[2].x)
        val dir = Files.createDirectories(Path.of("build/test-output"))
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("self-relationship.png").toFile())

        // a double click on the corner restores the standard loop
        diagram.performMouseInput { doubleClick(screen(corner.x.toFloat(), corner.y.toFloat())) }
        waitForIdle()
        assertEquals(emptyList(), editor.diagram.relationships.first { it.id == first }.bendpoints)
        onNodeWithText("Rechtwinklig").assertDoesNotExist()
    }
}
