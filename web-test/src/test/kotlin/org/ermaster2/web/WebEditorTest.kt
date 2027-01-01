package org.ermaster2.web

import com.google.gson.JsonObject
import com.microsoft.playwright.Locator
import com.microsoft.playwright.options.WaitForSelectorState
import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import java.nio.file.Files
import java.nio.file.Path
import java.util.regex.Pattern
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What only a browser shows (#227): the page starts, its files, keys, clipboard and dialogs. Everything else about menu, files and questions
 * is tested faster with a made-up host in `PageUiTest` (`app`).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class WebEditorTest(private val kind: BrowserKind) {
    private lateinit var browser: BrowserSession
    protected val session get() = browser

    @BeforeAll
    fun start() {
        browser = BrowserSession(kind)
    }

    @AfterAll
    fun stop() = browser.close()

    protected val customer = Diagram(
        tables = listOf(Table("t1", "customer", Bounds(100, 100, 200, 100), columns = listOf(Column("c1", "id", "bigint", notNull = true, primaryKey = true)))),
    )

    private fun names(d: Diagram) = d.tables.map { it.name }

    @Test
    fun `an opened file is changed and saved`() = browser.page("save") {
        chooseFile("shop.erm2", NativeFormat.write(customer)) { menu("file", Txt.appMain.open) }
        waitForTitle("shop.erm2 – ERMaster2")
        clickDiagram()
        clickField("#element-name")
        press("ControlOrMeta+a")
        type("client")
        waitForTitle("* shop.erm2 – ERMaster2")
        press("ControlOrMeta+s")
        waitForTitle("shop.erm2 – ERMaster2")
        assertEquals(listOf("client"), names(saved("shop.erm2")))
    }

    @Test
    fun `an erm file is read and saved as erm2`() = browser.page("erm") {
        val erm = Files.readString(Path.of(System.getProperty("ermaster2.corpus"), "public/erm/schoolapp.erm"))
        chooseFile("schoolapp.erm", erm) { press("ControlOrMeta+o") }
        // read, but not yet stored as a model of ERMaster2
        waitForTitle("* schoolapp.erm – ERMaster2")
        press("ControlOrMeta+s")
        // where the page cannot ask for a place, it asks for the name
        if (kind != BrowserKind.CHROMIUM) {
            waitFor("#question-name")
            pause()
            press("Enter")
        }
        waitForTitle("schoolapp.erm2 – ERMaster2")
        assertEquals(setOf("STUDENTS", "RECORDS", "SUBJECTS", "SEMESTERS"), names(saved("schoolapp.erm2")).toSet())
    }

    @Test
    fun `pasted SQL becomes a model`() = browser.page("sql") {
        menu("file", Txt.editorPage.pasteSql)
        waitFor("#sql-text")
        pause() // the field gets the focus by itself
        page.keyboard().insertText("CREATE TABLE `customer` (`id` int AUTO_INCREMENT PRIMARY KEY) ENGINE=InnoDB;\nCREATE TABLE `tag` (`id` int);")
        // once more by the clipboard, as people do it
        press("ControlOrMeta+a")
        press("ControlOrMeta+x")
        press("ControlOrMeta+v")
        clickText(Txt.sqlImport.databaseRecognized) // waits for it
        clickText(Txt.common.import)
        waitForTitle("* ${Txt.editorState.untitled} – ERMaster2")
        press("ControlOrMeta+s")
        val name = "${Txt.editorState.untitled}.erm2"
        if (kind != BrowserKind.CHROMIUM) {
            waitFor("#question-name")
            pause()
            press("Enter")
        }
        waitForTitle("$name – ERMaster2")
        val model = saved(name)
        assertEquals(Database.MYSQL, model.database)
        assertEquals(setOf("customer", "tag"), names(model).toSet())
    }

    @Test
    fun `after an error the dialog for SQL goes on taking the keys`() = browser.page("no-sql") {
        menu("file", Txt.editorPage.pasteSql)
        waitFor("#sql-text")
        pause()
        type("hello")
        press("Tab") // to a button, not into the text
        assertEquals("hello", element("#sql-text").textContent()?.trim())
        clickText(Txt.common.import)
        waitFor("#question")
        press("Enter")
        element("#question").waitFor(HIDDEN)
        clickField("#sql-text")
        type("x")
        assertContains(fieldText(), "x")
        press("Escape")
        element("#sql-paste").waitFor(HIDDEN)
    }

    /** SQL Server Management Studio writes UTF-16. */
    @Test
    fun `an SQL file of a link is read`() = browser.page("link", file = "größe.sql" to "\uFEFFCREATE TABLE größe (id INT);".toByteArray(Charsets.UTF_16LE), start = "#sql-import") {
        clickText(Txt.common.import)
        waitForTitle("* größe.sql – ERMaster2")
        page.getByText(Pattern.compile("^SQL .* 1 ")).first().waitFor()
    }

    /** A text field would take minutes for a dump. */
    @Test
    fun `a long script is pasted and imported in seconds`() = browser.page("long") {
        val sql = Files.readString(Path.of(System.getProperty("ermaster2.corpus"), "public/sqlserver/adventureworks.sql"))
        menu("file", Txt.editorPage.pasteSql)
        waitFor("#sql-text")
        pause()
        val start = System.nanoTime()
        paste(sql)
        clickText(Txt.sqlImport.databaseRecognized)
        clickText(Txt.common.import)
        waitForTitle("* ${Txt.editorState.untitled} – ERMaster2")
        val seconds = (System.nanoTime() - start) / 1_000_000_000
        assertTrue(seconds < 20, "took $seconds s")
    }

    /** "Your SQL stays in your browser": it is in no address and no request. */
    @Test
    fun `SQL from the website becomes a diagram without leaving the browser`() = browser.page("site", path = "site/de/index.html", start = "#sqlText") {
        page.fill("#sqlText", "CREATE TABLE secret_customer (id bigserial PRIMARY KEY);\nCREATE TABLE purchase (id bigserial, customer_id bigint REFERENCES secret_customer);")
        page.click("#sqlForm button[type=submit]")
        waitForTitle("* ${Txt.editorState.untitled} – ERMaster2")
        page.getByText(Txt.pageState.sqlImported(tables = 2, relationships = 1)).first().waitFor()
        assertTrue(page.url().endsWith("/site/viewer/?sql"), page.url())
        assertTrue(requests.any { ".wasm" in it })
        assertEquals(emptyList(), requests.filter { "secret_customer" in it || "purchase" in it })
        page.navigate(page.url().replace("?sql", "?sql&database=sqlite"))
        waitForTitle("* ${Txt.editorState.untitled} – ERMaster2")
    }

    @Test
    fun `SQL too long to hand over says what to do instead`() = browser.page("site-long", path = "site/index.html", start = "#sqlText") {
        page.click("#sqlExample")
        assertContains(page.inputValue("#sqlText"), "CREATE TABLE order_item")
        // as the browser does for more than about 5 million characters, which would keep the text field busy for too long here
        page.evaluate("() => { Storage.prototype.setItem = () => { throw new DOMException('full', 'QuotaExceededError'); }; }")
        page.click("#sqlForm button[type=submit]")
        waitFor("#sqlFailed:visible")
        assertTrue(page.url().endsWith("index.html"), page.url())
    }

    @Test
    fun `the example of the website becomes a diagram, and going back finds it again`() = browser.page("site-example", path = "site/index.html", start = "#sqlText") {
        page.click("#sqlExample")
        val example = page.inputValue("#sqlText")
        assertContains(example, "CREATE TABLE order_item")
        page.click("#sqlForm button[type=submit]")
        page.getByText(Txt.pageState.sqlImported(tables = 4, relationships = 3)).first().waitFor()
        page.onDialog { it.accept() } // the browser asks about the unsaved diagram
        page.goBack()
        page.waitForFunction("sql => document.getElementById('sqlText')?.value === sql", example)
    }

    /** The links name the database, since not every script tells it. */
    @Test
    fun `the schemas on the website open as diagrams`() = browser.page("site-schemas", path = "site/index.html", start = "#sql") {
        val links = page.locator("#sql table a").all().map { it.getAttribute("href")!! }
        assertEquals(5, links.size)
        val site = page.url().substringBeforeLast('/') + "/"
        for (link in links) {
            page.navigate(site + link)
            waitForTitle("* ${link.substringAfterLast('/').substringBefore('&')} – ERMaster2")
            page.getByText(Pattern.compile("^SQL importiert: [1-9]")).first().waitFor()
        }
    }

    /** The queries for people without a script; the database tests run them. */
    @Test
    fun `the website shows the query of each database`() = browser.page("site-query", path = "site/de/index.html", start = "#sql") {
        page.click("#sqlQuery summary")
        for (database in Database.entries) {
            page.selectOption("#queryDatabase", database.id)
            val query = Files.readString(Path.of("../site/queries/${database.id}.sql"))
            page.waitForFunction("sql => document.getElementById('queryText').textContent === sql", query)
            assertEquals(listOf(database.id), page.locator("#queryHints p:visible").all().map { it.getAttribute("data-query") })
            assertTrue(page.locator("#queryFile").getAttribute("href").orEmpty().endsWith("queries/${database.id}.sql"))
        }
        page.click("#queryCopy")
        page.waitForFunction("() => document.getElementById('queryCopy').textContent !== 'Abfrage kopieren'")
    }

    /** The dialog for pasting SQL links there ([org.ermaster2.app.ProjectLinks.queries]). */
    @Test
    fun `the link of the web editor opens the queries on the website`() = browser.page("site-query-link", path = "site/index.html#sqlQuery", start = "#queryText:visible") {
        val query = Files.readString(Path.of("../site/queries/postgresql.sql"))
        page.waitForFunction("sql => document.getElementById('queryText').textContent === sql", query)
        // on the screen, and not behind the header
        page.waitForFunction("() => { const top = document.querySelector('#sqlQuery summary').getBoundingClientRect().top; return top >= document.querySelector('.site-header').getBoundingClientRect().bottom && top < innerHeight; }")
    }

    @Test
    fun `the tab shows the icon of the app`() = browser.page("icon") {
        val icon = page.evaluate("() => fetch(document.querySelector('link[rel=icon]').href).then(r => r.ok ? r.text() : 'status ' + r.status)")
        assertEquals(Files.readString(Path.of("../app/icons/ermaster2.svg")), icon)
    }

    @Test
    fun `the address can ask for the dialog to paste SQL`() = browser.page("sql-link", path = "?sql", start = "#sql-text") {}

    @Test
    fun `a double click opens the properties in a dialog and Esc closes it from a field`() = browser.page("dialog", customer, IN_DIALOGS) {
        waitForTitle("dialog.erm2 – ERMaster2")
        clickDiagram(times = 2)
        waitFor("#properties-dialog")
        clickField("#properties-dialog #element-name")
        type("x")
        waitForTitle("* dialog.erm2 – ERMaster2") // the field has it
        press("Escape")
        element("#properties-dialog").waitFor(HIDDEN)
        // Esc takes back what was typed
        waitForTitle("dialog.erm2 – ERMaster2")
    }

    @Test
    fun `a copied table is pasted, also after a dialog`() = browser.page("paste", customer, IN_DIALOGS) {
        waitForTitle("paste.erm2 – ERMaster2")
        clickDiagram(times = 2)
        waitFor("#properties-dialog")
        press("Escape")
        element("#properties-dialog").waitFor(HIDDEN)
        clickDiagram()
        press("ControlOrMeta+c")
        press("ControlOrMeta+v")
        waitForTitle("* paste.erm2 – ERMaster2")
        press("ControlOrMeta+s")
        waitForTitle("paste.erm2 – ERMaster2")
        assertEquals(2, saved("paste.erm2").tables.size)
    }

    /** Compose would load a font from Google's servers; [BrowserSession.page] fails on any request to another server. */
    @Test
    fun `characters without a font are not asked for elsewhere`() = browser.page("font", customer.copy(tables = customer.tables.map { it.copy(comment = "ลูกค้า", name = "ลูกค้า") })) {
        waitForTitle("font.erm2 – ERMaster2")
        clickDiagram()
        waitFor("#element-name")
        pause(1500.0)
    }

    @Test
    fun `without WebGL2 the page says what to do`() = browser.page("webgl", script = NO_WEBGL2, start = "#loading.problem") {
        assertEquals(Txt.webMain.needsWebGl2, element("#loading p").textContent())
        assertEquals(Txt.webMain.useDesktopApp, element("#loading a").textContent())
        assertEquals("https://github.com/retsb/ermaster2/releases/latest", element("#loading a").getAttribute("href"))
    }

    @Test
    fun `image and SQL are exported`() = browser.page("export", customer) {
        waitForTitle("export.erm2 – ERMaster2")
        menu("file", Txt.common.export, Txt.appMain.imagePng)
        val image = ImageIO.read(downloaded("export.png").inputStream())
        assertTrue(image.width > 200 && image.height > 100, "size of the image: ${image.width} x ${image.height}")
        val colors = (0 until image.width).flatMap { x -> (0 until image.height).map { y -> image.getRGB(x, y) } }.toSet()
        assertTrue(colors.size > 10, "the image is empty, colors: ${colors.size}")
        press("ControlOrMeta+Shift+e")
        clickText(Txt.sqlExportDialog.save)
        assertContains(downloaded("export.sql").decodeToString(), "CREATE TABLE customer")
        press("Escape")
        menu("file", Txt.common.export, Txt.appMain.imageSvg)
        val svg = downloaded("export.svg").decodeToString()
        assertTrue(svg.startsWith("<?xml") && svg.trim().endsWith("</svg>"), svg)
        assertContains(svg, "customer")
        assertContains(svg, "Noto Sans, sans-serif")
    }

    @Test
    fun `an older version is compared and the script saved`() = browser.page("compare", customer) {
        val old = customer.copy(tables = customer.tables.map { it.copy(columns = it.columns + Column("c2", "fax", "text")) })
        chooseFile("old.erm2", NativeFormat.write(old)) { menu("file", Txt.appMain.compareOlder) }
        waitFor("#compare")
        clickText(Txt.compare.showScript)
        waitFor("#migration")
        clickText(Txt.sqlExportDialog.save)
        assertContains(downloaded("compare-migration.sql").decodeToString(), "DROP COLUMN fax")
        press("Escape")
        element("#migration").waitFor(HIDDEN)
        waitForTitle("compare.erm2 – ERMaster2")
    }

    @Test
    fun `Japanese names of the older version load their font`() = browser.page("compare-japanese", customer) {
        fun loaded() = requests.any { "NotoSansJP" in it }
        pause(1500.0)
        assertEquals(false, loaded())
        chooseFile("old.erm2", NativeFormat.write(customer.copy(tables = customer.tables.map { it.copy(name = "顧客") }))) { menu("file", Txt.appMain.compareOlder) }
        waitFor("#compare")
        pause(1000.0)
        assertTrue(loaded())
    }

    private fun WebPage.convert(target: Database) {
        menu("file", Txt.appMain.saveAnotherDatabase)
        click("#convert-${target.id}")
        clickText(Txt.common.saveAs)
        if (kind != BrowserKind.CHROMIUM) {
            waitFor("#question-name")
            pause()
            press("Enter")
        }
    }

    @Test
    fun `the model is saved for another database and opened`() = browser.page("convert", customer) {
        convert(Database.MYSQL)
        clickText(Txt.appMain.openButton)
        waitForTitle("convert-mysql.erm2 – ERMaster2")
        assertEquals(Database.MYSQL, saved("convert-mysql.erm2").database)
    }
}

class ChromiumTest : WebEditorTest(BrowserKind.CHROMIUM) {

    /**
     * Only Chromium can slow down the processor. Without the fix of #250 four of five tries lost letters. Their order does not count: with a much
     * slower processor Compose sometimes swaps two neighbours, in its own text fields too (`docs/decisions.md`).
     */
    @Test
    fun `a slow computer loses no typed letter`() = session.page("slow", customer) {
        waitForTitle("slow.erm2 – ERMaster2")
        clickDiagram()
        clickField("#element-name")
        page.context().newCDPSession(page).send("Emulation.setCPUThrottlingRate", JsonObject().apply { addProperty("rate", 8) })
        val typed = (1..5).map {
            press("ControlOrMeta+a")
            type("client")
            pause(1000.0)
            fieldText()
        }
        assertEquals(List(5) { "ceilnt" }, typed.map { it.toList().sorted().joinToString("") }, "typed: $typed")
    }

    /** Only Chromium gives the page the files; it empties a chosen one before the page hears of it. */
    @Test
    fun `the open file is not replaced by the converted model`() = session.page("convert-same") {
        chooseFile("shop-mysql.erm2", NativeFormat.write(customer)) { menu("file", Txt.appMain.open) }
        waitForTitle("shop-mysql.erm2 – ERMaster2")
        // changed by another program, which must not get lost either
        val changed = NativeFormat.write(customer) + "\n\n"
        page.evaluate("async text => { await window.privateFile('shop-mysql.erm2', text); window.showSaveFilePicker = async o => window.privateFile(o.suggestedName, ''); }", changed)
        menu("file", Txt.appMain.saveAnotherDatabase)
        click("#convert-mysql")
        clickText(Txt.common.saveAs)
        waitFor("#question")
        press("Enter")
        element("#question").waitFor(HIDDEN)
        assertEquals(changed, page.evaluate("async () => (await (await window.privateFile('shop-mysql.erm2')).getFile()).text()"))
        press("Escape")
        press("ControlOrMeta+s")
        waitFor("#question") // the change outside is still asked about
    }

    /** The page has another engine for regular expressions than Java. It is the same in every browser, so one is enough. */
    @Test
    fun `SQL files give the same model as in the app`() = Database.entries.forEach { database ->
        val name = database.id
        val sql = Files.readString(Path.of(System.getProperty("ermaster2.corpus"), "showcase/$name.sql"))
        val expected = DdlImporter.import(sql, database)
        session.page("import-$name") {
            // SQL Server Management Studio writes UTF-16
            if (database == Database.SQLSERVER) chooseFile("$name.sql", "\uFEFF$sql".toByteArray(Charsets.UTF_16LE)) { menu("file", Txt.appMain.open) }
            else chooseFile("$name.sql", sql) { menu("file", Txt.appMain.open) }
            waitFor("#sql-import")
            click("#database-$name")
            clickText(Txt.common.import)
            waitForTitle("* $name.sql – ERMaster2")
            val notes = expected.warnings.size
            if (notes > 0) page.getByText(Pattern.compile("^SQL .*, $notes ")).first().waitFor()
            press("ControlOrMeta+s")
            waitForTitle("$name.erm2 – ERMaster2")
            assertEquals(NativeFormat.write(withoutPlaces(expected.diagram)), NativeFormat.write(withoutPlaces(saved("$name.erm2"))), name)
        }
    }

    /** Without what arranging the tables and the columns of views (JVM only) add. */
    private fun withoutPlaces(d: Diagram) = d.copy(
        tables = d.tables.map { it.copy(bounds = Bounds(0, 0, 0, 0), columns = if (it.isView) emptyList() else it.columns) }, relationships = d.relationships.map { it.copy(bendpoints = emptyList()) },
    )
}
class FirefoxTest : WebEditorTest(BrowserKind.FIREFOX)
class WebkitTest : WebEditorTest(BrowserKind.WEBKIT)

private val IN_DIALOGS = mapOf("properties-in-dialogs" to "true")
private const val NO_WEBGL2 = """
const context = HTMLCanvasElement.prototype.getContext;
HTMLCanvasElement.prototype.getContext = function (type, ...more) { return type === 'webgl2' ? null : context.call(this, type, ...more); };
"""
private val HIDDEN = Locator.WaitForOptions().setState(WaitForSelectorState.HIDDEN)
