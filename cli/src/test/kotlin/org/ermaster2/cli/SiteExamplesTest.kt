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

    /** The numbers beside the schemas of other projects are those of the import tests, and nothing said to be complete has notes about something left out. */
    @Test
    fun `the schemas on the website come in as it says`() {
        val expected = text(Path.of("../corpus/public/expected.txt")).trim().split("\n\n").associateBy { it.substringBefore(".sql:") }
        for (page in PAGES) {
            val rows = Regex("<tr>\\s*<td><a href=\"[^\"]*viewer/\\?file=examples/([^\"]+)\\.sql&amp;database=([a-z0-9]+)\"[^>]*>.*?</tr>", RegexOption.DOT_MATCHES_ALL).findAll(text(SITE.resolve(page))).toList()
            assertEquals(5, rows.size, page)
            for (row in rows) {
                val (script, database) = row.destructured
                assertEquals(script.substringBefore('/'), database, "$page: $script")
                val facts = expected.getValue(script)
                fun number(what: String) = Regex("(\\d+) $what").find(facts)!!.groupValues[1].toInt()
                val cells = Regex("<td>(.*?)</td>").findAll(row.value).map { it.groupValues[1] }.toList()
                val views = number("views").let { n -> if (n == 0) emptyList() else listOf(n) }
                assertEquals(listOf(number("tables")) + views + number("foreign keys"), Regex("\\d+").findAll(cells[2]).map { it.value.toInt() }.toList(), "$page: $script")
                assertEquals(cells[4] in listOf("Nothing", "Nichts"), "not taken over" !in facts && "skipped" !in facts, "$page: $script")
            }
        }
    }

    @Test
    fun `the example for the text field is the same on both pages and fits ERMaster2`() {
        val sql = PAGES.map { page -> text(SITE.resolve(page)).substringAfter("<template id=\"sqlExampleText\">").substringBefore("</template>").replace("&gt;", ">") }
        assertEquals(sql[0], sql[1])
        val model = dir.resolve("example.erm2").toString()
        run(model, "new-model", "--database", "postgresql")
        assertEquals(0 to "Added customer, product, orders, order_item and 3 relationship(s).", run(model, "import-ddl", sql[0]).let { (code, out) -> code to out.trim() })
        assertEquals(0, run(model, "validate-model").first)
    }

    @Test
    fun `the screenshots on the website exist`() {
        for (page in PAGES + GUIDES) {
            val images = Regex("assets/([a-z-]+\\.(?:png|gif))").findAll(text(SITE.resolve(page))).map { it.groupValues[1] }.toSet()
            assertTrue(images.size >= if (page in PAGES) 4 else 1, "$page: $images")
            images.forEach { assertTrue(Files.exists(Path.of("../docs/images", it)), "$page: $it") }
        }
    }

    /** The sitemap names every page (and the viewer, which is built) with its translations, and each page does the same. */
    @Test
    fun `every page is in the sitemap`() {
        val base = "https://retsb.github.io/ermaster2/"
        val pages = (PAGES + GUIDES).associateWith { base + it.removeSuffix("index.html") }
        val listed = Regex("<loc>(.*?)</loc>").findAll(text(SITE.resolve("sitemap.xml"))).map { it.groupValues[1] }.toSet()
        assertEquals(pages.values.toSet() + "${base}viewer/", listed)
        val onDisk = Files.walk(SITE).use { s -> s.filter { it.fileName.toString() == "index.html" }.map { SITE.relativize(it).joinToString("/") }.toList() }
        assertEquals(pages.keys, onDisk.toSet())
        val alternates = Regex("rel=\"alternate\" (hreflang=\"[a-z-]+\" href=\"[^\"]+\")")
        pages.forEach { (page, url) ->
            val html = text(SITE.resolve(page))
            assertTrue("<link rel=\"canonical\" href=\"$url\" />" in html, page)
            val entry = text(SITE.resolve("sitemap.xml")).substringAfter("<loc>$url</loc>").substringBefore("</url>")
            assertEquals(3, alternates.findAll(html).count(), page)
            assertEquals(alternates.findAll(entry).map { it.groupValues[1] }.toList(), alternates.findAll(html).map { it.groupValues[1] }.toList(), page)
        }
    }

    /** Without the viewer and `assets/`, which only the built website has. */
    @Test
    fun `the links between the pages lead somewhere`() {
        for (page in PAGES + GUIDES) {
            val html = text(SITE.resolve(page))
            Regex("(?:href|src)=\"([^\":]*)\"").findAll(html).map { it.groupValues[1] }.filterNot { "viewer/" in it || "assets/" in it }.forEach { link ->
                val path = link.substringBefore('#')
                val target = if (path.isEmpty()) SITE.resolve(page) else SITE.resolve(page).resolveSibling(path).normalize().let { if (Files.isDirectory(it)) it.resolve("index.html") else it }
                assertTrue(Files.exists(target), "$page: $link")
                val anchor = link.substringAfter('#', "")
                assertTrue(anchor.isEmpty() || "id=\"$anchor\"" in text(target), "$page: $link")
            }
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
        val GUIDES = listOf("open-erm-files/index.html", "de/erm-dateien-oeffnen/index.html")
    }
}
