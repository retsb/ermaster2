package org.ermaster2.format

import org.ermaster2.erm.ErmImporter
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Note
import org.ermaster2.model.Rgb
import org.ermaster2.model.Table
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeFormatTest {

    private val sample = Diagram(
        tables = listOf(
            Table(
                "t1", "project", Bounds(10, 20, width = 200), color = Rgb(255, 0, 128), comment = "Projekte",
                columns = listOf(
                    Column("c1", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.ALWAYS),
                    Column("c2", "status", "text", default = ColumnDefault.Literal("neu")),
                    Column("c3", "created", "timestamptz", default = ColumnDefault.Expression("now()")),
                ),
            ),
        ),
        notes = listOf(Note("n1", "Zeile 1\nZeile \"2\"", Bounds(0, 0), Rgb(1, 2, 3))),
    )

    @Test
    fun `Schreiben und Lesen ergibt dasselbe Modell`() {
        assertEquals(sample, NativeFormat.read(NativeFormat.write(sample)))
    }

    @Test
    fun `Datei ist kompakt und lesbar`() {
        val text = NativeFormat.write(sample)
        assertTrue(text.startsWith("{\n  \"format\": \"ermaster2\",\n  \"version\": 1,"))
        assertTrue("\"color\": \"#ff0080\"" in text)
        assertTrue("\"defaultSql\": \"now()\"" in text)
        assertFalse("\"unique\": false" in text, "Standardwerte werden weggelassen")
    }

    @Test
    fun `neuere Version und fremde Dateien werden abgelehnt`() {
        val newer = NativeFormat.write(sample).replace("\"version\": 1", "\"version\": 99")
        assertTrue("neueren Version" in assertFailsWith<NativeFormatException> { NativeFormat.read(newer) }.message!!)
        assertFailsWith<NativeFormatException> { NativeFormat.read("""{"format":"anders","version":1,"diagram":{}}""") }
        assertFailsWith<NativeFormatException> { NativeFormat.read("<xml/>") }
    }

    @Test
    fun `unbekannte Felder aus späteren Versionen stören nicht`() {
        val text = NativeFormat.write(sample).replace("\"name\": \"project\",", "\"name\": \"project\",\n      \"zukunft\": 42,")
        assertEquals(sample, NativeFormat.read(text))
    }

    @Test
    fun `Speichern in Datei ersetzt atomar`(@TempDir dir: Path) {
        val file = dir.resolve("modell.erm2")
        NativeFormat.write(sample, file)
        NativeFormat.write(sample.copy(notes = emptyList()), file)
        assertEquals(sample.copy(notes = emptyList()), NativeFormat.read(file))
        assertEquals(listOf("modell.erm2"), Files.list(dir).use { s -> s.map { it.name }.toList() })
    }

    @TestFactory
    fun `alle Testmodelle überstehen Speichern und Laden`(): List<DynamicTest> {
        val testdata = Path.of(System.getProperty("ermaster2.testdata"))
        assumeTrue(Files.isDirectory(testdata), "testdata/ nicht vorhanden")
        val files = Files.walk(testdata).use { s -> s.filter { it.extension == "erm" }.sorted().toList() }
        return files.map { file ->
            DynamicTest.dynamicTest(file.name) {
                val diagram = ErmImporter.import(file).diagram
                assertEquals(diagram, NativeFormat.read(NativeFormat.write(diagram)))
            }
        }
    }
}
