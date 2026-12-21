package org.ermaster2.mysql

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.dbimport.MysqlImporter
import org.ermaster2.dialect.DdlOptions
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.dialect.ViewAnalysis
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Table
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicNode
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.parallel.ExecutionMode
import org.testcontainers.DockerClientFactory
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.SQLException
import java.time.Duration
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Runs the generated DDL in real servers of the MySQL family (Docker; the versions are in the subclasses) and reads it
 * back with the import, from the database and from the DDL (export and the dump tool). Without Docker the test is
 * skipped; without corpus/ only the feature tests run.
 *
 * The versions run at the same time, and so do the corpus models on each server (each in a database of its own); the
 * data directory lives in memory (tmpfs) without binary log or flushing at commit, since nothing has to survive the test.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class MysqlFamilyDatabaseTest(protected val database: Database) {

    /** Docker images, oldest supported version first; the newest one also checks the dump of every corpus model. */
    protected abstract val images: List<String>

    /** Environment variable of the image for the root password. */
    protected abstract val passwordVariable: String

    /** Dump tool in the image. */
    protected abstract val dumpTool: String
    protected abstract val sample: Diagram

    /** What the sample does in the database, beyond what the import reads back. */
    protected abstract fun behavior(c: Connection, back: Diagram)

    /** Types that take AUTO_INCREMENT although the model check does not offer it there. */
    protected open val autoIncrementAlsoOn: Set<String> = setOf("boolean")

    /** Types only newer versions know (not tried on the oldest image). */
    protected open val newerTypes: Set<String> = emptySet()

    /** Types the type system refuses (and the database too). */
    protected open val refusedTypes = listOf("varchar", "varbinary", "text unsigned", "enum(1, 2)", "int character set ascii", "geometry(4326)")

    /** TLS of the test connection: MariaDB's image has none. */
    protected open val sslMode = "trust"

    protected val config = DialectConfig.of(database)
    private val corpus: Path = Path.of(System.getProperty("ermaster2.corpus"))
    private val outDir: Path = Path.of("build/test-output/sql/${database.id}")
    private val containers = CopyOnWriteArrayList<GenericContainer<*>>()

    /** Words each server refuses as plain names. */
    private val refused = ConcurrentHashMap<String, Set<String>>()

    /** Name rules each server enforces, by image. */
    private val nameRules = ConcurrentHashMap<String, Set<String>>()

    @AfterAll
    fun stop() = containers.forEach { it.stop() }

    protected inner class Server(val container: GenericContainer<*>) {
        private val databases = AtomicInteger()

        fun connect(database: String = ""): Connection {
            val driver = org.mariadb.jdbc.Driver()
            val properties = Properties().apply {
                setProperty("user", "root"); setProperty("password", PASSWORD); setProperty("sslMode", sslMode); setProperty("allowMultiQueries", "true")
            }
            return driver.connect("jdbc:mariadb://${container.host}:${container.getMappedPort(3306)}/$database", properties)
        }

        /** A new empty database, so that the tests do not see each other's tables. */
        fun database(): String {
            val name = "db${databases.incrementAndGet()}"
            connect().use { c -> c.createStatement().use { it.execute("CREATE DATABASE $name") } }
            return name
        }

        /** `mysqldump --no-data` (`mariadb-dump`) of [database], as a user would make it. */
        fun dump(database: String): String {
            val result = container.execInContainer(dumpTool, "-uroot", "-p$PASSWORD", "--no-data", database)
            check(result.exitCode == 0) { result.stderr }
            return result.stdout
        }
    }

    /** Writes a script to look at; the versions run at the same time and write the same files with the same content. */
    private fun output(name: String, text: String) = synchronized(outDir) {
        Files.createDirectories(outDir)
        Files.writeString(outDir.resolve(name), text)
    }

    protected fun Connection.run(sql: String) = createStatement().use { it.execute(sql) }

    protected fun Connection.rows(sql: String): List<Map<String, Any?>> = createStatement().use { st ->
        st.executeQuery(sql).use { rs ->
            val names = (1..rs.metaData.columnCount).map { rs.metaData.getColumnLabel(it) }
            buildList { while (rs.next()) add(names.associateWith { rs.getObject(it) }) }
        }
    }

    @TestFactory
    fun `the database runs the DDL and the import reads it back`(): List<DynamicNode> {
        assumeTrue(DockerClientFactory.instance().isDockerAvailable, "Docker not available")
        assumeTrue(DockerClientFactory.instance().info.osType == "linux", "Docker without Linux containers")
        val files = if (!Files.isDirectory(corpus)) emptyList()
        else TestCorpus.modelFiles()
        val perVersion: List<DynamicNode> = images.map { image ->
            val server by lazy {
                val container = GenericContainer(image)
                    .withEnv(passwordVariable, PASSWORD)
                    .withExposedPorts(3306)
                    // nothing has to survive the test: data in memory, no binary log, no flush at every commit
                    .withTmpFs(mapOf("/var/lib/mysql" to "rw"))
                    .withCommand("--skip-log-bin", "--innodb-flush-log-at-trx-commit=0", "--innodb-doublewrite=0")
                    // the entrypoint starts a temporary server first (port 0), then the real one
                    .waitingFor(Wait.forLogMessage(".*port: 3306.*\\s", 1).withStartupTimeout(Duration.ofMinutes(3)))
                container.start()
                containers += container
                Server(container)
            }
            // the feature tests one after the other, then the corpus models at the same time
            DynamicContainer.dynamicContainer { c ->
                c.displayName(image).childExecutionMode(ExecutionMode.SAME_THREAD).children(
                    listOf(
                        DynamicTest.dynamicTest("sample model") { sample(server, image) },
                        DynamicTest.dynamicTest("Japanese names without quotes") { japaneseNames(server, image) },
                        DynamicTest.dynamicTest("reserved words") { reservedWords(server, image) },
                        DynamicTest.dynamicTest("type rules") { typeRules(server, image) },
                        DynamicTest.dynamicTest("check constraints and foreign key actions") { checksAndActions(server) },
                        DynamicTest.dynamicTest("names of constraints") { constraintNames(server, image) },
                        DynamicContainer.dynamicContainer { group ->
                            group.displayName("test corpus").childExecutionMode(ExecutionMode.CONCURRENT)
                                .children(files.map { file -> DynamicTest.dynamicTest(file.name) { corpusModel(server, image, file) } })
                        },
                    ),
                )
            }
        }
        // the versions at the same time; the checks over all of them afterwards
        val versions = DynamicContainer.dynamicContainer { c -> c.displayName("versions").childExecutionMode(ExecutionMode.CONCURRENT).children(perVersion) }
        val union = DynamicTest.dynamicTest("reserved words of the configuration are those of the servers together") {
            assertEquals(refused.values.flatten().toSortedSet(), config.identifiers.reserved.toSortedSet())
        }
        val names = DynamicTest.dynamicTest("name rules of the configuration are those of the servers together") {
            val ids = config.identifiers
            val configured = setOfNotNull(
                "foreignKeyNamesPerDatabase".takeIf { ids.foreignKeyNamesPerDatabase },
                "checkNamesPerDatabase".takeIf { ids.checkNamesPerDatabase },
                "constraintNamesPerTable".takeIf { ids.constraintNamesPerTable },
                "checkNamesApartFromConstraints".takeIf { ids.checkNamesApartFromConstraints },
            )
            assertEquals(configured, nameRules.values.flatten().toSet())
        }
        return listOf(versions, union, names)
    }

    // ------------------------------------------------------------ Sample model

    private fun sample(server: Server, image: String) {
        val db = server.database()
        val sql = MysqlDdlGenerator.generate(sample, DdlOptions(dropTables = true))
        output("features.sql", sql)
        server.connect(db).use { c ->
            c.run(sql)
            c.run(sql) // DROP … IF EXISTS makes the script repeatable

            // what the database stores is what the model says
            val back = MysqlImporter.import(c, expected = database)
            assertEquals(emptyList(), back.warnings)
            assertEquals(database, back.diagram.database)
            assertEquals(stored(sample), stored(back.diagram))
            behavior(c, back.diagram)

            // view columns derived without a database match what the database reports (names; types where derived)
            val view = sample.tables.first { it.isView }
            val derived = (ViewColumns.analyze(sample, view) as ViewAnalysis.Columns).columns
            val actual = c.rows("SELECT COLUMN_NAME, COLUMN_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = '$db' AND TABLE_NAME = '${view.name}' ORDER BY ORDINAL_POSITION")
            assertEquals(actual.map { it["COLUMN_NAME"] }, derived.map { it.name })
            derived.zip(actual).filter { it.first.type != null }.forEach { (d, a) -> assertEquals(withoutWidth(a["COLUMN_TYPE"] as String), withoutWidth(d.type!!), d.name) }

            // the DDL import reads the export (the same script again) and what the dump tool writes (the same as the database import)
            val fromFile = DdlImporter.import(sql, database)
            assertEquals(emptyList(), fromFile.warnings)
            assertEquals(sql, MysqlDdlGenerator.generate(fromFile.diagram, DdlOptions(dropTables = true)))
            val dump = server.dump(db)
            output("features-dump-${image.substringAfter(':')}.sql", dump)
            assertEquals(database, DdlImporter.guessDatabase(dump))
            val fromDump = DdlImporter.import(dump, database)
            assertEquals(emptyList(), fromDump.warnings)
            assertEquals(stored(back.diagram), stored(fromDump.diagram))
        }
    }

    private fun japaneseNames(server: Server, image: String) {
        val db = server.database()
        val diagram = japaneseNames(database, "int", "varchar(50)")
        val sql = MysqlDdlGenerator.generate(diagram, DdlOptions(dropTables = true))
        assertTrue("CREATE TABLE 顧客\n" in sql && '`' !in sql, sql)
        server.connect(db).use { c ->
            c.run(sql)
            val back = MysqlImporter.import(c, expected = database)
            assertEquals(emptyList(), back.warnings)
            assertEquals(stored(diagram), stored(back.diagram))
            val fromFile = DdlImporter.import(sql, database)
            assertEquals(emptyList(), fromFile.warnings)
            assertEquals(sql, MysqlDdlGenerator.generate(fromFile.diagram, DdlOptions(dropTables = true)))
            val dump = server.dump(db)
            output("japanese-dump-${image.substringAfter(':')}.sql", dump)
            val fromDump = DdlImporter.import(dump, database)
            assertEquals(emptyList(), fromDump.warnings)
            assertEquals(stored(back.diagram), stored(fromDump.diagram))
        }
    }

    // ------------------------------------------------------------ Names and types

    /** The model check refuses a CHECK on columns a foreign key changes itself, as the server does; ON DELETE CASCADE is fine. */
    private fun checksAndActions(server: Server) = server.connect(server.database()).use { c ->
        assertTrue(config.features.checksExcludeForeignKeyActions)
        c.run("CREATE TABLE fp (id int PRIMARY KEY)")
        listOf("ON DELETE CASCADE" to true, "ON DELETE RESTRICT ON UPDATE NO ACTION" to true,
            "ON UPDATE CASCADE" to false, "ON UPDATE SET NULL" to false, "ON DELETE SET NULL" to false).forEachIndexed { i, (action, allowed) ->
            for (check in listOf("p_id int CHECK (p_id > 0)", "p_id int, CHECK (p_id <> 3)")) {
                val sql = "CREATE TABLE fc_$i ($check, FOREIGN KEY (p_id) REFERENCES fp (id) $action)"
                if (allowed) c.run(sql).also { c.run("DROP TABLE fc_$i") } else assertFailsWith<SQLException>(sql) { c.run(sql) }
            }
        }
    }

    /** Which of the name rules of [DialectConfig.IdentifierRules] the server enforces; the configuration holds those of all versions. */
    private fun constraintNames(server: Server, image: String) = server.connect(server.database()).use { c ->
        fun refuses(sql: String) = try {
            c.run(sql); false
        } catch (_: SQLException) {
            true
        }
        c.run("CREATE TABLE np (id int PRIMARY KEY)")
        c.run("CREATE TABLE na (id int, x int, CONSTRAINT nfk FOREIGN KEY (id) REFERENCES np (id), CONSTRAINT nck CHECK (x > 0))")
        nameRules[image] = setOfNotNull(
            "foreignKeyNamesPerDatabase".takeIf { refuses("CREATE TABLE nb (id int, CONSTRAINT nfk FOREIGN KEY (id) REFERENCES np (id))") },
            "checkNamesPerDatabase".takeIf { refuses("CREATE TABLE nc (x int, CONSTRAINT nck CHECK (x > 0))") },
            "constraintNamesPerTable".takeIf {
                refuses("CREATE TABLE nd (id int, x int, KEY (id), CONSTRAINT same UNIQUE (x), CONSTRAINT same FOREIGN KEY (id) REFERENCES np (id))")
            },
            // a name of its own: foreign key names apply to the whole database in the MySQL family
            "checkNamesApartFromConstraints".takeIf { refuses("CREATE TABLE ng (id int, x int, CONSTRAINT ng_same CHECK (x > 0), CONSTRAINT ng_same FOREIGN KEY (id) REFERENCES np (id))") },
        )
        // an index and a check may share a name; so may a foreign key and the index it uses
        assertFalse(refuses("CREATE TABLE nh (x int, KEY nh_x (x), CONSTRAINT nh_x CHECK (x > 0))"))
        assertFalse(refuses("CREATE TABLE ni (id int, KEY ni_p (id), CONSTRAINT ni_p FOREIGN KEY (id) REFERENCES np (id))"))
        // the index the server creates for a foreign key without one takes the foreign key's name
        assertTrue(config.features.foreignKeyIndexes)
        assertTrue(refuses("CREATE TABLE ne (id int, x int, CONSTRAINT ee FOREIGN KEY (id) REFERENCES np (id), CONSTRAINT ee UNIQUE (x))"))
        assertTrue(refuses("CREATE TABLE nf (id int, CONSTRAINT ${"f".repeat(65)} FOREIGN KEY (id) REFERENCES np (id))"))
    }

    /** Every keyword of the server, tried as a table and as a column name (PREPARE parses without running). */
    private fun reservedWords(server: Server, image: String) = server.connect(server.database()).use { c ->
        // MariaDB lists operators (<=>, && …) too
        val keywords = c.rows("SELECT WORD FROM information_schema.KEYWORDS").map { it["WORD"] as String }.filter { Regex(config.identifiers.plain).matches(it) }
        fun parses(sql: String) = try {
            c.run("PREPARE s FROM ${config.naming.literal(sql)}"); c.run("DEALLOCATE PREPARE s"); true
        } catch (_: SQLException) {
            false
        }
        val words = keywords.filter { !parses("CREATE TABLE $it (x INT)") || !parses("CREATE TABLE t (x INT, $it INT)") }.toSet()
        assertTrue(config.identifiers.reserved.containsAll(words), "not in the configuration: ${words - config.identifiers.reserved}")
        refused[image] = words
        // quoted, every keyword is a valid name
        keywords.forEach { assertTrue(parses("CREATE TABLE ${config.naming.quote(it)} (${config.naming.quote(it)} INT)"), it) }
    }

    private fun typeRules(server: Server, image: String) = server.connect(server.database()).use { c ->
        val newest = image == images.last()
        val types = config.typeSystem
        fun example(type: String) = when {
            type in config.types.lengthRequired -> "$type(20)"
            type in config.types.stringArguments -> "$type('a','b')"
            else -> type
        }
        config.types.builtIn.forEachIndexed { i, type ->
            if (!newest && type in newerTypes) return@forEachIndexed
            // every suggested type works …
            c.run("CREATE TABLE types_$i (x ${example(type)})")
            // … with a number in parentheses only where the configuration allows it (older versions may be laxer)
            if (type in config.types.noArguments && newest) {
                assertTrue(types.classify("$type(5)") == TypeCheck.Invalid, type)
                assertFailsWith<SQLException>(type) { c.run("CREATE TABLE args_$i (x $type(5))") }
            }
            // … in a key exactly where the configuration allows it
            val key = "CREATE TABLE keys_$i (x ${example(type)} NOT NULL PRIMARY KEY)"
            if (types.notInKeys(type)) assertFailsWith<SQLException>(type) { c.run(key) }
            else if (type !in GEOMETRY) c.run(key)
            // … and AUTO_INCREMENT where the type system says so
            val auto = "CREATE TABLE auto_$i (x ${example(type)} AUTO_INCREMENT PRIMARY KEY)"
            // boolean is tinyint(1) and takes AUTO_INCREMENT; the model check does not offer it there
            if (types.identityAllowed(type)) c.run(auto) else if (!types.notInKeys(type) && type !in autoIncrementAlsoOn) assertFailsWith<SQLException>(type) { c.run(auto) }
        }
        // aliases and suffixes the type system knows are types of the database
        (config.types.aliases.keys + listOf("int unsigned", "bigint(20) unsigned zerofill", "decimal(10,2) signed", "varchar(10) character set ascii",
            "text collate utf8mb4_bin", "char(3) binary")).forEachIndexed { i, type ->
            assertIs<TypeCheck.Known>(types.classify(type), type)
            c.run("CREATE TABLE alias_$i (x ${if (types.missingLength(type)) "$type(10)" else type})")
        }
        // what the type system refuses, the database refuses
        refusedTypes.forEachIndexed { i, type ->
            assertTrue(types.classify(type) !is TypeCheck.Known || types.missingLength(type), type)
            assertFailsWith<SQLException>(type) { c.run("CREATE TABLE wrong_$i (x $type)") }
        }
        // foreign keys: signedness must match, char and varchar go together
        c.run("CREATE TABLE p (id int PRIMARY KEY, code varchar(10) UNIQUE)")
        assertTrue(!types.compatible("int unsigned", "int"))
        assertFailsWith<SQLException> { c.run("CREATE TABLE fk1 (x int unsigned, FOREIGN KEY (x) REFERENCES p (id))") }
        assertTrue(types.compatible("char(10)", "varchar(10)"))
        c.run("CREATE TABLE fk2 (x char(10), FOREIGN KEY (x) REFERENCES p (code))")
    }

    // ------------------------------------------------------------ Test corpus

    /**
     * A PostgreSQL model of the corpus saved for the database as the app does it, without what the report lists for
     * checking (`TestCorpus.loadFor`).
     */
    private fun corpusModel(server: Server, image: String, file: Path) {
        val saved = TestCorpus.loadFor(file, database)
        // types only newer versions know stay out on the oldest one
        val diagram = if (image != images.first()) saved else saved.tables.fold(saved) { d, t ->
            DiagramEdits.deleteColumns(d, t.id, t.columns.filter { (config.typeSystem.classify(it.type) as? TypeCheck.Known)?.base in newerTypes }.mapTo(HashSet()) { it.id })
        }
        val errors = ModelCheck.check(diagram).filter { it.isError }
        val sql = MysqlDdlGenerator.generate(diagram)
        output(file.nameWithoutExtension + ".sql", sql)
        assertEquals(emptyList(), errors.map { it.message })
        val db = server.database()
        server.connect(db).use { c ->
            c.run(sql)
            val back = MysqlImporter.import(c)
            assertEquals(emptyList(), back.warnings)
            assertEquals(stored(diagram), stored(back.diagram))
            val fromFile = DdlImporter.import(sql, database)
            assertEquals(emptyList(), fromFile.warnings)
            assertEquals(sql, MysqlDdlGenerator.generate(fromFile.diagram))
            if (image == images.last()) {
                val fromDump = DdlImporter.import(server.dump(db), database)
                assertEquals(emptyList(), fromDump.warnings)
                assertEquals(stored(back.diagram), stored(fromDump.diagram))
            }
        }
    }

    // ------------------------------------------------------------ Comparison

    /** What the database keeps of a model, one line per element, independent of ids, order and spelling. */
    protected fun stored(d: Diagram): List<String> {
        val tables = d.tables.associateBy { it.id }
        val columns = d.tables.flatMap { t -> t.columns.map { it.id to it.name } }.toMap()
        val types = config.typeSystem

        // MariaDB writes current_timestamp(), ucase, lcase
        fun sql(text: String) = text.lowercase().replace(Regex("""[\s`]|_utf8mb4"""), "").replace("current_timestamp()", "current_timestamp")
            .replace("ucase(", "upper(").replace("lcase(", "lower(")

        // a precision of 0 is the default (datetime(0) is stored as datetime)
        fun type(t: String) = types.normalize(t).let { if (it == "decimal") "decimal(10,0)" else it.replace(Regex("^(tinyint|smallint|mediumint|int|bigint)\\(\\d+\\)"), "$1") }
            .replace(Regex("^(datetime|timestamp|time)\\(0\\)"), "$1")
        fun default(c: Column) = when (val d = c.default) {
            null -> ""
            is ColumnDefault.Literal -> "'${d.value}'"
            // a standard expression by its name: MySQL stores (CURRENT_DATE) as curdate()
            is ColumnDefault.Expression -> types.standardExpression(d.sql)?.let { "standard $it" } ?: sql(d.sql).removeSurrounding("(", ")").let {
                when (it) {
                    "false" -> "0"
                    "true" -> "1"
                    else -> it.toBigDecimalOrNull()?.let(BigDecimal::stripTrailingZeros)?.toPlainString() ?: it
                }
            }
        }
        fun columnCheck(raw: String) = Regex("""(?is)^\s*CHECK\s*\((.*)\)\s*$""").find(raw)?.groupValues?.get(1)

        // InnoDB treats NO ACTION and RESTRICT alike; MariaDB reports a missing action as RESTRICT
        fun action(a: ReferentialAction?) = a?.takeIf { it != ReferentialAction.NO_ACTION && !(database == Database.MARIADB && it == ReferentialAction.RESTRICT) }
        return (d.tables.flatMap { t ->
            if (t.isView) return@flatMap listOf("view ${t.name}")
            listOf("table ${t.name} -- ${t.comment}") +
                t.columns.map { c ->
                    "column ${t.name}.${c.name} ${type(c.type)} nn=${c.notNull || c.primaryKey} pk=${c.primaryKey} ${c.identity} default=${default(c)} " +
                        "collate=${c.collation} raw=${c.rawConstraint.takeIf { columnCheck(it) == null }.orEmpty()} -- ${c.comment}"
                } +
                // MySQL stores a CHECK on a column as one of the table (MariaDB keeps it on the column)
                t.columns.mapNotNull { c -> columnCheck(c.rawConstraint)?.let { "check ${t.name} null ${sql(it).removeSurrounding("(", ")")}" } } +
                // MySQL does not tell unique constraints from unique indexes over plain columns
                (t.columns.filter { it.unique }.map { it.uniqueName to listOf(it.name) } +
                    t.uniqueConstraints.map { u -> u.name to u.columnIds.map(columns::getValue) } +
                    t.indexes.filter { i -> i.unique && i.method == null && i.comment.isBlank() && i.columns.all { it.columnId != null && !it.descending } }
                        .map { i -> i.name to i.columns.map { columns.getValue(it.columnId!!) } })
                    .filter { it.second.isNotEmpty() }
                    .map { (name, cols) -> "unique ${t.name} ${name.takeUnless { it != null && it.equals(cols.first(), ignoreCase = true) }} $cols" } +
                t.checkConstraints.map { "check ${t.name} ${it.name} ${sql(it.expression).removeSurrounding("(", ")")}" } +
                t.indexes.filterNot { i -> i.unique && i.method == null && i.comment.isBlank() && i.columns.all { it.columnId != null && !it.descending } }.map { i ->
                    "index ${t.name}.${i.name} unique=${i.unique} method=${i.method} " +
                        i.columns.map { (it.columnId?.let(columns::getValue) ?: sql(it.expression!!)) + if (it.descending) " DESC" else "" } + " -- ${i.comment}"
                }
        } + d.relationships.map { r ->
            "fk ${r.name} ${tables.getValue(r.childTableId).name} -> ${tables.getValue(r.parentTableId).name} " +
                r.columns.map { columns.getValue(it.childColumnId) + "=" + columns.getValue(it.parentColumnId) } + " ${action(r.onUpdate)} ${action(r.onDelete)}"
        }).sorted()
    }

    /** MariaDB writes display widths: `bigint(21)` is `bigint`. */
    private fun withoutWidth(type: String) = type.replace(Regex("^(tinyint|smallint|mediumint|int|bigint)\\(\\d+\\)"), "$1")

    protected companion object {
        const val PASSWORD = "test"
        val GEOMETRY = setOf("geometry", "point", "linestring", "polygon", "multipoint", "multilinestring", "multipolygon", "geometrycollection")
    }
}
