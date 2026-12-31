package org.ermaster2.sqlserver

import org.ermaster2.erm.DatabaseVersions
import org.ermaster2.erm.MigrationCases
import org.ermaster2.erm.MigrationCheck
import org.ermaster2.erm.MigrationSamples
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.parallel.ExecutionMode
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import java.sql.Connection
import java.sql.SQLException
import java.time.Duration
import java.util.Properties
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/** Creates the old schema in a real SQL Server, runs the migration, also the parts that are commented out, and compares with the new schema created from scratch. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SqlServerMigrationDatabaseTest {
    private val images = listOf("mcr.microsoft.com/mssql/server:2019-latest", "mcr.microsoft.com/mssql/server:2025-latest")
    private val containers = mutableListOf<GenericContainer<*>>()
    private val samples = MigrationSamples(Database.SQLSERVER, int = "int", identity = Identity.AUTOINCREMENT, generated = { "AS ($it) PERSISTED" })
    private val corpus by lazy { TestCorpus.filesFor(Database.SQLSERVER).map { TestCorpus.label(it) to TestCorpus.loadFor(it, Database.SQLSERVER) } }

    private fun table(vararg columns: Column, edit: (Table) -> Table = { it }) = Diagram(database = Database.SQLSERVER, tables = listOf(edit(Table("t", "t", Bounds(0, 0), columns = columns.toList()))))
    private fun column(name: String, type: String = "int") = Column(name, name, type)
    private val id = column("id").copy(notNull = true, primaryKey = true)

    /** What only SQL Server has. */
    private val ownPairs = listOf(
        // names in brackets
        table(column("n"), column("m")) { it.copy(rawConstraints = listOf("CONSTRAINT [my key] UNIQUE ([n])", "CONSTRAINT [c]]k] CHECK ([m] > 0)")) } to table(column("n").copy(name = "k"), column("m", "bigint")) { it.copy(rawConstraints = listOf("CONSTRAINT [my key] UNIQUE ([k])")) },
        // what leans on a column of another type or nullability: filter, included column, clustered index, default
        table(id, column("n").copy(default = ColumnDefault.Expression("5")), column("m")) { it.copy(indexes = listOf(Index("i", "ix", method = "clustered", columns = listOf(IndexColumn("n"))), Index("j", "jx", columns = listOf(IndexColumn("m")), where = "n > 0", includeColumnIds = listOf("n")))) } to
            table(id, column("n", "bigint").copy(default = ColumnDefault.Expression("5"), notNull = true), column("m")) { it.copy(indexes = listOf(Index("j", "jx", columns = listOf(IndexColumn("m")), where = "n > 1", includeColumnIds = listOf("n")))) },
        // a computed column joins the primary key, leaves it, and becomes an ordinary key
        table(column("n"), column("g").copy(rawConstraint = "AS (ISNULL(n * 2, 0)) PERSISTED")) to table(column("n"), column("g").copy(primaryKey = true, rawConstraint = "AS (ISNULL(n * 2, 0)) PERSISTED")),
        table(column("n"), column("g").copy(primaryKey = true, rawConstraint = "AS (ISNULL(n * 2, 0))")) to table(column("n"), column("g").copy(rawConstraint = "AS (ISNULL(n * 2, 0))")),
        table(column("n"), column("g", "").copy(primaryKey = true, rawConstraint = "AS (ISNULL(n * 2, 0)) PERSISTED")) to table(column("n"), column("g").copy(primaryKey = true)),
        // what the export leaves out of a computed column, and a name that is taken
        table(id, column("migration_tmp"), column("g", "").copy(default = ColumnDefault.Expression("5"), rawConstraint = "AS (id + 1)")) to table(id, column("migration_tmp"), column("g", "bigint")),
        // the server numbers a rowversion itself
        table(id, column("v", "rowversion")) to table(id, column("v", "bigint"), column("w", "rowversion").copy(notNull = true)),
        table(id, column("s", "varchar(10)").copy(collation = "Latin1_General_BIN")) to table(id, column("s", "varchar(20)").copy(collation = "Latin1_General_CI_AS", notNull = true, default = ColumnDefault.Literal("ä 漢"))),
    )

    private val ownRows = listOf(
        MigrationSamples.Rows("identity goes, the table is copied", table(id.copy(identity = Identity.AUTOINCREMENT), column("n"), column("v", "rowversion")) to table(id, column("n", "bigint"), column("v", "rowversion")), listOf("INSERT INTO t (n) VALUES (7), (8)"), "SELECT id, n FROM t ORDER BY id", listOf("1|7", "2|8")),
        MigrationSamples.Rows(
            "a computed column becomes ordinary and keeps its values",
            table(id, column("n"), column("g").copy(notNull = true, rawConstraint = "AS (ISNULL(n * 2, 0)) PERSISTED")) to table(id, column("n", "bigint"), column("g", "bigint").copy(notNull = true)),
            listOf("INSERT INTO t (id, n) VALUES (1, 7)"), "SELECT id, n, g FROM t", listOf("1|7|14"),
        ),
        MigrationSamples.Rows("another schema", table(id, column("n")) { it.copy(schema = "s1") } to table(id, column("n")) { it.copy(schema = "s2") }, listOf("INSERT INTO s1.t (id, n) VALUES (1, 7)"), "SELECT id, n FROM s2.t", listOf("1|7")),
        MigrationSamples.Rows("a default over a wider column", table(id, column("n").copy(default = ColumnDefault.Expression("5"))) to table(id, column("n", "bigint").copy(default = ColumnDefault.Expression("6"))), listOf("INSERT INTO t (id) VALUES (1)"), "SELECT id, n FROM t", listOf("1|5")),
    )

    @AfterAll
    fun stop() = containers.forEach { it.stop() }

    private fun start(image: String) = GenericContainer(image).withEnv("ACCEPT_EULA", "Y").withEnv("MSSQL_SA_PASSWORD", SqlServerDatabaseTest.PASSWORD).withEnv("MSSQL_PID", "Developer").withExposedPorts(1433)
        .waitingFor(Wait.forLogMessage(".*Recovery is complete.*\\s", 1).withStartupTimeout(Duration.ofMinutes(3)))
        .also { it.start(); containers += it }

    /** A new database with the name [name]; its changes need not reach the disk. */
    private fun <T> GenericContainer<*>.db(name: String, block: (Connection) -> T): T {
        val properties = Properties().apply { setProperty("user", "sa"); setProperty("password", SqlServerDatabaseTest.PASSWORD) }
        return com.microsoft.sqlserver.jdbc.SQLServerDriver().connect("jdbc:sqlserver://$host:${getMappedPort(1433)};encrypt=true;trustServerCertificate=true", properties).use { c ->
            c.execute("CREATE DATABASE $name; ALTER DATABASE $name SET RECOVERY SIMPLE; ALTER DATABASE $name SET DELAYED_DURABILITY = FORCED")
            c.execute("USE $name")
            block(c)
        }
    }

    /** Batch by batch, with every result of each, so that no error is lost. */
    private fun Connection.execute(sql: String) = SqlServerDatabaseTest.batches(sql).forEach { batch ->
        createStatement().use { st ->
            var result = st.execute(batch)
            while (result || st.updateCount != -1) result = st.moreResults
        }
    }

    private fun Connection.lines(sql: String): List<String> =
        createStatement().use { st -> st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add((1..rs.metaData.columnCount).joinToString("|") { rs.getString(it) ?: "null" }) } } }

    /** Empties the database, also after a script that has failed. */
    private fun clear(c: Connection) {
        c.execute("SET NOEXEC OFF")
        c.execute("IF @@TRANCOUNT > 0 ROLLBACK; SET XACT_ABORT OFF")
        c.execute(
            """
            DECLARE @sql nvarchar(max) = N'';
            SELECT @sql += N'ALTER TABLE ' + QUOTENAME(OBJECT_SCHEMA_NAME(parent_object_id)) + N'.' + QUOTENAME(OBJECT_NAME(parent_object_id)) + N' DROP CONSTRAINT ' + QUOTENAME(name) + N';' FROM sys.foreign_keys;
            SELECT @sql += N'DROP VIEW ' + QUOTENAME(SCHEMA_NAME(schema_id)) + N'.' + QUOTENAME(name) + N';' FROM sys.views;
            SELECT @sql += N'DROP TABLE ' + QUOTENAME(SCHEMA_NAME(schema_id)) + N'.' + QUOTENAME(name) + N';' FROM sys.tables;
            SELECT @sql += N'DROP SCHEMA ' + QUOTENAME(name) + N';' FROM sys.schemas WHERE schema_id BETWEEN 5 AND 16383;
            EXEC sp_executesql @sql;
            """.trimIndent(),
        )
    }

    private fun check(c: Connection) = MigrationCheck(
        create = { clear(c); c.execute(SqlServerDdlGenerator.generate(it)) },
        run = { c.execute(it) },
        catalog = { catalog(c) },
        generate = SqlServerMigration::generate,
        statement = Regex("^-- (ALTER |DROP |UPDATE |INSERT |EXEC |DECLARE |IF |SET |\t)"),
    )

    /** Tables, columns in their order, constraints and indexes by what they consist of, views, comments. */
    private fun catalog(c: Connection): List<String> {
        fun where(id: String) = "OBJECT_SCHEMA_NAME($id), OBJECT_NAME($id)"
        fun name(alias: String) = "CASE WHEN $alias.is_system_named = 1 THEN '?' ELSE $alias.name END"
        fun columns(filter: String, key: String = "i.key_ordinal") = "(SELECT STRING_AGG(CONCAT(COL_NAME(i.object_id, i.column_id), IIF(i.is_descending_key = 1, ' DESC', '')), ',') WITHIN GROUP (ORDER BY $key) FROM sys.index_columns i WHERE $filter)"
        fun side(side: String) = "(SELECT STRING_AGG(COL_NAME(f.${side}_object_id, f.${side}_column_id), ',') WITHIN GROUP (ORDER BY f.constraint_column_id) FROM sys.foreign_key_columns f WHERE f.constraint_object_id = k.object_id)"
        return listOf(
            "SELECT 'table', ${where("object_id")} FROM sys.tables",
            "SELECT 'schema', name FROM sys.schemas WHERE schema_id BETWEEN 5 AND 16383",
            "SELECT 'column', ${where("c.object_id")}, ROW_NUMBER() OVER (PARTITION BY c.object_id ORDER BY c.column_id), c.name, TYPE_NAME(c.user_type_id), c.max_length, c.precision, c.scale, c.is_nullable, c.collation_name, c.is_identity, " +
                "d.definition, d.is_system_named FROM sys.columns c JOIN sys.tables t ON t.object_id = c.object_id LEFT JOIN sys.default_constraints d ON d.object_id = c.default_object_id",
            "SELECT k.type, ${where("k.parent_object_id")}, ${name("k")}, x.type_desc, ${columns("i.object_id = k.parent_object_id AND i.index_id = k.unique_index_id")} FROM sys.key_constraints k JOIN sys.indexes x ON x.object_id = k.parent_object_id AND x.index_id = k.unique_index_id",
            "SELECT 'fk', ${where("k.parent_object_id")}, ${name("k")}, ${side("parent")}, ${where("k.referenced_object_id")}, ${side("referenced")}, k.delete_referential_action_desc, k.update_referential_action_desc, k.is_not_trusted FROM sys.foreign_keys k",
            "SELECT 'check', ${where("k.parent_object_id")}, ${name("k")}, k.definition, k.is_not_trusted FROM sys.check_constraints k",
            "SELECT 'index', ${where("x.object_id")}, x.name, x.type_desc, x.is_unique, x.filter_definition, x.fill_factor, ${columns("i.object_id = x.object_id AND i.index_id = x.index_id AND i.is_included_column = 0")}, " +
                "${columns("i.object_id = x.object_id AND i.index_id = x.index_id AND i.is_included_column = 1", "COL_NAME(i.object_id, i.column_id)")} FROM sys.indexes x JOIN sys.tables t ON t.object_id = x.object_id WHERE x.index_id > 0 AND x.is_primary_key = 0 AND x.is_unique_constraint = 0",
            "SELECT 'view', ${where("v.object_id")}, m.definition, (SELECT STRING_AGG(CONCAT(c.name, ' ', TYPE_NAME(c.user_type_id)), ',') WITHIN GROUP (ORDER BY c.column_id) FROM sys.columns c WHERE c.object_id = v.object_id) FROM sys.views v JOIN sys.sql_modules m ON m.object_id = v.object_id",
            "SELECT 'comment', e.class, ${where("e.major_id")}, CASE WHEN e.minor_id = 0 THEN '' WHEN e.class = 1 THEN COL_NAME(e.major_id, e.minor_id) ELSE (SELECT x.name FROM sys.indexes x WHERE x.object_id = e.major_id AND x.index_id = e.minor_id) END, CAST(e.value AS nvarchar(max)) " +
                "FROM sys.extended_properties e WHERE e.class IN (1, 7)",
        ).flatMap { c.lines(it) }.sorted()
    }

    @TestFactory
    fun `a migrated database is like a new one`(): List<DynamicContainer> = DatabaseVersions.of(images).map { image ->
        val server by lazy { start(image) }
        val databases = AtomicInteger()
        fun test(name: String, body: (Connection) -> Unit) = DynamicTest.dynamicTest(name) { retryDeadlock { server.db("m${databases.incrementAndGet()}", body) } }
        // each in a database of its own
        DynamicContainer.dynamicContainer { container ->
            container.displayName(image).childExecutionMode(ExecutionMode.CONCURRENT).children(
                listOf(
                    test("every kind of change") { c ->
                        check(c).check(samples.before, samples.after)
                        check(c).check(samples.after, samples.before)
                    },
                    test("single changes") { check(it).pairs(samples) },
                    test("changes of its own") { c ->
                        ownPairs.forEach { (from, to) ->
                            check(c).check(from, to)
                            check(c).check(to, from)
                        }
                    },
                    test("rows survive") { c -> (samples.rows + ownRows).forEach { check(c).rows(it) { sql -> c.lines(sql) } } },
                    test("the numbers go on") { numbersGoOn(it) },
                    test("an error leaves everything as it was") { errorsRollBack(it) },
                    test("what the model does not know exactly") { looseEnds(it) },
                    test("types that can change into each other") { conversions(it, image) },
                    test("a check of own SQL stays") { c ->
                        c.execute(SqlServerDdlGenerator.generate(samples.ownCheck.first))
                        c.execute(SqlServerMigration.generate(samples.ownCheck.first, samples.ownCheck.second))
                        assertEquals(listOf("own"), c.lines("SELECT name FROM sys.check_constraints"))
                    },
                    DynamicTest.dynamicTest("random changes of the corpus") { random(image, server) },
                ),
            )
        }
    }

    private fun numbersGoOn(c: Connection) {
        val (from, to) = samples.pairs.getValue("identity comes")
        c.execute(SqlServerDdlGenerator.generate(from))
        c.execute("INSERT INTO t (id, n) VALUES (0, 1), (7, 2)")
        c.execute(SqlServerMigration.generate(from, to))
        c.execute("INSERT INTO t (n) VALUES (3)")
        assertEquals(listOf("0|1", "7|2", "8|3"), c.lines("SELECT id, n FROM t ORDER BY id"))
    }

    private fun conversions(c: Connection, image: String) {
        val types = SqlServerDialect.config.let { d ->
            d.types.builtIn.filter { d.typeSystem.minimumVersion(it)?.let { v -> v <= image.substringAfterLast(':').take(4) } ?: true } + listOf("varchar(max)", "nvarchar(max)", "varbinary(max)")
        }.map { if (it == "vector") "vector(3)" else if (it.endsWith("char") || it.endsWith("binary")) "$it(9)" else it }
        // a rowversion can only be created anew, also to become NOT NULL; the server fills it itself
        val wrong = types.flatMap { from ->
            types.mapNotNull { to ->
                c.execute("DROP TABLE IF EXISTS zz; CREATE TABLE zz (k int, c $from NULL)")
                val works = try { c.execute("ALTER TABLE zz ALTER COLUMN c $to NOT NULL"); true } catch (_: SQLException) { false }
                "$from → $to: $works".takeIf { (from != "rowversion" || to != from) && works != SqlServerTypes.converts(from, to) }
            }
        }
        assertEquals(emptyList(), wrong)
    }

    /** Also with batches after the failed one, with own SQL that ends batches itself, and with `sp_rename`, whose errors are none for the server. */
    private fun errorsRollBack(c: Connection) {
        val (from, valid) = samples.pairs.getValue("a new column in front")
        fun own(sql: String) = valid.copy(sqlBlocks = listOf(SqlBlock("s", "own", SqlPosition.BEFORE_VIEWS, sql)))
        val renamed = from.copy(tables = from.tables.map { t -> t.copy(columns = t.columns.map { it.copy(name = "renamed") }, view = t.view?.copy(sql = "SELECT renamed FROM t"), checkConstraints = emptyList()) })
        for ((name, before, to) in listOf(
            Triple("batches", "", own("CREATE TABLE extra (a int);\nGO\nALTER TABLE nothing ADD a int;\nGO -- next\nCREATE TABLE later (a int);")),
            Triple("a rename at the end of its batch", "ALTER TABLE t ADD CONSTRAINT in_the_way CHECK (amount > 1);", renamed),
            Triple("a rename and more", "ALTER TABLE t ADD twice AS amount * 2;", renamed.copy(tables = renamed.tables.map { t -> if (t.isView) t else t.copy(columns = t.columns + column("more")) })),
        )) {
            clear(c)
            c.execute(SqlServerDdlGenerator.generate(from))
            if (before.isNotEmpty()) c.execute(before)
            val old = catalog(c)
            // sqlcmd goes on after an error
            val errors = SqlServerDatabaseTest.batches(SqlServerMigration.generate(from, to)).mapNotNull { batch ->
                try { c.execute(batch); null } catch (e: SQLException) { e.message }
            }
            // with NOEXEC the server still compiles: what builds on the failed statement may be reported as well
            assertTrue(errors.isNotEmpty(), name)
            assertEquals(old, catalog(c), name)
        }
    }

    /** What the model does not know exactly, or knows only as free text. */
    private fun looseEnds(c: Connection) {
        fun migrate(from: Diagram, to: Diagram, database: String = SqlServerDdlGenerator.generate(from)): String {
            clear(c)
            c.execute(database)
            return SqlServerMigration.generate(from, to).also { c.execute(it) }
        }
        val (a, b) = column("a").copy(notNull = true, primaryKey = true) to column("b").copy(notNull = true, primaryKey = true)
        migrate(table(a, b), table(a.copy(type = "bigint"), b), "CREATE TABLE t (a int NOT NULL, b int NOT NULL, PRIMARY KEY (b, a))")

        val masked = column("s", "varchar(10)").copy(rawConstraint = "MASKED WITH (FUNCTION = 'default()')")
        migrate(table(id, masked, column("n").copy(rawConstraint = "SPARSE")), table(id, masked.copy(type = "varchar(20)"), column("n", "bigint").copy(rawConstraint = "SPARSE")))
        assertEquals(listOf("s"), c.lines("SELECT name FROM sys.masked_columns WHERE is_masked = 1"))
        assertEquals(listOf("n"), c.lines("SELECT name FROM sys.columns WHERE is_sparse = 1"))

        val email = SqlBlock("s", "type", SqlPosition.BEFORE_TABLES, "IF TYPE_ID('Email') IS NULL CREATE TYPE Email FROM nvarchar(100);")
        val script = migrate(table(id, column("s", "Email")).copy(sqlBlocks = listOf(email)), table(id, column("s", "nvarchar(200)")).copy(sqlBlocks = listOf(email)))
        assertTrue("-- ALTER TABLE t ALTER COLUMN s nvarchar(200) NULL;" in script && "DROP COLUMN" !in script, script)
        c.execute("DROP TABLE t; DROP TYPE Email")

        // the table the first migration left behind is not in the way of the next one
        val numbered = table(id.copy(identity = Identity.AUTOINCREMENT), column("n").copy(rawConstraint = "CONSTRAINT nn  NOT NULL"))
        migrate(numbered, table(id, column("n").copy(rawConstraint = "CONSTRAINT nn  NOT NULL")))
        c.execute(SqlServerMigration.generate(table(id, column("n").copy(rawConstraint = "CONSTRAINT nn  NOT NULL")), numbered))
        assertEquals(listOf("2"), c.lines("SELECT COUNT(*) FROM sys.tables WHERE name LIKE 'migration_old%'"))

        // names that change places, in another case as well
        migrate(table(id, column("x"), column("y")), table(id, column("x").copy(name = "Y"), column("y").copy(name = "X")))
        assertEquals(listOf("id", "Y", "X"), c.lines("SELECT name FROM sys.columns WHERE object_id = OBJECT_ID('t') ORDER BY column_id"))

        // a string is no end of a batch
        val text = SqlBlock("s", "own", SqlPosition.AT_END, "INSERT INTO t (id, s) VALUES (1, 'a\nGO\nb');")
        assertFalse(SqlServerMigration.generate(table(id), table(id, column("s", "varchar(20)")).copy(sqlBlocks = listOf(text))).contains("GO\nIF @@ERROR <> 0 AND @@TRANCOUNT > 0 ROLLBACK TRANSACTION;\nIF @@TRANCOUNT = 0 SET NOEXEC ON;\nGO\nb"))
    }

    private fun random(image: String, server: GenericContainer<*>) {
        val checked = AtomicInteger()
        val failures = ConcurrentLinkedQueue<String>()
        val left = ConcurrentLinkedQueue(corpus.flatMap { (name, model) -> (1..MigrationCheck.SEEDS + MigrationCheck.SEEDS / 3).map { Triple(name, model, it) } })
        (1..4).map { n ->
            thread {
                server.db("random_$n") { c ->
                    while (true) {
                        val (label, model, seed) = left.poll() ?: break
                        try {
                            retryDeadlock {
                                if (seed > MigrationCheck.SEEDS) check(c).chain(samples, model, seed)
                                else check(c).random(samples, label, if (seed % 2 == 0) MigrationCases.withAppIds(model) else model, seed).let { (n, failed) -> checked.addAndGet(n); failures += failed }
                            }
                        } catch (e: Throwable) {
                            failures += "$label, seed $seed, there: ${e.message ?: e.stackTraceToString()}"
                        }
                    }
                }
            }
        }.forEach { it.join() }
        println("$image: $checked migrations of the corpus checked, ${failures.size} failed")
        if (failures.isNotEmpty()) fail(failures.joinToString("\n\n").take(200_000))
        assertTrue(checked.get() > 100, "$checked")
    }
}
