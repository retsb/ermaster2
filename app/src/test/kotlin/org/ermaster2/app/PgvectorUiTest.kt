package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Table
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** pgvector: an HNSW index with operator class and options in the panel, the extension in the SQL export. */
@OptIn(ExperimentalTestApi::class)
class PgvectorUiTest {

    private val dir = Files.createDirectories(Path.of("build/test-output"))

    private val table = Table(
        "t1", "document", Bounds(0, 0),
        columns = listOf(
            Column("c1", "id", "bigint", notNull = true, primaryKey = true),
            Column("c2", "content", "text", notNull = true),
            Column("c3", "embedding", "vector(1536)"),
        ),
        indexes = listOf(Index("i1", "document_embedding_idx", columns = listOf(IndexColumn("c3")))),
    )

    @Test
    fun `an HNSW index gets its operator class from the suggestions and options`() = runDesktopComposeUiTest(width = 1400, height = 900) {
        val editor = EditorState(Diagram(tables = listOf(table)))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t1")
        editor.expandedItemId = "i1"
        waitForIdle()

        onNodeWithText("btree ▾").performClick()
        onNodeWithText("hnsw").performClick()
        waitForIdle()
        assertEquals("hnsw", editor.diagram.table("t1")!!.indexes.single().method)
        // the model check tells what is missing, right at the index
        onNodeWithText("Spalte embedding: Methode hnsw braucht eine Operator-Klasse (vector_l2_ops, vector_ip_ops, vector_cosine_ops, vector_l1_ops)").assertExists()

        // the operator classes of hnsw for vector are suggested
        val opclass = onNodeWithTag("opclass-i1-0")
        opclass.performTextInput("cos")
        waitForIdle()
        onNodeWithTag("suggestions").assertExists()
        onNodeWithText("vector_cosine_ops").assertExists()
        onNodeWithTag("index-options-i1").performTextReplacement("m = 16, ef_construction = 64")
        opclass.performTextReplacement("")
        opclass.performTextInput("cos")
        waitForIdle()
        onNodeWithTag("suggestions").assertExists()
        // popups are separate roots: draw all layers on top of each other
        manualShot("pgvector-index") { layeredCapture() }
        opclass.performKeyInput { pressKey(Key.Enter) }
        waitForIdle()

        val index = editor.diagram.table("t1")!!.indexes.single()
        assertEquals("vector_cosine_ops", index.columns.single().operatorClass)
        assertEquals("m = 16, ef_construction = 64", index.options)
        assertTrue(editor.issues.none { it.isError }, editor.issues.toString())

        // out of range: reported at the index
        onNodeWithTag("index-options-i1").performTextReplacement("m = 200")
        waitForIdle()
        onNodeWithText("Option m: Wert von 2 bis 100").assertExists()
    }

    @Test
    fun `the SQL export creates the extension, switchable`() = runDesktopComposeUiTest(width = 1100, height = 760) {
        val diagram = Diagram(tables = listOf(table.copy(indexes = listOf(table.indexes.single().copy(
            method = "hnsw", columns = listOf(IndexColumn("c3", operatorClass = "vector_cosine_ops")), options = "m = 16, ef_construction = 64",
        )))))
        var options by mutableStateOf(DdlOptions())
        setContent { AppTheme { Surface { SqlExportPanel(diagram.copy(exportOptions = options), { options = it }, {}, {}, emptyList()) } } }
        onNodeWithText("Erweiterungen anlegen (pgvector)").assertExists()
        onNodeWithText("CREATE EXTENSION IF NOT EXISTS vector").assertExists()
        manualShot("sql-export-pgvector") { onRoot().captureToImage().toAwtImage() }
        onNodeWithText("Erweiterungen anlegen (pgvector)").performClick()
        waitForIdle()
        assertFalse(options.extensions)
    }

    @Test
    fun `extensions are listed in the overview, those tables use are named`() = runDesktopComposeUiTest(width = 1100, height = 640) {
        val booking = Table(
            "t1", "room_booking", Bounds(60, 60),
            columns = listOf(Column("c1", "id", "uuid", notNull = true, primaryKey = true), Column("c2", "room_id", "uuid", notNull = true), Column("c3", "period", "tstzrange", notNull = true)),
            rawConstraints = listOf("EXCLUDE USING gist (room_id WITH =, period WITH &&)"),
        )
        val editor = EditorState(Diagram(tables = listOf(booking)))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithText("Automatisch erkannt: btree_gist").assertExists()
        onNodeWithTag("extensions").performTextInput("postgis,")
        waitForIdle()
        assertEquals(listOf("postgis"), editor.diagram.extensions)
        onNodeWithTag("extensions").performTextInput(" pg_t")
        waitForIdle()
        onNodeWithText("postgis, pg_trgm").performClick()
        waitForIdle()
        assertEquals(listOf("postgis", "pg_trgm"), editor.diagram.extensions)
        manualShot("extensions") { onRoot().captureToImage().toAwtImage() }
        editor.undo()
        waitForIdle()
        assertEquals(emptyList(), editor.diagram.extensions)
        onNodeWithTag("extensions").assertTextContains("")
        // typed as in SQL
        onNodeWithTag("extensions").performTextInput("PostGIS, \"uuid-ossp\"")
        waitForIdle()
        assertEquals(listOf("postgis", "uuid-ossp"), editor.diagram.extensions)
        // a name with upper-case letters keeps them when another one is added
        editor.edit { it.copy(extensions = listOf("MyExt")) }
        waitForIdle()
        onNodeWithTag("extensions").performTextInput(", postgis")
        waitForIdle()
        assertEquals(listOf("MyExt", "postgis"), editor.diagram.extensions)
        // another database has no extensions
        editor.edit { it.copy(tables = emptyList()) }
        waitForIdle()
        onNodeWithTag("database-choice").performClick()
        onNodeWithText("MySQL").performClick()
        waitForIdle()
        assertEquals(emptyList(), editor.diagram.extensions)
        onNodeWithTag("extensions").assertDoesNotExist()
    }
}
