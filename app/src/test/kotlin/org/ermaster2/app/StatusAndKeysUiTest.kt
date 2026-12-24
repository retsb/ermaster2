package org.ermaster2.app

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import org.ermaster2.model.Bounds
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Note
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Status bar, tool keys, zoom by key, and the cursor in the name of new and double-clicked elements. */
@OptIn(ExperimentalTestApi::class)
class StatusAndKeysUiTest {

    private fun editor() = EditorState(
        Diagram(
            tables = listOf(
                Table("t1", "customer", Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint", primaryKey = true, notNull = true), Column("c2", "born", ""))),
                Table("t2", "orders", Bounds(300, 0), columns = listOf(Column("o1", "id", "bigint", primaryKey = true, notNull = true), Column("o2", "customer_id", "bigint"))),
            ),
            relationships = listOf(Relationship("r1", parentTableId = "t1", childTableId = "t2", columns = listOf(ColumnPair("o2", "c1")))),
            notes = listOf(Note("n1", "private persons", Bounds(0, 200))),
            categories = listOf(Category("g1", "Planning", listOf("t1"))),
        ),
    )

    private fun ComposeUiTest.show(editor: EditorState) {
        // the window hands its keys to zoomByKey
        setContent { AppTheme { Surface { Box(Modifier.onPreviewKeyEvent { zoomByKey(editor, it) }) { MainLayout(editor) {} } } } }
        waitForIdle()
    }

    @Test
    fun `the status bar counts errors and warnings, a click shows the hints`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        show(editor)
        editor.showCategory("g1")
        editor.selection = setOf("t1")
        waitForIdle()
        onNodeWithTag("status-errors").assertTextEquals("1") // the column without a type
        onNodeWithTag("status-warnings").assertTextEquals("1") // the foreign key without an index
        manualShot("status-bar") { onRoot().captureToImage().toAwtImage() }

        onNodeWithTag("status-errors").performClick()
        waitForIdle()
        assertEquals(emptySet(), editor.selection)
        assertEquals(null, editor.activeCategoryId)
        onNodeWithText("Hinweise (2)").assertIsDisplayed()
        assertEquals(false, editor.hintsRequested)

        editor.edit { it.copy(tables = emptyList(), relationships = emptyList()) }
        waitForIdle()
        onNodeWithTag("status-errors").assertDoesNotExist()
        onNodeWithTag("status-warnings").assertDoesNotExist()
    }

    @Test
    fun `the zoom is shown and changed in the status bar and by key`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        show(editor)
        onNodeWithTag("status-zoom").assertTextEquals("100 %")
        val canvas = onNodeWithTag("diagram")
        canvas.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Plus) } }
        waitForIdle()
        onNodeWithTag("status-zoom").assertTextEquals("125 %")
        canvas.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Minus); pressKey(Key.NumPadSubtract) } }
        waitForIdle()
        onNodeWithTag("status-zoom").assertTextEquals("80 %")

        onNodeWithTag("status-zoom").performClick()
        onNodeWithText("Originalgröße (100 %)").performClick()
        waitForIdle()
        onNodeWithTag("status-zoom").assertTextEquals("100 %")
    }

    @Test
    fun `every tool has a key of its own`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        assertEquals(Tool.entries.size, Tool.entries.map { it.key }.toSet().size)
        assertEquals("T", Tool.TABLE.keyLabel)
        val editor = editor()
        show(editor)
        // the canvas has the focus from the start
        val canvas = onNodeWithTag("diagram").assertIsFocused()
        for (tool in Tool.entries) {
            canvas.performKeyInput { pressKey(tool.key) }
            waitForIdle()
            assertEquals(tool, editor.tool)
        }
        // with Ctrl the letters keep their meaning
        editor.tool = Tool.SELECT
        canvas.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        waitForIdle()
        assertEquals(Tool.SELECT, editor.tool)
    }

    /** Clicks with the mouse, then presses keys wherever the focus is, as a user does. */
    private fun ComposeUiTest.keysWorkAfter(editor: EditorState, what: String, click: () -> Unit) {
        editor.tool = Tool.SELECT
        onNodeWithTag("diagram").requestFocus()
        waitForIdle()
        click()
        waitForIdle()
        fun press(key: Key) {
            onNode(isFocused()).performKeyInput { pressKey(key) }
            waitForIdle()
        }
        assertTrue(onAllNodes(hasTestTag("diagram") and isFocused()).fetchSemanticsNodes().isNotEmpty(), "canvas focused after: $what")
        press(Key.K)
        assertEquals(Tool.CATEGORY, editor.tool, "tool key after: $what")
        press(Key.Escape)
        assertEquals(Tool.SELECT, editor.tool, "Esc after: $what")
    }

    private fun SemanticsNodeInteraction.mouseClick() = performMouseInput { click() }

    @Test
    fun `the keys of the canvas work after a click on the palette, a tab or the status bar`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        show(editor)
        keysWorkAfter(editor, "palette") {
            onNodeWithText("Tabelle").mouseClick()
            waitForIdle()
            assertEquals(Tool.TABLE, editor.tool)
        }
        keysWorkAfter(editor, "category tab") { onNodeWithText("Planning (1)").mouseClick() }
        keysWorkAfter(editor, "tab of everything") { onNodeWithText("Alle").mouseClick() }
        keysWorkAfter(editor, "errors") { onNodeWithTag("status-errors").mouseClick() }
        keysWorkAfter(editor, "zoom") {
            onNodeWithTag("status-zoom").mouseClick()
            onNodeWithText("Originalgröße (100 %)").mouseClick()
        }
        keysWorkAfter(editor, "splitter") { onNodeWithTag("splitter-palette").mouseClick() }
    }

    @Test
    fun `the keys of the canvas work after a command of the panel, a check box keeps the focus`() = runDesktopComposeUiTest(width = 1400, height = 1000) {
        val editor = editor()
        show(editor)
        fun select(vararg ids: String) {
            editor.selection = ids.toSet()
            waitForIdle()
        }
        keysWorkAfter(editor, "hint without an index") { onNodeWithText("orders(customer_id)", substring = true).mouseClick() }
        assertEquals(emptySet(), editor.selection) // Esc
        select("t1", "t2")
        keysWorkAfter(editor, "align") { onNodeWithText("Links").mouseClick() }
        select("t1", "t2")
        keysWorkAfter(editor, "color") { onNodeWithTag("color-#dddddd").mouseClick() }
        select("r1")
        keysWorkAfter(editor, "line") { onNodeWithText("Rechtwinklig").mouseClick() }
        select("t1")
        onNodeWithTag("diagram").requestFocus()
        onAllNodes(isToggleable())[0].mouseClick()
        waitForIdle()
        onNodeWithTag("diagram").assertIsNotFocused()
        onNode(isFocused()).performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        onNodeWithTag("diagram").assertIsFocused()
        // buttons that disappear with their click
        keysWorkAfter(editor, "add an index") { onNodeWithText("+ Index").performScrollTo().mouseClick() }
        select("t1")
        assertEquals(1, editor.diagram.table("t1")!!.indexes.size)
        keysWorkAfter(editor, "delete the index") { onNodeWithText("Index löschen").performScrollTo().mouseClick() }
        assertEquals(0, editor.diagram.table("t1")!!.indexes.size)
        select("t1")
        editor.focusedColumnId = "c2"
        waitForIdle()
        keysWorkAfter(editor, "delete a column") { onNodeWithContentDescription("Löschen").performScrollTo().mouseClick() }
        assertEquals(1, editor.diagram.table("t1")!!.columns.size)
        select("n1")
        keysWorkAfter(editor, "delete") { onNodeWithText("Notiz löschen").performScrollTo().mouseClick() }
        assertEquals(0, editor.diagram.notes.size)
    }

    @Test
    fun `the arrows of the search bar leave the keyboard in its field, Del works after a tab`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        show(editor)
        editor.openSearch()
        editor.search("id")
        waitForIdle()
        onNodeWithContentDescription("Nächster Treffer").mouseClick()
        waitForIdle()
        assertEquals(1, editor.searchIndex)
        onNodeWithTag("search-field").assertIsFocused().performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertEquals(null, editor.searchQuery)

        editor.selection = setOf("t1")
        onNodeWithText("Planning (1)").mouseClick()
        waitForIdle()
        onNode(isFocused()).performKeyInput { pressKey(Key.Delete) }
        waitForIdle()
        assertEquals(listOf("t2"), editor.diagram.tables.map { it.id })
    }

    @Test
    fun `the tooltip of a tool names its key and goes when the mouse leaves`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        show(editor)
        val hint = "Auf die Zeichenfläche klicken, um eine Tabelle anzulegen (Taste T)"
        onNodeWithText("Tabelle").performMouseInput { moveTo(center) }
        mainClock.advanceTimeBy(1000)
        onNodeWithText(hint).assertExists()

        onNodeWithText("Tabelle").performMouseInput { press(); release() }
        onNodeWithTag("diagram").performMouseInput { moveTo(Offset(600f, 500f)) }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        onNodeWithText(hint).assertDoesNotExist()
        assertEquals(Tool.TABLE, editor.tool)
    }

    @Test
    fun `tables are created by key, click, name and Enter`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        show(editor)
        val canvas = onNodeWithTag("diagram")
        for ((name, x) in listOf("tools" to 100f, "notes" to 400f)) {
            canvas.performKeyInput { pressKey(Key.T) }
            canvas.performMouseInput { click(Offset(x, 500f)) }
            waitForIdle()
            // the letters of the name choose no tool
            onNodeWithTag("inline-name").assertIsFocused().performTextInput(name)
            waitForIdle()
            assertEquals(name, editor.diagram.tables.last().name)
            assertEquals(Tool.SELECT, editor.tool)
            onNodeWithTag("inline-name").performKeyInput { pressKey(Key.Enter) }
            waitForIdle()
            canvas.assertIsFocused()
        }
    }

    @Test
    fun `a new note is ready for its text, Esc leads back`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        show(editor)
        val canvas = onNodeWithTag("diagram")
        canvas.performKeyInput { pressKey(Key.N) }
        canvas.performMouseInput { click(Offset(400f, 500f)) }
        waitForIdle()
        onNodeWithTag("inline-name").assertIsFocused().performTextInput("Check this")
        onNodeWithTag("inline-name").performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertEquals("Check this", editor.diagram.notes.last().text)
        assertEquals(1, editor.selection.size)
        canvas.assertIsFocused()
    }

    @Test
    fun `Ctrl+Z in the field undoes the typing, then the new table, and the keys go on`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        show(editor)
        val canvas = onNodeWithTag("diagram")
        canvas.performKeyInput { pressKey(Key.T) }
        canvas.performMouseInput { click(Offset(500f, 400f)) }
        waitForIdle()
        val generated = editor.diagram.tables.last().name
        onNodeWithTag("inline-name").performTextInput("invoice")
        waitForIdle()
        fun undoByKey() {
            onNodeWithTag("inline-name").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
            waitForIdle()
        }
        undoByKey()
        assertEquals(generated, editor.diagram.tables.last().name)
        onNodeWithTag("inline-name").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Y) } }
        waitForIdle()
        assertEquals("invoice", editor.diagram.tables.last().name)
        undoByKey()
        undoByKey()
        assertEquals(2, editor.diagram.tables.size)
        onNodeWithTag("inline-name").assertDoesNotExist()
        canvas.assertIsFocused() // the field took the focus with it
    }

    @Test
    fun `the canvas gets the keyboard back when the element of the field is removed`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        show(editor)
        editor.editName("t1")
        waitForIdle()
        onNodeWithTag("inline-name").assertIsFocused()
        editor.edit { d -> d.copy(tables = d.tables.filter { it.id != "t1" }, relationships = emptyList(), categories = emptyList()) }
        waitForIdle()
        onNodeWithTag("inline-name").assertDoesNotExist()
        onNodeWithTag("diagram").assertIsFocused()
    }

    @Test
    fun `a hint about the name of a table opens its field`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = EditorState(Diagram(tables = listOf("t1", "t2").mapIndexed { i, id -> Table(id, "customer", Bounds(i * 300, 0), columns = listOf(Column("c$i", "id", "bigint", primaryKey = true, notNull = true))) }))
        show(editor)
        editor.showIssue(editor.issues.first { it.elementId == "t2" && it.isError })
        waitForIdle()
        assertEquals(setOf("t2"), editor.selection)
        onNodeWithTag("inline-name").assertIsFocused().assertTextEquals("customer")
    }

    @Test
    fun `a double click edits the name of what was clicked`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        show(editor)
        val canvas = onNodeWithTag("diagram")
        val origin = sharedRenderer.layout(editor.diagram).bounds!!
        fun at(x: Float, y: Float) = Offset(20f - origin.left + x, 20f - origin.top + y)

        canvas.performMouseInput { doubleClick(at(40f, 12f)) }
        waitForIdle()
        assertEquals(setOf("t1"), editor.selection)
        onNodeWithTag("inline-name").assertIsFocused()

        val row = sharedRenderer.layout(editor.diagram).tables.getValue("t1").rect
        canvas.performMouseInput { doubleClick(at(40f, row.height - 20f)) }
        waitForIdle()
        onNodeWithTag("inline-name").assertIsFocused().assertTextEquals("born")
        manualShot("inline-name") { layeredCapture() }

        canvas.performMouseInput { doubleClick(at(40f, 212f)) }
        waitForIdle()
        assertEquals(setOf("n1"), editor.selection)
        onNodeWithTag("inline-name").assertIsFocused()
        // nothing was changed on the way
        assertEquals(false, editor.history.canUndo)

        // a click elsewhere ends it, F2 begins it again
        canvas.performMouseInput { click(at(700f, 400f)) }
        waitForIdle()
        onNodeWithTag("inline-name").assertDoesNotExist()
        editor.selection = setOf("g1")
        canvas.performKeyInput { pressKey(Key.F2) }
        waitForIdle()
        onNodeWithTag("inline-name").performTextInput("Sales")
        waitForIdle()
        assertEquals("Sales", editor.diagram.categories.single().name)
        editor.undo()
        assertEquals("Planning", editor.diagram.categories.single().name)
    }
}
