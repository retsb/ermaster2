package org.ermaster2.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.isRoot
import java.awt.image.BufferedImage
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Note
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
    fun `type completion offers used and built-in types`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { MaterialTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t2")
        waitForIdle()

        val type = onNodeWithTag("type-o3")
        type.performTextReplacement("")
        type.performTextInput("var")
        waitForIdle()
        onNodeWithTag("suggestions").assertExists()
        onNodeWithText("varchar(128)").assertExists()
        // the list is a popup, i.e. a second root: draw both layers on top of each other
        val layers = onAllNodes(isRoot()).fetchSemanticsNodes().indices.map { onAllNodes(isRoot())[it].captureToImage().toAwtImage() }
        val image = BufferedImage(layers[0].width, layers[0].height, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply { layers.forEach { drawImage(it, 0, 0, null) }; dispose() }
        ImageIO.write(image, "png", dir.resolve("type-completion.png").toFile())

        // ↓ moves to the second suggestion, Enter takes it over and closes the list
        type.performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.Enter) }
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
    fun `a foreign key without index is pointed out and fixed with one click`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { MaterialTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithText("Hinweise (2)").assertExists() // FK without index, unknown type "tmp"

        editor.selection = setOf("t2")
        waitForIdle()
        val hint = "⚠ orders(customer_id) → customer: kein Index auf den Fremdschlüsselspalten"
        onNodeWithText(hint).assertExists()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("fk-index-hint.png").toFile())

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
        setContent { MaterialTheme { Surface { MainLayout(editor) {} } } }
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
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("search.png").toFile())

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
        setContent { MaterialTheme { Surface { MainLayout(editor) {} } } }
        assertEquals(2, editor.errors.size)
        onNodeWithText("Hinweise (3)").assertExists()

        // a click on a hint selects the table and expands the column
        onNodeWithText("✖ Spalte customer.birthday: Typ fehlt").performClick()
        waitForIdle()
        assertEquals(setOf("t1"), editor.selection)
        assertEquals("c2", editor.focusedColumnId)
        onNodeWithText("✖ Spalte customer.Mail: ungültiger Typ „varchar(x)“").assertExists()
        onNodeWithText("⚠ Spalte customer.Mail: Name muss in SQL in Anführungszeichen stehen (Großbuchstaben, Sonderzeichen oder reserviertes Wort)").assertExists()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("model-check.png").toFile())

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
            MaterialTheme { Surface { SqlExportPanel(editor.diagram, org.ermaster2.postgres.DdlOptions(), {}, {}, {}, editor.issues, onShowIssue = { shown = it.columnId }) } }
        }
        onNodeWithText("1 Fehler – das SQL wird so nicht durchlaufen. Klick zeigt die Stelle.").assertExists()
        // the errors were confirmed when the export was started
        onNodeWithText("Speichern…").assertIsEnabled()
        onNodeWithText("• Spalte customer.id: Typ fehlt").performClick()
        assertEquals("c1", shown)
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("sql-export-errors.png").toFile())
    }

    @Test
    fun `the SQL export needs a saved model`() = runDesktopComposeUiTest(width = 1100, height = 700) {
        var unsaved by mutableStateOf(true)
        var savedModel = 0
        setContent {
            MaterialTheme { Surface { SqlExportPanel(editor().diagram, org.ermaster2.postgres.DdlOptions(), {}, {}, {}, unsaved = unsaved, onSaveModel = { savedModel++; unsaved = false }) } }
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
        setContent { MaterialTheme { Surface { MainLayout(editor) {} } } }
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
}
