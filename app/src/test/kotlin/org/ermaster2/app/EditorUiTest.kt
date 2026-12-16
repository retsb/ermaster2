package org.ermaster2.app

import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import org.ermaster2.postgres.DdlOptions
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Bedienung über die echte Oberfläche (ohne Bildschirm): Maus- und Tastatureingaben auf der
 * Zeichenfläche und im Eigenschaftenbereich. Die Zeichenfläche legt den Inhalt mit 20 px Rand
 * oben links an, Modellkoordinate (0, 0) liegt also bei (20, 20).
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
    fun `Tabelle anklicken, umbenennen und rückgängig machen`() = runComposeUiTest {
        val editor = editor()
        setContent { MaterialTheme { MainLayout(editor) {} } }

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
    fun `Verschieben per Maus ist ein Undo-Schritt`() = runComposeUiTest {
        val editor = editor()
        setContent { MaterialTheme { MainLayout(editor) {} } }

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
    fun `Werkzeuge Tabelle und 1 zu N, danach Entf`() = runComposeUiTest {
        val editor = editor()
        setContent { MaterialTheme { MainLayout(editor) {} } }

        // neue Tabelle per Palette und Klick
        onNodeWithText("Tabelle").performClick()
        onNodeWithTag("diagram").performMouseInput { click(screen(0, 300)) }
        waitForIdle()
        assertEquals(3, editor.diagram.tables.size)
        assertEquals(Tool.SELECT, editor.tool)

        // 1:N von project nach task ziehen
        onNodeWithText("1:N-Beziehung").performClick()
        onNodeWithTag("diagram").performMouseInput {
            moveTo(screen(20, 10)); press(); moveTo(screen(200, 10)); moveTo(screen(420, 10)); release()
        }
        waitForIdle()
        val r = editor.diagram.relationships.single()
        assertEquals("t1" to "t2", r.parentTableId to r.childTableId)
        assertTrue(editor.diagram.table("t2")!!.columns.any { it.name == "project_id" })

        // Tabelle markieren und mit Entf löschen: Beziehung und FK-Spalte verschwinden mit
        onNodeWithTag("diagram").performMouseInput { click(screen(20, 10)) }
        onNodeWithTag("diagram").performKeyInput { pressKey(Key.Delete) }
        waitForIdle()
        assertEquals(listOf("task", "table1"), editor.diagram.tables.map { it.name })
        assertTrue(editor.diagram.relationships.isEmpty())
        assertEquals(listOf("id"), editor.diagram.table("t2")!!.columns.map { it.name })
    }

    @Test
    fun `Rahmenauswahl auf freier Fläche`() = runComposeUiTest {
        val editor = editor()
        setContent { MaterialTheme { MainLayout(editor) {} } }
        onNodeWithTag("diagram").performMouseInput {
            moveTo(screen(-10, -10)); press(); moveTo(screen(300, 200)); moveTo(screen(800, 300)); release()
        }
        waitForIdle()
        assertEquals(setOf("t1", "t2"), editor.selection)
    }

    /** Bildschirmfoto zum Ansehen: build/test-output/editor.png (markierte Tabelle, aufgeklappte Spalte). */
    @Test
    fun `Bildschirmfoto mit Eigenschaftenbereich`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor()
        setContent { MaterialTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithTag("diagram").performMouseInput { click(screen(20, 40)) }
        waitForIdle()
        assertEquals("c1", editor.focusedColumnId)
        val image = onRoot().captureToImage().toAwtImage()
        val dir = Files.createDirectories(Path.of("build/test-output"))
        ImageIO.write(image, "png", dir.resolve("editor.png").toFile())
    }

    @Test
    fun `Index über die Oberfläche anlegen und bearbeiten`() = runDesktopComposeUiTest(width = 1400, height = 1000) {
        val editor = editor()
        setContent { MaterialTheme { Surface { MainLayout(editor) {} } } }
        // Spalte "id" anklicken: neue Indizes beginnen mit der fokussierten Spalte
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
        // wieder den Index aufklappen und fotografieren
        editor.expandedItemId = index.id
        waitForIdle()
        val dir = Files.createDirectories(Path.of("build/test-output"))
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("index-editor.png").toFile())
    }

    @Test
    fun `SQL-Export-Dialog zeigt Live-Vorschau zu den Optionen`() = runDesktopComposeUiTest(width = 1100, height = 760) {
        var options by mutableStateOf(DdlOptions())
        var saved: String? = null
        val diagram = editor().diagram
        setContent { MaterialTheme { Surface { SqlExportPanel(diagram, options, { options = it }, { saved = it }, {}) } } }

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
}
