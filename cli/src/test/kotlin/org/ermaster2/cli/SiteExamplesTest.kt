package org.ermaster2.cli

import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The website shows real exports: both pages contain what ERMaster2 writes for the models in `site/examples`. The actual
 * exports go to `build/test-output/site`, escaped for HTML, to copy after a change.
 */
class SiteExamplesTest {

    @TempDir
    lateinit var dir: Path

    @Test
    fun `the SQL on the website is what ERMaster2 exports`() {
        val output = Files.createDirectories(Path.of("build/test-output/site"))
        val models = SITE.resolve("examples").listDirectoryEntries("*.erm2")
        assertEquals(7, models.size)
        val exports = models.associate { model ->
            val copy = Files.copy(model, dir.resolve(model.fileName.toString())).toString()
            assertEquals(0, run(copy, "validate-model").first, "errors in $model")
            val sql = run(copy, "generate-ddl").second.trim().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            output.resolve("${model.nameWithoutExtension}.txt").writeText(sql)
            model.nameWithoutExtension to sql
        }
        for (page in PAGES) {
            val html = text(SITE.resolve(page))
            exports.forEach { (database, sql) ->
                val pane = html.substringAfter("id=\"ddl-$database\"").substringBefore("</pre>")
                assertEquals(sql, pane.substringAfter("<code>").substringBefore("</code>"), "$page: $database")
            }
        }
    }

    @Test
    fun `the screenshots on the website exist`() {
        for (page in PAGES) {
            val images = Regex("assets/([a-z-]+\\.(?:png|gif))").findAll(text(SITE.resolve(page))).map { it.groupValues[1] }.toSet()
            assertTrue(images.size >= 4, "$page: $images")
            images.forEach { assertTrue(Files.exists(Path.of("../docs/images", it)), "$page: $it") }
        }
    }

    private fun text(file: Path): String = file.readText().replace("\r\n", "\n")

    private fun run(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val stream = PrintStream(out, true, Charsets.UTF_8)
        val code = Cli(stream, stream, "".byteInputStream(), dir).run(args.toList())
        return code to out.toString(Charsets.UTF_8)
    }

    private companion object {
        val SITE: Path = Path.of("../site")
        val PAGES = listOf("index.html", "de/index.html")
    }
}
