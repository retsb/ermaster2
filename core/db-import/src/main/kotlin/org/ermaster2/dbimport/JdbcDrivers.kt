package org.ermaster2.dbimport

import org.ermaster2.model.Txt
import java.io.IOException
import java.net.URI
import java.net.URLClassLoader
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.sql.Driver
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * A JDBC driver the app does not ship: it is downloaded from Maven Central (or chosen by the user as a local jar) when a
 * database is imported for the first time, and kept until the program ends. Version and SHA-256 are pinned here;
 * the tests check them against the driver they run with.
 */
enum class JdbcDriver(
    val title: String,
    val group: String,
    val artifact: String,
    val version: String,
    val sha256: String,
    val driverClass: String,
    /** Approximate size of the download, for the question to the user. */
    val megabytes: Int,
    /** License of the driver, shown before the download. */
    val license: String,
) {
    POSTGRESQL("PostgreSQL", "org.postgresql", "postgresql", "42.7.15", "9776fca62dfc84f312d5c1aff9791f6f3cf56d518a8eca4a3a8dca7a95ef8881", "org.postgresql.Driver", 1, "BSD-2-Clause"),
    SQLITE("SQLite", "org.xerial", "sqlite-jdbc", "3.55.0.0", "e3c658125a6faf6399baa84bb4418c739f4eab8266be9648c0c1a0df97ec2c0f", "org.sqlite.JDBC", 12, "Apache-2.0"),

    /** For MySQL: the MariaDB connector (LGPL) speaks to MySQL too; MySQL's own Connector/J is GPL. */
    MARIADB("MariaDB", "org.mariadb.jdbc", "mariadb-java-client", "4.0.0", "bb1211dac59ef4c54b7a8ad4755a913d36d2e81b34ca1d4cb9ffa9d5633df01f", "org.mariadb.jdbc.Driver", 1, "LGPL-2.1"),

    /** H2's driver is the database itself: it reads files of H2 2.3 and later read-only, and speaks to their servers. */
    H2("H2", "com.h2database", "h2", "2.6.260", "f56d88d44918981255857ae400f0df7f81cc4b085dd93b0aedccd76f76b9dbc7", "org.h2.Driver", 3, "MPL-2.0 / EPL-1.0"),

    /** Oracle's thin driver (Oracle Free Use Terms and Conditions): Oracle Database 23ai and later. */
    ORACLE("Oracle", "com.oracle.database.jdbc", "ojdbc17", "23.26.4.0.0", "2ba32dbf0a3a51f5690416c1225f26a5f9c190589bf9a23c8c1b54b9aaef167e", "oracle.jdbc.OracleDriver", 9, "Oracle Free Use Terms and Conditions"),

    /** Microsoft's driver (MIT): SQL Server 2019 and later; its dependencies are optional, the jar works alone. */
    SQLSERVER("SQL Server", "com.microsoft.sqlserver", "mssql-jdbc", "13.6.3.jre11", "68d62bf746aebd53379d85d98dcf52f71c1ea959341f3e649bd15eedd43964a6", "com.microsoft.sqlserver.jdbc.SQLServerDriver", 2, "MIT"),
    ;

    val fileName: String get() = "$artifact-$version.jar"

    /** Path below a Maven repository. */
    val repositoryPath: String get() = "${group.replace('.', '/')}/$artifact/$version/$fileName"
}

/** JDBC drivers of this session: loaded on demand, never stored. */
object JdbcDrivers {

    const val MAVEN_CENTRAL = "https://repo1.maven.org/maven2/"

    private val loaded = ConcurrentHashMap<JdbcDriver, Driver>()

    /** The driver if it is loaded already or on the class path (tests, development); `null` = it has to be fetched. */
    fun available(driver: JdbcDriver): Driver? = loaded[driver] ?: runCatching {
        val type = Class.forName(driver.driverClass, driver != JdbcDriver.H2, JdbcDrivers::class.java.classLoader)
        // H2 always comes from its jar through the guarded class loader, see BLOCKED_IN_H2
        if (driver == JdbcDriver.H2) load(driver, Path.of(type.protectionDomain.codeSource.location.toURI()))
        else type.getDeclaredConstructor().newInstance() as Driver
    }.getOrNull()?.also { loaded[driver] = it }

    /**
     * Downloads the pinned version into a temporary file (deleted when the program ends), checks its SHA-256 and loads it.
     * [progress] gets the bytes read so far and the total (-1 if unknown).
     */
    fun download(driver: JdbcDriver, repository: String = MAVEN_CENTRAL, progress: (Long, Long) -> Unit = { _, _ -> }): Driver {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build()
        val request = HttpRequest.newBuilder(URI.create(repository.removeSuffix("/") + "/" + driver.repositoryPath))
            .timeout(Duration.ofMinutes(5)).header("User-Agent", "ERMaster2").GET().build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        if (response.statusCode() != 200) {
            response.body().close()
            throw IOException(Txt.jdbcDrivers.downloadFailedHttp(fileName = driver.fileName, statusCode = response.statusCode()))
        }
        val total = response.headers().firstValueAsLong("Content-Length").orElse(-1)
        removeLeftovers()
        val file = Files.createTempFile(TEMP_PREFIX, "-" + driver.fileName).also { it.toFile().deleteOnExit() }
        val digest = MessageDigest.getInstance("SHA-256")
        response.body().use { input ->
            Files.newOutputStream(file).use { output ->
                val buffer = ByteArray(64 * 1024)
                var read = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                    digest.update(buffer, 0, n)
                    read += n
                    progress(read, total)
                }
            }
        }
        val sha = digest.digest().joinToString("") { "%02x".format(it) }
        if (sha != driver.sha256) {
            Files.deleteIfExists(file)
            throw IOException(Txt.jdbcDrivers.checksumDoesNotMatchDriver(fileName = driver.fileName))
        }
        return load(driver, file)
    }

    private const val TEMP_PREFIX = "ermaster2-driver-"

    /**
     * Deletes downloads of earlier sessions that could not be deleted at their end (on Windows a loaded jar is locked).
     * Only files older than a day: another running instance may still use its own.
     */
    private fun removeLeftovers() = runCatching {
        val dayAgo = java.time.Instant.now().minus(Duration.ofDays(1))
        Files.newDirectoryStream(Path.of(System.getProperty("java.io.tmpdir")), "$TEMP_PREFIX*.jar").use { files ->
            for (old in files) {
                try {
                    if (Files.getLastModifiedTime(old).toInstant().isBefore(dayAgo)) Files.deleteIfExists(old)
                } catch (_: Exception) {
                    // still locked or already gone: a later session tries again
                }
            }
        }
    }

    /** Loads the driver from a jar the user chose (any version; not checked against the pinned checksum). */
    fun loadLocal(driver: JdbcDriver, jar: Path): Driver = load(driver, jar)

    /**
     * H2's driver is the database itself: opening a file runs what is stored in it, also when it is opened read-only
     * (linked tables connect, aliases in generated columns are called, views read files and addresses). A database file
     * may come from anyone, so the classes behind that do not exist for the driver; H2 then marks such an object as invalid
     * or leaves it out and opens the rest. Together with the empty `h2.allowedClasses`, which keeps aliases and triggers from calling
     * Java classes. New in an H2 version: check with the files of `H2ActiveContentTest`.
     */
    private val BLOCKED_IN_H2 = listOf(
        "org.h2.table.TableLink", "org.h2.table.TableLinkConnection", "org.h2.util.SourceCompiler", "org.h2.tools.Csv",
        "org.h2.expression.function.CSVWriteFunction", "org.h2.expression.function.table.CSVReadFunction",
        "org.h2.expression.function.table.LinkSchemaFunction",
    )

    private class DriverLoader(name: String, jar: Path, private val blocked: List<String>) :
        URLClassLoader(name, arrayOf(jar.toUri().toURL()), getPlatformClassLoader()) {
        override fun findClass(name: String): Class<*> {
            if (blocked.any { name == it || name.startsWith("$it$") }) throw ClassNotFoundException("$name is switched off in ERMaster2")
            return super.findClass(name)
        }
    }

    /** In a class loader of its own, without the app's classes: the jar has to contain the driver itself. */
    private fun load(driver: JdbcDriver, jar: Path): Driver {
        // read by H2 when its classes are loaded, so it has to be set before
        if (driver == JdbcDriver.H2) System.setProperty("h2.allowedClasses", "")
        val loader = DriverLoader("jdbc-${driver.name.lowercase()}", jar, if (driver == JdbcDriver.H2) BLOCKED_IN_H2 else emptyList())
        val instance = try {
            Class.forName(driver.driverClass, true, loader).getDeclaredConstructor().newInstance() as Driver
        } catch (e: ReflectiveOperationException) {
            loader.close()
            throw IOException(Txt.jdbcDrivers.containsNoJdbcDriver(fileName = jar.fileName, title = driver.title, driverClass = driver.driverClass))
        } catch (e: LinkageError) {
            loader.close()
            throw IOException(Txt.jdbcDrivers.driverCannotLoaded(fileName = jar.fileName, message = e.message))
        }
        loaded[driver] = instance
        return instance
    }

    /**
     * The path of a database [file] for a JDBC URL. There, [separator] starts the driver's options and cannot be escaped: a file
     * name could switch options on or (H2) run SQL, so such a path is refused.
     */
    internal fun urlPath(file: Path, separator: Char): String {
        val path = file.toAbsolutePath().toString()
        require(separator !in path) { Txt.jdbcDrivers.characterNotAllowedInPath(path = path, character = separator) }
        return path
    }

    /** For tests: forget the drivers of this session. */
    internal fun reset() = loaded.clear()
}
