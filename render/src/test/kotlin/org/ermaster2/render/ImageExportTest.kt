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

    // Testdatei ist nicht versioniert (nur lokal vorhanden); ohne sie werden die Tests übersprungen.
    private val diagram by lazy {
        val file = Path.of(System.getProperty("ermaster2.testdata")).resolve("backend/tasks/db-model/tasks.erm")
        assumeTrue(Files.isRegularFile(file), "Testdatei nicht vorhanden")
        ErmImporter.import(file).diagram
    }
    private val outDir: Path = Files.createDirectories(Path.of("build/test-output"))

    @Test
    fun `PNG-Export ohne Bildschirm`() {
        val png = ImageExport.png(diagram, scale = 2f)
        assertContentEquals(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte()), png.copyOf(4))
        Files.write(outDir.resolve("tasks.png"), png)
    }

    @Test
    fun `SVG-Export enthält die Tabellennamen als Text`() {
        val svg = ImageExport.svg(diagram).decodeToString()
        assertTrue(svg.startsWith("<?xml"))
        assertContains(svg, "task_container")
        Files.writeString(outDir.resolve("tasks.svg"), svg)
    }
}
