package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Note
import org.ermaster2.model.Table
import org.ermaster2.model.ViewDefinition
import org.ermaster2.postgres.PostgresDdlGenerator
import org.ermaster2.postgres.DdlOptions
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Operation via the real UI (headless): mouse and keyboard input on the
 * canvas and in the properties panel. The canvas places the content with a 20 px margin
 * at the top left, so model coordinate (0, 0) is at (20, 20).
 */
@OptIn(ExperimentalTestApi::class)
class EditorUiTest {

    private fun editor() = EditorState(
        Diagram(
            tables = listOf(
                Table("t1", "project", Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint", notNull = true, primaryKey = true))),
                Table("t2", "task", Bounds(400, 0), columns = listOf(Column("c2", "id", "bigint", notNull = true, primaryKey = true))),
            ),
        ),
    )

    private fun screen(x: Int, y: Int) = Offset(20f + x, 20f + y)

    @Test
    fun `click a table, rename it and undo`() = runComposeUiTest {
        val editor = editor()
        setContent { AppTheme { MainLayout(editor) {} } }

        onNodeWithTag("diagram").performMouseInput { click(screen(20, 10)) }
        waitForIdle()
        assertEquals(setOf("t1"), editor.selection)
        onNodeWithText("Tabelle löschen").assertExists()

        onNodeWithText("project").performTextReplacement("projekt")
        waitForIdle()
        assertEquals("projekt", editor.diagram.table("t1")!!.name)

        editor.undo()
        waitForIdle()
        assertEquals("project", editor.diagram.table("t1")!!.name)
        onNodeWithText("project").assertExists()
    }

    @Test
    fun `moving with the mouse is one undo step`() = runComposeUiTest {
        val editor = editor().apply { snapping = false } // exact positions; snapping has its own test
        setContent { AppTheme { MainLayout(editor) {} } }

        onNodeWithTag("diagram").performMouseInput {
            moveTo(screen(20, 10)); press()
            moveTo(screen(40, 20)); moveTo(screen(70, 60)); release()
        }
        waitForIdle()
        assertEquals(Bounds(50, 50), editor.diagram.table("t1")!!.bounds)
        editor.undo()
        assertEquals(Bounds(0, 0), editor.diagram.table("t1")!!.bounds)
    }

    @Test
    fun `table and 1 to N tools, then Delete`() = runComposeUiTest {
        val editor = editor()
        setContent { AppTheme { MainLayout(editor) {} } }

        // new table via palette and click
        onNodeWithText("Tabelle").performClick()
        onNodeWithTag("diagram").performMouseInput { click(screen(0, 300)) }
        waitForIdle()
        assertEquals(3, editor.diagram.tables.size)
        assertEquals(Tool.SELECT, editor.tool)

        // drag 1:N from project to task
        onNodeWithText("1:N-Beziehung").performClick()
        onNodeWithTag("diagram").performMouseInput {
            moveTo(screen(20, 10)); press(); moveTo(screen(200, 10)); moveTo(screen(420, 10)); release()
        }
        waitForIdle()
        val r = editor.diagram.relationships.single()
        assertEquals("t1" to "t2", r.parentTableId to r.childTableId)
        assertTrue(editor.diagram.table("t2")!!.columns.any { it.name == "project_id" })

        // select the table and delete it: relationship and FK column disappear too
        onNodeWithTag("diagram").performMouseInput { click(screen(20, 10)) }
        onNodeWithTag("diagram").performKeyInput { pressKey(Key.Delete) }
        waitForIdle()
        assertEquals(listOf("task", "table1"), editor.diagram.tables.map { it.name })
        assertTrue(editor.diagram.relationships.isEmpty())
        assertEquals(listOf("id"), editor.diagram.table("t2")!!.columns.map { it.name })
    }

    @Test
    fun `relationship over existing columns via the assignment dialog`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val base = editor().diagram
        val editor = EditorState(
            base.copy(tables = base.tables.map { t ->
                if (t.id != "t2") t
                else t.copy(columns = t.columns + Column("c3", "owner", "bigint") + Column("c4", "project_id", "bigint", notNull = true))
            }),
        )
        setContent { AppTheme { MainLayout(editor) {} } }

        // dragging to empty space creates nothing
        onNodeWithText("Beziehung über Spalten").performClick()
        onNodeWithTag("diagram").performMouseInput {
            moveTo(screen(20, 10)); press(); moveTo(screen(200, 300)); release()
        }
        waitForIdle()
        assertEquals(null, editor.pendingRelationship)

        onNodeWithTag("diagram").performMouseInput {
            moveTo(screen(20, 10)); press(); moveTo(screen(200, 10)); moveTo(screen(420, 10)); release()
        }
        waitForIdle()
        assertEquals("t1" to "t2", editor.pendingRelationship)
        // project_id is suggested; the user picks owner instead
        onNodeWithText("project_id : bigint ▾").assertExists()
        val dir = Path.of("build/test-output").also { Files.createDirectories(it) }
        ImageIO.write(onNodeWithTag("existing-columns").captureToImage().toAwtImage(), "png", dir.resolve("existing-columns-dialog.png").toFile())
        onNodeWithTag("fk-column-0").performClick()
        onNodeWithText("owner : bigint").performClick()
        onNodeWithText("Anlegen").performClick()
        waitForIdle()

        val r = editor.diagram.relationships.single()
        assertEquals(listOf(ColumnPair("c3", "c1")), r.columns)
        assertEquals(listOf("id", "owner", "project_id"), editor.diagram.table("t2")!!.columns.map { it.name })
        assertEquals(setOf(r.id), editor.selection)
        assertEquals(Tool.SELECT, editor.tool)
        assertEquals(null, editor.pendingRelationship)

        // deleting the relationship keeps the columns
        onNodeWithTag("diagram").performKeyInput { pressKey(Key.Delete) }
        waitForIdle()
        assertTrue(editor.diagram.relationships.isEmpty())
        assertEquals(3, editor.diagram.table("t2")!!.columns.size)
    }

    @Test
    fun `N to M tool creates a junction table between the two tables`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }

        onNodeWithText("N:M-Beziehung").performClick()
        onNodeWithTag("diagram").performMouseInput {
            moveTo(screen(20, 10)); press(); moveTo(screen(200, 10)); moveTo(screen(420, 10)); release()
        }
        waitForIdle()
        val junction = editor.diagram.tables.single { it.name == "project_task" }
        assertEquals(listOf("project_id", "task_id"), junction.columns.map { it.name })
        assertEquals(setOf(junction.id), editor.selection)
        assertEquals(Tool.SELECT, editor.tool)
        // centered between the two tables: right of project, left of task
        val layout = sharedRenderer.layout(editor.diagram)
        val r = layout.tables.getValue(junction.id).rect
        assertTrue(r.left > layout.tables.getValue("t1").rect.right && r.right < layout.tables.getValue("t2").rect.left, "$r")
        val dir = Files.createDirectories(Path.of("build/test-output"))
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("many-to-many.png").toFile())

        // one undo step removes everything again
        editor.undo()
        assertEquals(2, editor.diagram.tables.size)
        assertTrue(editor.diagram.relationships.isEmpty())
    }

    @Test
    fun `connect a note with a table, select and delete the connection`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = EditorState(editor().diagram.copy(notes = listOf(Note("n1", "Wird nachts befüllt", Bounds(0, 200, 160, 40)))))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }

        // table to table is refused
        onNodeWithText("Notiz verbinden").performClick()
        onNodeWithTag("diagram").performMouseInput { moveTo(screen(20, 10)); press(); moveTo(screen(420, 10)); release() }
        waitForIdle()
        assertTrue(editor.diagram.noteConnections.isEmpty())
        assertEquals("Eine der beiden Seiten muss eine Notiz sein.", editor.message)

        onNodeWithTag("diagram").performMouseInput { moveTo(screen(80, 220)); press(); moveTo(screen(60, 100)); moveTo(screen(40, 10)); release() }
        waitForIdle()
        val c = editor.diagram.noteConnections.single()
        assertEquals("n1" to "t1", c.noteId to c.targetId)
        assertEquals(setOf(c.id), editor.selection)
        assertEquals(Tool.SELECT, editor.tool)
        assertEquals("Notiz verbunden", editor.message)
        onNodeWithText("Notiz-Verbindung").assertExists()
        val dir = Files.createDirectories(Path.of("build/test-output"))
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("note-connection.png").toFile())

        // click on the dashed line selects it, Delete removes only the connection
        val line = sharedRenderer.layout(editor.diagram).noteConnections.single()
        onNodeWithTag("diagram").performMouseInput { click(screen(-30, 300)) }
        onNodeWithTag("diagram").performMouseInput {
            click(Offset(20f + (line.from.x + line.to.x) / 2, 20f + (line.from.y + line.to.y) / 2))
        }
        waitForIdle()
        assertEquals(setOf(c.id), editor.selection)
        onNodeWithTag("diagram").performKeyInput { pressKey(Key.Delete) }
        waitForIdle()
        assertTrue(editor.diagram.noteConnections.isEmpty())
        assertEquals(1, editor.diagram.notes.size)
    }

    @Test
    fun `categories - create with a frame, open the tab, add there, drag by the title`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        fun table(id: String, name: String, x: Int, y: Int) =
            Table(id, name, Bounds(x, y), columns = listOf(Column("$id.c", "id", "bigint", notNull = true, primaryKey = true)))
        val editor = EditorState(Diagram(tables = listOf(table("t1", "project", 0, 100), table("t2", "task", 300, 100), table("t3", "users", 600, 0))))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        fun at(x: Int, y: Int) = screen(x, y)

        onNodeWithText("Kategorie").performClick()
        onNodeWithTag("diagram").performMouseInput { moveTo(at(-10, 80)); press(); moveTo(at(200, 150)); moveTo(at(500, 200)); release() }
        waitForIdle()
        val category = editor.diagram.categories.single()
        assertEquals("Kategorie 1", category.name)
        assertEquals(listOf("t1", "t2"), category.nodeIds)
        assertEquals(setOf(category.id), editor.selection)
        onNodeWithText("Enthält 2 Element(e)").assertExists()
        val dir = Files.createDirectories(Path.of("build/test-output"))
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("category-all.png").toFile())

        // dragging the title strip moves the members, not the other table
        val title = sharedRenderer.layout(editor.diagram).categories.single().title
        onNodeWithTag("diagram").performMouseInput {
            moveTo(at(title.left.toInt() + 40, title.top.toInt() + 8)); press()
            moveTo(at(title.left.toInt() + 60, title.top.toInt() + 28)); moveTo(at(title.left.toInt() + 90, title.top.toInt() + 58)); release()
        }
        waitForIdle()
        assertEquals(listOf(Bounds(50, 150), Bounds(350, 150), Bounds(600, 0)), editor.diagram.tables.map { it.bounds })

        // the tab shows the members only; a table created there joins the category
        onNodeWithText("Kategorie 1 (2)").performClick()
        waitForIdle()
        assertEquals(listOf("project", "task"), editor.visibleDiagram.tables.map { it.name })
        onNodeWithText("Kategorie löschen").assertExists() // properties panel shows the open category
        onNodeWithText("Tabelle").performClick()
        onNodeWithTag("diagram").performMouseInput { click(at(100, 500)) }
        waitForIdle()
        assertEquals(3, editor.diagram.categories.single().nodeIds.size)
        assertEquals(3, editor.visibleDiagram.tables.size)
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("category-tab.png").toFile())

        // undo removes the table and its membership in one step; back to "Alle"
        editor.undo()
        assertEquals(listOf("t1", "t2"), editor.diagram.categories.single().nodeIds)
        onNodeWithText("Alle").performClick()
        waitForIdle()
        assertEquals(3, editor.visibleDiagram.tables.size)
    }

    @Test
    fun `view tool, view panel, and views refused by the relationship tools`() = runDesktopComposeUiTest(width = 1400, height = 1000) {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }

        onNodeWithText("View").performClick()
        onNodeWithTag("diagram").performMouseInput { click(screen(0, 200)) }
        waitForIdle()
        val view = editor.diagram.tables.single { it.isView }
        assertEquals("view1", view.name)
        assertEquals(setOf(view.id), editor.selection)
        onNodeWithText("View löschen").assertExists()

        // the columns follow the query while typing; a comment survives editing the query
        onNodeWithTag("view-sql").performTextInput("SELECT p.id, count(t.id) AS tasks FROM project p JOIN task t ON true GROUP BY p.id")
        waitForIdle()
        assertEquals(listOf("id" to "bigint", "tasks" to "bigint"), editor.diagram.table(view.id)!!.columns.map { it.name to it.type })
        onNodeWithTag("view-column-comment-1").performTextInput("Anzahl Aufgaben")
        onNodeWithTag("view-sql").performTextReplacement("SELECT p.id AS project_id, count(t.id) AS tasks FROM project p JOIN task t ON true GROUP BY p.id")
        onNodeWithText("Materialisiert (Ergebnis wird gespeichert)").performClick()
        waitForIdle()
        val v = editor.diagram.table(view.id)!!
        assertEquals(ViewDefinition("SELECT p.id AS project_id, count(t.id) AS tasks FROM project p JOIN task t ON true GROUP BY p.id", materialized = true), v.view)
        assertEquals(listOf("project_id", "tasks"), v.columns.map { it.name })
        assertEquals("Anzahl Aufgaben", v.columns[1].comment)
        onNodeWithText("+ Spalte").assertDoesNotExist()
        onNodeWithText("Aus der Abfrage ermittelt. Typ nur änderbar, wo er sich nicht ergibt.").assertExists()
        onNodeWithText("Materialisierte View").assertExists()
        assertTrue("CREATE MATERIALIZED VIEW view1 AS\nSELECT p.id AS project_id" in PostgresDdlGenerator.generate(editor.diagram))
        val dir = Files.createDirectories(Path.of("build/test-output"))
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("view.png").toFile())

        // 1:N from a table to the view is refused
        onNodeWithText("1:N-Beziehung").performClick()
        onNodeWithTag("diagram").performMouseInput { moveTo(screen(20, 10)); press(); moveTo(screen(20, 100)); moveTo(screen(20, 215)); release() }
        waitForIdle()
        assertTrue(editor.diagram.relationships.isEmpty())
        assertEquals("Views können nicht an Beziehungen teilnehmen.", editor.message)
    }

    @Test
    fun `marquee selection on empty area`() = runComposeUiTest {
        val editor = editor()
        setContent { AppTheme { MainLayout(editor) {} } }
        onNodeWithTag("diagram").performMouseInput {
            moveTo(screen(-10, -10)); press(); moveTo(screen(300, 200)); moveTo(screen(800, 300)); release()
        }
        waitForIdle()
        assertEquals(setOf("t1", "t2"), editor.selection)
    }

    /** Screenshot for viewing: build/test-output/editor.png (selected table, expanded column). */
    @Test
    fun `screenshot with properties panel`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithTag("diagram").performMouseInput { click(screen(20, 40)) }
        waitForIdle()
        assertEquals("c1", editor.focusedColumnId)
        val image = onRoot().captureToImage().toAwtImage()
        val dir = Files.createDirectories(Path.of("build/test-output"))
        ImageIO.write(image, "png", dir.resolve("editor.png").toFile())
    }

    @Test
    fun `create and edit an index via the UI`() = runDesktopComposeUiTest(width = 1400, height = 1000) {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        // click column "id": new indexes start with the focused column
        onNodeWithTag("diagram").performMouseInput { click(screen(20, 40)) }
        onNodeWithText("+ Index").performClick()
        waitForIdle()
        val index = editor.diagram.table("t1")!!.indexes.single()
        assertEquals("project_idx", index.name)
        assertEquals(listOf("c1"), index.columns.map { it.columnId })
        assertEquals(index.id, editor.expandedItemId)

        onNodeWithText("btree ▾").performClick()
        onNodeWithText("gin").performClick()
        onNodeWithText("+ Ausdruck").performClick()
        waitForIdle()
        onNodeWithText("Ausdruck, z. B. lower(name)").performTextReplacement("lower(name)")
        waitForIdle()
        val changed = editor.diagram.table("t1")!!.indexes.single()
        assertEquals("gin", changed.method)
        assertEquals("lower(name)", changed.columns[1].expression)

        onNodeWithText("+ Check").performScrollTo().performClick()
        waitForIdle()
        assertEquals(1, editor.diagram.table("t1")!!.checkConstraints.size)
        // expand the index again and take a screenshot
        editor.expandedItemId = index.id
        waitForIdle()
        val dir = Files.createDirectories(Path.of("build/test-output"))
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("index-editor.png").toFile())
    }

    @Test
    fun `SQL export dialog shows a live preview for the options`() = runDesktopComposeUiTest(width = 1100, height = 760) {
        var options by mutableStateOf(DdlOptions())
        var saved: String? = null
        val diagram = editor().diagram
        setContent { AppTheme { Surface { SqlExportPanel(diagram, options, { options = it }, { saved = it }, {}) } } }

        onNodeWithText("CREATE TABLE project", substring = true).assertExists()
        onNodeWithText("DROP TABLE IF EXISTS project", substring = true).assertDoesNotExist()

        onNodeWithText("Tabellen vorher löschen").performClick()
        onNodeWithText("serial als IDENTITY").performClick()
        waitForIdle()
        assertTrue(options.dropTables && options.serialAsIdentity)
        onNodeWithText("DROP TABLE IF EXISTS project CASCADE;", substring = true).assertExists()

        onNodeWithText("Speichern…").performClick()
        assertTrue(saved!!.startsWith("/* Tabellen löschen */"))
        val dir = Files.createDirectories(Path.of("build/test-output"))
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("sql-export.png").toFile())
    }

    @Test
    fun `click parent then child creates a 1 to N relationship, not a self relationship`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        val canvas = onNodeWithTag("diagram")
        editor.tool = Tool.RELATIONSHIP
        waitForIdle()

        // first click: no relationship yet, the line follows the mouse
        canvas.performMouseInput { click(screen(20, 10)) }
        waitForIdle()
        assertTrue(editor.diagram.relationships.isEmpty())
        assertEquals("Jetzt auf die Kindtabelle klicken (Esc bricht ab).", editor.message)

        // the same table again: only a hint
        canvas.performMouseInput { click(screen(30, 10)) }
        waitForIdle()
        assertTrue(editor.diagram.relationships.isEmpty())

        // second click on the other table
        canvas.performMouseInput { click(screen(420, 10)) }
        waitForIdle()
        val r = editor.diagram.relationships.single()
        assertEquals("t1" to "t2", r.parentTableId to r.childTableId)
        assertEquals(Tool.SELECT, editor.tool)
        assertEquals(null, editor.message)

        // Esc cancels a started click-click connection
        editor.tool = Tool.MANY_TO_MANY
        waitForIdle()
        canvas.performMouseInput { click(screen(20, 10)) }
        canvas.performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertEquals(Tool.SELECT, editor.tool)
        assertEquals(1, editor.diagram.relationships.size)
        assertEquals(null, editor.message)
    }
}
