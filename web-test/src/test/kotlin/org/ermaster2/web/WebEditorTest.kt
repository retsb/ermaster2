package org.ermaster2.web

import com.microsoft.playwright.Locator
import com.microsoft.playwright.options.WaitForSelectorState
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import java.nio.file.Files
import java.nio.file.Path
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

    @BeforeAll
    fun start() {
        browser = BrowserSession(kind)
    }

    @AfterAll
    fun stop() = browser.close()

    private val customer = Diagram(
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
        menu("export", Txt.appMain.imagePng)
        val image = ImageIO.read(downloaded("export.png").inputStream())
        assertTrue(image.width > 200 && image.height > 100, "size of the image: ${image.width} x ${image.height}")
        val colors = (0 until image.width).flatMap { x -> (0 until image.height).map { y -> image.getRGB(x, y) } }.toSet()
        assertTrue(colors.size > 10, "the image is empty, colors: ${colors.size}")
        press("ControlOrMeta+Shift+e")
        clickText(Txt.sqlExportDialog.save)
        assertContains(downloaded("export.sql").decodeToString(), "CREATE TABLE customer")
    }
}

class ChromiumTest : WebEditorTest(BrowserKind.CHROMIUM)
class FirefoxTest : WebEditorTest(BrowserKind.FIREFOX)
class WebkitTest : WebEditorTest(BrowserKind.WEBKIT)

private val IN_DIALOGS = mapOf("properties-in-dialogs" to "true")
private const val NO_WEBGL2 = """
const context = HTMLCanvasElement.prototype.getContext;
HTMLCanvasElement.prototype.getContext = function (type, ...more) { return type === 'webgl2' ? null : context.call(this, type, ...more); };
"""
private val HIDDEN = Locator.WaitForOptions().setState(WaitForSelectorState.HIDDEN)
