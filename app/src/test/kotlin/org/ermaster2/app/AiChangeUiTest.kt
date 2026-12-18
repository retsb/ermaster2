package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.aiops.AiOpException
import org.ermaster2.aiops.ColumnSpec
import org.ermaster2.aiops.ModelOps
import org.ermaster2.model.Diagram
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class AiChangeUiTest {

    @AfterTest
    fun reset() {
        Texts.language = Language.GERMAN
    }

    private val id = ColumnSpec("id", "bigint", primaryKey = true, identity = "by_default")

    private val start: Diagram = ModelOps.addTable(
        Diagram(), "customer", listOf(id, ColumnSpec("name", "varchar(100)", notNull = true), ColumnSpec("email", "varchar(254)", unique = true)),
    ).diagram

    private fun EditorState.ai(change: (Diagram) -> org.ermaster2.aiops.OpResult) = applyAiChange { change(it).let { r -> r.diagram to r.message } }

    @Test
    fun `the calls of an AI form one highlighted undo step until kept, discarded or edited`() = runDesktopComposeUiTest(width = 1200, height = 640) {
        val editor = EditorState(start)
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }

        val report = editor.ai {
            ModelOps.addTable(it, "orders", listOf(id, ColumnSpec("ordered_at", "timestamptz", notNull = true, default = "now()"), ColumnSpec("total", "numeric(10,2)", notNull = true)))
        }
        assertEquals("Created table orders with 3 column(s).", report)
        editor.ai { ModelOps.addRelationship(it, "customer", "orders", onDelete = "CASCADE") }
        editor.ai { ModelOps.updateTable(it, "customer", comment = "Buyers of the shop") }
        waitForIdle()
        val change = assertNotNull(editor.externalChange)
        assertTrue(change.fromAi)
        val orders = editor.diagram.tables.single { it.name == "orders" }
        assertEquals(setOf(start.tables.single().id, orders.id, editor.diagram.relationships.single().id), change.diff.highlighted)
        onNodeWithTag("external-change").assertExists()
        val summary = "Änderung durch die KI: +1 Tabelle(n), 1 Tabelle(n) geändert, +1 Beziehung(en)"
        assertEquals(summary, editor.message)
        assertEquals(2, onAllNodesWithText(summary).fetchSemanticsNodes().size, "bar and status line")
        manualShot("ai-change") { onRoot().captureToImage().toAwtImage() }

        // a refused call changes nothing and keeps the round
        assertFailsWith<AiOpException> { editor.ai { ModelOps.addColumns(it, "nope", listOf(id)) } }
        assertNotNull(editor.externalChange)

        // discard: all three calls go at once
        onNodeWithText("Verwerfen").performClick()
        waitForIdle()
        assertNull(editor.externalChange)
        assertEquals(start, editor.diagram)
        assertEquals("Änderung der KI verworfen.", editor.message)

        // kept: one undo step for the round; editing by hand starts a new round for the next call
        editor.ai { ModelOps.addColumns(it, "customer", listOf(ColumnSpec("phone", "varchar(30)"))) }
        editor.ai { ModelOps.addColumns(it, "customer", listOf(ColumnSpec("city", "varchar(80)"))) }
        onNodeWithText("Behalten").performClick()
        waitForIdle()
        assertNull(editor.externalChange)
        editor.ai { ModelOps.dropColumns(it, "customer", listOf("email")) }
        assertEquals(listOf("id", "name", "phone", "city"), editor.diagram.tables.single().columns.map { it.name })
        editor.undo()
        assertEquals(listOf("id", "name", "email", "phone", "city"), editor.diagram.tables.single().columns.map { it.name })
        editor.undo()
        assertEquals(start, editor.diagram)
    }

    private val sample = McpSettings(enabled = true, port = McpServer.DEFAULT_PORT, token = "6f1d3c0b9a8e7d6c5b4a39281706f5e4d3c2b1a09f8e7d6c5b4a392817060504")

    @Test
    fun `MCP settings show the status and the setup for Claude Code`() = runDesktopComposeUiTest(width = 720, height = 760) {
        var settings by mutableStateOf(sample)
        val clipboard = MemoryClipboard()
        var renewed = false
        setContent {
            AppTheme {
                Surface {
                    McpPanel(settings, "http://127.0.0.1:${settings.port}/mcp", null, { settings = it }, { renewed = true }, clipboard, "/opt/ermaster2/bin/ermaster2", onClose = {})
                }
            }
        }
        onNodeWithTag("mcp-status").assertTextContains("Läuft: http://127.0.0.1:7413/mcp", substring = true)
        onNodeWithTag("mcp-command").assertTextContains(McpServer.claudeCodeCommand(7413, sample.token!!))
        onNodeWithTag("mcp-stdio-command").assertTextContains("claude mcp add ermaster2-files -- /opt/ermaster2/bin/ermaster2 --mcp-stdio")
        manualShot("mcp-dialog") { onRoot().captureToImage().toAwtImage() }
        onNodeWithTag("mcp-copy-stdio").performScrollTo().performClick()
        assertEquals("claude mcp add ermaster2-files -- /opt/ermaster2/bin/ermaster2 --mcp-stdio", clipboard.text)

        onNodeWithTag("mcp-copy-command").performClick()
        assertEquals(McpServer.claudeCodeCommand(7413, sample.token!!), clipboard.text)
        onNodeWithTag("mcp-renew").performClick()
        assertTrue(renewed)

        // a new port is applied on request only
        onNodeWithTag("mcp-port").performTextReplacement("80")
        onNodeWithText("Port zwischen 1024 und 65535").assertExists()
        onNodeWithTag("mcp-apply-port").assertDoesNotExist()
        onNodeWithTag("mcp-port").performTextReplacement("7414")
        onNodeWithTag("mcp-apply-port").performClick()
        waitForIdle()
        assertEquals(7414, settings.port)

        onNodeWithTag("mcp-enabled").performClick()
        waitForIdle()
        assertFalse(settings.enabled)
    }

    @Test
    fun `MCP status reports a port that is taken`() = runDesktopComposeUiTest(width = 720, height = 600) {
        Texts.language = Language.ENGLISH
        setContent { AppTheme { Surface { McpPanel(sample, null, "Address already in use", {}, {}, MemoryClipboard(), launcher = null, onClose = {}) } } }
        onNodeWithTag("mcp-status").assertTextContains("Start failed (port 7413 in use?): Address already in use")
    }

    @Test
    fun `without the installed launcher the dialog explains the stdio setup`() = runDesktopComposeUiTest(width = 720, height = 760) {
        setContent { AppTheme { Surface { McpPanel(sample.copy(enabled = false), null, null, {}, {}, MemoryClipboard(), launcher = null, onClose = {}) } } }
        onNodeWithTag("mcp-stdio-command").assertDoesNotExist()
        onNodeWithTag("mcp-stdio-missing").assertTextContains("Nur im installierten Programm verfügbar", substring = true)
        // a path with blanks (Windows user folders) is quoted
        assertEquals(
            "claude mcp add ermaster2-files -- \"C:\\Users\\Max Muster\\AppData\\Local\\ermaster2\\ermaster2.exe\" --mcp-stdio",
            McpServer.claudeCodeStdioCommand("C:\\Users\\Max Muster\\AppData\\Local\\ermaster2\\ermaster2.exe"),
        )
    }
}
