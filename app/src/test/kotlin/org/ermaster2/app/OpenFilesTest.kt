package org.ermaster2.app

import org.ermaster2.model.Database
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Opening and importing files, as the menu does it after the file dialog. */
class OpenFilesTest {
    @TempDir
    lateinit var dir: Path

    private val shop: String = Path.of("../samples/shop.erm2").readText()

    @Test
    fun `a file in the own format opens unchanged`() {
        val file = dir.resolve("shop.ERM2").apply { writeText(shop) }
        val editor = open(file)
        assertEquals(file, editor.path)
        assertFalse(editor.dirty)
        assertTrue(editor.diagram.tables.isNotEmpty())
        assertEquals(emptyList(), editor.importWarnings)
        assertNull(editor.message)
    }

    @Test
    fun `a relationship to a missing table is repaired, reported and leaves the document changed`() {
        val file = dir.resolve("broken.erm2").apply { writeText(shop.replace("\"parent\": \"t_category\"", "\"parent\": \"t_gone\"").also { check(it != shop) }) }
        val editor = open(file)
        assertTrue(editor.diagram.relationships.none { it.id == "r_product_category" })
        assertTrue(editor.dirty, "the file still has the error")
        assertTrue(editor.importWarnings.isNotEmpty())
        assertEquals("Beim Laden ${editor.importWarnings.size} Problem(e) gefunden, siehe Hinweise.", editor.message)
    }

    @Test
    fun `an ERMaster file is imported, saving will not overwrite it`() {
        val file = Path.of(System.getProperty("ermaster2.corpus"), "public/erm/schoolapp.erm")
        val editor = open(file)
        assertNull(editor.path)
        assertTrue(editor.dirty)
        assertEquals("schoolapp.erm", editor.name)
        assertEquals(Database.H2, editor.diagram.database)
        assertEquals("„schoolapp.erm“ importiert. Speichern legt eine .erm2-Datei an, die .erm bleibt unverändert.", editor.message)
    }

    @Test
    fun `a file that is no model is refused`() {
        assertFails { open(dir.resolve("a.erm2").apply { writeText("no JSON") }) }
        assertFails { open(dir.resolve("a.erm").apply { writeText("no XML") }) }
        assertFails { open(dir.resolve("missing.erm2")) }
    }

    @Test
    fun `an SQL file is read as UTF-8 or UTF-16 with a byte order mark, as UTF-8 without one, else as Windows-1252`() {
        val sql = "CREATE TABLE größe (id integer PRIMARY KEY);"
        listOf(sql.toByteArray(), "\uFEFF$sql".toByteArray(), "\uFEFF$sql".toByteArray(Charsets.UTF_16LE), "\uFEFF$sql".toByteArray(Charsets.UTF_16BE), sql.toByteArray(charset("windows-1252"))).forEach { bytes ->
            val file = SqlFile.read(Files.write(dir.resolve("a.sql"), bytes))
            assertEquals(sql, file.text)
        }
    }

    @Test
    fun `tables of an imported SQL file are arranged and counted`() {
        val sql = "CREATE TABLE a (id integer PRIMARY KEY); CREATE TABLE b (id integer PRIMARY KEY, a_id integer REFERENCES a (id));"
        val editor = importSql(SqlFile.read(dir.resolve("two.sql").apply { writeText(sql) }), Database.POSTGRESQL)
        assertEquals("two.sql", editor.name)
        assertNull(editor.path)
        assertEquals(2, editor.diagram.tables.map { it.bounds.x to it.bounds.y }.distinct().size)
        assertContains(editor.message.orEmpty(), "2 Tabellen, 1 Beziehungen")
    }
}
