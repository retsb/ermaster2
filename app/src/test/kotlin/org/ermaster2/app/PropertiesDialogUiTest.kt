package org.ermaster2.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import org.ermaster2.aiops.AiOpException
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.edit.CategoryEdits
import org.ermaster2.edit.SqlBlockEdits
import org.ermaster2.model.Bounds
import org.ermaster2.model.Category
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Note
import org.ermaster2.model.Policy
import org.ermaster2.model.Relationship
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Properties in dialogs instead of the side panel (#184). */
@OptIn(ExperimentalTestApi::class)
class PropertiesDialogUiTest {

    private val customer = Table("t2", "customer", Bounds(420, 60), columns = listOf(Column("d1", "id", "bigint", notNull = true, primaryKey = true)))
    private val orders = Table(
        "t1", "orders", Bounds(60, 60), comment = "One order of a customer",
        columns = listOf(
            Column("c1", "id", "bigint", notNull = true, primaryKey = true), Column("c2", "customer_id", "bigint", notNull = true),
            Column("c3", "status", "varchar(20)", notNull = true, default = ColumnDefault.Literal("open")), Column("c4", "number", "varchar(20)"),
        ),
        indexes = listOf(Index("i1", "orders_customer_idx", columns = listOf(IndexColumn("c2"))), Index("i2", "orders_status_idx", columns = listOf(IndexColumn("c3")))),
        uniqueConstraints = listOf(UniqueConstraint("u1", "orders_number_uq", listOf("c4"))),
        checkConstraints = listOf(CheckConstraint("k1", "orders_status_check", "status IN ('open', 'paid')")),
        rawConstraints = listOf("EXCLUDE USING gist (id WITH =)"),
        rowSecurity = RowSecurity(true, policies = listOf(Policy("p1", "own_orders", using = "customer_id = 1"))),
    )
    private val diagram = Diagram(
        listOf(orders, customer), notes = listOf(Note("n1", "A note", Bounds(60, 300, 120, 60))),
        relationships = listOf(Relationship("r1", null, "t2", "t1", listOf(ColumnPair("c2", "d1")))),
        sqlBlocks = listOf(SqlBlock("s1", "rights", sql = "GRANT SELECT ON orders TO app;")),
    )

    private fun editor(d: Diagram = diagram) = EditorState(d).apply { propertiesInDialogs = true }

    // the view begins 20 px beside the diagram, whose first table is at (60, 60): model minus 40 is the place on the screen

    /** The editor as the app shows it; the dialog lies above it instead of in a window of its own. */
    private fun ComposeUiTest.show(editor: EditorState) = setContent {
        AppTheme {
            Surface {
                Box(contentAlignment = Alignment.Center) {
                    MainLayout(editor) {}
                    editor.dialog?.let { key(it) { Surface(Modifier.size(920.dp, 630.dp), shadowElevation = 8.dp) { PropertiesDialogContent(editor) } } }
                }
            }
        }
    }

    private fun ComposeUiTest.doubleClickAt(x: Float, y: Float) {
        onNodeWithTag("diagram").performMouseInput {
            moveTo(Offset(x, y))
            press(MouseButton.Primary); release(MouseButton.Primary); advanceEventTime(80)
            press(MouseButton.Primary); release(MouseButton.Primary)
        }
        waitForIdle()
    }

    @Test
    fun `a double click opens the table on the column under the mouse, the free area the model`() = runDesktopComposeUiTest(1300, 760) {
        val editor = editor()
        show(editor)
        onNodeWithTag("panel-header").assertDoesNotExist()
        val column = sharedRenderer.layout(diagram).tables.getValue("t1").rect.let { it.left - 40f + 60f to it.top - 40f + 26f + 22f * 2.5f }
        doubleClickAt(column.first, column.second)
        assertEquals(setOf("t1"), editor.dialog?.targets)
        assertEquals("c3", editor.focusedColumnId)
        assertNull(editor.inlineEdit)
        onNodeWithTag("name-c3").assertIsFocused()
        manualShot("properties-dialog") { onNodeWithTag("properties-dialog").captureToImage().toAwtImage() }
        onNodeWithText("Abbrechen").performClick()
        waitForIdle()
        assertNull(editor.dialog)

        doubleClickAt(700f, 500f)
        assertEquals(emptySet(), editor.dialog?.targets)
        onNodeWithTag("default-schema").assertExists()
    }

    @Test
    fun `the icons below the columns move and delete the selected one`() = runDesktopComposeUiTest(1300, 760) {
        val editor = editor()
        show(editor)
        editor.openDialog(setOf("t1"))
        waitForIdle()
        fun columns() = editor.diagram.table("t1")!!.columns.map { it.id }
        val before = columns()
        listOf("Nach oben", "Nach unten", "Löschen").forEach { onNodeWithContentDescription(it).assertIsNotEnabled() }

        onNodeWithTag("name-${before[0]}").performClick()
        onNodeWithContentDescription("Nach oben").assertIsNotEnabled()
        onNodeWithContentDescription("Nach unten").performClick()
        waitForIdle()
        assertEquals(listOf(before[1], before[0]) + before.drop(2), columns())
        assertEquals(before[0], editor.focusedColumnId)

        onNodeWithContentDescription("Löschen").performClick()
        waitForIdle()
        assertEquals(before.drop(1), columns())
        onNodeWithContentDescription("Löschen").assertIsNotEnabled()
        onNodeWithTag("name-${before.last()}").performClick()
        onNodeWithContentDescription("Nach unten").assertIsNotEnabled()

        // moved and deleted in one dialog: one step
        onNodeWithText("OK").performClick()
        waitForIdle()
        assertEquals(before.drop(1), columns())
        editor.undo()
        assertEquals(before, columns())
    }

    @Test
    fun `switching to dialogs closes the name field on the canvas, so that a double click opens the dialog`() = runDesktopComposeUiTest(1300, 760) {
        val editor = EditorState(diagram)
        show(editor)
        doubleClickAt(80f, 33f)
        onNodeWithTag("inline-name").performTextReplacement("purchase")
        editor.propertiesInDialogs = true
        waitForIdle()
        onNodeWithTag("inline-name").assertDoesNotExist()
        assertEquals("purchase", editor.diagram.table("t1")?.name)
        doubleClickAt(80f, 33f)
        assertEquals(setOf("t1"), editor.dialog?.targets)
    }

    @Test
    fun `a frame drawn with the second click opens nothing`() = runDesktopComposeUiTest(1300, 760) {
        val editor = editor()
        show(editor)
        onNodeWithTag("diagram").performMouseInput {
            moveTo(Offset(700f, 500f))
            press(MouseButton.Primary); release(MouseButton.Primary); advanceEventTime(80)
            press(MouseButton.Primary); moveTo(Offset(760f, 560f)); release(MouseButton.Primary)
        }
        waitForIdle()
        assertNull(editor.dialog)
    }

    @Test
    fun `OK makes one step, Cancel none, and redo brings back what was cancelled`() = runDesktopComposeUiTest(1300, 760) {
        val editor = editor()
        show(editor)
        editor.openDialog(setOf("t1"))
        waitForIdle()
        onNodeWithTag("element-name").performTextReplacement("purchase")
        onNodeWithTag("name-c2").performTextReplacement("buyer_id")
        waitForIdle()
        onNodeWithText("OK").performClick()
        waitForIdle()
        fun names() = editor.diagram.table("t1")!!.let { it.name to it.column("c2")!!.name }
        assertEquals("purchase" to "buyer_id", names())
        editor.undo()
        assertEquals(diagram, editor.diagram)
        assertTrue(!editor.history.canUndo)

        editor.openDialog(setOf("t1"))
        waitForIdle()
        onNodeWithTag("element-name").performTextReplacement("other")
        waitForIdle()
        onNodeWithText("Abbrechen").performClick()
        waitForIdle()
        assertEquals(diagram, editor.diagram)
        assertEquals("Änderungen verworfen; Wiederholen (Strg+Y) holt sie zurück.", editor.message)
        editor.redo()
        assertEquals("other", names().first)

        // a dialog without changes leaves the history alone
        editor.undo()
        editor.openDialog(setOf("t1"))
        editor.acceptDialog()
        assertTrue(editor.history.canRedo && !editor.history.canUndo)
    }

    @Test
    fun `every tab lists its elements at the left and shows the selected one at the right`() = runDesktopComposeUiTest(1300, 760) {
        val editor = editor()
        show(editor)
        editor.openDialog(setOf("t1"))
        waitForIdle()
        fun table() = editor.diagram.table("t1")!!
        onNodeWithTag("tab-indexes").performClick()
        onNodeWithTag("item-i2").performClick()
        waitForIdle()
        manualShot("properties-dialog-indexes") { onNodeWithTag("properties-dialog").captureToImage().toAwtImage() }
        onNodeWithTag("index-options-i2").performScrollTo().performTextReplacement("fillfactor = 80")
        onNodeWithText("+ Index").performClick()
        waitForIdle()
        assertEquals("fillfactor = 80", table().indexes[1].options)
        assertEquals(3, table().indexes.size)
        assertEquals(table().indexes.last().id, editor.expandedItemId)

        onNodeWithTag("tab-constraints").performClick()
        onNodeWithText("orders_number_uq: UNIQUE (number)").assertExists()
        onNodeWithTag("item-k1").performClick()
        onNodeWithTag("item-raw0").performClick()
        waitForIdle()
        onNodeWithTag("free-text").performTextReplacement("CHECK (id > 0)")
        onNodeWithText("+ Freitext").performClick()
        waitForIdle()
        onNodeWithTag("free-text").performTextReplacement("CHECK (id > 1)")
        waitForIdle()
        assertEquals(listOf("CHECK (id > 0)", "CHECK (id > 1)"), table().rawConstraints)
        onNodeWithText("Constraint löschen").performScrollTo().performClick()
        waitForIdle()
        assertEquals(listOf("CHECK (id > 0)"), table().rawConstraints)

        onNodeWithTag("tab-policies").performClick()
        onNodeWithTag("policy-name").performTextReplacement("mine")
        onNodeWithTag("tab-general").performClick()
        onNodeWithText("Tabellenoptionen").assertExists()
        waitForIdle()
        assertEquals("mine", table().rowSecurity.policies.single().name)
        editor.acceptDialog()
        editor.undo()
        assertEquals(diagram, editor.diagram)
    }

    @Test
    fun `only PostgreSQL has a tab for policies`() = runDesktopComposeUiTest(1300, 760) {
        val editor = editor(Diagram(listOf(customer), database = Database.SQLITE))
        show(editor)
        editor.openDialog(setOf("t2"))
        waitForIdle()
        onNodeWithTag("tab-policies").assertDoesNotExist()
        onNodeWithTag("table-schema").assertDoesNotExist()
        onNodeWithTag("tab-general").performClick()
        onNodeWithTag("strict").assertExists()
    }

    @Test
    fun `everything else opens with the content of the panel, by Enter too`() = runDesktopComposeUiTest(1300, 760) {
        val view = Table("v1", "names", Bounds(60, 420), view = ViewDefinition("SELECT id FROM customer"))
        val editor = editor(diagram.copy(tables = diagram.tables + view))
        show(editor)
        fun open(id: String) {
            editor.selection = setOf(id)
            editor.focusCanvas()
            waitForIdle()
            onNodeWithTag("diagram").performKeyInput { pressKey(Key.Enter) }
            waitForIdle()
            assertEquals(setOf(id), editor.dialog?.targets)
        }
        open("v1")
        onNodeWithTag("view-sql").assertExists()
        editor.cancelDialog()
        open("n1")
        onNodeWithTag("panel-header").assertTextEquals("Notiz")
        editor.cancelDialog()
        // deleted in its own dialog: it closes, one step
        open("r1")
        onNodeWithText("Beziehung löschen").performScrollTo().performClick()
        waitForIdle()
        assertNull(editor.dialog)
        assertEquals(emptyList(), editor.diagram.relationships)
        editor.undo()
        assertEquals(1, editor.diagram.relationships.size)
        // several elements: what they have in common
        editor.openDialog(setOf("t1", "t2"))
        waitForIdle()
        onNodeWithTag("panel-header").assertTextEquals("2 Elemente markiert")
    }

    @Test
    fun `the dialog of the model has own SQL and hints in tabs, a hint leads to its element`() = runDesktopComposeUiTest(1300, 760) {
        val editor = editor(diagram.copy(tables = listOf(orders.copy(columns = orders.columns.map { if (it.id == "c4") it.copy(name = "") else it }), customer)))
        show(editor)
        editor.openDialog(emptySet())
        waitForIdle()
        onNodeWithTag("tab-sql").performClick()
        onNodeWithTag("sql-block-text").performTextReplacement("GRANT ALL ON orders TO app;")
        onNodeWithTag("add-sql-block").assertDoesNotExist() // the one of the panel
        onNodeWithText("+ Eigenes SQL").performClick()
        waitForIdle()
        onNodeWithTag("sql-block-name").assertIsFocused()
        onNodeWithTag("sql-block-name").performTextReplacement("later")
        waitForIdle()
        val added = editor.diagram.sqlBlocks.last()
        assertEquals("later", added.name)
        // a hint about own SQL stays in this dialog
        onNodeWithTag("tab-hints").performClick()
        waitForIdle()
        val dialog = editor.dialog
        editor.showIssue(editor.issues.first { it.elementId == added.id })
        waitForIdle()
        assertTrue(editor.dialog === dialog)
        onNodeWithTag("sql-block-name").assertTextContains("later")
        onNodeWithText("SQL-Block löschen").performScrollTo().performClick()
        waitForIdle()
        assertEquals(1, editor.diagram.sqlBlocks.size)
        // the click on another finding ends this dialog, its changes stay, and opens the one of the table
        editor.showIssue(editor.issues.first { it.columnId == "c4" })
        waitForIdle()
        assertEquals(setOf("t1"), editor.dialog?.targets)
        onNodeWithTag("name-c4").assertIsFocused()
        editor.cancelDialog()
        assertEquals("GRANT ALL ON orders TO app;", editor.diagram.sqlBlocks.single().sql)
        editor.undo()
        assertEquals("GRANT SELECT ON orders TO app;", editor.diagram.sqlBlocks.single().sql)
        // the number in the status bar opens the hints at once
        editor.showHints()
        waitForIdle()
        onNodeWithTag("tab-hints").assertIsSelected()
        editor.cancelDialog()
        waitForIdle()
        editor.openDialog(emptySet())
        waitForIdle()
        onNodeWithTag("tab-general").assertIsSelected()
    }

    @Test
    fun `a view has its query, columns and general properties in tabs`() = runDesktopComposeUiTest(1300, 760) {
        val view = Table("v1", "names", Bounds(60, 420), columns = listOf(Column("e1", "id", "bigint")), view = ViewDefinition("SELECT id FROM customer"))
        val editor = editor(diagram.copy(tables = diagram.tables + view))
        show(editor)
        editor.openDialog(setOf("v1"))
        waitForIdle()
        onNodeWithTag("view-sql").performTextReplacement("SELECT id, id AS again\nFROM customer")
        waitForIdle()
        manualShot("properties-dialog-view") { onNodeWithTag("properties-dialog").captureToImage().toAwtImage() }
        assertEquals(listOf("id", "again"), editor.diagram.table("v1")!!.columns.map { it.name })
        onNodeWithTag("tab-columns").performClick()
        onNodeWithTag("view-column-comment-1").performTextReplacement("twice")
        onNodeWithTag("tab-general").performClick()
        onNodeWithTag("materialized").performClick()
        waitForIdle()
        editor.acceptDialog()
        val changed = editor.diagram.table("v1")!!
        assertTrue(changed.view!!.materialized)
        assertEquals("twice", changed.columns[1].comment)
        editor.undo()
        assertEquals("SELECT id FROM customer", editor.diagram.table("v1")!!.view!!.sql)
        // a column of the view leads to the columns
        editor.openDialog(setOf("v1"), "e1")
        waitForIdle()
        onNodeWithTag("tab-columns").assertIsSelected()
        assertNull(editor.focusColumnName)
    }

    @Test
    fun `the search bar opens the hit, own SQL in the dialog of the model`() = runDesktopComposeUiTest(1300, 760) {
        val editor = editor()
        show(editor)
        editor.openSearch()
        waitForIdle()
        onNodeWithTag("search-field").performTextReplacement("rights")
        waitForIdle()
        onNodeWithText("Eigenschaften…").performClick()
        waitForIdle()
        assertEquals(emptySet(), editor.dialog?.targets)
        onNodeWithTag("tab-sql").assertIsSelected()
        onNodeWithTag("sql-block-name").assertTextContains("rights")
        assertEquals(emptySet(), editor.selection)
    }

    @Test
    fun `an AI waits for the dialog, a changed file closes it`() {
        val editor = editor()
        editor.openDialog(setOf("t1"))
        editor.edit { d -> d.copy(tables = d.tables.map { if (it.id == "t1") it.copy(name = "mine") else it }) }
        val before = editor.diagram
        assertTrue("dialog" in assertFailsWith<AiOpException> { editor.applyAiChange { it.copy(tables = emptyList()) to "" } }.message!!)
        assertEquals(before, editor.diagram)
        editor.onFileChanged(diagram.copy(notes = emptyList()))
        assertNull(editor.dialog)
        assertEquals(emptyList(), editor.diagram.notes)
        editor.undo()
        assertEquals("mine", editor.diagram.table("t1")!!.name)
        editor.undo()
        assertEquals(diagram, editor.diagram)
        editor.applyAiChange { it.copy(notes = emptyList()) to "" }
        // Cancel keeps the highlighted change of the AI and the choice to discard it
        editor.openDialog(setOf("t1"))
        editor.edit { d -> d.copy(tables = d.tables.map { it.copy(comment = "x") }) }
        editor.cancelDialog()
        assertNotNull(editor.externalChange)
        editor.discardExternalChange()
        assertEquals(diagram, editor.diagram)
    }

    @Test
    fun `the context menu offers properties and renaming`() = runDesktopComposeUiTest(1300, 760) {
        val editor = editor()
        show(editor)
        val rect = sharedRenderer.layout(diagram).tables.getValue("t2").rect
        onNodeWithTag("diagram").performMouseInput { moveTo(Offset(rect.left - 40f + 30f, rect.top - 40f + 10f)); press(MouseButton.Secondary); release(MouseButton.Secondary) }
        waitForIdle()
        onNodeWithText("Umbenennen").assertExists()
        onNodeWithText("Eigenschaften…").performClick()
        waitForIdle()
        assertEquals(setOf("t2"), editor.dialog?.targets)
        onRoot().assertExists()
    }

    @Test
    fun `a table taken out of the open category keeps its dialog, and Cancel brings it back`() {
        val editor = editor(diagram.copy(categories = listOf(Category("k9", "Sales", nodeIds = listOf("t1")))))
        val before = editor.diagram
        editor.showCategory("k9")
        editor.openDialog(setOf("t1"))
        editor.edit { CategoryEdits.setMembership(it, "k9", listOf("t1"), member = false) }
        assertEquals(setOf("t1"), editor.dialog?.targets)
        assertEquals(setOf("t1"), editor.selection)
        editor.cancelDialog()
        assertEquals(before, editor.diagram)
    }

    @Test
    fun `a hint in the table's own dialog leads into the field and stays cancellable`() = runDesktopComposeUiTest(1300, 760) {
        val editor = editor(diagram.copy(tables = listOf(orders.copy(columns = orders.columns.map { if (it.id == "c4") it.copy(name = "") else it }), customer)))
        val before = editor.diagram
        show(editor)
        editor.openDialog(setOf("t1"))
        waitForIdle()
        onNodeWithTag("element-name").performTextReplacement("purchase")
        onNodeWithTag("tab-general").performClick()
        editor.showIssue(editor.issues.first { it.columnId == "c4" })
        waitForIdle()
        onNodeWithTag("name-c4").assertIsFocused()
        editor.cancelDialog()
        assertEquals(before, editor.diagram)
    }

    @Test
    fun `Del leaves own SQL alone that only the search has selected`() {
        val editor = editor()
        editor.selection = setOf("s1")
        editor.deleteSelection()
        assertEquals(diagram, editor.diagram)
    }

    @Test
    fun `after a cancelled dialog all changes of the AI are still one step to discard`() {
        val editor = editor()
        editor.applyAiChange { it.copy(notes = emptyList()) to "" }
        editor.openDialog(setOf("t1"))
        editor.edit { d -> d.copy(tables = d.tables.map { it.copy(comment = "x") }) }
        editor.cancelDialog()
        editor.applyAiChange { it.copy(sqlBlocks = emptyList()) to "" }
        editor.discardExternalChange()
        assertEquals(diagram, editor.diagram)
    }

    @Test
    fun `the tables of a schema open in a dialog of their own`() = runDesktopComposeUiTest(1300, 760) {
        val editor = editor(diagram.copy(tables = diagram.tables.map { it.copy(schema = "sales") }))
        show(editor)
        editor.openDialog(emptySet())
        waitForIdle()
        onNodeWithTag("select-schema-sales").performScrollTo().performClick()
        waitForIdle()
        assertEquals(setOf("t1", "t2"), editor.dialog?.targets)
    }

    @Test
    fun `Enter opens the selected column, without a selection the model`() = runDesktopComposeUiTest(1300, 760) {
        val editor = editor()
        show(editor)
        editor.selection = setOf("t1")
        editor.focusedColumnId = "c3"
        editor.focusCanvas()
        waitForIdle()
        onNodeWithTag("diagram").performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        onNodeWithTag("name-c3").assertIsFocused()
        editor.cancelDialog()
        editor.selection = emptySet()
        waitForIdle()
        onNodeWithTag("diagram").performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(emptySet(), editor.dialog?.targets)
    }

    @Test
    fun `a trembling second click still opens, and many hints leave the tab its room`() = runDesktopComposeUiTest(1300, 760) {
        val many = orders.copy(columns = List(30) { Column("m$it", "", "text") }, indexes = emptyList(), uniqueConstraints = emptyList(), checkConstraints = emptyList())
        val editor = editor(Diagram(listOf(many)))
        show(editor)
        onNodeWithTag("diagram").performMouseInput {
            moveTo(Offset(700f, 100f))
            press(MouseButton.Primary); release(MouseButton.Primary); advanceEventTime(80)
            press(MouseButton.Primary); moveTo(Offset(701f, 101f)); release(MouseButton.Primary)
        }
        waitForIdle()
        assertEquals(emptySet(), editor.dialog?.targets)
        editor.openDialog(setOf("t1"))
        waitForIdle()
        onNodeWithTag("element-hints").performClick()
        waitForIdle()
        onNodeWithTag("name-m0").assertIsDisplayed()
        onNodeWithTag("tab-general").performClick()
        onNodeWithText("Tabelle löschen").performScrollTo().performClick()
        waitForIdle()
        assertNull(editor.dialog)
        assertEquals(emptyList(), editor.diagram.tables)
    }

    @Test
    fun `with the side panel selecting a schema does not scroll, and a finding asks for no focus of the canvas`() {
        val editor = EditorState(diagram.copy(tables = listOf(orders, customer.copy(name = ""))))
        editor.showElements(setOf("t1"))
        assertNull(editor.revealRequest)
        assertNull(editor.dialog)
        val requests = editor.canvasFocusRequests
        editor.showIssue(editor.issues.first { it.elementId == "t2" && it.columnId == null })
        // the name field on the canvas would lose the focus and close
        assertEquals("t2", editor.inlineEdit?.elementId)
        assertEquals(requests, editor.canvasFocusRequests)
    }

    @Test
    fun `the block shown first stays the shown one when it moves`() = runDesktopComposeUiTest(1300, 760) {
        val editor = editor(diagram.copy(sqlBlocks = listOf(SqlBlock("s1", "first", sql = "SELECT 1;"), SqlBlock("s2", "second", sql = "SELECT 2;"))))
        show(editor)
        editor.openDialog(emptySet())
        waitForIdle()
        onNodeWithTag("tab-sql").performClick()
        waitForIdle()
        onNodeWithTag("sql-block-down-first").performClick()
        waitForIdle()
        assertEquals(listOf("second", "first"), editor.diagram.sqlBlocks.map { it.name })
        onNodeWithTag("sql-block-name").assertTextContains("first")
        editor.edit { d -> SqlBlockEdits.update(d, "s1") { it.copy(position = SqlPosition.AT_END) } }
        waitForIdle()
        onNodeWithTag("sql-block-name").assertTextContains("first")
    }

    @Test
    fun `the search bar opens its hit, whatever is selected by now`() {
        val editor = editor()
        editor.search("rights")
        repeat(2) {
            editor.openMatch()
            assertEquals("s1", editor.expandedItemId)
            editor.cancelDialog()
        }
        editor.search("status")
        editor.selection = setOf("t2")
        editor.openMatch()
        assertEquals(setOf("t1"), editor.dialog?.targets)
        assertEquals("c3", editor.focusedColumnId)
        editor.cancelDialog()
        assertNull(editor.focusedColumnId)
    }

    @Test
    fun `a hint about the default schema leads into its field, one about a view's column to the columns`() = runDesktopComposeUiTest(1300, 760) {
        val view = Table("v1", "names", Bounds(60, 420), columns = listOf(Column("e1", "id", "bigint")), view = ViewDefinition("SELECT id FROM customer"))
        val editor = editor(diagram.copy(tables = diagram.tables + view, defaultSchema = "sales "))
        show(editor)
        editor.showHints()
        waitForIdle()
        editor.showIssue(editor.issues.first { it.elementId.isEmpty() })
        waitForIdle()
        onNodeWithTag("default-schema").assertIsFocused()
        editor.cancelDialog()
        editor.openDialog(setOf("v1"))
        waitForIdle()
        onNodeWithTag("tab-query").assertIsSelected()
        editor.showIssue(ModelCheck.Issue(ModelCheck.Severity.ERROR, "v1", "", columnId = "e1"))
        waitForIdle()
        onNodeWithTag("tab-columns").assertIsSelected()
    }

    @Test
    fun `the schema of several elements is changed in their dialog`() = runDesktopComposeUiTest(1300, 760) {
        val editor = editor()
        show(editor)
        editor.openDialog(setOf("t1", "t2"))
        waitForIdle()
        onNodeWithTag("common-schema").performTextReplacement("sales")
        waitForIdle()
        editor.acceptDialog()
        assertEquals(listOf<String?>("sales", "sales"), editor.diagram.tables.map { it.schema })
        editor.undo()
        assertEquals(diagram, editor.diagram)
    }

    @Test
    fun `SQL is colored while it is typed, and stays the text it is`() = runDesktopComposeUiTest(1300, 760) {
        val view = Table("v1", "names", Bounds(60, 420), view = ViewDefinition("select id"))
        val editor = editor(diagram.copy(tables = diagram.tables + view))
        show(editor)
        editor.openDialog(setOf("v1"))
        waitForIdle()
        fun sql() = editor.diagram.table("v1")!!.view!!.sql
        onNodeWithTag("view-sql").performClick()
        onNodeWithTag("view-sql").performTextInput(" from customer")
        waitForIdle()
        assertEquals("select id from customer", sql())
        // in the middle: the cursor stands where it is seen
        onNodeWithTag("view-sql").performTextInputSelection(TextRange(6, 9))
        onNodeWithTag("view-sql").performTextInput(" 'x',")
        waitForIdle()
        assertEquals("select 'x', from customer", sql())
        // the text field's own undo, on macOS with Cmd
        val command = if (System.getProperty("os.name").startsWith("Mac")) Key.MetaLeft else Key.CtrlLeft
        onNodeWithTag("view-sql").performKeyInput { withKeyDown(command) { pressKey(Key.Z) } }
        waitForIdle()
        assertEquals("select id from customer", sql())
        // the color of the keywords is on the screen
        val image = onNodeWithTag("view-sql").captureToImage().toAwtImage()
        val keyword = LightExtraColors.sqlKeyword.toArgb()
        assertTrue((0 until image.height).any { y -> (0 until image.width).any { x -> image.getRGB(x, y) == keyword } })
    }

    @Test
    fun `own SQL with a function for the manual`() = runDesktopComposeUiTest(1300, 760) {
        val function = """
            CREATE FUNCTION open_orders(customer bigint)
            RETURNS SETOF orders LANGUAGE sql STABLE AS ${'$'}${'$'}
              -- only what is not paid yet
              SELECT * FROM orders
              WHERE customer_id = customer AND status = 'open';
            ${'$'}${'$'};
        """.trimIndent()
        val editor = editor(
            diagram.copy(
                sqlBlocks = listOf(
                    SqlBlock("s0", "order_state", SqlPosition.BEFORE_TABLES, "CREATE TYPE order_state AS ENUM ('open', 'paid');"),
                    SqlBlock("s1", "open_orders", SqlPosition.BEFORE_VIEWS, function), SqlBlock("s2", "rights", SqlPosition.AT_END, "GRANT SELECT ON orders TO PUBLIC;"),
                ),
            ),
        )
        show(editor)
        editor.openDialog(setOf("s1"))
        waitForIdle()
        onNodeWithTag("sql-block-text").assertTextContains(function)
        manualShot("properties-dialog-model") { onNodeWithTag("properties-dialog").captureToImage().toAwtImage() }
    }

    @Test
    fun `a constraint of two lines keeps its colors in the panel`() = runDesktopComposeUiTest(1300, 1400) {
        val editor = EditorState(diagram.copy(tables = listOf(orders.copy(rawConstraints = listOf("EXCLUDE USING gist\n(id WITH =)"), rowSecurity = RowSecurity()), customer)))
        show(editor)
        editor.selection = setOf("t1")
        waitForIdle()
        val field = onNodeWithText("EXCLUDE USING gist\n(id WITH =)").performScrollTo()
        assertTrue(field.fetchSemanticsNode().size.height > 30)
        val image = field.captureToImage().toAwtImage()
        assertTrue((0 until image.height).any { y -> (0 until image.width).any { x -> image.getRGB(x, y) == LightExtraColors.sqlKeyword.toArgb() } })
    }

    @Test
    fun `the policy fields show a scroll bar only when there is more than fits`() {
        val policy = Policy("p1", "own_rows", using = "tenant_id = 5 AND EXISTS (SELECT 1 FROM member WHERE name = 'x')", check = "tenant_id = 5")
        for ((height, more) in listOf(660 to false, 420 to true)) {
            runDesktopComposeUiTest(920, height) {
                val editor = EditorState(diagram.copy(tables = listOf(orders.copy(rowSecurity = RowSecurity(enabled = true, policies = listOf(policy))), customer)))
                editor.openDialog(setOf("t1"))
                setContent { AppTheme { Surface { PropertiesDialogContent(editor) } } }
                waitForIdle()
                onNodeWithTag("tab-policies").performClick()
                waitForIdle()
                File("build/test-output").mkdirs()
                ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File("build/test-output/dialog-policies-$height.png"))
                onAllNodesWithTag("scrollbar").assertCountEquals(if (more) 1 else 0)
            }
        }
    }
}
