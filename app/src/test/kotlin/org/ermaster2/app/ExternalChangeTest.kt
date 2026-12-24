package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.format.NativeFormat
import org.ermaster2.format.read
import org.ermaster2.format.write
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ExternalChangeTest {

    private val project = Table("t1", "project", Bounds(0, 0), columns = listOf(Column("p1", "id", "bigint", primaryKey = true, notNull = true)))
    private val start = Diagram(tables = listOf(project))

    /** What an AI might write: a new table without position and a relationship, one dangling reference. */
    private val changed = Diagram(
        tables = listOf(
            project.copy(comment = "Projekte"),
            Table("t2", "task", Bounds(260, 120), columns = listOf(Column("k1", "id", "bigint", primaryKey = true), Column("k2", "project_id", "bigint"))),
        ),
        relationships = listOf(
            Relationship("r1", parentTableId = "t1", childTableId = "t2", columns = listOf(ColumnPair("k2", "p1"))),
            Relationship("r2", parentTableId = "t1", childTableId = "missing", columns = emptyList()),
        ),
    )

    @Test
    fun `external change is one highlighted undo step, keep or discard`(@TempDir dir: Path) = runDesktopComposeUiTest(width = 1400, height = 800) {
        val file = dir.resolve("model.erm2")
        NativeFormat.write(start, file)
        val editor = EditorState(NativeFormat.read(file), path = file)
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }

        // the app's own saving is no external change
        editor.onFileChanged(start)
        assertNull(editor.externalChange)

        editor.onFileChanged(changed)
        waitForIdle()
        val change = assertNotNull(editor.externalChange)
        assertEquals(setOf("t1", "t2", "r1"), change.diff.highlighted)
        assertEquals(listOf("t1", "t2"), editor.diagram.tables.map { it.id })
        assertEquals(listOf("r1"), editor.diagram.relationships.map { it.id }, "dangling relationship repaired away")
        assertTrue(change.problems.single().message.contains("fehlt"), change.problems.toString())
        assertTrue(editor.dirty, "repaired content differs from the file")
        onNodeWithTag("external-change").assertExists()
        val out = Files.createDirectories(Path.of("build/test-output"))
        manualShot("external-change") { onRoot().captureToImage().toAwtImage() }

        // discard: back to the state before, saving would overwrite the file
        onNodeWithText("Verwerfen").performMouseInput { click() }
        waitForIdle()
        onNodeWithTag("diagram").assertIsFocused()
        assertNull(editor.externalChange)
        assertEquals(start, editor.diagram)
        assertTrue(editor.dirty)
        onNodeWithTag("external-change").assertDoesNotExist()

        // a second change, kept; undo still goes back
        editor.onFileChanged(changed.copy(relationships = changed.relationships.take(1)))
        waitForIdle()
        onNodeWithText("Behalten").performMouseInput { click() }
        waitForIdle()
        onNodeWithTag("diagram").assertIsFocused()
        assertNull(editor.externalChange)
        assertFalse(editor.dirty, "file and editor agree")
        editor.undo()
        assertEquals(start, editor.diagram)
    }

    @Test
    fun `file watcher reports changes written by others, including atomic replace`(@TempDir dir: Path) {
        val file = dir.resolve("model.erm2")
        Files.writeString(file, "a")
        val seen = ArrayBlockingQueue<String>(10)
        FileWatcher(file) { seen.add(it) }.use {
            Thread.sleep(200)
            Files.writeString(file, "b")
            assertEquals("b", seen.poll(30, TimeUnit.SECONDS))
            NativeFormat.write(start, file) // temp file + atomic move
            assertEquals(NativeFormat.write(start), seen.poll(30, TimeUnit.SECONDS))
        }
    }

    @Test
    fun `a file that differs only in the default schema or the export options is taken over`(@TempDir dir: Path) {
        val editor = EditorState(start, path = dir.resolve("model.erm2"))
        val file = start.copy(defaultSchema = "sales", exportOptions = DdlOptions(dropTables = true))
        editor.onFileChanged(file)
        assertEquals(file, editor.diagram)
        assertFalse(editor.dirty)
        assertEquals("Standardschema geändert, Optionen des SQL-Exports geändert", assertNotNull(editor.externalChange).diff.summary)
        editor.discardExternalChange()
        assertEquals(start, editor.diagram)
    }

    @Test
    fun `changed export options mark the model as changed, but do not hold up the export`(@TempDir dir: Path) {
        val editor = EditorState(start, path = dir.resolve("model.erm2"))
        editor.edit { it.copy(exportOptions = DdlOptions(comments = false)) }
        assertTrue(editor.dirty)
        assertFalse(editor.unsavedContent)
        editor.edit { it.copy(defaultSchema = "sales") }
        assertTrue(editor.unsavedContent)
        editor.undo()
        assertFalse(editor.unsavedContent)
        editor.undo()
        assertFalse(editor.dirty)
        // an import that was never saved has to be saved first
        assertTrue(EditorState(start, importedName = "shop").unsavedContent)
    }
}
