package org.ermaster2.render

import org.ermaster2.erm.TestCorpus
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.nameWithoutExtension
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ImageExportTest {

    // A model of the neutral test corpus (corpus/).
    private val diagram by lazy {
        val file = Path.of(System.getProperty("ermaster2.corpus")).resolve("erm/ferav.erm")
        assumeTrue(Files.isRegularFile(file), "test file not present")
        TestCorpus.load(file)
    }
    private val outDir: Path = Files.createDirectories(Path.of("build/test-output"))

    @Test
    fun `PNG export without a screen`() {
        val png = ImageExport.png(diagram, scale = 2f)
        assertContentEquals(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte()), png.copyOf(4))
        Files.write(outDir.resolve("ferav.png"), png)
    }

    @Test
    fun `SVG export contains the table names as text`() {
        val svg = ImageExport.svg(diagram).decodeToString()
        assertTrue(svg.startsWith("<?xml"))
        assertContains(svg, "deki_bebusonas")
        assertEquals(setOf("Noto Sans, sans-serif"), Regex("font-family=\"([^\"]*)\"").findAll(svg).map { it.groupValues[1] }.toSet())
        Files.writeString(outDir.resolve("ferav.svg"), svg)
    }

    @Test
    fun `all test files can be exported as PNG`() {
        val corpus = Path.of(System.getProperty("ermaster2.corpus"))
        assumeTrue(Files.isDirectory(corpus), "corpus/ not available")
        val files = TestCorpus.modelFiles()
        val dir = Files.createDirectories(outDir.resolve("all"))
        for (file in files) {
            val png = ImageExport.png(TestCorpus.load(file))
            assertTrue(png.size > 1000, "${file.fileName}: PNG too small")
            Files.write(dir.resolve(file.nameWithoutExtension + ".png"), png)
        }
    }
}
