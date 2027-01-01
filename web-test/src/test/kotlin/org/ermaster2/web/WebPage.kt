package org.ermaster2.web

import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Download
import com.microsoft.playwright.Keyboard
import com.microsoft.playwright.Locator
import com.microsoft.playwright.Mouse
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.Route
import com.microsoft.playwright.TimeoutError
import com.microsoft.playwright.options.FilePayload
import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.SimpleFileServer
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.Diagram
import java.net.InetSocketAddress
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.regex.Pattern
import kotlin.test.assertEquals

enum class BrowserKind { CHROMIUM, FIREFOX, WEBKIT }

/** One browser with a server of its own for the built page; `/models/` holds what the tests put there. */
class BrowserSession(val kind: BrowserKind) : AutoCloseable {
    private val models: Path = Files.createTempDirectory("ermaster2-models")
    private val threads = Executors.newCachedThreadPool()
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/", SimpleFileServer.createFileHandler(Path.of(System.getProperty("ermaster2.page"))))
        // the website around it, as .github/assemble-site.sh puts it together
        createContext("/site/", SimpleFileServer.createFileHandler(Path.of("../site").toRealPath()))
        createContext("/site/viewer/", SimpleFileServer.createFileHandler(Path.of(System.getProperty("ermaster2.page"))))
        createContext("/site/viewer/examples/", SimpleFileServer.createFileHandler(Path.of(System.getProperty("ermaster2.corpus"), "public").toRealPath()))
        createContext("/models/", SimpleFileServer.createFileHandler(models.toRealPath()))
        executor = threads
        start()
    }
    val address = "http://127.0.0.1:${server.address.port}/"
    private val playwright = Playwright.create()
    private val browser: Browser = when (kind) {
        // WebGL2 without a graphics card
        BrowserKind.CHROMIUM -> playwright.chromium().launch(BrowserType.LaunchOptions().setArgs(listOf("--use-angle=swiftshader", "--enable-unsafe-swiftshader")))
        // headless it has WebGL2 only with a graphics card; in a window (in CI on a virtual screen) it computes it in software
        BrowserKind.FIREFOX -> playwright.firefox().launch(BrowserType.LaunchOptions().setHeadless(!System.getProperty("ermaster2.firefoxWindow").toBoolean()))
        BrowserKind.WEBKIT -> playwright.webkit().launch()
    }

    /** Runs [test] on a new page with nothing stored; [model] or [file] is opened through the address, or [path] of the server; [script] runs before the page, which is there with the element [start]. Fails on errors in the page and on requests to other servers. */
    fun page(name: String, model: Diagram? = null, settings: Map<String, String> = emptyMap(), script: String = "", start: String = "#menu-file", path: String = "", file: Pair<String, ByteArray>? = null, test: WebPage.() -> Unit) {
        val linked = file ?: model?.let { "$name.erm2" to NativeFormat.write(it).toByteArray() }
        val query = linked?.let { (linkedName, content) -> "?file=models/${URLEncoder.encode(linkedName.also { Files.write(models.resolve(it), content) }, Charsets.UTF_8)}" }.orEmpty()
        browser.newContext(Browser.NewContextOptions().setViewportSize(1300, 800).setLocale("de-DE").setAcceptDownloads(true)).use { context ->
            val faults = mutableListOf<String>()
            val requests = CopyOnWriteArrayList<String>()
            if (path.startsWith("site/")) {
                // pictures are put there later, and the release is asked for at GitHub
                context.route("**/site/assets/**") { it.fulfill(Route.FulfillOptions().setStatus(200)) }
                context.route("$GITHUB**") { it.fulfill(Route.FulfillOptions().setStatus(200).setContentType("application/json").setBody("{}")) }
            }
            context.onRequest { requests += it.url() + "\n" + it.postData().orEmpty() }
            context.onRequest { if (!it.url().startsWith(address) && !(path.startsWith("site/") && it.url().startsWith(GITHUB)) && !it.url().startsWith("blob:") && !it.url().startsWith("data:")) faults += "request to ${it.url()}" }
            context.addInitScript(settings.entries.joinToString("\n") { (key, value) -> "localStorage.setItem('ermaster2.$key', '$value');" })
            if (script.isNotEmpty()) context.addInitScript(script)
            // Playwright cannot drive Chromium's file dialogs: they hand out files of the page's private file system instead
            if (kind == BrowserKind.CHROMIUM) context.addInitScript(PRIVATE_FILES)
            context.setDefaultTimeout(30_000.0) // a busy CI machine starts three browsers at once
            val page = context.newPage()
            page.onPageError { faults += "exception: $it" }
            page.onConsoleMessage { if (it.type() == "error") faults += "console: ${it.text()}" }
            try {
                page.navigate(address + path + query)
                WebPage(kind, page, requests).apply { waitFor(start) }.test()
                assertEquals(emptyList(), faults, "faults of the page")
            } catch (e: Throwable) {
                val shot = Path.of(System.getProperty("ermaster2.shots"), "${kind.name.lowercase()}-$name.png")
                runCatching { page.screenshot(Page.ScreenshotOptions().setPath(shot)) }.onFailure(e::addSuppressed)
                if (faults.isEmpty()) throw e
                throw AssertionError("${e.message}\nFaults of the page: $faults", e)
            }
        }
    }

    override fun close() {
        playwright.close()
        server.stop(0)
        threads.shutdown()
        models.toFile().deleteRecursively()
    }
}

/**
 * The editor in a browser. Compose draws on a canvas, but describes its elements for screen readers in the page as well: test tags are
 * the `id` there, so the tests find menus and fields without fixed positions. [requests] are the addresses the page asked for, with what it sent.
 */
class WebPage(val kind: BrowserKind, val page: Page, val requests: List<String>) {
    private val downloads = mutableListOf<Download>()

    init {
        page.onDownload { downloads += it }
    }

    fun element(selector: String): Locator = page.locator(selector).first()
    fun waitFor(selector: String) = element(selector).waitFor()

    /** Clicks where the element is; the canvas, not the element, takes the click. */
    fun click(target: Locator, times: Int = 1) {
        target.waitFor()
        val (x, y) = center(target)
        page.mouse().move(x, y)
        page.mouse().click(x, y, Mouse.ClickOptions().setClickCount(times))
        pause()
    }

    private fun center(target: Locator): Pair<Double, Double> = target.boundingBox()!!.run { x + width / 2 to y + height / 2 }

    fun click(selector: String) = click(element(selector))

    /** Clicks a text field and waits until it takes the keys; before that they would go to the canvas. */
    fun clickField(selector: String) {
        click(selector)
        page.waitForFunction(
            """() => {
                $FOCUSED
                return e && (e.isContentEditable || e.matches('input, textarea'));
            }""",
        )
    }

    /** What stands in the text field that has the focus. */
    fun fieldText(): String = page.evaluate("() => { $FOCUSED return e.value || e.innerText; }").toString().trim()

    /** Pastes [text] as the browser would, without the clipboard. Firefox takes `data` and `dataType` instead of `clipboardData`. */
    fun paste(text: String) {
        page.evaluate(
            """text => {
                $FOCUSED
                const clipboardData = new DataTransfer();
                clipboardData.setData('text/plain', text);
                e.dispatchEvent(new ClipboardEvent('paste', { clipboardData, dataType: 'text/plain', data: text, bubbles: true, composed: true, cancelable: true }));
            }""",
            text,
        )
        pause()
    }

    /** The element whose text starts with [text]: that of a menu entry goes on with its shortcut. */
    fun clickText(text: String) = click(page.getByText(Pattern.compile("^" + text.replace(JS_SPECIAL, "\\\\$0"))).first())
    fun menu(menu: String, vararg entries: String) {
        click("#menu-$menu")
        entries.forEach(::clickText)
    }

    /** The middle of the canvas, where the only table of a model lies after opening. */
    fun clickDiagram(times: Int = 1) = click(element("#diagram"), times)

    fun press(key: String) {
        page.keyboard().press(key)
        pause()
    }

    /** As fast as a person types. */
    fun type(text: String) {
        page.keyboard().type(text, Keyboard.TypeOptions().setDelay(50.0))
        pause()
    }

    /** A person needs a moment between two steps, and the page a frame or two. */
    fun pause(ms: Double = 300.0) = page.waitForTimeout(ms)

    fun waitForTitle(title: String) {
        try {
            page.waitForFunction("t => document.title === t", title)
        } catch (e: TimeoutError) {
            throw AssertionError("title of the page: expected <$title>, was <${page.title()}>", e)
        }
    }

    /** Chooses a file of this [name] and [content] in the dialog that [action] opens. */
    fun chooseFile(name: String, content: String, action: () -> Unit) = chooseFile(name, content.toByteArray(), action)

    fun chooseFile(name: String, content: ByteArray, action: () -> Unit) {
        if (kind == BrowserKind.CHROMIUM) {
            val base64 = Base64.getEncoder().encodeToString(content)
            page.evaluate("async ([name, data]) => { await window.privateFile(name, Uint8Array.from(atob(data), c => c.charCodeAt(0))); window.fileToOpen = name; }", listOf(name, base64))
            action()
        } else {
            page.waitForFileChooser { action() }.setFiles(FilePayload(name, "application/octet-stream", content))
        }
    }

    /** What was saved as [name]: written to the file by Chromium, a download elsewhere. */
    fun saved(name: String): Diagram = NativeFormat.read(
        if (kind == BrowserKind.CHROMIUM) page.evaluate("async name => (await (await window.privateFile(name)).getFile()).text()", name) as String
        else downloaded(name).decodeToString(),
    )

    /** Waits for the download called [name]. */
    fun downloaded(name: String): ByteArray {
        val end = System.nanoTime() + 30_000_000_000
        while (true) {
            downloads.lastOrNull { it.suggestedFilename() == name }?.let { return Files.readAllBytes(it.path()) }
            if (System.nanoTime() > end) throw AssertionError("no download of $name, only of ${downloads.map { it.suggestedFilename() }}")
            pause(50.0)
        }
    }
}

private const val GITHUB = "https://api.github.com/"

/** `e` is the element with the focus, also within the parts of the page Compose closes off. */
private const val FOCUSED = """
let e = document.activeElement;
while (e && e.shadowRoot && e.shadowRoot.activeElement) e = e.shadowRoot.activeElement;
"""

/** The pattern runs in the browser, which does not know Java's way of quoting. */
private val JS_SPECIAL = Regex("""[.*+?^$\\{}()|\[\]\\]""")

private const val PRIVATE_FILES = """
window.privateFile = async (name, text) => {
    const handle = await (await navigator.storage.getDirectory()).getFileHandle(name, { create: true });
    if (text !== undefined) { const out = await handle.createWritable(); await out.write(text); await out.close(); }
    return handle;
};
window.showOpenFilePicker = async () => [await window.privateFile(window.fileToOpen)];
window.showSaveFilePicker = async options => window.privateFile(options.suggestedName);
"""
