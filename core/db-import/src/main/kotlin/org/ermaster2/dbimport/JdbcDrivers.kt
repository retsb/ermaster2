package org.ermaster2.dbimport

import org.ermaster2.model.tr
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
    H2("H2", "com.h2database", "h2", "2.5.252", "90b11dc413da82070ef15fc943282c1408e6ffd34fa68998335fea8603b5ff20", "org.h2.Driver", 3, "MPL-2.0 / EPL-1.0"),
    /** Oracle's thin driver (Oracle Free Use Terms and Conditions): Oracle Database 23ai and later. */
    ORACLE("Oracle", "com.oracle.database.jdbc", "ojdbc17", "23.26.4.0.0", "2ba32dbf0a3a51f5690416c1225f26a5f9c190589bf9a23c8c1b54b9aaef167e", "oracle.jdbc.OracleDriver", 9, "Oracle Free Use Terms and Conditions"),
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
        Class.forName(driver.driverClass, true, JdbcDrivers::class.java.classLoader).getDeclaredConstructor().newInstance() as Driver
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
            throw IOException(tr("Download von ${driver.fileName} fehlgeschlagen (HTTP ${response.statusCode()}).", "Download of ${driver.fileName} failed (HTTP ${response.statusCode()})."))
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
            throw IOException(tr(
                "${driver.fileName}: Die Prüfsumme stimmt nicht; der Treiber wird nicht verwendet.",
                "${driver.fileName}: the checksum does not match; the driver is not used.",
            ))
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

    /** In a class loader of its own, without the app's classes: the jar has to contain the driver itself. */
    private fun load(driver: JdbcDriver, jar: Path): Driver {
        val loader = URLClassLoader("jdbc-${driver.name.lowercase()}", arrayOf(jar.toUri().toURL()), ClassLoader.getPlatformClassLoader())
        val instance = try {
            Class.forName(driver.driverClass, true, loader).getDeclaredConstructor().newInstance() as Driver
        } catch (e: ReflectiveOperationException) {
            loader.close()
            throw IOException(tr(
                "„${jar.fileName}“ enthält keinen ${driver.title}-JDBC-Treiber (${driver.driverClass}).",
                "“${jar.fileName}” contains no ${driver.title} JDBC driver (${driver.driverClass}).",
            ))
        } catch (e: LinkageError) {
            loader.close()
            throw IOException(tr("„${jar.fileName}“: Treiber nicht ladbar (${e.message}).", "“${jar.fileName}”: driver cannot be loaded (${e.message})."))
        }
        loaded[driver] = instance
        return instance
    }

    /** For tests: forget the drivers of this session. */
    internal fun reset() = loaded.clear()
}
