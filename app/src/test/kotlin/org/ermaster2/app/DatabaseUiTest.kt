package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.dialect.DdlOptions
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Table
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Choosing the database of a model, and panels and export following it. */
@OptIn(ExperimentalTestApi::class)
class DatabaseUiTest {

    private val dir = Files.createDirectories(Path.of("build/test-output"))

    private val liteTable = Table(
        "t1", "tag", Bounds(40, 40),
        columns = listOf(Column("c1", "id", "INTEGER", notNull = true, primaryKey = true), Column("c2", "name", "TEXT", notNull = true)),
        indexes = listOf(Index("i1", "tag_name", unique = true, columns = listOf(IndexColumn("c2")))),
    )

    @Test
    fun `a new model asks for its database`() = runDesktopComposeUiTest(width = 520, height = 340) {
        var created: Database? = null
        var cancelled = false
        setContent { AppTheme { Surface { NewModelPanel(Database.POSTGRESQL, { created = it }, { cancelled = true }) } } }
        onNodeWithText("Für welche Datenbank ist das Modell?").assertExists()
        onNodeWithText("PostgreSQL").assertExists()
        onNodeWithTag("database-sqlite").performClick()
        waitForIdle()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("new-model.png").toFile())
        onNodeWithText("Anlegen").performClick()
        assertEquals(Database.SQLITE, created)
        onNodeWithText("Abbrechen").performClick()
        assertTrue(cancelled)
    }

    @Test
    fun `an empty model may switch its database, a model with tables shows it only`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = EditorState(Diagram())
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithTag("status-database").assertTextEquals("PostgreSQL")
        onNodeWithTag("database-choice").performClick()
        waitForIdle()
        onNodeWithText("SQLite").performClick()
        waitForIdle()
        assertEquals(Database.SQLITE, editor.diagram.database)
        onNodeWithText("Datenbank auf SQLite umgestellt").assertExists()
        onNodeWithTag("status-database").assertTextEquals("SQLite")
        // a new table follows the database: INTEGER PRIMARY KEY, no identity
        editor.edit { DiagramEdits.addTable(it, 40, 40).first }
        waitForIdle()
        assertEquals(Column("x", "id", "INTEGER", notNull = true, primaryKey = true), editor.diagram.tables.single().columns.single().copy(id = "x"))
        onNodeWithTag("database-choice").assertDoesNotExist()
        onNodeWithText("Datenbank: SQLite").assertExists()
        // undo brings back the empty PostgreSQL model
        editor.undo()
        editor.undo()
        assertEquals(Diagram(), editor.diagram)
    }

    @Test
    fun `the SQLite table panel offers STRICT and WITHOUT ROWID instead of schema, method and INCLUDE`() = runDesktopComposeUiTest(width = 1400, height = 900) {
        val editor = EditorState(Diagram(tables = listOf(liteTable), database = Database.SQLITE))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t1")
        waitForIdle()
        onNodeWithText("Schema").assertDoesNotExist()
        onNodeWithText("Tabellenoptionen").assertDoesNotExist()
        onNodeWithTag("strict").performClick()
        onNodeWithTag("without-rowid").performClick()
        waitForIdle()
        assertTrue(editor.diagram.tables.single().let { it.strict && it.withoutRowid })
        onNodeWithText("▸ tag_name (name) – UNIQUE").performClick()
        waitForIdle()
        onNodeWithText("Methode").assertDoesNotExist()
        onNodeWithText("INCLUDE (zusätzlich gespeicherte Spalten)").assertDoesNotExist()
        onNodeWithText("NULLS NOT DISTINCT (NULL-Werte gelten als gleich)").assertDoesNotExist()
        onNodeWithText("Elemente (Spalte oder Ausdruck, DESC)").assertExists()
        onNodeWithText("WHERE (partieller Index)").assertExists()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("sqlite-table.png").toFile())
    }

    @Test
    fun `a PostgreSQL table keeps schema, method and INCLUDE, without SQLite options`() = runDesktopComposeUiTest(width = 1400, height = 900) {
        val pg = liteTable.copy(columns = liteTable.columns.map { it.copy(type = it.type.lowercase()) })
        val editor = EditorState(Diagram(tables = listOf(pg)))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t1")
        waitForIdle()
        onNodeWithText("Schema").assertExists()
        onNodeWithTag("strict").assertDoesNotExist()
        onNodeWithTag("without-rowid").assertDoesNotExist()
        onNodeWithText("▸ tag_name (name) – UNIQUE").performClick()
        waitForIdle()
        onNodeWithText("Methode").assertExists()
        onNodeWithText("INCLUDE (zusätzlich gespeicherte Spalten)").assertExists()
    }

    @Test
    fun `the SQL export offers the options of the database`() = runDesktopComposeUiTest(width = 1100, height = 700) {
        val diagram = Diagram(tables = listOf(liteTable), database = Database.SQLITE)
        setContent { AppTheme { Surface { SqlExportPanel(diagram, DdlOptions(), {}, {}, {}) } } }
        onNodeWithText("Schemas anlegen").assertDoesNotExist()
        onNodeWithText("serial als IDENTITY").assertDoesNotExist()
        onNodeWithText("FOREIGN KEY in CREATE TABLE").assertExists()
        onNodeWithText("-- in CREATE TABLE").assertExists()
        onNodeWithText("CREATE TABLE tag", substring = true).assertExists()
        // popups are separate roots: capture the main one
        val image: BufferedImage = onAllNodes(isRoot())[0].captureToImage().toAwtImage()
        ImageIO.write(image, "png", dir.resolve("sql-export-sqlite.png").toFile())
    }
}
