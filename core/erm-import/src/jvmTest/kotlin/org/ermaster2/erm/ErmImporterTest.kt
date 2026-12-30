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

    // The test corpus in corpus/.
    private val corpus: Path = Path.of(System.getProperty("ermaster2.corpus"))

    @BeforeEach
    fun requireCorpus() = assumeTrue(Files.isDirectory(corpus), "corpus/ not available")

    private fun ermFiles(): List<Path> =
        if (!Files.isDirectory(corpus)) emptyList()
        else Files.walk(corpus.resolve("erm")).use { s -> s.filter { it.extension == "erm" }.sorted().toList() }

    @Test
    fun `test corpus is complete`() {
        assertEquals(20, ermFiles().size)
    }

    @TestFactory
    fun `every file can be loaded`() = ermFiles().map { file ->
        DynamicTest.dynamicTest(file.name) {
            val diagram = ErmImporter.import(file).diagram
            assertTrue(diagram.tables.isNotEmpty(), "no tables")
            assertTrue(diagram.tables.all { it.name.isNotBlank() }, "table without name")
        }
    }

    @Test
    fun `total number of tables and notes matches the analysis`() {
        val diagrams = ermFiles().map { ErmImporter.import(it).diagram }
        assertEquals(260, diagrams.sumOf { it.tables.size })
        assertEquals(105, diagrams.sumOf { it.notes.size })
    }

    @Test
    fun `ferav erm`() {
        val diagram = ErmImporter.import(corpus.resolve("erm/ferav.erm")).diagram
        assertEquals(5, diagram.tables.size)
        assertTrue(diagram.tables.map { it.name }.containsAll(listOf("fukip", "deki", "deki_bebusonas")))
    }
}
