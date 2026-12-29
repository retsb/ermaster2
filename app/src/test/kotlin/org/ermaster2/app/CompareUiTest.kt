package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.dialects.Dialects
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.format.NativeFormat
import org.ermaster2.format.write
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
import org.ermaster2.model.Language
import org.ermaster2.model.Policy
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.Texts
import org.ermaster2.model.ViewDefinition
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The open model compared with an older version of it: the list beside the canvas and the migration script. */
@OptIn(ExperimentalTestApi::class)
class CompareUiTest {

    private val old = Diagram(
        tables = listOf(
            Table(
                "t-customer", "customer", Bounds(40, 40),
                columns = listOf(
                    Column("c-id", "id", "bigint", notNull = true, primaryKey = true),
                    Column("c-mail", "mail", "varchar(80)"),
                    Column("c-fax", "fax", "varchar(40)"),
                ),
            ),
            Table(
                "t-orders", "orders", Bounds(40, 300),
                columns = listOf(
                    Column("o-id", "id", "bigint", notNull = true, primaryKey = true),
                    Column("o-customer", "customer_id", "bigint", notNull = true),
                ),
            ),
            Table("t-log", "import_log", Bounds(420, 300), columns = listOf(Column("l-id", "id", "bigint"))),
        ),
        relationships = listOf(Relationship("r-1", "orders_customer_fk", "t-customer", "t-orders", listOf(ColumnPair("o-customer", "c-id")))),
    )

    /** The older version edited on: column renamed, one removed, one added, an index and a check, a table less and one more. */
    private val new = DiagramEdits.delete(old, setOf("t-log")).let { d ->
        d.copy(
            tables = d.tables.map { t ->
                when (t.id) {
                    "t-customer" -> t.copy(
                        columns = listOf(t.columns[0], t.columns[1].copy(name = "email", type = "varchar(200)", notNull = true)),
                        indexes = listOf(Index("i-mail", "customer_email_ix", columns = listOf(IndexColumn("c-mail")))),
                    )
                    else -> t.copy(
                        columns = t.columns + Column("o-total", "total", "numeric(10,2)", notNull = true, default = ColumnDefault.Expression("0")),
                        checkConstraints = listOf(CheckConstraint("k-total", "total_positive", "total >= 0")),
                    )
                }
            } + Table("t-item", "order_item", Bounds(2600, 1800), columns = listOf(Column("p-id", "id", "bigint", notNull = true, primaryKey = true))),
            sqlBlocks = listOf(SqlBlock("b-1", "grants", SqlPosition.AT_END, "GRANT SELECT ON customer TO reader;")),
        )
    }

    private fun editor(diagram: Diagram = new, older: Diagram = old, repaired: Int = 0) =
        EditorState(diagram, path = Path.of("shop.erm2")).apply { comparison = OlderVersion(Path.of("shop-1.0.erm2"), older, repaired) }

    private fun ComposeUiTest.show(editor: EditorState, onShowScript: () -> Unit = {}) =
        setContent { AppTheme { Surface { MainLayout(editor, onShowScript = onShowScript) {} } } }

    private fun ComposeUiTest.line(text: String) = onNode(hasText(text) and hasAnyAncestor(hasTestTag("compare-list")))

    @Test
    fun `the list names the differences and leads to the elements`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        var script = 0
        show(editor) { script++ }
        onNodeWithText("Vergleich mit shop-1.0.erm2").assertExists()
        onNodeWithTag("compare-count").assertTextEquals("8 Unterschied(e)")

        line("Spalte email").performClick()
        waitForIdle()
        assertEquals(setOf("t-customer") to "c-mail", editor.selection to editor.focusedColumnId)
        // renamed and changed: each below the element
        onNode(hasText("Name: mail → email"), useUnmergedTree = true).assertExists()
        onNode(hasText("Typ: varchar(80) → varchar(200)"), useUnmergedTree = true).assertExists()
        onNode(hasText("NOT NULL: nein → ja"), useUnmergedTree = true).assertExists()
        manualShot("compare") { onRoot().captureToImage().toAwtImage() }

        line("Index customer_email_ix").performClick()
        waitForIdle()
        assertEquals(setOf("t-customer") to "i-mail", editor.selection to editor.expandedItemId)
        line("CHECK total_positive").performClick()
        waitForIdle()
        assertEquals(setOf("t-orders") to "k-total", editor.selection to editor.expandedItemId)
        // a removed column leads to its table, a removed table nowhere
        line("Spalte fax").performClick()
        waitForIdle()
        assertEquals(setOf("t-customer"), editor.selection)
        line("Tabelle import_log").assertHasNoClickAction()
        line("Tabelle order_item").assertHasClickAction()
        line("Eigenes SQL grants").performClick()
        waitForIdle()
        assertEquals(setOf("b-1"), editor.selection)

        onNodeWithText("Migrationsskript…").performClick()
        assertEquals(1, script)
    }

    @Test
    fun `the list follows the model, and another category opens for a difference outside`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor(new.copy(categories = listOf(Category("g1", "Orders", listOf("t-orders")))))
        show(editor)
        editor.showCategory("g1")
        line("Tabelle order_item").performClick()
        waitForIdle()
        assertEquals(null to setOf("t-item"), editor.activeCategoryId to editor.selection)
        editor.deleteSelection()
        waitForIdle()
        line("Tabelle order_item").assertDoesNotExist()
        onNodeWithTag("compare-count").assertTextEquals("7 Unterschied(e)")
        editor.undo()
        waitForIdle()
        line("Tabelle order_item").assertExists()

        onNode(hasContentDescription("Schließen") and hasAnyAncestor(hasTestTag("compare"))).performClick()
        waitForIdle()
        assertNull(editor.comparison)
        onNodeWithTag("compare").assertDoesNotExist()
    }

    @Test
    fun `with properties in dialogs a click selects, and only own SQL opens a dialog`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor().apply { propertiesInDialogs = true }
        show(editor)
        line("CHECK total_positive").performClick()
        waitForIdle()
        assertEquals(setOf("t-orders") to null, editor.selection to editor.dialog)
        line("Eigenes SQL grants").performClick()
        waitForIdle()
        assertEquals(emptySet<String>() to "b-1", editor.dialog!!.targets to editor.expandedItemId)
    }

    @Test
    fun `a click brings the part into view in the panel`() = runDesktopComposeUiTest(width = 1400, height = 600) {
        val many = (1..40).map { Column("m-$it", "value_$it", "text") }
        fun wide(d: Diagram, last: String) = d.copy(tables = d.tables.map { t -> if (t.id == "t-customer") t.copy(columns = t.columns + many + Column("m-last", "last", last)) else t })
        val editor = editor(wide(new, "text"), wide(old, "integer"))
        show(editor)
        line("Spalte last").performClick()
        waitForIdle()
        onNodeWithTag("name-m-last").assertIsDisplayed()
        line("Index customer_email_ix").performClick()
        waitForIdle()
        onNodeWithText("▾ customer_email_ix", substring = true).assertIsDisplayed()
        line("Spalte email").performClick()
        waitForIdle()
        onNodeWithTag("name-c-mail").assertIsDisplayed()
        // so does a hit of the search
        editor.openSearch()
        editor.search("value_40")
        waitForIdle()
        onNodeWithTag("name-m-40").assertIsDisplayed()
        assertNull(editor.scrollToPart)
    }

    @Test
    fun `a file for another database ends the comparison until it is taken back`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        show(editor)
        editor.onFileChanged(new.copy(database = Database.MYSQL, tables = new.tables.take(1), relationships = emptyList()))
        waitForIdle()
        onNodeWithTag("compare").assertDoesNotExist()
        editor.undo()
        waitForIdle()
        onNodeWithTag("compare-count").assertTextEquals("8 Unterschied(e)")
    }

    @Test
    fun `every kind of element has its text and leads somewhere`() = runDesktopComposeUiTest(width = 1400, height = 1000) {
        val long = "A long comment that says what the table is good for and who fills it"
        val before = old.copy(
            tables = old.tables.map { if (it.id == "t-orders") it.copy(comment = long) else it } +
                Table("v-1", "names", Bounds(420, 40), columns = listOf(Column("w-1", "id", "bigint")), view = ViewDefinition("SELECT id FROM customer")),
        )
        val after = before.copy(
            defaultSchema = "shop",
            tables = before.tables.map { t ->
                when (t.id) {
                    "t-orders" -> t.copy(comment = "$long, new", columns = t.columns.map { if (it.id == "o-customer") it.copy(unique = true) else it } + Column("o-date", "date", "date"))
                    "t-customer" -> t.copy(rowSecurity = RowSecurity(enabled = true, policies = listOf(Policy("p-1", "own", using = "true"))))
                    "v-1" -> t.copy(view = ViewDefinition("SELECT id FROM customer WHERE id > 0"), columns = t.columns.map { it.copy(comment = "Key") })
                    else -> t
                }
            },
            relationships = before.relationships.map { it.copy(onDelete = ReferentialAction.CASCADE) },
            extensions = listOf("citext"),
        )
        val editor = editor(after, before)
        show(editor)
        fun detail(text: String) = onNode(hasText(text), useUnmergedTree = true).assertExists()
        fun leads(text: String, selection: Set<String>, part: String? = null) {
            line(text).performClick()
            waitForIdle()
            assertEquals(selection to part, editor.selection to (editor.focusedColumnId ?: editor.expandedItemId), text)
        }
        detail("Typ: date") // although the column is called the same
        // the common beginning is left out
        detail("− …${long.takeLast(20)}")
        detail("+ …${long.takeLast(20)}, new")
        detail("Abfrage geändert")
        detail("ROW LEVEL SECURITY: nein → ja")
        detail("ON DELETE: ohne → CASCADE")
        leads("UNIQUE customer_id", setOf("t-orders"), "o-customer")
        leads("Policy own", setOf("t-customer"), "p-1")
        leads("View names", setOf("v-1"))
        line("Beziehung orders_customer_fk").performClick()
        waitForIdle()
        assertEquals(setOf("r-1"), editor.selection)
        line("Erweiterung citext").performClick()
        waitForIdle()
        assertEquals(emptySet(), editor.selection)
        editor.selection = setOf("t-orders")
        line("Modell").performClick()
        waitForIdle()
        assertEquals(emptySet(), editor.selection)
        Texts.language = Language.ENGLISH
        try {
            waitForIdle()
            line("Extension citext").assertExists()
        } finally {
            Texts.language = Language.GERMAN
        }
    }

    @Test
    fun `two imports are matched by name, which the panel says`() = runDesktopComposeUiTest(width = 800, height = 700) {
        fun table(id: String, name: String) = Table(id, name, Bounds(0, 0), columns = listOf(Column("c$id", "id", "bigint")))
        val editor = editor(Diagram(listOf(table("t1", "b"), table("t2", "a"))), Diagram(listOf(table("t1", "a"), table("t2", "b"))))
        show(editor)
        onNode(hasText("Importierte Tabellen und Spalten", substring = true)).assertExists()
        // the canvas keeps some room in a narrow window
        assertTrue(onNodeWithTag("diagram").fetchSemanticsNode().size.width > 100)
    }

    @Test
    fun `no differences and a repaired older file`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor(old, old, repaired = 2)
        show(editor)
        onNodeWithTag("compare-count").assertTextEquals("Keine Unterschiede am Schema")
        onNodeWithText("Die ältere Datei wurde beim Laden repariert: 2 Problem(e).").assertExists()
        onNodeWithText("Migrationsskript…").assertDoesNotExist()
    }

    @Test
    fun `every database has a script`() = runDesktopComposeUiTest(width = 1000, height = 700) {
        for (database in Database.entries) assertTrue("ALTER TABLE" in Dialects.migration(database).generate(old.copy(database = database), new.copy(database = database)), "$database")
        show(editor(new.copy(database = Database.SQLITE), old.copy(database = Database.SQLITE)))
        onNodeWithText("Migrationsskript…").assertExists()
    }

    @Test
    fun `the script can be read and saved`() = runDesktopComposeUiTest(width = 900, height = 720) {
        val editor = editor()
        var saved = ""
        setContent { AppTheme { Surface { MigrationPanel(editor, editor.comparison!!, { saved = it }, {}) } } }
        onNodeWithText("Das Skript enthält auch ungespeicherte Änderungen.").assertDoesNotExist()
        manualShot("migration") { onRoot().captureToImage().toAwtImage() }
        onNodeWithText("Speichern…").performClick()
        assertContains(saved, "RENAME COLUMN mail TO email")
        assertContains(saved, "CREATE TABLE order_item")
        editor.edit { d -> d.copy(tables = d.tables.map { if (it.id == "t-item") it.copy(name = "position") else it }) }
        waitForIdle()
        onNodeWithText("Das Skript enthält auch ungespeicherte Änderungen.").assertExists()
        onNodeWithText("Speichern…").performClick()
        assertContains(saved, "CREATE TABLE position")
    }

    @Test
    fun `tracked changes grow from the remembered state on, also across saving`(@TempDir dir: Path) = runDesktopComposeUiTest(width = 1400, height = 800) {
        val file = dir.resolve("shop.erm2")
        NativeFormat.write(old, file)
        val editor = open(file).apply { comparison = OlderVersion(null, diagram, since = LocalTime.of(9, 5)) }
        val tracked = editor.comparison!!
        show(editor)
        onNodeWithText("Änderungen seit 09:05").assertExists()
        assertFalse(tracked.wouldLose(editor.diagram))
        onNodeWithTag("compare-count").assertTextEquals("Keine Unterschiede am Schema")
        editor.edit { new }
        NativeFormat.write(editor.diagram, file)
        editor.markSaved(file)
        waitForIdle()
        onNodeWithTag("compare-count").assertTextEquals("8 Unterschied(e)")
        // asked before the start is lost, until the script is taken; a file can be read again
        assertTrue(tracked.wouldLose(editor.diagram))
        tracked.scriptTaken = editor.diagram
        assertFalse(tracked.wouldLose(editor.diagram))
        assertFalse(tracked.wouldLose(DiagramEdits.moveNodes(editor.diagram, setOf("t-orders"), 50, 0)))
        assertTrue(tracked.wouldLose(editor.diagram.copy(defaultSchema = "shop")))
        assertFalse(OlderVersion(file, old).wouldLose(editor.diagram))
    }

    @Test
    fun `reading an older version`(@TempDir dir: Path) {
        val file = dir.resolve("old.erm2")
        NativeFormat.write(old, file)
        assertEquals(old.tables.map { it.name }, OlderVersion.read(file, Database.POSTGRESQL).diagram.tables.map { it.name })
        val message = assertFailsWith<IllegalArgumentException> { OlderVersion.read(file, Database.MYSQL) }.message
        assertEquals("Die ältere Fassung ist für PostgreSQL, das offene Modell für MySQL. Vergleichen lassen sich nur Modelle für dieselbe Datenbank.", message)
        Files.writeString(file, "{")
        assertFailsWith<Exception> { OlderVersion.read(file, Database.POSTGRESQL) }
    }
}
