package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.model.Bounds
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/** Scrollbars, category tabs whose content lies outside the visible area, menu "Ansicht". */
@OptIn(ExperimentalTestApi::class)
class NavigationUiTest {

    private fun editor() = EditorState(
        Diagram(
            tables = listOf(
                Table("t1", "customer", Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint", primaryKey = true))),
                Table("t2", "invoice", Bounds(2400, 1600), columns = listOf(Column("i1", "id", "bigint", primaryKey = true))),
            ),
            categories = listOf(Category("g1", "Planning", listOf("t2"))),
        ),
    )

    @Test
    fun `a category tab opens at its content and the scrollbars are there`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithTag("scrollbar-vertical").assertExists()
        onNodeWithTag("scrollbar-horizontal").assertExists()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", Files.createDirectories(Path.of("build/test-output")).resolve("scrollbars.png").toFile())

        // invoice lies far outside; the tab "Planning" shows it at the top left
        onNodeWithText("Planning (1)").performClick()
        waitForIdle()
        onNodeWithTag("diagram").performMouseInput { click(Offset(40f, 30f)) }
        waitForIdle()
        assertEquals(setOf("t2"), editor.selection)
    }

    @Test
    fun `show everything fits the whole diagram into the canvas`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.view(ViewCommand.FIT_ALL)
        waitForIdle()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", Files.createDirectories(Path.of("build/test-output")).resolve("fit-all.png").toFile())
        // both tables are now inside the canvas: frame selection over the whole canvas catches both
        onNodeWithTag("diagram").performMouseInput { moveTo(Offset(2f, 2f)); press(); moveTo(Offset(400f, 300f)); moveTo(Offset(790f, 720f)); release() }
        waitForIdle()
        assertEquals(setOf("t1", "t2"), editor.selection)

        // back to 100 %: invoice is out of view again
        editor.view(ViewCommand.ACTUAL_SIZE)
        waitForIdle()
        onNodeWithTag("diagram").performMouseInput { moveTo(Offset(2f, 2f)); press(); moveTo(Offset(400f, 300f)); moveTo(Offset(790f, 720f)); release() }
        waitForIdle()
        assertEquals(false, "t2" in editor.selection && "t1" in editor.selection)
    }

    @Test
    fun `dragging with the middle mouse button pans the view`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        val canvas = onNodeWithTag("diagram")
        canvas.performMouseInput {
            moveTo(Offset(300f, 300f)); press(MouseButton.Tertiary)
            moveTo(Offset(350f, 300f)); moveTo(Offset(400f, 300f)); release(MouseButton.Tertiary)
        }
        waitForIdle()
        // customer (model 0, 0) was at (20, 20) and is now 100 px further right
        canvas.performMouseInput { click(Offset(200f, 30f)) }
        waitForIdle()
        assertEquals(setOf("t1"), editor.selection)
    }
}
