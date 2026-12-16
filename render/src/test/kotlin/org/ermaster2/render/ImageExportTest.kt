package org.ermaster2.render

import org.ermaster2.erm.ErmImporter
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

class ImageExportTest {

    // The test file is not under version control (local only); without it the tests are skipped.
    private val diagram by lazy {
        val file = Path.of(System.getProperty("ermaster2.testdata")).resolve("backend/tasks/db-model/tasks.erm")
        assumeTrue(Files.isRegularFile(file), "test file not present")
        ErmImporter.import(file).diagram
    }
    private val outDir: Path = Files.createDirectories(Path.of("build/test-output"))

    @Test
    fun `PNG export without a screen`() {
        val png = ImageExport.png(diagram, scale = 2f)
        assertContentEquals(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte()), png.copyOf(4))
        Files.write(outDir.resolve("tasks.png"), png)
    }

    @Test
    fun `SVG export contains the table names as text`() {
        val svg = ImageExport.svg(diagram).decodeToString()
        assertTrue(svg.startsWith("<?xml"))
        assertContains(svg, "task_container")
        Files.writeString(outDir.resolve("tasks.svg"), svg)
    }

    @Test
    fun `all test files can be exported as PNG`() {
        val testdata = Path.of(System.getProperty("ermaster2.testdata"))
        assumeTrue(Files.isDirectory(testdata), "testdata/ nicht vorhanden")
        val files = Files.walk(testdata).use { s -> s.filter { it.toString().endsWith(".erm") }.sorted().toList() }
        val dir = Files.createDirectories(outDir.resolve("all"))
        for (file in files) {
            val png = ImageExport.png(ErmImporter.import(file).diagram)
            assertTrue(png.size > 1000, "${file.fileName}: PNG too small")
            Files.write(dir.resolve(file.fileName.toString().removeSuffix(".erm") + ".png"), png)
        }
    }
}
