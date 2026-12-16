package org.ermaster2.erm

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ErmImporterTest {

    // Die Testdateien sind nicht versioniert (nur lokal vorhanden); ohne sie werden die Tests übersprungen.
    private val testdata: Path = Path.of(System.getProperty("ermaster2.testdata"))

    @BeforeEach
    fun requireTestdata() = assumeTrue(Files.isDirectory(testdata), "testdata/ nicht vorhanden")

    private fun ermFiles(): List<Path> =
        if (!Files.isDirectory(testdata)) emptyList()
        else Files.walk(testdata).use { s -> s.filter { it.extension == "erm" }.sorted().toList() }

    @Test
    fun `Testkorpus ist vollständig`() {
        assertEquals(20, ermFiles().size)
    }

    @TestFactory
    fun `jede Datei lässt sich laden`() = ermFiles().map { file ->
        DynamicTest.dynamicTest(file.name) {
            val diagram = ErmImporter.import(file).diagram
            assertTrue(diagram.tables.isNotEmpty(), "keine Tabellen")
            assertTrue(diagram.tables.all { it.name.isNotBlank() }, "Tabelle ohne Namen")
        }
    }

    @Test
    fun `Gesamtzahl der Tabellen und Notizen entspricht der Bestandsanalyse`() {
        val diagrams = ermFiles().map { ErmImporter.import(it).diagram }
        assertEquals(260, diagrams.sumOf { it.tables.size })
        assertEquals(105, diagrams.sumOf { it.notes.size })
    }

    @Test
    fun `tasks erm`() {
        val diagram = ErmImporter.import(testdata.resolve("backend/tasks/db-model/tasks.erm")).diagram
        assertEquals(5, diagram.tables.size)
        assertTrue(diagram.tables.map { it.name }.containsAll(listOf("board", "task", "task_container")))
    }
}
