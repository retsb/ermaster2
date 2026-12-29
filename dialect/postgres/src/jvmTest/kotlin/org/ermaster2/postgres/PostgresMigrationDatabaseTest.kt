package org.ermaster2.postgres

import org.ermaster2.erm.DatabaseVersions
import org.ermaster2.erm.MigrationCases
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Table
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Creates the old schema in a real PostgreSQL, runs the migration, also the parts that are commented out, and compares the catalog
 * with that of the new schema created from scratch, names given by PostgreSQL included.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresMigrationDatabaseTest {
    private val containers = mutableListOf<PostgreSQLContainer>()

    @AfterAll
    fun stop() = containers.forEach { it.stop() }

    @TestFactory
    fun `a migrated database is like a new one`(): List<DynamicContainer> =
        DatabaseVersions.of(listOf("pgvector/pgvector:pg18", "pgvector/pgvector:pg19")).map { image ->
            val db by lazy { PostgreSQLContainer(DockerImageName.parse(image).asCompatibleSubstituteFor("postgres")).also { it.start(); containers += it } }
            fun test(name: String, body: (Connection) -> Unit) = DynamicTest.dynamicTest(name) { db.createConnection("").use(body) }
            val models by lazy { TestCorpus.modelFiles().map { TestCorpus.label(it) to TestCorpus.loadFor(it, Database.POSTGRESQL) } }
            DynamicContainer.dynamicContainer(image, listOf(
                test("every kind of change") { conn ->
                    check(conn, MigrationModels.before, MigrationModels.after)
                    check(conn, MigrationModels.after, MigrationModels.before)
                },
                test("single changes") { conn ->
                    val failures = MigrationModels.pairs.flatMap { (name, pair) ->
                        listOf(pair, pair.second to pair.first).mapIndexedNotNull { i, (from, to) ->
                            // without foreign keys in the export the ones that are there stay
                            if (from.exportOptions.foreignKeys && !to.exportOptions.foreignKeys) return@mapIndexedNotNull null
                            try { check(conn, from, to); null } catch (e: Throwable) { "$name, ${if (i == 0) "there" else "back"}: ${e.message}" }
                        }
                    }
                    if (failures.isNotEmpty()) fail(failures.joinToString("\n\n"))
                },
                test("rows survive") { conn -> data(conn) },
                DynamicTest.dynamicTest("random changes of the corpus") {
                    val checked = AtomicInteger()
                    val failures = ConcurrentLinkedQueue<String>()
                    val left = ConcurrentLinkedQueue(models.flatMap { (name, model) -> (1..SEEDS).map { Triple(name, if (it % 2 == 0) MigrationCases.withAppIds(model) else model, it) } })
                    val databases = (1..4).map { "random_$it" }
                    db.createConnection("").use { conn -> conn.createStatement().use { st -> databases.forEach { st.execute("CREATE DATABASE $it") } } }
                    databases.map { name ->
                        thread {
                            DriverManager.getConnection(db.jdbcUrl.replace("/${db.databaseName}", "/$name"), db.username, db.password).use { conn ->
                                while (true) {
                                    val (label, model, seed) = left.poll() ?: break
                                    val changed = MigrationModels.mutate(model, Random(seed))
                                    for ((from, to) in listOf(model to changed, changed to model)) {
                                        try {
                                            if (check(conn, from, to, mayBeInvalid = true)) checked.incrementAndGet()
                                        } catch (e: Throwable) {
                                            failures += "$label, seed $seed, ${if (from === model) "there" else "back"}: ${e.message}"
                                        }
                                    }
                                }
                            }
                        }
                    }.forEach { it.join() }
                    println("$checked migrations of the corpus checked, ${failures.size} failed")
                    if (failures.isNotEmpty()) fail(failures.joinToString("\n\n").take(20_000))
                    assertTrue(checked.get() > 200, "$checked")
                },
                test("versions of the same model") { conn ->
                    val versions = models.filter { it.first in setOf("datol.erm", "datol2.erm") }.map { it.second }
                    assertEquals(2, versions.size)
                    check(conn, versions[0], versions[1])
                    check(conn, versions[1], versions[0])
                },
            ))
        }

    /** `false` if one of the two models is itself not valid, which [mayBeInvalid] after a random change. */
    private fun check(conn: Connection, before: Diagram, after: Diagram, mayBeInvalid: Boolean = false): Boolean {
        val expected = try {
            create(conn, after)
            catalog(conn).also { create(conn, before) }
        } catch (e: SQLException) {
            if (mayBeInvalid) return false
            throw e
        }
        val script = PostgresMigration.generate(before, after)
        // as generated it has to run too, unless it says itself that a commented statement is needed: for a name, or for a type (that
        // only random changes take so far that a foreign key does not fit any more)
        if ("wird neu vergeben" !in script && !(mayBeInvalid && "Spätere Anweisungen können den neuen Typ voraussetzen" in script)) run(conn, script, before, after)
        create(conn, before)
        try {
            run(conn, activated(script), before, after)
        } catch (e: AssertionError) {
            // two columns of unrelated types changed names: only the user knows how to convert the values
            if (mayBeInvalid && "cannot cast type" in e.message.orEmpty()) return false
            throw e
        }
        val actual = catalog(conn)
        if (expected != actual) fail("missing:\n${(expected - actual.toSet()).joinToString("\n")}\ntoo many:\n${(actual - expected.toSet()).joinToString("\n")}\nscript:\n$script")
        assertEquals("/* Für die Datenbank ändert sich nichts. */\n", PostgresMigration.generate(after, after))
        return true
    }

    private fun run(conn: Connection, script: String, before: Diagram, after: Diagram) = try {
        conn.createStatement().use { it.execute(script) }
    } catch (e: SQLException) {
        conn.createStatement().use { it.execute("ROLLBACK") }
        fail("${e.message}\nscript (${before.tables.size} → ${after.tables.size} tables):\n$script")
    }

    /** What stands in the script as a comment, but is SQL. */
    private fun activated(script: String) = script.split("\n").joinToString("\n") { if (SQL.containsMatchIn(it)) it.removePrefix("-- ") else it }

    private fun data(conn: Connection) {
        create(conn, MigrationModels.before)
        conn.createStatement().use { st ->
            st.execute("INSERT INTO kunde (name, plz, menge) VALUES ('Ada', '12345', 7), ('Bob', '54321', 8); INSERT INTO auftrag (kunde_id, betrag, notiz) VALUES (1, 5, 'x'), (2, 6, 'y')")
            // the one statement the hint asks for: a column that becomes serial has rows without a value
            val fill = "UPDATE auftrag SET zaehler = DEFAULT WHERE zaehler IS NULL;"
            val script = PostgresMigration.generate(MigrationModels.before, MigrationModels.after)
            assertTrue("\n-- $fill\n" in script, script)
            st.execute(script.replace("-- $fill", fill))
            st.executeQuery("SELECT string_agg(full_name || plz || doppelt, ',' ORDER BY id) FROM sales.customer").use { it.next(); assertEquals("Ada1234514,Bob5432116", it.getString(1)) }
            // the generated keys go on behind the existing ones
            st.execute("INSERT INTO sales.customer (full_name, plz) VALUES ('Cid', '1')")
            st.executeQuery("SELECT max(id) FROM sales.customer").use { it.next(); assertEquals(3, it.getInt(1)) }

            // serial and identity hand over the number they are at, also behind deleted rows
            val table = { type: String, identity: Identity? -> Diagram(database = Database.POSTGRESQL, tables = listOf(Table("t", "t", Bounds(0, 0), columns = listOf(Column("id", "id", type, notNull = true, identity = identity), Column("x", "x", "integer"))))) }
            val versions = listOf(table("serial", null), table("bigint", Identity.BY_DEFAULT))
            for ((from, to) in listOf(versions, versions.reversed())) {
                create(conn, from)
                st.execute("INSERT INTO t (x) VALUES (1), (2); DELETE FROM t WHERE x = 2")
                st.execute(activated(PostgresMigration.generate(from, to)) + "INSERT INTO t (x) VALUES (3)")
                st.executeQuery("SELECT max(id) FROM t").use { it.next(); assertEquals(3, it.getInt(1)) }
            }
        }
    }

    private fun create(conn: Connection, d: Diagram) = conn.createStatement().use {
        it.execute(
            "DO $$ DECLARE s text; BEGIN FOR s IN SELECT nspname FROM pg_namespace WHERE nspname !~ '^pg_' AND nspname <> 'information_schema' " +
                "LOOP EXECUTE format('DROP SCHEMA %I CASCADE', s); END LOOP; END $$; CREATE SCHEMA public;",
        )
        it.execute(PostgresDdlGenerator.generate(d))
        Unit
    }

    /** Everything a model describes, one line each; the order of the columns cannot be migrated. */
    private fun catalog(conn: Connection): List<String> = CATALOG.flatMap { sql ->
        conn.createStatement().use { st -> st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add((1..rs.metaData.columnCount).joinToString(" | ") { rs.getString(it).orEmpty().replace("\r\n", "\n").trim() }) } } }
    }.sorted()

    private companion object {
        /** Changes per model; more for a search by hand with the environment variable. */
        val SEEDS = System.getenv("ERMASTER2_MIGRATION_SEEDS")?.toInt() ?: 6
        val SQL = Regex("^-- (ALTER|DROP|CREATE|UPDATE|SELECT|COMMENT) ")
        const val USER = "n.nspname !~ '^pg_' AND n.nspname <> 'information_schema' AND NOT EXISTS (SELECT 1 FROM pg_depend x WHERE x.objid = c.oid AND x.deptype = 'e')"
        val CATALOG = listOf(
            "SELECT 'relation', n.nspname, c.relname, c.relkind, c.relrowsecurity, c.relforcerowsecurity, obj_description(c.oid, 'pg_class') FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE c.relkind <> 't' AND $USER",
            "SELECT 'column', n.nspname, c.relname, a.attname, format_type(a.atttypid, a.atttypmod), a.attnotnull, a.attidentity, a.attgenerated, a.attcollation::regcollation, pg_get_expr(d.adbin, d.adrelid), col_description(c.oid, a.attnum) " +
                "FROM pg_attribute a JOIN pg_class c ON c.oid = a.attrelid JOIN pg_namespace n ON n.oid = c.relnamespace LEFT JOIN pg_attrdef d ON d.adrelid = c.oid AND d.adnum = a.attnum WHERE a.attnum > 0 AND NOT a.attisdropped AND c.relkind IN ('r', 'p', 'v', 'm') AND $USER",
            "SELECT 'constraint', n.nspname, c.relname, k.conname, pg_get_constraintdef(k.oid) FROM pg_constraint k JOIN pg_class c ON c.oid = k.conrelid JOIN pg_namespace n ON n.oid = c.relnamespace WHERE k.contype <> 'n' AND $USER",
            "SELECT 'index', pg_get_indexdef(c.oid) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE c.relkind IN ('i', 'I') AND $USER",
            "SELECT 'view', n.nspname, c.relname, pg_get_viewdef(c.oid), c.reloptions::text FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE c.relkind IN ('v', 'm') AND $USER",
            "SELECT 'sequence', schemaname, sequencename, data_type FROM pg_sequences",
            "SELECT 'policy', p.schemaname, p.tablename, p.policyname, p.permissive, p.roles::text, p.cmd, p.qual, p.with_check FROM pg_policies p",
        )
    }
}
