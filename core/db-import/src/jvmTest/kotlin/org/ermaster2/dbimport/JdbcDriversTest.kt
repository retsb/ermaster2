package org.ermaster2.dbimport

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.sql.DriverManager
import java.sql.SQLException
import java.util.jar.JarOutputStream
import kotlin.io.path.name
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

/** Fetching JDBC drivers when needed: pinned versions and checksums, download, local jars. No internet needed. */
class JdbcDriversTest {

    private val dir: Path = Files.createTempDirectory("jdbc-drivers")
    private var server: HttpServer? = null

    @AfterTest
    fun cleanUp() {
        server?.stop(0)
        JdbcDrivers.reset()
        dir.toFile().deleteRecursively()
    }

    /** The jar the tests run with, as resolved by Gradle from libs.versions.toml. */
    private fun testJar(driver: JdbcDriver): Path = Path.of(Class.forName(driver.driverClass).protectionDomain.codeSource.location.toURI())

    private fun sha256(file: Path) = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)).joinToString("") { "%02x".format(it) }

    /** A Maven repository on localhost that serves [files] (repository path → content). */
    private fun repository(files: Map<String, ByteArray>): String {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { exchange ->
            val body = files[exchange.requestURI.path.removePrefix("/maven2/")]
            if (body == null) exchange.sendResponseHeaders(404, -1)
            else {
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            exchange.close()
        }
        s.start()
        server = s
        return "http://127.0.0.1:${s.address.port}/maven2/"
    }

    @Test
    fun `pinned versions and checksums are those of the drivers the tests run with`() {
        for (driver in JdbcDriver.entries) {
            val jar = testJar(driver)
            assertEquals(driver.fileName, jar.name, "version of ${driver.title}: update JdbcDriver after changing libs.versions.toml")
            assertEquals(driver.sha256, sha256(jar), driver.title)
        }
    }

    @Test
    fun `a downloaded driver is checked, loaded on its own and opens databases`() {
        val repository = repository(JdbcDriver.entries.associate { it.repositoryPath to Files.readAllBytes(testJar(it)) })
        var last = 0L to 0L
        val sqlite = JdbcDrivers.download(JdbcDriver.SQLITE, repository) { read, total -> last = read to total }
        assertEquals(Files.size(testJar(JdbcDriver.SQLITE)).let { it to it }, last)
        // not the driver of the test class path: a class loader of its own
        assertNotSame<Class<*>>(org.sqlite.JDBC::class.java, sqlite.javaClass)
        assertEquals(sqlite, JdbcDrivers.available(JdbcDriver.SQLITE))

        val file = dir.resolve("shop.db")
        DriverManager.getConnection("jdbc:sqlite:$file").use { c -> c.createStatement().use { it.executeUpdate("CREATE TABLE item (id INTEGER PRIMARY KEY, name TEXT)") } }
        assertEquals(listOf("item"), SqliteImporter.import(file, sqlite).diagram.tables.map { it.name })
        // read-only: the import cannot change the file
        sqlite.connect("jdbc:sqlite:$file", java.util.Properties().apply { setProperty("open_mode", "1") }).use { c ->
            assertFailsWith<SQLException> { c.createStatement().use { it.executeUpdate("DROP TABLE item") } }
        }

        val postgres = JdbcDrivers.download(JdbcDriver.POSTGRESQL, repository)
        assertEquals("org.postgresql.Driver", postgres.javaClass.name)
        assertNotSame<Class<*>>(org.postgresql.Driver::class.java, postgres.javaClass)
        assertTrue(postgres.acceptsURL(PostgresImporter.url(ServerConnection(port = PostgresImporter.DEFAULT_PORT, database = "shop"))))

        val mariadb = JdbcDrivers.download(JdbcDriver.MARIADB, repository)
        assertEquals("org.mariadb.jdbc.Driver", mariadb.javaClass.name)
        assertNotSame<Class<*>>(org.mariadb.jdbc.Driver::class.java, mariadb.javaClass)
        assertTrue(mariadb.acceptsURL(MysqlImporter.url(ServerConnection(port = MysqlImporter.DEFAULT_PORT, database = "shop"))))

        val oracleDriver = JdbcDrivers.download(JdbcDriver.ORACLE, repository)
        assertEquals("oracle.jdbc.OracleDriver", oracleDriver.javaClass.name)
        assertNotSame<Class<*>>(oracle.jdbc.OracleDriver::class.java, oracleDriver.javaClass)
        assertTrue(oracleDriver.acceptsURL(OracleImporter.url(ServerConnection(port = OracleImporter.DEFAULT_PORT, database = "FREEPDB1"))))

        val sqlServer = JdbcDrivers.download(JdbcDriver.SQLSERVER, repository)
        assertEquals("com.microsoft.sqlserver.jdbc.SQLServerDriver", sqlServer.javaClass.name)
        assertNotSame<Class<*>>(com.microsoft.sqlserver.jdbc.SQLServerDriver::class.java, sqlServer.javaClass)
        assertTrue(sqlServer.acceptsURL(SqlServerImporter.url(ServerConnection(port = SqlServerImporter.DEFAULT_PORT, database = "shop"))))
    }

    @Test
    fun `a download with another checksum or none at all is refused`() {
        val repository = repository(mapOf(JdbcDriver.SQLITE.repositoryPath to "not the driver".toByteArray()))
        assertEquals(
            "sqlite-jdbc-3.55.0.0.jar: Die Prüfsumme stimmt nicht; der Treiber wird nicht verwendet.",
            assertFailsWith<java.io.IOException> { JdbcDrivers.download(JdbcDriver.SQLITE, repository) }.message,
        )
        assertEquals(
            "Download von postgresql-42.7.15.jar fehlgeschlagen (HTTP 404).",
            assertFailsWith<java.io.IOException> { JdbcDrivers.download(JdbcDriver.POSTGRESQL, repository) }.message,
        )
    }

    @Test
    fun `a local jar is used if it contains the driver`() {
        val copy = dir.resolve("my-postgres-driver.jar").also { Files.copy(testJar(JdbcDriver.POSTGRESQL), it) }
        assertEquals("org.postgresql.Driver", JdbcDrivers.loadLocal(JdbcDriver.POSTGRESQL, copy).javaClass.name)

        val empty = dir.resolve("other.jar").also { JarOutputStream(Files.newOutputStream(it)).close() }
        assertEquals(
            "„other.jar“ enthält keinen SQLite-JDBC-Treiber (org.sqlite.JDBC).",
            assertFailsWith<java.io.IOException> { JdbcDrivers.loadLocal(JdbcDriver.SQLITE, empty) }.message,
        )
    }
}
