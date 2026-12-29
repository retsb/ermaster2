package org.ermaster2.oracle

import org.ermaster2.erm.DatabaseVersions
import org.ermaster2.erm.MigrationCases
import org.ermaster2.erm.MigrationCheck
import org.ermaster2.erm.MigrationSamples
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Bounds
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.parallel.ExecutionMode
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.time.Duration
import java.util.Properties
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/** Creates the old schema in a real Oracle Database, runs the migration, also the parts that are commented out, and compares with the new schema created from scratch. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OracleMigrationDatabaseTest {
    private val images = listOf("gvenzl/oracle-free:23.4-slim", "gvenzl/oracle-free:23.26.4-slim")
    private val containers = CopyOnWriteArrayList<GenericContainer<*>>()
    private val samples = samples(schemas = true)

    /** Schemas are users, which the threads would have to share. */
    private val withoutSchemas = samples(schemas = false)
    private val corpus by lazy { TestCorpus.filesFor(Database.ORACLE).map { f -> TestCorpus.label(f) to TestCorpus.loadFor(f, Database.ORACLE).let { d -> d.copy(defaultSchema = null, tables = d.tables.map { it.copy(schema = null) }) } } }

    private fun samples(schemas: Boolean) = MigrationSamples(Database.ORACLE, int = "number(10)", bigint = "number(19)", varchar = "varchar2", schemas = schemas)

    private fun table(vararg columns: Column, edit: (Table) -> Table = { it }) = Diagram(database = Database.ORACLE, tables = listOf(edit(Table("t", "t", Bounds(0, 0), columns = columns.toList()))))
    private fun column(name: String, type: String = "number(10)") = Column(name, name, type)
    private val id = column("id").copy(notNull = true, primaryKey = true)

    @AfterAll
    fun stop() = containers.forEach { it.stop() }

    private fun start(image: String) = GenericContainer(image).withEnv("ORACLE_PASSWORD", PASSWORD).withExposedPorts(1521)
        .waitingFor(Wait.forLogMessage(".*DATABASE IS READY TO USE!.*\\s", 1).withStartupTimeout(Duration.ofMinutes(5)))
        .also { it.start(); containers += it }

    /** Works as SYSTEM in the schema of the new user [user]; [others]: schemas of the models. */
    private fun GenericContainer<*>.db(user: String, vararg others: String, block: (Db) -> Unit) {
        val properties = Properties().apply { setProperty("user", "system"); setProperty("password", PASSWORD) }
        oracle.jdbc.OracleDriver().connect("jdbc:oracle:thin:@//$host:${getMappedPort(1521)}/FREEPDB1", properties).use { c ->
            val owners = listOf(user, *others)
            owners.forEach {
                c.execute("CREATE USER $it NO AUTHENTICATION QUOTA UNLIMITED ON users")
                c.execute("GRANT CREATE TABLE, CREATE MATERIALIZED VIEW, SELECT ANY TABLE TO $it")
            }
            c.execute("ALTER SESSION SET CURRENT_SCHEMA = $user")
            c.execute("ALTER SESSION SET RECYCLEBIN = OFF")
            // a new server has no statistics about its dictionary and would look at samples of it for every query
            c.execute("ALTER SESSION SET OPTIMIZER_DYNAMIC_SAMPLING = 0")
            block(Db(c, owners))
        }
    }

    private fun Connection.execute(sql: String) = createStatement().use { it.execute(sql); Unit }

    private inner class Db(val c: Connection, owners: List<String>) {
        /** As many for every connection: with the same text Oracle parses each query over its dictionary only once, which takes longer than running it. */
        private val owners = List(4) { owners.getOrElse(it) { owners[0] }.uppercase() }

        private fun <T> withOwners(sql: String, run: (PreparedStatement) -> T): T = c.prepareStatement(sql.replace("OWNERS", "?, ?, ?, ?").replace(" dba_", " sys.dba_")).use { st ->
            repeat(sql.split("OWNERS").size - 1) { place -> owners.forEachIndexed { i, o -> st.setString(place * 4 + i + 1, o) } }
            run(st)
        }

        private fun rows(rs: ResultSet) = buildList { while (rs.next()) add((1..rs.metaData.columnCount).joinToString("|") { rs.getString(it) ?: "null" }) }

        /** Statement by statement, as SQL*Plus does: a PL/SQL block ends with a line that is only a slash. */
        fun script(given: String) {
            val sql = given.replace(Regex("(?m)^SET (DEFINE OFF|SQLBLANKLINES ON)$"), "")
            var from = 0
            for (block in BLOCK.findAll(sql)) {
                OracleDatabaseTest.statements(sql.substring(from, block.range.first)).forEach { c.execute(it) }
                c.execute(block.groupValues[1])
                from = block.range.last + 1
            }
            OracleDatabaseTest.statements(sql.substring(from)).forEach { c.execute(it) }
        }

        fun lines(sql: String): List<String> = c.createStatement().use { st -> st.executeQuery(sql).use(::rows) }

        fun clear() = withOwners(
            """
            BEGIN
                FOR o IN (SELECT owner, object_name, object_type FROM dba_objects WHERE owner IN (OWNERS) AND object_type IN ('VIEW', 'MATERIALIZED VIEW')) LOOP
                    EXECUTE IMMEDIATE 'DROP ' || o.object_type || ' "' || o.owner || '"."' || o.object_name || '"';
                END LOOP;
                FOR t IN (SELECT owner, table_name FROM dba_tables WHERE owner IN (OWNERS)) LOOP
                    EXECUTE IMMEDIATE 'DROP TABLE "' || t.owner || '"."' || t.table_name || '" CASCADE CONSTRAINTS PURGE';
                END LOOP;
            END;
            """.trimIndent(),
        ) { it.execute(); Unit }

        val check = MigrationCheck(
            create = { clear(); script(OracleDdlGenerator.generate(it)) },
            run = { script(it) },
            catalog = { catalog() },
            generate = OracleMigration::generate,
            statement = Regex("^-- (ALTER |DROP |UPDATE |INSERT |COMMENT |COMMIT|BEGIN|DECLARE|END|/$|\t)"),
        )

        /** Tables, columns in their order, constraints and indexes by what they consist of, views, comments. */
        private fun catalog(): List<String> {
            fun columns(alias: String) = "(SELECT LISTAGG(k.column_name, ',') WITHIN GROUP (ORDER BY k.position) FROM dba_cons_columns k WHERE k.owner = $alias.owner AND k.constraint_name = $alias.constraint_name)"
            return listOf(
                "SELECT 'table', owner, table_name FROM dba_tables WHERE owner IN (OWNERS)",
                "SELECT 'column', c.owner, c.table_name, c.column_id, c.column_name, c.data_type, c.char_length, c.char_used, CASE WHEN c.char_length = 0 THEN c.data_length END, c.data_precision, c.data_scale, c.nullable, c.virtual_column, i.generation_type,\n" +
                    "CASE WHEN i.generation_type IS NULL AND UPPER(RTRIM(c.data_default_vc, CHR(10) || ' ')) <> 'NULL' THEN RTRIM(c.data_default_vc, CHR(10) || ' ') END\n" +
                    "FROM dba_tab_cols c LEFT JOIN dba_tab_identity_cols i ON i.owner = c.owner AND i.table_name = c.table_name AND i.column_name = c.column_name WHERE c.owner IN (OWNERS) AND c.hidden_column = 'NO' AND EXISTS (SELECT 1 FROM dba_tables t WHERE t.owner = c.owner AND t.table_name = c.table_name)",
                // the index of a key has its name
                "SELECT 'constraint', c.owner, c.table_name, c.constraint_type, DECODE(c.generated, 'GENERATED NAME', '?', c.constraint_name || ' ' || c.index_name), c.search_condition_vc, DECODE(c.constraint_type, 'C', NULL, ${columns("c")}),\n" +
                    "p.owner, p.table_name, ${columns("p")}, c.delete_rule, c.deferrable, c.deferred, c.status, c.validated\n" +
                    "FROM dba_constraints c LEFT JOIN dba_constraints p ON p.owner = c.r_owner AND p.constraint_name = c.r_constraint_name\n" +
                    "WHERE c.owner IN (OWNERS) AND c.constraint_type IN ('P', 'U', 'R', 'C')",
                "SELECT 'index', i.owner, i.table_name, i.index_name, i.index_type, i.uniqueness, k.column_position, k.column_name, k.descend, e.column_expression\n" +
                    "FROM dba_indexes i JOIN dba_ind_columns k ON k.index_owner = i.owner AND k.index_name = i.index_name LEFT JOIN dba_ind_expressions e ON e.index_owner = i.owner AND e.index_name = i.index_name AND e.column_position = k.column_position\n" +
                    "WHERE i.owner IN (OWNERS) AND NOT EXISTS (SELECT 1 FROM dba_constraints c WHERE c.index_owner = i.owner AND c.index_name = i.index_name)",
                "SELECT 'view', v.owner, v.view_name, v.text_vc, o.status FROM dba_views v JOIN dba_objects o ON o.owner = v.owner AND o.object_name = v.view_name AND o.object_type = 'VIEW' WHERE v.owner IN (OWNERS)",
                "SELECT 'materialized', owner, mview_name, query FROM dba_mviews WHERE owner IN (OWNERS)",
                "SELECT 'comment', owner, table_name, '', comments FROM dba_tab_comments WHERE owner IN (OWNERS) AND comments IS NOT NULL",
                "SELECT 'comment', owner, table_name, column_name, comments FROM dba_col_comments WHERE owner IN (OWNERS) AND comments IS NOT NULL",
            ).flatMap { sql -> withOwners(sql) { it.executeQuery().use(::rows) } }.filter { !NOT_NULL.containsMatchIn(it) }.map { it.replace(HIDDEN, "?") }.sorted()
        }
    }

    @TestFactory
    fun `a migrated database is like a new one`(): List<DynamicContainer> = DatabaseVersions.of(images).map { image ->
        val server by lazy { start(image) }
        val users = AtomicInteger()
        fun test(name: String, vararg schemas: String, body: (Db) -> Unit) = DynamicTest.dynamicTest(name) { server.db("m${users.incrementAndGet()}", *schemas, block = body) }
        DynamicContainer.dynamicContainer { container ->
            container.displayName(image).childExecutionMode(ExecutionMode.CONCURRENT).children(
                listOf(
                    test("every kind of change") { db ->
                        db.check.check(samples.before, samples.after)
                        db.check.check(samples.after, samples.before)
                    },
                    test("single changes", "s1", "s2", "s3") { db ->
                        db.check.pairs(samples, REFUSED)
                        // with the right to refer to the table, also after its copy
                        fun moved(schema: String) = samples.pairs.getValue("a schema of its own").first.let { d -> d.copy(tables = d.tables.map { it.copy(schema = if (it.id == "a") schema else "s3") }) }
                        db.check.check(moved("s1"), moved("s2"))
                    },
                    test("changes of its own") { db ->
                        ownPairs.forEach { (from, to) ->
                            db.check.check(from, to)
                            db.check.check(to, from)
                        }
                        // a key takes over an index that begins with its columns; the index goes later
                        fun version(name: String?, vararg index: String) = table(id, column("a"), column("b"), column("x")) { t ->
                            t.copy(uniqueConstraints = listOfNotNull(name?.let { UniqueConstraint("u", it, listOf("a", "b")) }), indexes = if (index.isEmpty()) emptyList() else listOf(Index("i", "ix", columns = index.map { IndexColumn(it) })))
                        }
                        db.clear()
                        db.script(OracleDdlGenerator.generate(version(null, "a", "b", "x")))
                        listOf(version(null, "a", "b", "x"), version("uq", "a", "b", "x"), version("uq")).zipWithNext { a, b -> db.script(OracleMigration.generate(a, b)) }
                        assertEquals(listOf("UQ"), db.lines("SELECT constraint_name FROM all_constraints WHERE owner = SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') AND constraint_type = 'U'"))
                    },
                    test("rows survive") { db -> samples.rows.forEach { db.check.rows(it) { sql -> db.lines(sql) } } },
                    test("the numbers go on") { numbersGoOn(it) },
                    test("types that can change into each other") { conversions(it) },
                    test("types that hold more, with rows") { widerTypes(it) },
                    test("a check of own SQL stays") { db ->
                        db.script(OracleDdlGenerator.generate(samples.ownCheck.first))
                        db.script(OracleMigration.generate(samples.ownCheck.first, samples.ownCheck.second))
                        assertEquals(listOf("OWN"), db.lines("SELECT constraint_name FROM all_constraints WHERE owner = SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA')"))
                    },
                    DynamicTest.dynamicTest("random changes of the corpus") { random(image, server) },
                ),
            )
        }
    }

    /** What only Oracle has. */
    private val ownPairs = listOf(
        // NOT NULL given by a key, by the column, by both
        table(id.copy(notNull = false), column("n").copy(notNull = true)) to table(column("id"), column("n").copy(primaryKey = true)),
        table(id, column("n")) to table(column("id"), column("n").copy(notNull = true)),
        table(id.copy(notNull = false), column("n")) to table(column("id").copy(notNull = true), column("n")),
        table(column("n").copy(default = ColumnDefault.Expression("5"))) to table(column("n", "varchar2(10 char)").copy(default = ColumnDefault.Literal("it's"), notNull = true)),
        table(column("id").copy(identity = Identity.ALWAYS), column("n")) to table(column("id", "number(19)").copy(identity = Identity.BY_DEFAULT), column("n", "clob")),
        // a descending index is in the way of a new name
        table(id, column("n")) { it.copy(indexes = listOf(Index("i", "ix", columns = listOf(IndexColumn("n", descending = true))))) } to
            table(id, column("n").copy(name = "m")) { it.copy(indexes = listOf(Index("i", "ix", columns = listOf(IndexColumn("n", descending = true))))) },
        // looks like NOT NULL, and is not
        table(id, column("Name")) { it.copy(checkConstraints = listOf(CheckConstraint("k", null, "\"Name\" IS NOT NULL"))) } to table(id, column("Name")) { it.copy(checkConstraints = listOf(CheckConstraint("k", null, "\"Name\" > 0"))) },
        table(id, column("n"), column("g", "").copy(rawConstraint = "GENERATED ALWAYS AS (n * 2) VIRTUAL")) to table(id, column("n"), column("g")),
        table(id, column("n")) { it.copy(rawConstraints = listOf("UNIQUE (n) INITIALLY DEFERRED")) } to table(id, column("n")) { it.copy(indexes = listOf(Index("i", "ix", columns = listOf(IndexColumn("n"))))) },
        table(column("n")) { it.copy(rawConstraints = listOf("PRIMARY KEY (n) DEFERRABLE")) } to table(column("n")) { it.copy(indexes = listOf(Index("i", "ix", columns = listOf(IndexColumn("n"))))) },
        // Oracle keeps the index of a key that can be deferred
        *listOf("late", "Late", null).map { name ->
            fun unique(vararg columns: String) = table(id, column("n"), column("m")) { it.copy(uniqueConstraints = listOf(UniqueConstraint("u", name, columns.toList(), deferrable = true))) }
            unique("n") to unique("n", "m")
        }.toTypedArray(),
        table(id, column("n")).let { d -> d.copy(tables = d.tables + Table("v", "v", Bounds(0, 0), comment = "c", view = ViewDefinition("SELECT id, n FROM t", materialized = true))) } to
            table(id, column("n").copy(name = "m")).let { d -> d.copy(tables = d.tables + Table("v", "v", Bounds(0, 0), comment = "d", view = ViewDefinition("SELECT id, m FROM t"))) },
    )

    private fun numbersGoOn(db: Db) {
        for (identity in listOf(Identity.BY_DEFAULT, Identity.ALWAYS)) {
            val (from, to) = table(id, column("n")) to table(id.copy(identity = identity), column("n"))
            db.clear()
            db.script(OracleDdlGenerator.generate(from))
            db.script("INSERT INTO t (id, n) VALUES (0, 1), (7, 2);")
            db.script(OracleMigration.generate(from, to))
            db.script("INSERT INTO t (n) VALUES (3);")
            assertEquals(listOf("0|1", "7|2", "8|3"), db.lines("SELECT id, n FROM t ORDER BY id"))
            // also without any row
            db.clear()
            db.script(OracleDdlGenerator.generate(from))
            db.script(OracleMigration.generate(from, to))
            db.script("INSERT INTO t (n) VALUES (3);")
            assertEquals(listOf("1|3"), db.lines("SELECT id, n FROM t"))
        }
    }

    private fun conversions(db: Db) {
        val types = OracleDialect.config.types.builtIn.filter { it != "bfile" }.map { if (it in setOf("varchar2", "nvarchar2", "raw")) "$it(10)" else it }
        val wrong = types.flatMap { from ->
            types.filter { it != from }.mapNotNull { to ->
                db.c.execute("CREATE TABLE zz (k number, c $from)")
                val works = try { db.c.execute("ALTER TABLE zz MODIFY c $to"); true } catch (_: SQLException) { false }
                db.c.execute("DROP TABLE zz PURGE")
                "$from → $to: $works".takeIf { works != OracleTypes.converts(from, to) }
            }
        }
        assertEquals(emptyList(), wrong)
    }

    private fun widerTypes(db: Db) = WIDER.forEach { (from, to, value) ->
        assertTrue(OracleTypes.widens(from, to), "$from → $to")
        val (old, new) = table(column("c", from)) to table(column("c", to))
        db.clear()
        db.script(OracleDdlGenerator.generate(old))
        db.script("INSERT INTO t (c) VALUES ($value);")
        val before = db.lines("SELECT c FROM t")
        db.script(OracleMigration.generate(old, new))
        assertEquals(before, db.lines("SELECT c FROM t"), "$from → $to")
    }

    private fun random(image: String, server: GenericContainer<*>) {
        val checked = AtomicInteger()
        val failures = ConcurrentLinkedQueue<String>()
        val seeds = MigrationCheck.SEEDS / 2
        val left = ConcurrentLinkedQueue(corpus.flatMap { (name, model) -> (1..seeds + maxOf(1, seeds / 3)).map { Triple(name, model, it) } })
        (1..3).map { n ->
            thread {
                server.db("r$n") { db ->
                    while (true) {
                        val (label, model, seed) = left.poll() ?: break
                        try {
                            if (seed > seeds) db.check.chain(withoutSchemas, model, seed)
                            else db.check.random(withoutSchemas, label, if (seed % 2 == 0) MigrationCases.withAppIds(model) else model, seed).let { (n, failed) -> checked.addAndGet(n); failures += failed }
                        } catch (e: Throwable) {
                            failures += "$label, seed $seed, there: ${e.message ?: e.stackTraceToString()}"
                        }
                    }
                }
            }
        }.forEach { it.join() }
        println("$image: $checked migrations of the corpus checked, ${failures.size} failed")
        if (failures.isNotEmpty()) fail(failures.joinToString("\n\n").take(200_000))
        assertTrue(checked.get() > corpus.size, "$checked")
    }

    private companion object {
        const val PASSWORD = "Test1234"
        val BLOCK = Regex("(?ms)^((?:BEGIN|DECLARE)$.*?)^/$")

        /** `NOT NULL` is a check as well; the columns say it. */
        val NOT_NULL = Regex("^constraint\\|.*\\|\"[^\"]+\" IS NOT NULL\\|")

        /** The hidden column of an index over an expression. */
        val HIDDEN = Regex("""SYS_NC[0-9]+\$""")

        /** Oracle takes no two keys or indexes over the same columns, no `"` in a name, and a foreign key into another schema only with the right to it. */
        val REFUSED = setOf("names with quotes", "a schema of its own", "a foreign key as free text to a table that changes schemas", "a key grows beside UNIQUE over its column: u", "a key grows beside UNIQUE over its column: null", "an index and a key as free text", "an index and a key over the same column")

        /** From, to, a value. */
        val WIDER = listOf(
            Triple("number(5)", "number(10)", "12345"), Triple("number(5,2)", "number(7,3)", "123.45"), Triple("number(5)", "number", "12345"), Triple("integer", "number", "5"),
            Triple("varchar2(3 byte)", "varchar2(3 char)", "'abc'"), Triple("varchar2(3)", "varchar2(9)", "'abc'"), Triple("nvarchar2(3)", "nvarchar2(9)", "'abc'"), Triple("raw(2)", "raw(4)", "'AB'"),
            Triple("float(20)", "float(60)", "1.5"), Triple("timestamp(3)", "timestamp(9)", "TIMESTAMP '2020-01-01 10:11:12.123'"), Triple("timestamp(3) with time zone", "timestamp(9) with time zone", "TIMESTAMP '2020-01-01 10:11:12.123 +02:00'"),
        )
    }
}
