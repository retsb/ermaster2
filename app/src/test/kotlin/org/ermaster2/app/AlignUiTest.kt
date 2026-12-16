package org.ermaster2.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Aligning buttons in the panel of a multiple selection. The canvas shows model (0, 0) at screen (20, 20). */
@OptIn(ExperimentalTestApi::class)
class AlignUiTest {

    private fun editor() = EditorState(
        Diagram(
            tables = listOf(
                Table("t1", "customer", Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint", primaryKey = true))),
                Table("t2", "orders", Bounds(330, 110), columns = listOf(Column("o1", "id", "bigint", primaryKey = true), Column("o2", "customer_id", "bigint"))),
                Table("t3", "invoice", Bounds(140, 300), columns = listOf(Column("i1", "id", "bigint", primaryKey = true))),
            ),
        ),
    )

    private fun screen(x: Int, y: Int) = Offset(20f + x, 20f + y)

    @Test
    fun `align to the table clicked last, then to the whole selection`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { MaterialTheme { Surface { MainLayout(editor) {} } } }
        val canvas = onNodeWithTag("diagram")
        canvas.performMouseInput { click(screen(20, 10)) }
        // Shift+click adds invoice, then orders: orders was clicked last and becomes the reference
        canvas.performKeyInput { keyDown(Key.ShiftLeft) }
        canvas.performMouseInput { click(screen(160, 310)) }
        canvas.performMouseInput { click(screen(350, 120)) }
        canvas.performKeyInput { keyUp(Key.ShiftLeft) }
        waitForIdle()
        assertEquals(setOf("t1", "t2", "t3"), editor.selection)
        onNodeWithText("Bezug: Tabelle orders (zuletzt angeklickt)").assertExists()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", Files.createDirectories(Path.of("build/test-output")).resolve("align.png").toFile())

        onNodeWithText("Links").performClick()
        waitForIdle()
        assertEquals(listOf(330, 330, 330), editor.diagram.tables.map { it.bounds.x })
        editor.undo()

        onNodeWithText("Oben").performClick()
        waitForIdle()
        assertEquals(listOf(110, 110, 110), editor.diagram.tables.map { it.bounds.y })
        editor.undo()

        onNodeWithText("Verteilen ↕").performClick()
        waitForIdle()
        assertEquals(0, editor.diagram.table("t1")!!.bounds.y)
        assertEquals(300, editor.diagram.table("t3")!!.bounds.y)
        editor.undo()

        // marquee selection: no reference element
        canvas.performMouseInput { click(screen(700, 600)) }
        canvas.performMouseInput { moveTo(screen(-10, -10)); press(); moveTo(screen(400, 200)); moveTo(screen(700, 500)); release() }
        waitForIdle()
        assertEquals(setOf("t1", "t2", "t3"), editor.selection)
        assertNull(editor.alignReference)
        onNodeWithText("Bezug: gesamte Auswahl").assertExists()
        onNodeWithText("Links").performClick()
        waitForIdle()
        assertEquals(listOf(0, 0, 0), editor.diagram.tables.map { it.bounds.x })
    }

    @Test
    fun `dragging snaps to edges of other tables, Ctrl suspends it`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { MaterialTheme { Surface { MainLayout(editor) {} } } }
        val canvas = onNodeWithTag("diagram")
        // invoice (x 140) dragged by -136: left edge at 4, snaps to customer's left edge 0
        canvas.performMouseInput { moveTo(screen(160, 310)); press(); moveTo(screen(100, 310)); moveTo(screen(24, 310)); release() }
        waitForIdle()
        assertEquals(0, editor.diagram.table("t3")!!.bounds.x)
        editor.undo()

        // Ctrl pressed after the drag started (Ctrl at the start would extend the selection instead)
        canvas.performMouseInput { moveTo(screen(160, 310)); press(); moveTo(screen(100, 310)) }
        canvas.performKeyInput { keyDown(Key.CtrlLeft) }
        canvas.performMouseInput { moveTo(screen(24, 310)); release() }
        canvas.performKeyInput { keyUp(Key.CtrlLeft) }
        waitForIdle()
        assertEquals(4, editor.diagram.table("t3")!!.bounds.x)
        editor.undo()

        editor.snapping = false
        canvas.performMouseInput { moveTo(screen(160, 310)); press(); moveTo(screen(100, 310)); moveTo(screen(24, 310)); release() }
        waitForIdle()
        assertEquals(4, editor.diagram.table("t3")!!.bounds.x)
    }
}
