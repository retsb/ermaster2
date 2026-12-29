package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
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
import org.ermaster2.model.Bounds
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The model's own SQL: the list in the overview, one block in the panel, the option of the export. */
@OptIn(ExperimentalTestApi::class)
class OwnSqlUiTest {

    private val ticket = Table(
        "t1", "ticket", Bounds(60, 60),
        columns = listOf(Column("c1", "id", "bigint", notNull = true, primaryKey = true), Column("c2", "state", "ticket_state", notNull = true), Column("c3", "updated_at", "timestamptz")),
    )
    private val diagram = Diagram(
        tables = listOf(ticket),
        sqlBlocks = listOf(
            SqlBlock("s1", "ticket_state", SqlPosition.BEFORE_TABLES, "CREATE TYPE ticket_state AS ENUM ('open', 'done');"),
            SqlBlock(
                "s2", "touch", SqlPosition.BEFORE_TABLES,
                "CREATE FUNCTION touch() RETURNS trigger\nLANGUAGE plpgsql AS $$\nBEGIN\n  NEW.updated_at := now();\n  RETURN NEW;\nEND $$;",
            ),
            SqlBlock("s3", "ticket_touch", SqlPosition.AT_END, "CREATE TRIGGER ticket_touch BEFORE UPDATE ON ticket\n  FOR EACH ROW EXECUTE FUNCTION touch();"),
        ),
    )

    @Test
    fun `the overview lists the blocks, a click opens one, Esc leads back`() = runDesktopComposeUiTest(width = 1100, height = 760) {
        val editor = EditorState(diagram)
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        waitForIdle()
        manualShot("own-sql") { onRoot().captureToImage().toAwtImage() }

        onNodeWithTag("sql-block-up-ticket_state").assertIsNotEnabled()
        onNodeWithTag("sql-block-down-ticket_state").performScrollTo().performClick()
        waitForIdle()
        assertEquals(listOf("touch", "ticket_state", "ticket_touch"), editor.diagram.sqlBlocks.map { it.name })
        editor.undo()

        onNodeWithTag("sql-block-touch").performScrollTo().performClick()
        waitForIdle()
        assertEquals(setOf("s2"), editor.selection)
        manualShot("own-sql-block") { onRoot().captureToImage().toAwtImage() }
        onNodeWithTag("sql-block-text").performTextReplacement("CREATE FUNCTION touch() …")
        onNodeWithText("Vor den Tabellen ▾").performClick()
        onNodeWithText("Vor den Views").performClick()
        waitForIdle()
        assertEquals(SqlBlock("s2", "touch", SqlPosition.BEFORE_VIEWS, "CREATE FUNCTION touch() …"), editor.diagram.sqlBlocks.single { it.id == "s2" })
        onNodeWithTag("sql-block-name").performClick()
        onNodeWithTag("sql-block-name").performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertEquals(emptySet(), editor.selection)
        onNodeWithTag("sql-block-touch").assertExists()
    }

    @Test
    fun `a trigger whose table was renamed is reported in the block`() = runDesktopComposeUiTest(width = 1100, height = 760) {
        val editor = EditorState(diagram)
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        assertEquals(emptyList(), editor.issues.map { it.message })
        editor.edit { d -> d.copy(tables = d.tables.map { it.copy(name = "request") }) }
        editor.showIssue(editor.issues.single())
        waitForIdle()
        assertEquals(setOf("s3"), editor.selection)
        onNodeWithText("Eigenes SQL „ticket_touch“: Tabelle „ticket“ gibt es im Modell nicht").assertExists()
        manualShot("own-sql-check") { onRoot().captureToImage().toAwtImage() }
    }

    @Test
    fun `a new block is open at once and can be deleted`() = runDesktopComposeUiTest(width = 1100, height = 760) {
        val editor = EditorState(Diagram(tables = listOf(ticket)))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithTag("add-sql-block").performScrollTo().performClick()
        waitForIdle()
        // typing names it right away
        onNodeWithTag("sql-block-name").assertIsFocused()
        onNodeWithTag("sql-block-name").performTextInput("grants")
        onNodeWithTag("sql-block-name").performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals("grants", editor.diagram.sqlBlocks.single().name)
        assertTrue(editor.issues.any { it.message == "Eigenes SQL „grants“ ist leer, wird beim Export übersprungen" })
        onNodeWithText("SQL-Block löschen").performScrollTo().performClick()
        waitForIdle()
        assertEquals(emptyList(), editor.diagram.sqlBlocks)
    }

    @Test
    fun `the search finds a block, also while a category is open`() = runDesktopComposeUiTest(width = 1100, height = 760) {
        val editor = EditorState(diagram.copy(categories = listOf(Category("k1", "Support", listOf("t1")))))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.showCategory("k1")
        editor.search("plpgsql")
        waitForIdle()
        assertEquals(setOf("s2"), editor.selection)
        onNodeWithTag("sql-block-text").assertExists()
        // Esc on the canvas leads to the overview, not to the category
        editor.closeSearch()
        waitForIdle()
        onRoot().performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        onNodeWithTag("sql-block-touch").assertExists()
    }

    @Test
    fun `the export offers the option only when there is own SQL`() = runDesktopComposeUiTest(width = 1100, height = 760) {
        var shown by mutableStateOf(diagram.copy(sqlBlocks = emptyList()))
        var options by mutableStateOf(DdlOptions())
        setContent { AppTheme { Surface { SqlExportPanel(shown.copy(exportOptions = options), { options = it }, {}, {}, emptyList()) } } }
        onNodeWithText("Eigenes SQL").assertDoesNotExist()
        shown = diagram
        waitForIdle()
        onNodeWithText("Eigenes SQL").performClick()
        waitForIdle()
        assertFalse(options.ownSql)
    }
}
