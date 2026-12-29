package org.ermaster2.mysql

import org.ermaster2.erm.DatabaseVersions
import org.ermaster2.erm.MigrationCases
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Bounds
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import java.sql.Connection
import java.sql.SQLException
import java.time.Duration
import java.util.Properties
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class MysqlMigrationDatabaseTest : MigrationDatabaseTestBase(Database.MYSQL, listOf("mysql:8.4", "mysql:9.7"), "MYSQL_ROOT_PASSWORD", "trust")

class MariadbMigrationDatabaseTest : MigrationDatabaseTestBase(Database.MARIADB, listOf("mariadb:10.11", "mariadb:13.1"), "MARIADB_ROOT_PASSWORD", "disable")

/**
 * Creates the old schema in a real server, runs the migration, also the parts that are commented out, and compares what the server
 * says about its tables and views with the new schema created from scratch. Names the server gave count as such, not letter by letter.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class MigrationDatabaseTestBase(private val database: Database, private val images: List<String>, private val passwordVariable: String, private val sslMode: String) {
    private val containers = mutableListOf<GenericContainer<*>>()
    private val models = MigrationModels(database)
    private val corpus by lazy { TestCorpus.filesFor(database).map { TestCorpus.label(it) to TestCorpus.loadFor(it, database) } }

    @AfterAll
    fun stop() = containers.forEach { it.stop() }

    private fun start(image: String) = GenericContainer(image).withEnv(passwordVariable, "secret").withExposedPorts(3306)
        .withTmpFs(mapOf("/var/lib/mysql" to "rw"))
        .withCommand("--skip-log-bin", "--innodb-flush-log-at-trx-commit=0", "--innodb-doublewrite=0")
        .waitingFor(Wait.forLogMessage(".*port: 3306.*\\s", 1).withStartupTimeout(Duration.ofMinutes(3)))
        .also { it.start(); containers += it }

    private fun connect(container: GenericContainer<*>, database: String): Connection {
        val properties = Properties().apply { setProperty("user", "root"); setProperty("password", "secret"); setProperty("sslMode", sslMode); setProperty("allowMultiQueries", "true") }
        return org.mariadb.jdbc.Driver().connect("jdbc:mariadb://${container.host}:${container.getMappedPort(3306)}/", properties).also { it.execute("CREATE DATABASE IF NOT EXISTS $database; USE $database") }
    }

    private fun Connection.execute(sql: String) = createStatement().use { st -> st.execute(sql); Unit }

    private fun Connection.texts(sql: String, column: Int = 1): List<String> =
        createStatement().use { st -> st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add(rs.getString(column)) } } }

    @TestFactory
    fun `a migrated database is like a new one`(): List<DynamicContainer> = DatabaseVersions.of(images).map { image ->
        val server by lazy { start(image) }
        fun test(name: String, body: (Connection) -> Unit) = DynamicTest.dynamicTest(name) { connect(server, "single").use(body) }
        DynamicContainer.dynamicContainer(image, listOf(
            test("every kind of change") { c ->
                check(c, models.before, models.after)
                check(c, models.after, models.before)
            },
            test("single changes") { c ->
                val failures = models.pairs.flatMap { (name, pair) ->
                    listOf(pair, pair.second to pair.first).mapIndexedNotNull { i, (from, to) ->
                        // without foreign keys in the export the ones that are there stay
                        if (from.exportOptions.foreignKeys && !to.exportOptions.foreignKeys) return@mapIndexedNotNull null
                        try { check(c, from, to); null } catch (e: Throwable) { "$name, ${if (i == 0) "there" else "back"}: ${e.message}" }
                    }
                }
                if (failures.isNotEmpty()) fail("${failures.size} failed\n" + failures.joinToString("\n\n"))
            },
            test("rows survive") { rowsSurvive(it) },
            DynamicTest.dynamicTest("random changes of the corpus") {
                val checked = AtomicInteger()
                val failures = ConcurrentLinkedQueue<String>()
                val left = ConcurrentLinkedQueue(corpus.flatMap { (name, model) -> (1..SEEDS).map { Triple(name, if (it % 2 == 0) MigrationCases.withAppIds(model) else model, it) } })
                (1..4).map { n ->
                    thread {
                        connect(server, "random_$n").use { c ->
                            while (true) {
                                val (label, model, seed) = left.poll() ?: break
                                val (old, changed) = MigrationCases.onlyChanged(model, models.mutate(model, Random(seed)))
                                for ((from, to) in listOf(old to changed, changed to old)) {
                                    try {
                                        if (check(c, from, to, mayBeInvalid = true)) checked.incrementAndGet()
                                    } catch (e: Throwable) {
                                        failures += "$label, seed $seed, ${if (from === old) "there" else "back"}: ${e.message}"
                                    }
                                }
                            }
                        }
                    }
                }.forEach { it.join() }
                println("$image: $checked migrations of the corpus checked, ${failures.size} failed")
                if (failures.isNotEmpty()) fail(failures.joinToString("\n\n").take(20_000))
                assertTrue(checked.get() > 100, "$checked")
            },
        ))
    }

    /** `false` if one of the two models is itself not valid, which [mayBeInvalid] after a random change. */
    private fun check(c: Connection, before: Diagram, after: Diagram, mayBeInvalid: Boolean = false): Boolean {
        val expected = try {
            create(c, after)
            catalog(c, after).also { create(c, before) }
        } catch (e: SQLException) {
            if (mayBeInvalid) return false
            throw e
        }
        val script = MysqlMigration.generate(before, after)
        // as generated it has to run too, unless it says itself that a commented statement is needed: for a name, or for a type
        val activated = activated(script)
        if (activated != script && "wird neu vergeben" !in script && "Spätere Anweisungen können den neuen Typ voraussetzen" !in script) {
            run(c, script)
            create(c, before)
        }
        try {
            run(c, activated)
        } catch (e: AssertionError) {
            // two columns of unrelated types changed names: only the user knows how to convert the values
            if (mayBeInvalid && "Cannot cast" in e.message.orEmpty()) return false
            throw e
        }
        val actual = catalog(c, after)
        if (expected != actual) fail("missing:\n${(expected - actual.toSet()).joinToString("\n")}\ntoo many:\n${(actual - expected.toSet()).joinToString("\n")}\nscript:\n$script")
        assertEquals("/* Für die Datenbank ändert sich nichts. */\n", MysqlMigration.generate(after, after))
        return true
    }

    private fun run(c: Connection, script: String) = try {
        c.execute(script)
    } catch (e: SQLException) {
        fail("${e.message?.lines()?.first()?.take(600)}\nscript:\n$script")
    }

    /** What stands in the script as a comment, but is SQL. */
    private fun activated(script: String) = script.split("\n").joinToString("\n") { if (SQL.containsMatchIn(it)) it.removePrefix("-- ") else it }

    private fun create(c: Connection, d: Diagram) {
        val name = c.catalog
        c.execute("DROP DATABASE $name; CREATE DATABASE $name; USE $name")
        c.execute(MysqlDdlGenerator.generate(d))
    }

    /** A line for each column (in their order), key and constraint. */
    private fun catalog(c: Connection, d: Diagram): List<String> {
        val tables = c.texts("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE NOT LIKE '%VIEW%'")
        val views = c.texts("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'VIEW'")
        return (tables.flatMap { name -> table(c.texts("SHOW CREATE TABLE ${"`${name.replace("`", "``")}`"}", 2).single(), d.tables.first { it.name == name }, d).map { "$name: $it" } } + views.map { c.texts("SHOW CREATE VIEW `$it`", 2).single() }).sorted()
    }

    private fun table(sql: String, t: Table, d: Diagram): List<String> {
        val keys = t.indexes.map { it.name } + t.columns.mapNotNull { it.uniqueName } + t.uniqueConstraints.mapNotNull { it.name } + t.rawConstraints.mapNotNull { Regex("(?:^|UNIQUE )KEY (\\w+)").find(it)?.groupValues?.get(1) }
        val constraints = d.relationships.mapNotNull { it.name } + t.checkConstraints.mapNotNull { it.name } + t.rawConstraints.mapNotNull { Regex("^CONSTRAINT (\\w+)").find(it)?.groupValues?.get(1) }
        // the column definitions span several lines if a comment does
        val lines = sql.lines().map { it.trim().removeSuffix(",").replace(Regex(" AUTO_INCREMENT=\\d+"), "").replace(Regex("_(binary|utf8mb4)'"), "'") }
        val foreign = lines.mapNotNull { Regex("FOREIGN KEY \\((.*?)\\)").find(it)?.groupValues?.get(1) }
        var n = 0
        return lines.mapNotNull { line ->
            val key = Regex("^((?:UNIQUE |FULLTEXT |SPATIAL )?KEY) `((?:[^`]|``)+)` \\((.*?)\\)").find(line)
            val constraint = Regex("^CONSTRAINT `([^`]+)`").find(line)
            when {
                key != null && key.groupValues[2] !in keys ->
                    if (key.groupValues[1] == "KEY" && foreign.any { it.startsWith(key.groupValues[3]) }) null else line.replaceFirst("`${key.groupValues[2]}`", "?")
                key != null -> line
                constraint != null && constraint.groupValues[1] !in constraints -> line.replaceFirst(constraint.value, "CONSTRAINT ?")
                constraint != null || line.startsWith("PRIMARY KEY") -> line
                else -> "${++n} $line"
            }
        }
    }

    private fun rowsSurvive(c: Connection) {
        create(c, models.before)
        c.execute("INSERT INTO kunde (name, plz, menge, frei) VALUES ('Ada', '12345', 7, 2), ('Bob', '54321', 8, 3); INSERT INTO auftrag (kunde_id, betrag, notiz) VALUES (1, 5, 'x'), (2, 6, 'y')")
        run(c, MysqlMigration.generate(models.before, models.after))
        assertEquals(listOf("Ada1234514", "Bob5432116"), c.texts("SELECT concat(full_name, plz, doppelt) FROM customer ORDER BY id"))
        // the generated keys go on behind the existing ones
        c.execute("INSERT INTO customer (full_name, plz) VALUES ('Cid', '1')")
        assertEquals(listOf("3"), c.texts("SELECT max(id) FROM customer"))

        // a new numbered key gives the rows their numbers
        val (from, to) = models.pairs.getValue("a new numbered key in front")
        create(c, from)
        c.execute("INSERT INTO t (x, y) VALUES ('p', 'a'), ('q', 'b')")
        run(c, MysqlMigration.generate(from, to))
        assertEquals(listOf("1a", "2b"), c.texts("SELECT concat(id, y) FROM t ORDER BY id"))

        // 0 is a value like any other, also where the numbering comes or its key changes
        val id = Column("id", "id", "int", notNull = true, primaryKey = true)
        fun numbers(vararg columns: Column) = Diagram(database = database, tables = listOf(Table("t", "t", Bounds(0, 0), columns = columns.toList())))
        val auto = id.copy(identity = Identity.AUTOINCREMENT)
        val n = Column("n", "n", "int", notNull = true)
        for ((old, new) in listOf(numbers(id, n) to numbers(auto, n), numbers(auto, n) to numbers(auto, n.copy(primaryKey = true)))) {
            create(c, old)
            c.execute("SET SESSION sql_mode = 'NO_AUTO_VALUE_ON_ZERO'; INSERT INTO t VALUES (0, 1), (5, 2); SET SESSION sql_mode = DEFAULT")
            run(c, MysqlMigration.generate(old, new))
            assertEquals(listOf("0 1", "5 2"), c.texts("SELECT concat(id, ' ', n) FROM t ORDER BY id"))
        }

        // what own SQL created is not taken for the server's
        val check = CheckConstraint("k", null, "n > 1")
        val own = numbers(id, n).copy(sqlBlocks = listOf(SqlBlock("s", "own", SqlPosition.AT_END, "ALTER TABLE t ADD CONSTRAINT own CHECK (n > 5);")))
        val checked = own.copy(tables = own.tables.map { it.copy(checkConstraints = listOf(check)) })
        create(c, checked)
        run(c, MysqlMigration.generate(checked, own))
        val left = c.texts("SHOW CREATE TABLE t", 2).single()
        assertTrue("`own`" in left && "> 1" !in left, left)

        // a value that is missing stops the script, also on a server that is not strict
        val (nullable, required) = models.pairs.getValue("a column of a foreign key becomes required")
        create(c, nullable)
        c.execute("INSERT INTO t (n) VALUES (1); SET SESSION sql_mode = ''")
        val refused = runCatching { c.execute(MysqlMigration.generate(nullable, required)) }.exceptionOrNull()
        c.execute("SET SESSION sql_mode = DEFAULT")
        assertTrue(refused is SQLException, "$refused")
    }

    private companion object {
        /** Changes per model; more for a search by hand with the environment variable. */
        val SEEDS = System.getenv("ERMASTER2_MIGRATION_SEEDS")?.toInt() ?: 6
        val SQL = Regex("^-- (ALTER|DROP|UPDATE) ")
    }
}
