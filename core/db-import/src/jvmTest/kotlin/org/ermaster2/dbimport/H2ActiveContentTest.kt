package org.ermaster2.dbimport

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** H2 database files from others: importing one runs nothing that is stored in it (#169). */
class H2ActiveContentTest {
    private val dir: Path = Files.createTempDirectory("h2-active")
    private val written = dir.resolve("written")

    /** [written] for the settings of an H2 URL, where a backslash (Windows) escapes the next character. */
    private val writtenInUrl = written.invariantSeparatorsPathString
    private val requests = AtomicInteger()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            requests.incrementAndGet()
            val body = "A,B\n1,2\n".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }
    private val csv = "http://127.0.0.1:${server.address.port}/in.csv"
    private val setMarker = "'java.lang.System.setProperty(java.lang.String,java.lang.String)'"

    @AfterTest
    fun cleanUp() {
        server.stop(0)
        JdbcDrivers.reset()
        System.clearProperty(MARKER)
        dir.toFile().deleteRecursively()
    }

    /** A database file made by an unguarded H2, as an attacker would. */
    private fun file(name: String, vararg sql: String): Path {
        DriverManager.getConnection("jdbc:h2:${dir.resolve(name)}", "sa", "").use { c -> c.createStatement().use { st -> sql.forEach { st.execute(it) } } }
        Files.deleteIfExists(written)
        System.clearProperty(MARKER)
        requests.set(0)
        return dir.resolve("$name.mv.db")
    }

    private fun import(file: Path): List<String> =
        H2Importer.import(file, "sa", "", JdbcDrivers.available(JdbcDriver.H2)!!).diagram.tables.map { it.name }

    /** What happened outside the database: nothing. */
    private fun assertNothingRan(name: String) {
        assertNull(System.getProperty(MARKER), "$name called Java")
        assertFalse(Files.exists(written), "$name wrote a file")
        assertEquals(0, requests.get(), "$name contacted the network")
    }

    @Test
    fun `active content in a database file is not run, its tables are read`() {
        DriverManager.getConnection("jdbc:h2:${dir.resolve("target")}", "sa", "").use { it.createStatement().execute("CREATE TABLE x (id integer)") }
        val target = "jdbc:h2:${dir.resolve("target")}"
        val alias = "CREATE ALIAS mark DETERMINISTIC FOR $setMarker"
        val call = "mark('$MARKER', '1')"
        val write = "FILE_WRITE('x', '$written')"
        val cases = mapOf(
            "link" to listOf("CREATE LINKED TABLE l ('', '$target;INIT=CALL FILE_WRITE(''x'', ''$writtenInUrl'')', 'sa', '', 'X')"),
            "generated" to listOf(alias, "CREATE TABLE g (id integer, s varchar GENERATED ALWAYS AS ($call))"),
            "view" to listOf(alias, "CREATE VIEW v AS SELECT $call AS x"),
            "csv" to listOf("CREATE VIEW v AS SELECT * FROM CSVREAD('$csv')"),
            "csvwrite" to listOf("CREATE VIEW v AS SELECT CSVWRITE('$written', 'SELECT 1') AS x"),
            "write" to listOf("CREATE TABLE g (id integer, s bigint DEFAULT $write, t bigint GENERATED ALWAYS AS ($write), CHECK (id < $write))", "CREATE VIEW v AS SELECT $write AS x"),
            "read" to listOf("CREATE VIEW v AS SELECT FILE_READ('$csv') AS x"),
            "schema" to listOf("CREATE VIEW v AS SELECT * FROM LINK_SCHEMA('Q', '', '$target;INIT=CALL FILE_WRITE(''x'', ''$writtenInUrl'')', 'sa', '', 'PUBLIC')"),
            "source" to listOf(
                "CREATE TABLE s (id integer)",
                "CREATE TRIGGER tr BEFORE INSERT ON s FOR EACH ROW AS 'org.h2.api.Trigger create() { System.setProperty(\"$MARKER\", \"1\"); " +
                    "return new org.h2.api.Trigger() { public void fire(java.sql.Connection c, Object[] o, Object[] n) {} }; }'",
            ),
        )
        for ((name, sql) in cases) {
            val file = file(name, "CREATE TABLE item (id integer PRIMARY KEY)", *sql.toTypedArray())
            assertTrue("item" in import(file), "$name: the other tables are read")
            assertNothingRan(name)
        }
    }

    @Test
    fun `the test files are dangerous without the guard`() {
        val target = dir.resolve("target")
        DriverManager.getConnection("jdbc:h2:$target", "sa", "").use { it.createStatement().execute("CREATE TABLE x (id integer)") }
        val file = file("link", "CREATE LINKED TABLE l ('', 'jdbc:h2:$target;INIT=CALL FILE_WRITE(''x'', ''$writtenInUrl'')', 'sa', '', 'X')")
        H2Importer.import(file, "sa", "", org.h2.Driver())
        assertTrue(Files.exists(written))
    }

    @Test
    fun `a file name cannot add options to the connection`() {
        val file = file("shop", "CREATE TABLE item (id integer)")
        val named = Files.copy(file, dir.resolve("shop;INIT=CALL FILE_WRITE('x', 'written').mv.db"))
        val message = assertFailsWith<IllegalArgumentException> { import(named) }.message
        assertEquals("„$named“: Im Pfad darf kein „;“ vorkommen. Bitte die Datei umbenennen oder verschieben.", message)
        assertNothingRan("file name")
    }

    private companion object {
        const val MARKER = "ermaster2.test.h2-ran"
    }
}
