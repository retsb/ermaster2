package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.ermaster2.edit.DatabaseConversion
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.readText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The web editor's menu, files and questions (#226), with a made-up browser around it; its own file functions are tried in real browsers. */
@OptIn(ExperimentalTestApi::class)
class PageUiTest {

    private class Host(override val ownsFiles: Boolean = true, override val asksWhere: Boolean = true) : PageHost {
        override val language = "de-DE"
        val settings = mutableMapOf<String, String>()
        val saved = mutableListOf<Triple<FilePath?, String, String>>()
        val exported = mutableListOf<String>()
        var document: PageDocument? = null
        var answer: suspend (name: String, overwrite: Boolean) -> SaveResult = { name, _ -> SaveResult.Saved(Path.of(name), downloaded = false) }
        lateinit var unsaved: () -> Boolean
        lateinit var dark: (Boolean) -> Unit

        override fun followDark(onChange: (Boolean) -> Unit) { dark = onChange; onChange(false) }
        override fun setting(key: String) = settings[key]
        override fun keepSetting(key: String, value: String) { settings[key] = value }
        var chosen: CompletableDeferred<PageDocument?>? = null
        var onlyModels = false
        override suspend fun open(onlyModels: Boolean): PageDocument? {
            this.onlyModels = onlyModels
            return chosen?.await() ?: document
        }
        var not: FilePath? = null
        override suspend fun save(file: FilePath?, name: String, text: String, overwrite: Boolean, not: FilePath?): SaveResult {
            saved += Triple(file, name, text)
            this.not = not
            return answer(name, overwrite)
        }
        override fun export(name: String, bytes: ByteArray, type: String) { exported += name }
        override fun askBeforeLeaving(unsaved: () -> Boolean) { this.unsaved = unsaved }
        override fun show(url: String) = Unit
    }

    private fun page(host: Host) = PageState(host, CoroutineScope(Dispatchers.Unconfined))

    private fun table(name: String, d: Diagram = Diagram()) =
        DiagramEdits.addTable(d, 10, 10).let { (next, id) -> next.copy(tables = next.tables.map { if (it.id == id) it.copy(name = name) else it }) }

    private fun document(name: String, diagram: Diagram = table("t")) = PageDocument(Path.of(name), NativeFormat.write(diagram))

    private fun PageState.draw() = editor.edit { table("extra${it.tables.size}", it) }

    @AfterTest
    fun reset() {
        Texts.language = Language.GERMAN
        Appearance.dark = false
    }

    @Test
    fun `an unchanged model is replaced without a question`() {
        val host = Host()
        val page = page(host)
        page.open(document("a.erm2"))
        host.document = document("b.erm2")
        page.open()
        assertNull(page.question)
        assertEquals("b.erm2", page.editor.name)
        assertFalse(host.unsaved())
    }

    @Test
    fun `unsaved changes are asked about before another file takes their place`() {
        val host = Host()
        val page = page(host)
        page.open(document("a.erm2"))
        page.draw()
        assertTrue(host.unsaved())

        page.open(document("b.erm2"))
        assertEquals(listOf("Speichern", "Verwerfen", "Abbrechen"), page.question!!.options)
        page.question!!.cancel()
        assertEquals("a.erm2", page.editor.name)
        assertEquals(0, host.saved.size)

        page.open(document("b.erm2"))
        page.question!!.answer(0)
        assertEquals(listOf("a.erm2"), host.saved.map { it.second })
        assertEquals("b.erm2", page.editor.name)

        page.draw()
        page.open(document("c.erm2"))
        page.question!!.answer(1)
        assertEquals("c.erm2", page.editor.name)
        assertEquals(1, host.saved.size)
    }

    @Test
    fun `a file that cannot be saved keeps the model`() {
        val host = Host().apply { answer = { _, _ -> SaveResult.Failed("voll") } }
        val page = page(host)
        page.open(document("a.erm2"))
        page.draw()
        page.open(document("b.erm2"))
        page.question!!.answer(0)
        assertEquals("Speichern fehlgeschlagen:\nvoll", page.question!!.text)
        page.question!!.cancel()
        assertEquals("a.erm2", page.editor.name)
        assertTrue(page.editor.dirty)
    }

    @Test
    fun `a file dropped while a dialog is open is ignored`() {
        val page = page(Host())
        page.open(document("a.erm2"))
        page.dialog = PageDialog.SQL_EXPORT
        page.open(document("b.erm2"))
        assertEquals("a.erm2", page.editor.name)
    }

    @Test
    fun `a linked file waits for the end of a dialog and asks about what was drawn`() {
        val page = page(Host())
        page.dialog = PageDialog.ABOUT
        page.openLinked(document("b.erm2"))
        page.draw()
        assertNull(page.question)
        page.dialog = null
        Snapshot.sendApplyNotifications()
        page.question!!.answer(1)
        assertEquals("b.erm2", page.editor.name)
    }

    @Test
    fun `opening can be asked for again when the browser showed no dialog`() {
        val host = Host()
        val page = page(host)
        val first = CompletableDeferred<PageDocument?>()
        host.chosen = first
        page.open()
        host.chosen = CompletableDeferred(document("b.erm2"))
        page.open()
        first.complete(document("a.erm2"))
        assertEquals("b.erm2", page.editor.name)
    }

    private val sql = "CREATE TABLE customer (id bigserial PRIMARY KEY, name text);\nCREATE TABLE purchase (id bigserial PRIMARY KEY, customer_id bigint REFERENCES customer);"

    @Test
    fun `an SQL file becomes a model once its database is confirmed`() {
        val host = Host()
        val page = page(host)
        page.open(document("a.erm2"))
        page.draw()
        page.open(PageDocument(Path.of("shop.SQL"), sql))
        assertEquals("Ungespeicherte Änderungen", page.question!!.title)
        page.question!!.answer(1)
        assertEquals(PageDialog.SQL_FILE, page.dialog)
        page.importSql(page.sqlFile!!.text, Database.POSTGRESQL, page.sqlFile!!.file)
        assertNull(page.dialog)
        assertNull(page.sqlFile)
        assertEquals("shop.SQL", page.editor.name)
        assertEquals("SQL importiert: 2 Tabellen, 1 Beziehungen", page.editor.message)
        assertTrue(page.editor.diagram.tables[0].bounds.x != page.editor.diagram.tables[1].bounds.x || page.editor.diagram.tables[0].bounds.y != page.editor.diagram.tables[1].bounds.y)
        assertTrue(host.unsaved(), "the model is not stored yet")
        page.save()
        assertNull(host.saved.single().first)
        assertEquals("shop.erm2", host.saved.single().second)
    }

    @Test
    fun `SQL without a table keeps the dialog and the model`() {
        val page = page(Host())
        page.open(document("a.erm2"))
        page.pasteSql()
        page.importSql("Hello, this is no SQL at all.", Database.MYSQL)
        assertTrue(page.question!!.text.startsWith("Das SQL enthält keine Tabelle, die sich für MySQL lesen lässt."), page.question!!.text)
        page.question!!.cancel()
        assertEquals(PageDialog.PASTE_SQL, page.dialog)
        assertEquals("a.erm2", page.editor.name)
    }

    @Test
    fun `SQL handed over by the website becomes a model at once`() {
        val page = page(Host())
        page.openSql(sql, null)
        assertEquals("Das SQL wird gelesen …", page.editor.message)
        page.importLinkedSql()
        assertNull(page.dialog)
        assertEquals("SQL importiert: 2 Tabellen, 1 Beziehungen", page.editor.message)
        assertEquals(Database.POSTGRESQL, page.editor.diagram.database)

        page.openSql("CREATE TABLE t (id int);", Database.SQLITE, Path.of("t.sql"))
        page.question!!.answer(1)
        page.importLinkedSql()
        assertEquals("t.sql" to Database.SQLITE, page.editor.name to page.editor.diagram.database)
    }

    @Test
    fun `SQL handed over that cannot be read at once stays in the dialog`() {
        val page = page(Host())
        page.openSql("CREATE TABLE t (id int);", null) // could be any database
        page.importLinkedSql()
        assertEquals(PageDialog.PASTE_SQL to "CREATE TABLE t (id int);", page.dialog to page.pastedSql)
        assertNull(page.question)
        page.dialog = null
        page.openSql("Hello", Database.MYSQL)
        page.importLinkedSql()
        assertTrue(page.question!!.text.startsWith("Das SQL enthält keine Tabelle"), page.question!!.text)
        page.question!!.cancel()
        assertEquals(PageDialog.PASTE_SQL to "Hello", page.dialog to page.pastedSql)
        assertEquals(Database.MYSQL, page.linkedDatabase, "chosen on the website")
        page.dialog = null
        page.openSql("Hello", Database.MYSQL, Path.of("hello.sql"))
        page.importLinkedSql()
        page.question!!.cancel()
        assertEquals(PageDialog.SQL_FILE to "Hello", page.dialog to page.sqlFile!!.text)
        page.closeSqlDialog()
        page.pasteSql()
        assertEquals("" to null, page.pastedSql to page.linkedDatabase, "the menu starts with an empty field")
        page.dialog = null
        // the address may name a database for a model as well
        page.openLinked(document("a.erm2"), Database.MYSQL)
        assertEquals("a.erm2", page.editor.name)
        assertNull(page.linkedSql)
    }

    @Test
    fun `after an error the dialog keeps the database chosen before`() = runDesktopComposeUiTest(width = 860, height = 580) {
        setContent { AppTheme { Surface { SqlPastePanel(Database.POSTGRESQL, { _, _ -> }, "Hello", Database.ORACLE) {} } } }
        onNodeWithTag("sql-text").assertTextContains("Hello")
        onNodeWithTag("database-oracle").assertIsSelected()
    }

    @Test
    fun `an SQL file dropped onto the dialog for pasting is added there`() {
        val page = page(Host())
        page.pasteSql()
        var added = ""
        PasteTarget.add = { added += it }
        page.open(PageDocument(Path.of("shop.sql"), sql))
        page.open(document("b.erm2"))
        PasteTarget.close()
        assertEquals(sql, added)
        assertEquals(PageDialog.PASTE_SQL, page.dialog)
    }

    @Test
    fun `the database of pasted SQL is recognized and can be changed`() = runDesktopComposeUiTest(width = 860, height = 580) {
        var imported: Pair<String, Database>? = null
        setContent { AppTheme { Surface { SqlPastePanel(Database.POSTGRESQL, { text, database -> imported = text to database }) {} } } }
        onNodeWithText("Importieren").assertIsNotEnabled()
        onNodeWithTag("sql-text").performTextInput("CREATE TABLE `t` (`id` int AUTO_INCREMENT PRIMARY KEY) ENGINE=InnoDB;")
        waitUntil { onAllNodesWithText("Datenbank (am SQL erkannt)").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("database-mysql").assertIsSelected()
        manualShot("sql-paste") { onRoot().captureToImage().toAwtImage() }
        onNodeWithTag("database-mariadb").performClick()
        onNodeWithTag("sql-text").performTextInput("-- x\n")
        mainClock.advanceTimeBy(1000)
        onNodeWithTag("database-mariadb").assertIsSelected()
        onNodeWithText("Importieren").performClick()
        waitUntil { imported != null }
        assertEquals(Database.MARIADB, imported!!.second)
    }

    // ------------------------------------------------------------ Other versions

    private fun opened(host: Host, diagram: Diagram = table("t")) = page(host).apply { open(document("shop.erm2", diagram)) }

    @Test
    fun `an older version is compared and its script downloaded`() {
        val host = Host()
        val page = opened(host, table("extra", table("t")))
        host.document = document("old.erm2")
        page.compareOlder()
        assertTrue(host.onlyModels)
        val older = assertNotNull(page.editor.comparison)
        assertEquals("Vergleich mit old.erm2", older.title)
        assertEquals("shop.erm2", page.editor.name, "the open model stays")
        page.showMigration()
        assertEquals(PageDialog.MIGRATION, page.dialog)
        page.saveMigration(older, "ALTER")
        assertEquals(listOf("shop-migration.sql"), host.exported)
        page.dialog = null
        page.endComparison()
        assertNull(page.editor.comparison)
        assertNull(page.question)
    }

    @Test
    fun `a version for another database or a file that is no model is not compared`() {
        val host = Host()
        val page = opened(host)
        for (document in listOf(document("old.erm2", table("t").copy(database = Database.MYSQL)), PageDocument(Path.of("old.erm2"), "hello"))) {
            host.document = document
            page.compareOlder()
            assertEquals("Fehler", page.question!!.title)
            page.question!!.cancel()
            assertNull(page.editor.comparison)
        }
    }

    @Test
    fun `tracked changes are not lost without a question`() {
        val host = Host()
        val page = opened(host)
        page.trackChanges()
        assertFalse(host.unsaved())
        page.draw()
        page.save()
        assertFalse(page.editor.losesWork)
        assertTrue(host.unsaved(), "leaving the page would lose them")
        for (action in listOf(page::newModel, page::pasteSql, page::trackChanges, page::endComparison, page::compareOlder, { page.open(document("b.erm2")) })) {
            host.document = document("old.erm2")
            val before = page.editor to page.editor.comparison
            action()
            assertEquals("Verfolgte Änderungen", page.question!!.title)
            page.question!!.cancel()
            assertEquals(before, page.editor to page.editor.comparison)
            assertNull(page.dialog)
        }
        page.saveMigration(page.editor.comparison!!, "ALTER")
        assertFalse(host.unsaved(), "the script has them")
        page.draw()
        page.endComparison()
        page.question!!.answer(0)
        assertNull(page.editor.comparison)
    }

    private fun PageState.convert(target: Database) =
        saveConverted(target, mapOf("text" to 1), DatabaseConversion.convert(editor.diagram, target, emptyMap()))

    @Test
    fun `the model for another database gets a file of its own and can be opened`() {
        val host = Host()
        val page = opened(host)
        for (open in listOf(false, true)) {
            page.dialog = PageDialog.CONVERT
            page.convert(Database.MYSQL)
            val (file, name, text) = host.saved.last()
            assertNull(file)
            assertEquals("shop-mysql.erm2", name)
            assertEquals(Path.of("shop.erm2"), host.not)
            assertEquals(Database.MYSQL, NativeFormat.read(text).database)
            assertNull(page.dialog)
            assertEquals("Das Modell für MySQL ist gespeichert:\nshop-mysql.erm2\n\nJetzt öffnen?", page.question!!.text)
            page.question!!.answer(if (open) 0 else 1)
            assertEquals(if (open) Database.MYSQL else Database.POSTGRESQL, page.editor.diagram.database)
        }
        assertEquals("shop-mysql.erm2", page.editor.name)
        assertFalse(page.editor.dirty)
    }

    @Test
    fun `a browser without a dialog for saving asks for the name of the converted model`() {
        val host = Host(asksWhere = false)
        val page = opened(host)
        page.dialog = PageDialog.CONVERT
        page.convert(Database.H2)
        assertEquals("shop-h2.erm2", page.question!!.name)
        page.question!!.cancel()
        assertEquals(PageDialog.CONVERT, page.dialog, "the choices stay")
        assertTrue(host.saved.isEmpty())
    }

    @Test
    fun `the file of the open model is no place for the converted one`() {
        val host = Host()
        val page = opened(host)
        for (restored in listOf(true, false)) {
            host.answer = { _, _ -> SaveResult.Excluded(Path.of("shop.erm2").takeIf { restored }) }
            page.dialog = PageDialog.CONVERT
            page.convert(Database.MYSQL)
            assertContains(page.question!!.text, if (restored) "braucht eine eigene Datei" else "Speichere das offene Modell jetzt.")
            page.question!!.cancel()
            assertEquals(PageDialog.CONVERT, page.dialog)
            assertEquals(!restored, page.editor.dirty)
            assertEquals(!restored, host.unsaved())
        }
        page.dialog = null
        host.answer = { name, _ -> SaveResult.Saved(Path.of(name), downloaded = false) }
        page.save()
        assertFalse(page.editor.dirty)
    }

    @Test
    fun `a second click does not save the converted model twice`() {
        val answer = CompletableDeferred<SaveResult>()
        val host = Host()
        val page = opened(host)
        host.answer = { _, _ -> answer.await() }
        page.convert(Database.MYSQL)
        page.convert(Database.MYSQL)
        answer.complete(SaveResult.Cancelled)
        assertEquals(1, host.saved.size)
        page.convert(Database.MYSQL)
        assertEquals(2, host.saved.size, "cancelled, it can be tried again")
    }

    @Test
    fun `an older version chosen late belongs to the model that is open then`() {
        val host = Host()
        val page = opened(host)
        val chosen = CompletableDeferred<PageDocument?>()
        host.chosen = chosen
        page.compareOlder()
        page.open(document("b.erm2"))
        chosen.complete(document("old.erm2"))
        assertEquals("b.erm2", page.editor.name)
        assertNotNull(page.editor.comparison)
    }

    @Test
    fun `target and choices of the conversion are kept`() {
        val host = Host()
        val settings = PageSettings(host)
        assertEquals(Database.entries.first { it != Database.POSTGRESQL }, settings.convertTarget(Database.POSTGRESQL))
        settings.keepConvert(Database.ORACLE, mapOf("text" to 1, "a=b" to 2))
        val later = PageSettings(host)
        assertEquals(Database.ORACLE, later.convertTarget(Database.POSTGRESQL))
        assertEquals(Database.entries.first { it != Database.ORACLE }, later.convertTarget(Database.ORACLE))
        assertEquals(mapOf("text" to 1, "a=b" to 2), later.convertChoices(Database.ORACLE))
        assertEquals(emptyMap(), later.convertChoices(Database.MYSQL))
    }

    @Test
    fun `the dialog for pasting links to the queries on the website in the language of the page`() = runDesktopComposeUiTest(width = 860, height = 580) {
        val links = mutableListOf<String>()
        setContent { AppTheme { Surface { SqlPastePanel(Database.POSTGRESQL, { _, _ -> }, onLink = { links += it }) {} } } }
        onNodeWithText("Kein Skript zur Hand? Eine Abfrage holt es aus deiner Datenbank").performClick()
        Texts.language = Language.ENGLISH
        waitForIdle()
        onNodeWithTag("sql-queries").performClick()
        assertEquals(listOf("https://retsb.github.io/ermaster2/de/#sqlQuery", "https://retsb.github.io/ermaster2/#sqlQuery"), links)
    }

    @Test
    fun `a long script stays out of the text field`() = runDesktopComposeUiTest(width = 860, height = 580) {
        var imported: String? = null
        setContent { AppTheme { Surface { SqlPastePanel(Database.POSTGRESQL, { text, _ -> imported = text }) {} } } }
        waitForIdle()
        assertFalse(PasteTarget.take(sql), "a short text belongs to the field")
        val long = "$sql\n".repeat(200)
        onNodeWithTag("sql-text").performTextInput("-- first")
        waitForIdle()
        assertTrue(PasteTarget.take(long))
        waitForIdle()
        onNodeWithTag("sql-long").assertTextEquals("402 Zeilen eingefügt. Der Anfang:")
        assertTrue(PasteTarget.take("-- last"), "now also a short one")
        waitForIdle()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", Path.of("build/test-output/sql-paste-long.png").toFile())
        onNodeWithText("Importieren").performClick()
        waitUntil { imported != null }
        assertEquals("-- first\n$long\n-- last", imported)
        onNodeWithText("Leeren").performClick()
        onNodeWithTag("sql-text").assertTextContains("")
        onNodeWithText("Importieren").assertIsNotEnabled()
    }

    @Test
    fun `importing right after pasting does not take the wrong database`() = runDesktopComposeUiTest(width = 1300, height = 800) {
        var imported: Database? = null
        mainClock.autoAdvance = false
        setContent { AppTheme { SqlPastePanel(Database.POSTGRESQL, { _, database -> imported = database }) {} } }
        onNodeWithTag("sql-text").performTextInput("CREATE TABLE t (id NUMBER(10) PRIMARY KEY, name VARCHAR2(20));")
        mainClock.advanceTimeByFrame()
        onNodeWithText("Importieren").performClick()
        repeat(4) { mainClock.advanceTimeByFrame() }
        assertEquals(Database.ORACLE, imported)
    }

    @Test
    fun `an unreadable file shows an error and keeps the model`() {
        val page = page(Host())
        page.open(document("a.erm2"))
        page.open(PageDocument(Path.of("b.erm2"), "nonsense"))
        assertEquals("Fehler", page.question!!.title)
        page.question!!.cancel()
        assertEquals("a.erm2", page.editor.name)
    }

    @Test
    fun `an erm file is saved as a new erm2 file`() {
        val host = Host()
        val page = page(host)
        page.open(PageDocument(Path.of("old.erm"), Path.of("../corpus/public/erm/maihamadb.erm").readText()))
        assertTrue(page.editor.imported)
        page.save()
        assertNull(host.saved.single().first)
        assertEquals("old.erm2", host.saved.single().second)
        assertEquals("old.erm2", page.editor.name)
        assertFalse(page.editor.dirty)
    }

    @Test
    fun `changes made while the file is written stay unsaved`() {
        val written = CompletableDeferred<Unit>()
        val host = Host().apply { answer = { name, _ -> written.await(); SaveResult.Saved(Path.of(name), downloaded = false) } }
        val page = page(host)
        page.open(document("a.erm2"))
        page.draw()
        page.save()
        page.draw()
        written.complete(Unit)
        assertTrue(page.editor.dirty)
        assertTrue(page.editor.message!!.startsWith("Gespeichert: a.erm2"))
    }

    @Test
    fun `changes made while the answer to the question is written are asked about again`() {
        val written = CompletableDeferred<Unit>()
        val host = Host().apply { answer = { name, _ -> written.await(); SaveResult.Saved(Path.of(name), downloaded = false) } }
        val page = page(host)
        page.open(document("a.erm2"))
        page.draw()
        page.open(document("b.erm2"))
        page.question!!.answer(0)
        page.draw()
        written.complete(Unit)
        assertEquals("a.erm2", page.editor.name)
        assertEquals("Ungespeicherte Änderungen", page.question!!.title)
        page.question!!.answer(0)
        assertEquals("b.erm2", page.editor.name)
        assertEquals(3, NativeFormat.read(host.saved.last().third).tables.size)
    }

    @Test
    fun `a waiting save keeps to its own model`() {
        val written = CompletableDeferred<Unit>()
        val host = Host().apply { answer = { name, _ -> written.await(); SaveResult.Saved(Path.of(name), downloaded = false) } }
        val page = page(host)
        page.open(document("a.erm2"))
        page.save()
        page.save()
        page.open(document("b.erm2"))
        assertEquals("b.erm2", page.editor.name)
        written.complete(Unit)
        assertEquals(listOf("a.erm2", "a.erm2"), host.saved.map { it.second })
    }

    @Test
    fun `a refused or cancelled save keeps the model`() {
        val host = Host().apply { answer = { _, _ -> SaveResult.Refused } }
        val page = page(host)
        page.open(document("a.erm2"))
        page.draw()
        page.save()
        assertTrue("nicht erlaubt" in page.question!!.text)
        page.question!!.cancel()
        host.answer = { _, _ -> SaveResult.Cancelled }
        page.open(document("b.erm2"))
        page.question!!.answer(0)
        assertNull(page.question)
        assertEquals("a.erm2", page.editor.name)
        assertTrue(page.editor.dirty)
    }

    @Test
    fun `the content decides about the format, and saving completes the name`() {
        val host = Host()
        val page = page(host)
        page.open(document("a.erm"))
        assertFalse(page.editor.imported)
        page.open(document("download"))
        page.save()
        assertEquals("download.erm2", host.saved.single().second)
    }

    @Test
    fun `emptying an opened model is a change`() {
        val page = page(Host())
        page.editor.edit { table("t", it) }
        page.editor.undo()
        assertFalse(page.editor.losesWork)
        page.open(document("a.erm2"))
        page.editor.selectAll()
        page.editor.deleteSelection()
        assertTrue(page.editor.losesWork)
    }

    @Test
    fun `the first error closes the dialog that would cover it`() {
        val page = page(Host())
        page.open(document("a.erm2"))
        page.editor.edit { table("", it) }
        page.dialog = PageDialog.SQL_EXPORT
        page.save()
        assertEquals(2, page.question!!.preselected)
        page.question!!.answer(1)
        assertNull(page.dialog)
        assertEquals(1, page.editor.selection.size)
    }

    @Test
    fun `changes of another program are overwritten only after a question`() {
        val overwritten = mutableListOf<Boolean>()
        val host = Host().apply {
            answer = { name, overwrite ->
                overwritten += overwrite
                if (overwrite) SaveResult.Saved(Path.of(name), downloaded = false) else SaveResult.ChangedOutside
            }
        }
        val page = page(host)
        page.open(document("a.erm2"))
        page.draw()
        page.save()
        page.question!!.cancel()
        assertTrue(page.editor.dirty)
        page.save()
        page.question!!.answer(0)
        assertEquals(listOf(false, false, true), overwritten)
        assertFalse(page.editor.dirty)
    }

    @Test
    fun `without a file dialog the page asks for the name`() {
        val host = Host(asksWhere = false).apply { answer = { name, _ -> SaveResult.Saved(Path.of(name), downloaded = true) } }
        val page = page(host)
        page.draw()
        page.save()
        page.question!!.name = "  neu "
        page.question!!.answer(0)
        assertEquals("neu.erm2", host.saved.single().second)
        assertEquals("neu.erm2", page.editor.name)
        // it has its name now
        page.draw()
        page.save()
        assertNull(page.question)
        assertEquals("neu.erm2", host.saved.last().second)
    }

    @Test
    fun `errors in the model do not block saving`() {
        val host = Host()
        val page = page(host)
        page.open(document("a.erm2"))
        page.editor.edit { table("", it) }
        page.save()
        assertEquals("Ungültige Eingaben", page.question!!.title)
        page.question!!.cancel()
        assertEquals(0, host.saved.size)
        page.save()
        page.question!!.answer(0)
        assertEquals(1, host.saved.size)
    }

    @Test
    fun `an export shows a saved state`() {
        val host = Host()
        val page = page(host)
        page.open(document("a.erm2"))
        page.exportPng()
        assertEquals(listOf("a.png"), host.exported)
        page.draw()
        page.exportPng()
        page.question!!.cancel()
        assertEquals(1, host.exported.size)
        page.exportSql()
        page.question!!.answer(0)
        assertEquals(1, host.saved.size)
        assertEquals(PageDialog.SQL_EXPORT, page.dialog)
        page.saveSql("select 1")
        assertEquals("a.sql", host.exported.last())
    }

    @Test
    fun `an export asks again about changes made while the model was saved`() {
        val written = CompletableDeferred<Unit>()
        val host = Host().apply { answer = { name, _ -> written.await(); SaveResult.Saved(Path.of(name), downloaded = false) } }
        val page = page(host)
        page.open(document("a.erm2"))
        page.draw()
        page.exportPng()
        page.question!!.answer(0)
        page.draw()
        written.complete(Unit)
        assertEquals(0, host.exported.size)
        page.question!!.answer(0)
        assertEquals(listOf("a.png"), host.exported)
    }

    @Test
    fun `Enter cancels a risky question`() = runDesktopComposeUiTest(width = 560, height = 400) {
        val page = page(Host())
        page.open(document("a.erm2"))
        page.editor.edit { table("", it) }
        page.save()
        setContent { AppTheme { QuestionPanel(page.question!!) } }
        waitForIdle()
        onNodeWithText("Abbrechen").assertIsFocused()
    }

    @Test
    fun `settings are kept, unusable ones ignored`() {
        val host = Host()
        with(PageSettings(host)) {
            snapping = false
            propertiesInDialogs = true
            language = LanguageSetting.ENGLISH
            theme = ThemeSetting.DARK
            database = Database.H2
            panelWidths = PanelWidths(210f, 420f)
        }
        with(PageSettings(host)) {
            assertFalse(snapping)
            assertTrue(propertiesInDialogs)
            assertEquals(LanguageSetting.ENGLISH, language)
            assertTrue(dark)
            assertEquals(Database.H2, database)
            assertEquals(PanelWidths(210f, 420f), panelWidths)
        }
        host.settings.keys.forEach { host.settings[it] = "NaN" }
        with(PageSettings(host)) {
            assertTrue(snapping)
            assertEquals(LanguageSetting.SYSTEM, language)
            assertEquals(Database.POSTGRESQL, database)
            assertEquals(PanelWidths(), panelWidths)
            assertFalse(dark)
            host.dark(true)
            assertTrue(dark)
        }
    }

    @Test
    fun `the page leaves files to a program around it`() = runDesktopComposeUiTest(width = 1300, height = 800) {
        val page = page(Host(ownsFiles = false))
        setContent { EditorPage(page, "1", "test") }
        onNodeWithTag("menu-file").assertDoesNotExist()
        onNodeWithTag("menu-export").assertIsDisplayed()
        onNodeWithTag("menu-edit").assertIsDisplayed()
        assertNull(page.shortcut("s", shift = false))
        assertNotNull(page(Host()).shortcut("s", shift = false))
    }

    @Test
    fun `menus open by click, follow the mouse and change the model`() = runDesktopComposeUiTest(width = 1300, height = 800) {
        val page = page(Host())
        setContent { EditorPage(page, "1", "test") }
        onNodeWithTag("page-name").assertTextEquals("Unbenannt")
        page.draw()
        waitForIdle()
        onNodeWithTag("page-name").assertTextEquals("Unbenannt *")

        onNodeWithTag("menu-file").performClick()
        onNodeWithText("Speichern unter…").assertIsDisplayed()
        onNodeWithText("Strg+Umschalt+S").assertIsDisplayed()
        page.menus.mouseAt(page.menus.titles.getValue("edit").center)
        waitForIdle()
        onNodeWithText("Speichern unter…").assertDoesNotExist()
        onNodeWithText("Rückgängig").performClick()
        waitForIdle()
        assertEquals(0, page.editor.diagram.tables.size)
        assertNull(page.menus.open)
        // a closed menu does not follow the mouse, and neither does the export without content
        page.menus.mouseAt(Offset(20f, 10f))
        assertNull(page.menus.open)
        assertFalse("export" in page.menus.titles)
    }

    @Test
    fun `search from the menu takes the keyboard, other entries leave it to the canvas`() = runDesktopComposeUiTest(width = 1300, height = 800) {
        val page = page(Host())
        setContent { EditorPage(page, "1", "test") }
        onNodeWithTag("menu-edit").performClick()
        onNodeWithText("Suchen…").performClick()
        waitForIdle()
        assertFalse(page.editor.canvasFocused)
        page.editor.closeSearch()
        onNodeWithTag("menu-edit").performClick()
        onNodeWithText("Alles auswählen").performClick()
        waitForIdle()
        assertTrue(page.editor.canvasFocused)
    }

    @Test
    fun `language and appearance change while the page is open`() = runDesktopComposeUiTest(width = 1300, height = 800) {
        val host = Host()
        val page = page(host)
        setContent { EditorPage(page, "1", "test") }
        onNodeWithTag("menu-settings").performClick()
        onNodeWithText("Sprache").performClick()
        onNodeWithText("    English").performClick()
        waitForIdle()
        onNodeWithTag("menu-settings").assertTextEquals("Settings")
        assertEquals("en", host.settings["language"])
        assertNull(page.menus.open)
        onNodeWithTag("menu-settings").performClick()
        onNodeWithText("Appearance").performClick()
        onNodeWithText("    Dark").performClick()
        waitForIdle()
        assertTrue(Appearance.dark)
    }

    @Test
    fun `the question for a name takes what is typed`() = runDesktopComposeUiTest(width = 560, height = 230) {
        val host = Host(asksWhere = false)
        val page = page(host)
        page.draw()
        page.save()
        val question = page.question!!
        setContent { AppTheme { QuestionPanel(question) } }
        onNodeWithTag("question-name").performTextClearance()
        onNodeWithTag("question-name").performTextInput("kunden")
        onNodeWithText("Speichern").performClick()
        waitForIdle()
        assertEquals("kunden.erm2", host.saved.single().second)
        assertIs<Path>(page.editor.path)
    }
}
