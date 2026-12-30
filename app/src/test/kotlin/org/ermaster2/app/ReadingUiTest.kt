package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.model.Bounds
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.Table
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The reading mode of the web viewer (#226): looking, searching and moving the view work, nothing changes the model. */
@OptIn(ExperimentalTestApi::class)
class ReadingUiTest {

    private val diagram = Diagram(
        tables = listOf(
            Table("t1", "customer", Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint", primaryKey = true), Column("c2", "email", "text"))),
            Table("t2", "invoice", Bounds(2400, 1600), columns = listOf(Column("i1", "id", "bigint", primaryKey = true))),
        ),
        categories = listOf(Category("g1", "Planning", listOf("t2"))),
        sqlBlocks = listOf(SqlBlock("s1", "audit", sql = "CREATE FUNCTION audit()")),
    )

    private fun reading(notes: List<String> = emptyList()) = EditorState(diagram, importedName = "shop.erm", importWarnings = notes).apply {
        readOnly = true
        clipboard = MemoryClipboard()
    }

    // the header of the table customer, which starts at the margin
    private val customer = Offset(60f, 30f)

    @Test
    fun `without a file it says how to open one`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        setContent { AppTheme { Surface { MainLayout(EditorState().apply { readOnly = true }) {} } } }
        onNodeWithText("Eine .erm2- oder .erm-Datei öffnen oder hierher ziehen.").assertExists()
    }

    @Test
    fun `a click shows details, dragging moves the view and not the table`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = reading(listOf("Trigger weggelassen"))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithTag("splitter-palette").assertDoesNotExist()
        onNodeWithTag("status-warnings").assertDoesNotExist()
        onNodeWithText("Import-Hinweise (1)").assertExists()
        onNodeWithText("• Trigger weggelassen").assertExists()

        onNodeWithTag("diagram").performMouseInput { click(customer) }
        waitForIdle()
        assertEquals(setOf("t1"), editor.selection)
        onNodeWithText("email").assertExists()

        // dragged by its header the view moves along: the table is under the mouse again where it was let go
        onNodeWithTag("diagram").performMouseInput { moveTo(customer); press(); moveBy(Offset(100f, 80f)); moveBy(Offset(200f, 120f)); release() }
        waitForIdle()
        assertEquals(diagram, editor.diagram)
        assertEquals(setOf("t1"), editor.selection)
        onNodeWithTag("diagram").performMouseInput { click(customer) }
        waitForIdle()
        assertEquals(emptySet(), editor.selection)
        onNodeWithTag("diagram").performMouseInput { click(customer + Offset(300f, 200f)) }
        waitForIdle()
        assertEquals(setOf("t1"), editor.selection)
    }

    @Test
    fun `no key, double click or right click changes anything`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = reading()
        editor.propertiesInDialogs = true // the details stay a panel all the same
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithTag("details").assertExists()
        onNodeWithTag("diagram").performMouseInput { doubleClick(customer) }
        waitForIdle()
        assertNull(editor.inlineEdit)
        assertNull(editor.dialog)
        onNodeWithTag("diagram").performMouseInput { click(customer, MouseButton.Secondary) }
        waitForIdle()
        onNodeWithText("Duplizieren").assertDoesNotExist()
        onNodeWithTag("diagram").performKeyInput { listOf(Key.T, Key.F2, Key.Enter, Key.DirectionRight, Key.Delete).forEach { pressKey(it) } }
        waitForIdle()
        assertEquals(Tool.SELECT, editor.tool)
        assertEquals(setOf("t1"), editor.selection)

        editor.copySelection()
        editor.paste()
        editor.duplicateSelection()
        editor.cutSelection()
        editor.edit { Diagram() }
        assertEquals(diagram, editor.diagram)
        assertFalse(editor.history.canUndo)
        assertEquals(setOf("t1"), editor.selection)
        onNodeWithTag("diagram").performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertEquals(emptySet(), editor.selection)
    }

    @Test
    fun `a category tab fits its content into the view, and the search leads to own SQL`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = reading()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.view(ViewCommand.FIT_ALL)
        waitForIdle()
        val all = editor.zoom
        assertTrue(all < 1f)
        onNodeWithText("Planning (1)").performClick()
        waitForIdle()
        assertEquals(1f, editor.zoom)
        onNodeWithText("Alle").performClick()
        waitForIdle()
        assertEquals(all, editor.zoom)

        // a hit outside the open category: the view goes to it and does not shrink to everything
        onNodeWithText("Planning (1)").performClick()
        waitForIdle()
        editor.openSearch()
        editor.search("email")
        waitForIdle()
        assertNull(editor.activeCategoryId)
        assertEquals(1f, editor.zoom)

        editor.search("audit")
        waitForIdle()
        onNodeWithText("CREATE FUNCTION audit()").assertExists()
    }

    @Test
    fun `editing goes on with the same document, view and selection`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = reading()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.view(ViewCommand.FIT_ALL)
        waitForIdle()
        val zoom = editor.zoom
        editor.selection = setOf("t1")
        editor.readOnly = false
        editor.focusCanvas()
        waitForIdle()
        onNodeWithTag("details").assertDoesNotExist()
        onNodeWithTag("splitter-palette").assertExists()
        assertEquals(zoom, editor.zoom)
        onNodeWithTag("diagram").performKeyInput { pressKey(Key.Delete) }
        waitForIdle()
        assertEquals(listOf("t2"), editor.diagram.tables.map { it.id })
        editor.undo()
        assertEquals(diagram, editor.diagram)
    }
}
