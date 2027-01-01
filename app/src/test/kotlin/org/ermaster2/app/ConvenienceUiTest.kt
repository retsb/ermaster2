package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Note
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Type completion, hints on foreign keys without index, search. */
@OptIn(ExperimentalTestApi::class)
class ConvenienceUiTest {

    private val dir = Files.createDirectories(Path.of("build/test-output"))

    private fun editor() = EditorState(
        Diagram(
            tables = listOf(
                Table(
                    "t1", "customer", Bounds(0, 0), comment = "Buyers",
                    columns = listOf(Column("c1", "id", "bigint", notNull = true, primaryKey = true), Column("c2", "name", "varchar(128)")),
                ),
                Table(
                    "t2", "orders", Bounds(380, 0),
                    columns = listOf(
                        Column("o1", "id", "bigint", notNull = true, primaryKey = true),
                        Column("o2", "customer_id", "bigint", notNull = true),
                        Column("o3", "note", "tmp"),
                    ),
                ),
                Table("t3", "invoice", Bounds(1500, 900), columns = listOf(Column("i1", "customer_ref", "bigint"))),
            ),
            relationships = listOf(Relationship("r1", parentTableId = "t1", childTableId = "t2", columns = listOf(ColumnPair("o2", "c1")))),
            notes = listOf(Note("n1", "Customers are private persons", Bounds(0, 200))),
        ),
    )

    @Test
    fun `the overview shows the first 100 hints of a large model`() = runDesktopComposeUiTest(width = 1200, height = 800) {
        val columns = listOf(Column("p", "id", "integer", primaryKey = true)) + (1..150).map { Column("c$it", "ref_$it", "integer") }
        val keys = (1..150).map { Relationship("r$it", null, "t", "t", listOf(ColumnPair("c$it", "p"))) }
        val editor = EditorState(Diagram(listOf(Table("t", "node", Bounds(0, 0), columns = columns)), keys))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithText("Hinweise (150)").assertExists()
        onNodeWithText("… und 50 weitere Hinweise").assertExists()
    }

    @Test
    fun `type completion offers used and built-in types`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t2")
        waitForIdle()

        val type = onNodeWithTag("type-o3")
        type.performTextReplacement("")
        type.performTextInput("var")
        waitForIdle()
        onNodeWithTag("suggestions").assertExists()
        onNodeWithText("varchar(128)").assertExists()
        // popups are separate roots: draw all layers on top of each other
        manualShot("type-completion") { layeredCapture() }

        // the type used already is marked, ↑ moves to the one before it, Enter takes it over and closes the list
        type.performKeyInput { pressKey(Key.DirectionUp); pressKey(Key.Enter) }
        waitForIdle()
        assertEquals("varchar", editor.diagram.table("t2")!!.column("o3")!!.type)
        onNodeWithTag("suggestions").assertDoesNotExist()

        // Esc closes the list without changing the input
        type.performTextReplacement("ti")
        waitForIdle()
        onNodeWithTag("suggestions").assertExists()
        type.performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        onNodeWithTag("suggestions").assertDoesNotExist()
        assertEquals("ti", editor.diagram.table("t2")!!.column("o3")!!.type)
    }

    @Test
    fun `in a low window the list of types does not cover its field`() = runDesktopComposeUiTest(width = 1400, height = 340) {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t2")
        waitForIdle()
        editor.edit { d -> DiagramEdits.updateColumn(d, "t2", "o3") { it.copy(type = "tstzmultirange") } }
        waitForIdle()
        onNodeWithTag("type-o3-open").performScrollTo().performClick()
        waitForIdle()
        val field = onNodeWithTag("type-o3").fetchSemanticsNode().boundsInWindow
        val list = onNodeWithTag("suggestions").fetchSemanticsNode().boundsInWindow
        assertTrue(field.top < 320 && 340 - field.bottom < 320, "the window leaves room for the whole list: $field")
        assertTrue(list.bottom <= field.top || list.top >= field.bottom, "$list covers $field")
        assertTrue(list.top >= 0 && list.bottom <= 340, "outside the window: $list")
        // the type it has is marked and scrolled into view
        onNode(hasText("tstzmultirange") and hasAnyAncestor(hasTestTag("suggestions"))).assertIsDisplayed()
    }

    @Test
    fun `the type field opens the list of all types`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t2")
        waitForIdle()
        fun type() = editor.diagram.table("t2")!!.column("o3")!!.type
        val type = onNodeWithTag("type-o3")
        val before = type()

        // ▾ shows everything, whatever the field holds, and scrolls; Esc leaves the type as it is
        onNodeWithTag("type-o3-open").performClick()
        waitForIdle()
        onNodeWithTag("suggestions").assertExists()
        onNodeWithText("tstzmultirange").assertExists()
        onNode(hasTestTag("scrollbar") and hasAnyAncestor(hasTestTag("suggestions"))).assertExists()
        manualShot("type-list") { layeredCapture() }
        type.performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        onNodeWithTag("suggestions").assertDoesNotExist()
        assertEquals(before, type())

        // typing filters the open list
        type.performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        onNodeWithTag("suggestions").assertExists()
        type.performTextReplacement("tstz")
        waitForIdle()
        onNodeWithText("tstzmultirange").assertExists()
        onNodeWithText("smallint").assertDoesNotExist()

        // an empty field shows everything, but Enter takes nothing over before something is chosen
        type.performTextReplacement("")
        waitForIdle()
        onNodeWithText("smallint").assertExists()
        type.performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        onNodeWithTag("suggestions").assertDoesNotExist()
        assertEquals("", type())

        onNodeWithTag("type-o3-open").performClick()
        waitForIdle()
        onNodeWithText("smallint").performScrollTo().performClick()
        waitForIdle()
        assertEquals("smallint", type())
        onNodeWithTag("suggestions").assertDoesNotExist()
    }

    @Test
    fun `a foreign key without index is pointed out and fixed with one click`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithText("Hinweise (2)").assertExists() // FK without index, unknown type "tmp"

        editor.selection = setOf("t2")
        waitForIdle()
        val hint = "orders(customer_id) → customer: kein Index auf den Fremdschlüsselspalten"
        onNodeWithText(hint).assertExists()
        manualShot("fk-index-hint") { onRoot().captureToImage().toAwtImage() }

        onNodeWithText("Index anlegen").performClick()
        waitForIdle()
        val index = editor.diagram.table("t2")!!.indexes.single()
        assertEquals("orders_customer_id_idx", index.name)
        assertEquals(index.id, editor.expandedItemId)
        onNodeWithText(hint).assertDoesNotExist()

        // one undo step removes the index and brings the hint back
        editor.undo()
        waitForIdle()
        onNodeWithText(hint).assertExists()
    }

    @Test
    fun `search jumps from hit to hit and closes with Esc`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.openSearch()
        waitForIdle()

        val field = onNodeWithTag("search-field")
        field.performTextInput("customer")
        waitForIdle()
        assertEquals(setOf("t1"), editor.selection)
        onNodeWithText("1 von 4: Tabelle customer").assertExists()

        field.performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(setOf("t2"), editor.selection)
        assertEquals("o2", editor.focusedColumnId)

        // the invoice table lies outside the visible area: the canvas scrolls to it
        field.performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(setOf("t3"), editor.selection)
        onNodeWithText("3 von 4: Spalte invoice.customer_ref").assertExists()
        manualShot("search") { onRoot().captureToImage().toAwtImage() }

        field.performKeyInput { pressKey(Key.Enter) }
        field.performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(setOf("t1"), editor.selection) // wraps around

        field.performTextReplacement("nothing like this")
        waitForIdle()
        onNodeWithText("Keine Treffer").assertExists()

        field.performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertNull(editor.searchQuery)
        onNodeWithTag("search").assertDoesNotExist()
    }

    @Test
    fun `invalid input is listed, marked and blocks the SQL export`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val broken = Diagram(
            tables = listOf(
                Table(
                    "t1", "customer", Bounds(0, 0),
                    columns = listOf(Column("c1", "id", "bigint", primaryKey = true), Column("c2", "birthday", ""), Column("c3", "Mail", "varchar(x)")),
                ),
            ),
        )
        val editor = EditorState(broken)
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        assertEquals(2, editor.errors.size)
        onNodeWithText("Hinweise (3)").assertExists()

        // a click on a hint selects the table and expands the column
        onNodeWithText("Spalte customer.birthday: Typ fehlt").performClick()
        waitForIdle()
        assertEquals(setOf("t1"), editor.selection)
        assertEquals("c2", editor.focusedColumnId)
        onNodeWithTag("element-hints").performClick() // three hints: folded
        onNodeWithText("Spalte customer.Mail: ungültiger Typ „varchar(x)“").assertExists()
        onNodeWithText("Spalte customer.Mail: Name muss in SQL in Anführungszeichen stehen (Großbuchstaben, Sonderzeichen oder reserviertes Wort)").assertExists()
        manualShot("model-check") { onRoot().captureToImage().toAwtImage() }

        // fixing the type removes the error
        onNodeWithTag("type-c2").performTextInput("date")
        waitForIdle()
        assertEquals("date", editor.diagram.table("t1")!!.column("c2")!!.type)
        assertEquals(1, editor.errors.size, editor.errors.toString())
    }

    @Test
    fun `the SQL export lists errors`() = runDesktopComposeUiTest(width = 1100, height = 700) {
        val editor = EditorState(Diagram(tables = listOf(Table("t1", "customer", Bounds(0, 0), columns = listOf(Column("c1", "id", ""))))))
        var shown: String? = null
        setContent {
            AppTheme { Surface { SqlExportPanel(editor.diagram, {}, {}, {}, editor.issues, onShowIssue = { shown = it.columnId }) } }
        }
        onNodeWithText("1 Fehler – das SQL wird so nicht durchlaufen. Klick zeigt die Stelle.").assertExists()
        // the errors were confirmed when the export was started
        onNodeWithText("Speichern…").assertIsEnabled()
        onNodeWithText("• Spalte customer.id: Typ fehlt").performClick()
        assertEquals("c1", shown)
        manualShot("sql-export-errors") { onRoot().captureToImage().toAwtImage() }
    }

    @Test
    fun `the SQL export needs a saved model`() = runDesktopComposeUiTest(width = 1100, height = 700) {
        var unsaved by mutableStateOf(true)
        var savedModel = 0
        setContent {
            AppTheme { Surface { SqlExportPanel(editor().diagram, {}, {}, {}, unsaved = unsaved, onSaveModel = { savedModel++; unsaved = false }) } }
        }
        onNodeWithText("Das Modell hat ungespeicherte Änderungen. Vor dem Exportieren speichern.").assertExists()
        onNodeWithText("Speichern…").assertIsNotEnabled()
        onNodeWithText("Modell speichern").performClick()
        waitForIdle()
        assertEquals(1, savedModel)
        onNodeWithText("Speichern…").assertIsEnabled()
        onNodeWithText("In die Zwischenablage kopieren").assertIsEnabled()
    }

    @Test
    fun `typing replaces generated names`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = EditorState(Diagram(tables = listOf(Table("t1", "table1", Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint"))))))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t1")
        waitForIdle()

        // "+ Spalte" focuses the name of the new column with "column1" marked
        onNodeWithText("+ Spalte").performClick()
        waitForIdle()
        val column = editor.diagram.table("t1")!!.columns.last()
        assertEquals("column1", column.name)
        onNodeWithTag("name-${column.id}").performTextInput("email")
        waitForIdle()
        assertEquals("email", editor.diagram.table("t1")!!.column(column.id)!!.name)

        // a click into a field with a generated name marks it as well
        onNodeWithText("table1").performClick()
        waitForIdle()
        onNodeWithText("table1").performTextInput("customer")
        waitForIdle()
        assertEquals("customer", editor.diagram.table("t1")!!.name)

        // own names keep the caret where it was put (a second later: two quick clicks would be a double click)
        mainClock.advanceTimeBy(1000)
        onNodeWithText("customer").performClick()
        onNodeWithText("customer").performTextInput("s")
        waitForIdle()
        assertEquals("customers".length, editor.diagram.table("t1")!!.name.length, editor.diagram.table("t1")!!.name)
    }

    @Test
    fun `an option of the SQL export changes the model but does not hold up the export`() = runDesktopComposeUiTest(width = 1100, height = 700) {
        val editor = EditorState(editor().diagram, path = Path.of("shop.erm2"))
        var sql: String? = null
        setContent { AppTheme { Surface { SqlExportPanel(editor, onSaveModel = {}, onSave = { sql = it }, onClose = {}) } } }
        onNodeWithText("Tabellen vorher löschen").performClick()
        waitForIdle()
        assertEquals(true to true, editor.diagram.exportOptions.dropTables to editor.dirty)
        onNodeWithText("Speichern…").assertIsEnabled().performClick()
        assertEquals(true, "DROP TABLE" in sql!!)
        // another change does
        editor.edit { d -> d.copy(tables = d.tables.map { it.copy(comment = "changed") }) }
        waitForIdle()
        onNodeWithText("Speichern…").assertIsNotEnabled()
        editor.undo()
        editor.undo()
        waitForIdle()
        assertEquals(false to false, editor.diagram.exportOptions.dropTables to editor.dirty)
    }
}
