package org.ermaster2.sqlserver

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.dbimport.SqlServerImporter
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.erm.DatabaseVersions
import org.ermaster2.erm.DefaultSchemaModel
import org.ermaster2.erm.KeyOrder
import org.ermaster2.erm.OwnSqlScripts
import org.ermaster2.erm.SchemaQuery
import org.ermaster2.erm.StoredModel
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Bounds
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import org.ermaster2.model.ViewDefinition
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicNode
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.parallel.ExecutionMode
import org.testcontainers.DockerClientFactory
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.SQLException
import java.time.Duration
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.name
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Runs the generated DDL in SQL Server (Docker), in the newest supported version ([DatabaseVersions]: also the oldest one), and checks what SQL
 * Server stores in its catalog; reads it back with the SQL Server import; tries the reserved words, type and name rules
 * of `sqlserver.json` against the server. Without Docker the test fails.
 *
 * Every test works in a database of its own as the login `dev`, owner of that database (not as `sa`). The versions run
 * at the same time, the tests on each server one after the other; the corpus runs on the newest version, several
 * models at a time.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SqlServerDatabaseTest {

    /** Oldest supported version and the newest one. */
    private val images = listOf("mcr.microsoft.com/mssql/server:2019-latest", "mcr.microsoft.com/mssql/server:2025-latest")

    private val config = SqlServerDialect.config
    private val containers = CopyOnWriteArrayList<GenericContainer<*>>()

    /** Words each server refuses as plain names. */
    private val refused = ConcurrentHashMap<String, Set<String>>()

    @AfterAll
    fun stop() = containers.forEach { it.stop() }

    private inner class Server(val container: GenericContainer<*>, val image: String) {
        private val databases = AtomicInteger()
        val corpusSlots = Semaphore(CORPUS_PARALLEL)
        val version: Int = image.substringAfterLast(':').substringBefore('-').toInt()
        val outDir: Path = Path.of("build/test-output/sql/sqlserver-$version")

        fun connect(user: String, password: String, database: String = "master"): Connection {
            val properties = Properties().apply { setProperty("user", user); setProperty("password", password) }
            val url = "jdbc:sqlserver://${container.host}:${container.getMappedPort(1433)};databaseName=$database;encrypt=true;trustServerCertificate=true"
            return com.microsoft.sqlserver.jdbc.SQLServerDriver().connect(url, properties)
        }

        fun sa(): Connection = connect("sa", PASSWORD)

        init {
            // the log says ready before the system databases are recovered: try for a while
            var tries = 0
            while (true) {
                try {
                    sa().use { it.run("IF SUSER_ID('dev') IS NULL CREATE LOGIN dev WITH PASSWORD = '$PASSWORD', CHECK_POLICY = OFF") }
                    break
                } catch (e: SQLException) {
                    if (++tries > 60) throw e
                    Thread.sleep(1000)
                }
            }
        }

        /** A new database owned by `dev` (as a member of `db_owner`), so that the tests do not see each other's tables. */
        fun database(name: String): String {
            sa().use { c ->
                c.run("IF DB_ID('$name') IS NOT NULL BEGIN ALTER DATABASE $name SET SINGLE_USER WITH ROLLBACK IMMEDIATE; DROP DATABASE $name; END")
                c.run("CREATE DATABASE $name")
                c.run("USE $name; CREATE USER dev FOR LOGIN dev; ALTER ROLE db_owner ADD MEMBER dev;")
            }
            return name
        }

        /** Runs [block] as `dev` in a new database; after a deadlock again ([retryDeadlock]), with the database created anew. */
        fun <T> asDev(name: String = "d${databases.incrementAndGet()}", block: (Connection) -> T): T =
            retryDeadlock { connect("dev", PASSWORD, database(name)).use(block) }
    }

    /** Runs [sql] and every result it gives, so that an error in a later statement of a batch is not lost. */
    private fun Connection.run(sql: String) = createStatement().use { st ->
        var result = st.execute(sql)
        while (result || st.updateCount != -1) result = st.moreResults
    }

    private fun Connection.lines(sql: String): List<String> = createStatement().use { st ->
        st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add((1..rs.metaData.columnCount).joinToString(" ") { "${rs.getString(it)}" }) } }
    }

    /** Runs a script batch by batch, as sqlcmd and SSMS do (split at `GO` lines). */
    private fun Connection.script(sql: String, file: Path) {
        Files.createDirectories(file.parent)
        Files.writeString(file, sql)
        batches(sql).forEach { batch ->
            try {
                run(batch)
            } catch (e: SQLException) {
                throw AssertionError("${e.message}\n$batch", e)
            }
        }
    }

    /** Whether the server refuses the single statement [sql]; being the victim of a deadlock is no refusal. */
    private fun Connection.refuses(sql: String): Boolean = try {
        retryDeadlock { run(sql) }; false
    } catch (e: SQLException) {
        if (e.isDeadlock()) throw e
        true
    }

    @TestFactory
    fun `SQL Server runs the DDL and stores what the model says`(): List<DynamicNode> {
        check(DockerClientFactory.instance().isDockerAvailable) { "Docker is not available" }
        check(DockerClientFactory.instance().info.osType == "linux") { "Docker runs no Linux containers" }
        val files = TestCorpus.filesFor(Database.SQLSERVER)
        val perVersion: List<DynamicNode> = DatabaseVersions.of(images).map { image ->
            val server by lazy {
                val container = GenericContainer(image)
                    .withEnv("ACCEPT_EULA", "Y")
                    .withEnv("MSSQL_SA_PASSWORD", PASSWORD)
                    .withEnv("MSSQL_PID", "Developer")
                    .withExposedPorts(1433)
                    .waitingFor(Wait.forLogMessage(".*SQL Server is now ready for client connections.*\\s", 1).withStartupTimeout(Duration.ofMinutes(3)))
                container.start()
                containers += container
                Server(container, image)
            }
            DynamicContainer.dynamicContainer { c ->
                c.displayName(image).childExecutionMode(ExecutionMode.SAME_THREAD).children(
                    listOf(
                        DynamicTest.dynamicTest("start over after a deadlock") { startOver(server) },
                        DynamicTest.dynamicTest("sample model") { sample(server) },
                        DynamicTest.dynamicTest("Japanese names without quotes") { japaneseNames(server) },
                        DynamicTest.dynamicTest("default schema of the diagram") { defaultSchema(server) },
                        DynamicTest.dynamicTest("order of the primary key") { keyOrder(server) },
                        DynamicTest.dynamicTest("computed columns") { computedColumns(server) },
                        DynamicTest.dynamicTest("query of the website by an account that only reads") { queryByReader(server) },
                        DynamicTest.dynamicTest("own SQL") { ownSql(server) },
                        DynamicTest.dynamicTest("own SQL of imported scripts") { importedOwnSql(server) },
                        DynamicTest.dynamicTest("reserved words") { reservedWords(server) },
                        DynamicTest.dynamicTest("type rules") { typeRules(server) },
                        DynamicTest.dynamicTest("names and indexes") { names(server) },
                        DynamicTest.dynamicTest("keys and foreign keys") { keys(server) },
                        DynamicContainer.dynamicContainer { corpus ->
                            corpus.displayName("test corpus").childExecutionMode(ExecutionMode.CONCURRENT)
                                .children(files.takeIf { image == images.last() }.orEmpty().map { file -> DynamicTest.dynamicTest(TestCorpus.label(file)) { corpusModel(server, file) } })
                        },
                    ),
                )
            }
        }
        val versions = DynamicContainer.dynamicContainer { c -> c.displayName("versions").childExecutionMode(ExecutionMode.CONCURRENT).children(perVersion) }
        val union = DynamicTest.dynamicTest("reserved words of the configuration are those of the servers together") {
            assertEquals(config.identifiers.reserved.toSortedSet(), refused.values.flatten().toSortedSet())
        }
        return listOfNotNull(versions, union.takeIf { DatabaseVersions.all })
    }

    /** A pretended deadlock: the second attempt finds nothing of the first one. */
    private fun startOver(server: Server) {
        var attempts = 0
        server.asDev { c ->
            c.run("CREATE TABLE once (x int)")
            if (++attempts == 1) throw SQLException("pretended deadlock", "40001", 1205)
        }
        assertEquals(2, attempts)
    }

    // ------------------------------------------------------------ Sample model

    private fun sample(server: Server) {
        assertEquals(emptyList(), ModelCheck.check(SqlServerSamples.diagram).filter { it.isError }.map { it.message })
        val sql = SqlServerDdlGenerator.generate(SqlServerSamples.diagram, DdlOptions(dropTables = true))
        server.asDev("shop") { c ->
            // the drop section makes the script repeatable, also on an empty database
            c.script(sql, server.outDir.resolve("features.sql"))
            c.script(sql, server.outDir.resolve("features.sql"))

            // the import reads back what the model says; SQL Server writes the check its own way
            val back = SqlServerImporter.import(c)
            assertEquals(emptyList(), back.warnings)
            assertEquals(Database.SQLSERVER, back.diagram.database)
            val stored = SqlServerSamples.diagram.copy(
                tables = SqlServerSamples.diagram.tables.map { t ->
                    if (t.id != "t1") t
                    else t.copy(checkConstraints = listOf(CheckConstraint("k1", "customer_status_known", "status='gone' OR status='active' OR status='new'")))
                },
            )
            storedModel.assertKeeps(stored, back.diagram)
            query(server, c, back.diagram, "features")

            assertEquals(
                listOf("active_customer V", "customer U", "purchase U", "tag U"),
                c.lines("SELECT name, type FROM sys.objects WHERE schema_id = SCHEMA_ID('shop') AND type IN ('U', 'V') ORDER BY 1").map { it.trim() },
            )
            assertEquals(
                listOf(
                    "id bigint 8 0 0 1 null", "email nvarchar 400 0 0 0 null", "created datetime2 8 7 1 0 (getdate())", "status varchar 10 0 1 0 ('new')",
                    "Order int 4 0 1 0 null", "value decimal 9 2 1 0 null", "active bit 1 0 0 0 ((1))", "profile nvarchar -1 0 1 0 null",
                    "uid uniqueidentifier 16 0 0 0 (newid())", "nick nvarchar 60 0 1 0 (N'Kunde ä')", "born date 3 0 1 0 null", "photo varbinary -1 0 1 0 null",
                ),
                c.lines(
                    """
                    SELECT c.name, t.name, c.max_length, c.scale, CAST(c.is_nullable AS int), CAST(c.is_identity AS int), d.definition
                    FROM sys.columns c JOIN sys.types t ON t.user_type_id = c.user_type_id LEFT JOIN sys.default_constraints d ON d.object_id = c.default_object_id
                    WHERE c.object_id = OBJECT_ID('shop.customer') ORDER BY c.column_id
                    """.trimIndent(),
                ),
            )
            // the primary key of purchase is nonclustered: purchase has a clustered index of its own
            assertEquals(
                listOf(
                    "customer customer_email_uq NONCLUSTERED", "customer customer_nick NONCLUSTERED", "customer customer_pk CLUSTERED",
                    "customer customer_status NONCLUSTERED", "purchase PK NONCLUSTERED", "purchase purchase_customer_amount NONCLUSTERED",
                    "purchase purchase_paid CLUSTERED", "tag PK CLUSTERED",
                ),
                c.lines(
                    """
                    SELECT OBJECT_NAME(object_id), CASE WHEN name LIKE 'PK[_][_]%' THEN 'PK' ELSE name END, type_desc FROM sys.indexes
                    WHERE OBJECT_SCHEMA_NAME(object_id) = 'shop' AND type > 0 ORDER BY 1, 2
                    """.trimIndent(),
                ),
            )
            assertEquals(
                listOf("purchase_customer CASCADE NO_ACTION", "purchase_tag SET_NULL CASCADE"),
                c.lines("SELECT name, delete_referential_action_desc, update_referential_action_desc FROM sys.foreign_keys WHERE is_system_named = 0 ORDER BY 1"),
            )
            // the unique constraint over a column that may be NULL admits one NULL; the filtered unique index several
            c.run("INSERT INTO shop.customer (email, nick) VALUES (N'a@x', NULL), (N'b@x', NULL)")
            assertEquals(listOf("2"), c.lines("SELECT COUNT(*) FROM shop.customer WHERE nick IS NULL"))
        }
        // a script as SSMS writes it runs, and the SQL file import reads from it what the catalog import reads
        server.asDev("ssms") { c ->
            val dump = javaClass.getResource("/ssms-script.sql")!!.readText()
            c.script(dump, server.outDir.resolve("ssms.sql"))
            val fromFile = DdlImporter.import(dump, Database.SQLSERVER)
            assertEquals(emptyList(), fromFile.warnings)
            storedModel.assertKeeps(SqlServerImporter.import(c).diagram, fromFile.diagram)
            query(server, c, fromFile.diagram, "ssms")
        }
        // indexes inside CREATE TABLE
        server.asDev { c ->
            val script = "CREATE TABLE dbo.t (INDEX ix_ab UNIQUE NONCLUSTERED (a DESC, b) INCLUDE (d) WHERE a > 0 WITH (FILLFACTOR = 90), a int INDEX ix_a, b int NOT NULL INDEX ix_b CLUSTERED, d int)"
            c.run(script)
            val fromFile = DdlImporter.import(script, Database.SQLSERVER)
            assertEquals(emptyList(), fromFile.warnings)
            assertEquals(listOf("ix_a", "ix_ab", "ix_b"), fromFile.diagram.tables.single().indexes.map { it.name }.sorted())
            storedModel.assertKeeps(SqlServerImporter.import(c).diagram, fromFile.diagram)
            query(server, c, fromFile.diagram, "inline-indexes")
        }
    }

    /** The query of the website reads what the import from the database reads ([expected]), with line breaks as LF. */
    private fun query(server: Server, c: Connection, expected: Diagram, name: String) =
        SchemaQuery.assertReads(c, storedModel, expected.withLf(), server.outDir.resolve("query").resolve("$name.sql"))

    private fun Diagram.withLf(): Diagram {
        fun String.lf() = replace("\r\n", "\n")
        return copy(tables = tables.map { t ->
            t.copy(comment = t.comment.lf(), columns = t.columns.map { it.copy(comment = it.comment.lf()) }, indexes = t.indexes.map { it.copy(comment = it.comment.lf()) })
        })
    }

    /** An account that may only read data gets every column, and the import says that definitions are missing. */
    private fun queryByReader(server: Server) {
        server.sa().use { it.run("IF SUSER_ID('reader') IS NULL CREATE LOGIN reader WITH PASSWORD = '$PASSWORD', CHECK_POLICY = OFF") }
        server.asDev("readable") { c ->
            c.run("CREATE TYPE dbo.code FROM varchar(10)")
            c.run("CREATE TABLE item (id int PRIMARY KEY, c dbo.code NOT NULL, d int DEFAULT 1)")
            c.run("CREATE VIEW item_view AS SELECT id FROM item")
            server.sa().use { it.run("USE readable; CREATE USER reader FOR LOGIN reader; ALTER ROLE db_datareader ADD MEMBER reader;") }
            server.connect("reader", PASSWORD, "readable").use { reader ->
                val back = SchemaQuery.import(reader, Database.SQLSERVER, server.outDir.resolve("query").resolve("reader.sql"))
                assertEquals(listOf("id", "c", "d"), back.diagram.tables.single().columns.map { it.name })
                assertEquals(listOf(Txt.ddlImporter.queryHidden(names = "VIEW DEFINITION, [dbo].[item_view]")), back.warnings)
            }
        }
    }

    /** In every spelling SQL Server takes: a script, its export, the import from the database and that one's export say the same. */
    private fun computedColumns(server: Server) {
        val written = DdlImporter.import(COMPUTED, Database.SQLSERVER)
        assertEquals(emptyList(), written.warnings)
        assertEquals(emptyList(), ModelCheck.check(written.diagram).filter { it.isError }.map { it.message })
        val definitions = "SELECT name, definition, CAST(is_persisted AS int), CAST(is_nullable AS int) FROM sys.computed_columns ORDER BY OBJECT_NAME(object_id), column_id"
        fun Connection.values() = lines("SELECT total, label, state FROM item")
        val insert = "INSERT INTO item (id, a, b) VALUES (1, 6, 7)"
        val expected = server.asDev { c -> c.script(COMPUTED, server.outDir.resolve("computed-written.sql")); c.run(insert); c.lines(definitions) to c.values() }
        assertEquals(listOf("42 AW1 New"), expected.second)
        val read = server.asDev { c ->
            c.script(SqlServerDdlGenerator.generate(written.diagram), server.outDir.resolve("computed.sql"))
            c.run(insert)
            assertEquals(expected, c.lines(definitions) to c.values())
            SqlServerImporter.import(c).also { query(server, c, it.diagram, "computed") }
        }
        assertEquals(emptyList(), read.warnings)
        assertEquals(listOf("int", "varchar(12)"), read.diagram.tables.single { it.name == "item" }.columns.filter { it.name in listOf("total", "label") }.map { it.type })
        server.asDev { c ->
            c.script(SqlServerDdlGenerator.generate(read.diagram), server.outDir.resolve("computed-read.sql"))
            c.run(insert)
            assertEquals(expected, c.lines(definitions) to c.values())
        }
    }

    /** Functions, triggers and types stand in batches of their own. */
    private fun ownSql(server: Server) {
        val d = Diagram(
            database = Database.SQLSERVER,
            tables = listOf(
                Table("t", "ticket", Bounds(0, 0), columns = listOf(Column("c1", "id", "int", notNull = true, primaryKey = true), Column("c2", "state", "ticket_state"))),
                Table("v", "answer", Bounds(0, 0), view = ViewDefinition("SELECT dbo.twice(id) AS n, state FROM ticket")),
            ),
            sqlBlocks = listOf(
                SqlBlock("s1", "ticket_state", SqlPosition.BEFORE_TABLES, "CREATE TYPE ticket_state FROM varchar(10)"),
                SqlBlock("s2", "twice", SqlPosition.BEFORE_VIEWS, "CREATE FUNCTION dbo.twice(@n int) RETURNS int AS\nBEGIN\n  DECLARE @r int = 2 * @n;\n  RETURN @r;\nEND"),
                SqlBlock("s3", "new", SqlPosition.AT_END, "CREATE TRIGGER ticket_new ON ticket AFTER INSERT AS\nUPDATE ticket SET state = 'new' WHERE id IN (SELECT id FROM inserted);"),
                SqlBlock("s4", "first ticket", SqlPosition.AT_END, "INSERT INTO ticket (id) VALUES (21)"),
            ),
        )
        assertEquals(emptyList(), ModelCheck.check(d).map { it.message })
        server.asDev { c ->
            c.script(SqlServerDdlGenerator.generate(d), server.outDir.resolve("own-sql.sql"))
            assertEquals(listOf("42 new"), c.lines("SELECT n, state FROM answer"))
        }
    }

    private fun importedOwnSql(server: Server) = OwnSqlScripts.models(Database.SQLSERVER).forEach { (file, model) ->
        // types that pubs makes with sp_addtype, which the import does not take over
        val types = if (file != "pubs.sql") emptyList() else listOf("id" to "varchar(11)", "tid" to "varchar(6)", "empid" to "char(9)")
            .map { (name, type) -> SqlBlock("type_$name", name, SqlPosition.BEFORE_TABLES, "CREATE TYPE $name FROM $type NOT NULL") }
        // needs a full-text index, which the import does not take over (and the container cannot create)
        val fullText = model.sqlBlocks.filter { "FREETEXTTABLE" in it.sql }
        assertEquals(if (file == "adventureworks.sql") listOf("uspSearchCandidateResumes") else emptyList(), fullText.map { it.name.substringAfter('.') }, file)
        val d = model.copy(sqlBlocks = types + model.sqlBlocks - fullText)
        val sql = SqlServerDdlGenerator.generate(d)
        OwnSqlScripts.assertKeeps(d, sql)
        // the import does not take over XML schemas either
        val schemas = Regex("""(?ims)^(?:CREATE|ALTER) XML SCHEMA COLLECTION \[(\w+)].*?(?=^GO\b)""").findAll(TestCorpus.scripts(Database.SQLSERVER).firstOrNull { it.fileName.toString() == file }?.let(Files::readString).orEmpty()).toList()
        assertEquals(file == "adventureworks.sql", schemas.isNotEmpty(), file)
        server.asDev { c ->
            schemas.map { it.groupValues[1] }.distinct().forEach { c.run("CREATE SCHEMA $it AUTHORIZATION dbo") }
            schemas.forEach { c.run(it.value) }
            c.script(sql, server.outDir.resolve("own-sql-$file"))
            val created = c.lines("SELECT name FROM sys.objects WHERE type IN ('SO', 'FN', 'IF', 'TF', 'P', 'TR') AND is_ms_shipped = 0 UNION ALL SELECT name FROM sys.types WHERE is_user_defined = 1 UNION ALL SELECT name FROM sys.triggers WHERE parent_class = 0")
            assertEquals(d.sqlBlocks.map { it.name.substringBefore(" (").substringAfter('.') }.filter { it != "Rechte" }.sorted(), created.sorted(), file)
            // the query of the website: the tables as the import from the database reads them, with the types and sequences they use
            val fromQuery = SchemaQuery.import(c, Database.SQLSERVER, server.outDir.resolve("query").resolve("own-sql-$file")).diagram

            // it names the schema of a type, the import does not
            fun Diagram.plainTypes() = copy(tables = tables.map { t -> t.copy(columns = t.columns.map { it.copy(type = it.type.substringAfter("dbo.").lowercase()) }) })
            storedModel.assertKeeps(SqlServerImporter.import(c).diagram.withLf().plainTypes(), fromQuery.plainTypes())
            val used = c.lines("SELECT name FROM sys.sequences UNION ALL SELECT name FROM sys.types WHERE is_user_defined = 1 AND is_table_type = 0")
            assertEquals(used.sorted(), fromQuery.sqlBlocks.map { it.name.substringAfter('.') }.sorted(), file)
        }
    }

    /** The connection works in `dbo`, where nothing may land. */
    private fun defaultSchema(server: Server) {
        val model = DefaultSchemaModel(Database.SQLSERVER, "int", "varchar(200)")
        val sql = SqlServerDdlGenerator.generate(model.diagram, DdlOptions(dropTables = true))
        server.asDev { c ->
            c.script(sql, server.outDir.resolve("default-schema.sql"))
            c.script(sql, server.outDir.resolve("default-schema.sql"))
            val back = SqlServerImporter.import(c)
            assertEquals(emptyList(), back.warnings)
            model.check(back.diagram)
            storedModel.assertKeeps(model.diagram, back.diagram)
            model.check(DdlImporter.import(sql, Database.SQLSERVER).diagram)
        }
    }

    private fun japaneseNames(server: Server) {
        val diagram = japaneseNames(Database.SQLSERVER, "int", "nvarchar(50)")
        assertEquals(emptyList(), ModelCheck.check(diagram).filter { it.isError }.map { it.message })
        val sql = SqlServerDdlGenerator.generate(diagram, DdlOptions(dropTables = true))
        assertTrue("CREATE TABLE 顧客\n" in sql && '"' !in sql, sql)
        server.asDev("nihon") { c ->
            c.script(sql, server.outDir.resolve("japanese.sql"))
            c.script(sql, server.outDir.resolve("japanese.sql"))
            val back = SqlServerImporter.import(c)
            assertEquals(emptyList(), back.warnings)
            storedModel.assertKeeps(diagram, back.diagram)
            query(server, c, back.diagram, "japanese")
            val fromFile = DdlImporter.import(sql, Database.SQLSERVER)
            assertEquals(emptyList(), fromFile.warnings)
            storedModel.assertKeeps(diagram, fromFile.diagram)
        }
    }

    private val storedModel = run {
        fun sql(text: String) = text.lowercase().replace(Regex("""[\s"\[\]]"""), "")
        StoredModel(
            "SQL Server",
            tableName = { listOfNotNull(it.schema, it.name).joinToString(".").lowercase() },
            // only the database knows the type of a computed column
            type = { if (config.isComputed(it)) "" else SqlServerImporter.typeOf(it.type) },
            sql = ::sql,
            check = ::check,
            default = { d ->
                when (d) {
                    is ColumnDefault.Literal -> "'${d.value}'"
                    is ColumnDefault.Expression -> sql(d.sql).removeSurrounding("(", ")")
                }
            },
            collation = true,
            rawConstraint = null,
            indexMethod = { it ?: config.indexMethods.default },
            include = true,
            // SQL Server writes numbers in parentheses: (30)
            where = ::check,
            indexOptions = ::sql,
        )
    }

    /**
     * A check expression in one spelling: SQL Server stores `x BETWEEN a AND b` as `x>=a AND x<=b`, `x IN (a, b)` as
     * `x=b OR x=a`, numbers in parentheses and no others than needed.
     */
    private fun check(expression: String): String {
        var s = expression.lowercase().replace(Regex("""["\[\]]"""), "").replace(Regex("""\s+"""), " ").trim()
        s = s.replace(Regex("""\((-?\d+(\.\d+)?)\)"""), "$1")
        s = s.replace(Regex("""(\w+) between (\S+) and (\S+)""")) { m -> "${m.groupValues[1]}>=${m.groupValues[2]} and ${m.groupValues[1]}<=${m.groupValues[3]}" }
        s = s.replace(Regex("""(\w+(?:\(\w+\))?) in ?\(([^()]*)\)""")) { m -> m.groupValues[2].split(",").joinToString(" or ") { "${m.groupValues[1]}=${it.trim()}" } }
        return s.replace(Regex("""\bor\b"""), " or ").replace(Regex("[()]"), "").split(" or ").map { it.replace(" ", "") }.sorted().joinToString(" or ")
    }

    private fun keyOrder(server: Server) = server.asDev { c ->
        KeyOrder.statements.forEach { c.run(it) }
        val back = SqlServerImporter.import(c)
        KeyOrder.check(back.diagram, back.warnings, SqlServerDdlGenerator.generate(back.diagram))
    }

    // ------------------------------------------------------------ Names and types

    /**
     * The reserved words and keywords of every configuration and the reserved words of this one, tried as a table and
     * as a column name, spread over [PARALLEL] connections.
     */
    private fun reservedWords(server: Server) {
        val candidates = (Database.entries.flatMap { DialectConfig.of(it).let { c -> c.identifiers.reserved + c.keywords } } + config.identifiers.reserved)
            .map { it.uppercase() }.filter { Regex("[A-Z_][A-Z0-9_]*").matches(it) }.distinct().sorted()
        val database = retryDeadlock { server.database("words") }
        val words = server.inParallel(database, candidates) { c, i, word ->
            fun refusedAs(create: String, table: String) = c.refuses(create).also { refused -> if (!refused) retryDeadlock { c.run("DROP TABLE [$table]") } }
            word.takeIf { refusedAs("CREATE TABLE $it (x int)", it) || refusedAs("CREATE TABLE t_$i (x int, $it int)", "t_$i") }
        }.filterNotNull().toSet()
        assertTrue(config.identifiers.reserved.containsAll(words), "not in the configuration: ${words - config.identifiers.reserved}")
        refused[server.image] = words
        // quoted, every reserved word is a valid name
        server.inParallel(database, config.identifiers.reserved.toList()) { c, _, w ->
            val name = config.naming.quote(w)
            assertTrue(!c.refuses("CREATE TABLE $name ($name int)"), w)
            retryDeadlock { c.run("DROP TABLE $name") }
        }
    }

    /** [check] for every item, spread over [PARALLEL] connections to [database]; the results in the order of [items]. */
    private fun <T, R> Server.inParallel(database: String, items: List<T>, check: (Connection, Int, T) -> R): List<R> {
        val chunks = items.withIndex().groupBy { it.index % PARALLEL }.values
        val pool = Executors.newFixedThreadPool(chunks.size)
        try {
            val parts = chunks.map { chunk -> pool.submit<List<Pair<Int, R>>> { connect("dev", PASSWORD, database).use { c -> chunk.map { (i, item) -> i to check(c, i, item) } } } }
            return parts.flatMap { it.get() }.sortedBy { it.first }.map { it.second }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun typeRules(server: Server) = server.asDev { c ->
        val types = config.typeSystem
        fun example(type: String) = when (type) {
            in config.types.lengthRequired -> "$type(20)"
            "vector" -> "vector(3)"
            else -> type
        }
        fun available(type: String) = types.minimumVersion(type)?.let { server.version >= it.toInt() } ?: true
        config.types.builtIn.forEachIndexed { i, type ->
            // types of a newer version are refused …
            if (!available(type)) {
                assertTrue(c.refuses("CREATE TABLE types_$i (x ${example(type)})"), type)
                return@forEachIndexed
            }
            // … every other suggested type works …
            c.run("CREATE TABLE types_$i (x ${example(type)})")
            // … NOT NULL without saying so exactly where the configuration knows it
            val nullable = c.lines("SELECT is_nullable FROM sys.columns WHERE object_id = OBJECT_ID('types_$i')").single()
            assertEquals(types.notNullByDefault(type), nullable == "0" || nullable == "false", type)
            // … with a number in parentheses only where the configuration allows it
            if (type in config.types.noArguments) {
                assertTrue(types.classify("$type(5)") == TypeCheck.Invalid, type)
                assertTrue(c.refuses("CREATE TABLE args_$i (x $type(5))"), type)
            }
            // … in a key exactly where the configuration allows it
            val key = "CREATE TABLE keys_$i (x ${example(type)} NOT NULL PRIMARY KEY)"
            if (types.notInKeys(type)) assertTrue(c.refuses(key), type) else assertTrue(!c.refuses(key), type)
            // … and identity where the type system says so
            val identity = "CREATE TABLE ident_$i (x ${example(type)} IDENTITY(1,1))"
            if (types.identityAllowed(type)) assertTrue(!c.refuses(identity), type) else assertTrue(c.refuses(identity), type)
        }
        // max: no key, no index
        config.types.wordArguments.keys.forEachIndexed { i, type ->
            assertTrue(types.notInKeys("$type(max)"), type)
            c.run("CREATE TABLE max_$i (x $type(max))")
            assertTrue(c.refuses("CREATE TABLE max_key_$i (x $type(max) NOT NULL PRIMARY KEY)"), type)
            assertTrue(c.refuses("CREATE INDEX max_ix_$i ON max_$i (x)"), type)
        }
        // identity on decimal only with scale 0
        assertTrue(!c.refuses("CREATE TABLE ident_dec (x decimal(10,0) IDENTITY(1,1))"))
        assertTrue(c.refuses("CREATE TABLE ident_dec2 (x decimal(10,2) IDENTITY(1,1))"))
        // aliases: types of the database
        config.types.aliases.keys.forEachIndexed { i, type ->
            assertIs<TypeCheck.Known>(types.classify(type), type)
            c.run("CREATE TABLE alias_$i (x ${if (types.missingLength(type)) "$type(10)" else type})")
        }
        // ranges: both ends work, one beyond is refused
        config.types.argumentRanges.entries.filter { available(it.key) }.forEachIndexed { i, (type, range) ->
            c.run("CREATE TABLE range_${i}_a (x $type(${range[0]}))")
            c.run("CREATE TABLE range_${i}_b (x $type(${range[1]}))")
            assertEquals(TypeCheck.Invalid, types.classify("$type(${range[1] + 1})"), type)
            assertTrue(c.refuses("CREATE TABLE range_${i}_c (x $type(${range[1] + 1}))"), type)
        }
        // what the type system refuses, the database refuses
        listOf("boolean", "int unsigned", "varchar2(10)", "clob", "serial", "datetime2(8)", "nvarchar(4001)").forEachIndexed { i, type ->
            assertTrue(types.classify(type) !is TypeCheck.Known, type)
            assertTrue(c.refuses("CREATE TABLE wrong_$i (x $type)"), type)
        }
        // foreign keys: exactly the type of the parent column, with length, scale and collation
        c.run("CREATE TABLE p (id int PRIMARY KEY, code varchar(10) UNIQUE, d decimal(10,2) UNIQUE, n decimal UNIQUE, f float UNIQUE)")
        val parents = mapOf("id" to "int", "code" to "varchar(10)", "d" to "decimal(10,2)", "n" to "decimal", "f" to "float")
        listOf("integer" to "id", "varchar(10)" to "code", "dec(10,2)" to "d", "decimal(18,0)" to "n", "float(53)" to "f").forEachIndexed { i, (type, parent) ->
            assertTrue(types.identical(type, parents.getValue(parent)), type)
            c.run("CREATE TABLE fk_ok_$i (x $type REFERENCES p ($parent))")
        }
        listOf("bigint" to "id", "varchar(20)" to "code", "nvarchar(10)" to "code", "numeric(10,2)" to "d", "decimal(10,3)" to "d", "real" to "f").forEachIndexed { i, (type, parent) ->
            assertTrue(!types.identical(type, parents.getValue(parent)), type)
            assertTrue(c.refuses("CREATE TABLE fk_wrong_$i (x $type REFERENCES p ($parent))"), type)
        }
        assertTrue(c.refuses("CREATE TABLE fk_collation (x varchar(10) COLLATE Latin1_General_CS_AS REFERENCES p (code))"))
        // no TRUE literal: bit takes 1 and 0
        assertEquals(listOf("1", "0"), config.types.portable!!.booleans)
        assertTrue(c.refuses("CREATE TABLE bool_true (b bit DEFAULT TRUE)"))
        c.run("CREATE TABLE bool_one (b bit DEFAULT 1)")
    }

    /** The name rules of the configuration, as SQL Server enforces them. */
    private fun names(server: Server) = server.asDev { c ->
        val ids = config.identifiers
        // constraint names are unique in the schema and shared with tables and views
        assertTrue(ids.constraintNamesPerSchema && ids.constraintNamesAmongTables)
        c.run("CREATE TABLE na (x int CONSTRAINT same_name CHECK (x > 0))")
        assertTrue(c.refuses("CREATE TABLE nb (x int CONSTRAINT same_name CHECK (x > 0))"))
        assertTrue(c.refuses("CREATE TABLE same_name (x int)"))
        assertTrue(c.refuses("CREATE VIEW same_name AS SELECT 1 AS x"))
        // … but in another schema the name is free
        c.run("CREATE SCHEMA other")
        c.run("CREATE TABLE other.nb (x int CONSTRAINT same_name CHECK (x > 0))")
        // index names are per table, and the index of a primary key or unique constraint takes its name
        assertTrue(config.features.indexNamesPerTable && ids.keyNamesAreIndexNames)
        c.run("CREATE TABLE nc (x int CONSTRAINT nc_key PRIMARY KEY, y int, z int)")
        c.run("CREATE TABLE nd (y int)")
        c.run("CREATE INDEX same_ix ON nc (y)")
        c.run("CREATE INDEX same_ix ON nd (y)")
        assertTrue(c.refuses("CREATE INDEX same_ix ON nc (z)"))
        assertTrue(c.refuses("CREATE INDEX nc_key ON nc (y, z)"))
        assertTrue(!c.refuses("CREATE INDEX nc ON nc (z)"))
        // an index over the columns of another index is allowed
        assertEquals(config.features.sameColumnIndexes, !c.refuses("CREATE INDEX nc_y2 ON nc (y)"))
        // one clustered index per table
        assertEquals(1, config.indexMethods.rulesOf("clustered")?.perTable)
        c.run("CREATE TABLE ne (x int PRIMARY KEY NONCLUSTERED, y int)")
        c.run("CREATE CLUSTERED INDEX ne_y ON ne (y)")
        assertTrue(c.refuses("CREATE CLUSTERED INDEX ne_x ON ne (x)"))
        // names are case-insensitive and have at most 128 characters, longer ones are refused
        assertTrue(ids.caseInsensitive)
        c.run("CREATE TABLE ci (x int)")
        assertTrue(c.refuses("CREATE TABLE CI (x int)"))
        assertEquals(128, ids.maxChars)
        assertTrue(!c.refuses("CREATE TABLE ${"n".repeat(128)} (x int)"))
        assertTrue(!c.refuses("CREATE TABLE ${"ä".repeat(128)} (x int)"))
        assertTrue(c.refuses("CREATE TABLE ${"m".repeat(129)} (x int)"))
    }

    /** Identity, referential actions and their paths, unique constraints over NULL. */
    private fun keys(server: Server) = server.asDev { c ->
        // one identity column per table, and no default next to it
        assertTrue(config.features.singleKeyGeneration)
        assertTrue(c.refuses("CREATE TABLE k1 (a int IDENTITY(1,1), b int IDENTITY(1,1))"))
        assertTrue(c.refuses("CREATE TABLE k2 (a int IDENTITY(1,1) DEFAULT 1)"))
        // the referential actions of the configuration, ON DELETE and ON UPDATE alike; no RESTRICT
        c.run("CREATE TABLE kp (id int PRIMARY KEY)")
        val allowed = config.features.referentialActions.map { it.sql }
        listOf("CASCADE", "SET NULL", "NO ACTION", "RESTRICT", "SET DEFAULT").forEachIndexed { i, action ->
            listOf("DELETE", "UPDATE").forEach { event ->
                val sql = "CREATE TABLE kc_${i}_$event (p int DEFAULT 0 REFERENCES kp (id) ON $event $action)"
                if (action in allowed) c.run(sql) else assertTrue(c.refuses(sql), action)
            }
        }
        // CASCADE and SET NULL neither on the own table nor on a second path to a table
        assertTrue(config.features.singleCascadePaths)
        assertTrue(c.refuses("CREATE TABLE ks (id int PRIMARY KEY, parent int REFERENCES ks (id) ON DELETE CASCADE)"))
        c.run("CREATE TABLE ka (id int PRIMARY KEY, p int REFERENCES kp (id) ON DELETE CASCADE)")
        assertTrue(c.refuses("CREATE TABLE kb (p int REFERENCES kp (id) ON DELETE CASCADE, a int REFERENCES ka (id) ON DELETE CASCADE)"))
        c.run("CREATE TABLE kb (p int REFERENCES kp (id) ON DELETE CASCADE, a int REFERENCES ka (id) ON UPDATE CASCADE)")
        // a unique constraint admits one NULL, a filtered unique index several
        assertTrue(config.features.uniqueNullsEqual)
        c.run("CREATE TABLE kn (a int UNIQUE, b int)")
        c.run("INSERT INTO kn (a) VALUES (NULL)")
        assertTrue(c.refuses("INSERT INTO kn (a) VALUES (NULL)"))
        c.run("CREATE UNIQUE INDEX kn_b ON kn (b) WHERE b IS NOT NULL")
        c.run("INSERT INTO kn (a, b) VALUES (1, NULL)")
        // an index over an expression is refused
        assertTrue(!config.features.expressionIndexes)
        assertTrue(c.refuses("CREATE INDEX kn_expr ON kn ((a + 1))"))
    }

    // ------------------------------------------------------------ Test corpus

    /** A model of the corpus saved for SQL Server as the app does it ([TestCorpus.loadFor]). */
    private fun corpusModel(server: Server, file: Path) {
        server.corpusSlots.acquire()
        try {
            val diagram = TestCorpus.loadFor(file, Database.SQLSERVER)
            assertEquals(emptyList(), ModelCheck.check(diagram).filter { it.isError }.map { it.message })
            val sql = SqlServerDdlGenerator.generate(diagram, DdlOptions(dropTables = true))
            val out = server.outDir.resolve(TestCorpus.label(file).substringBeforeLast('.') + ".sql")
            server.asDev { c ->
                c.script(sql, out)
                c.script(sql, out)
                assertEquals(diagram.tables.count { !it.isView }.toString(), c.lines("SELECT COUNT(*) FROM sys.tables").single())
                val back = SqlServerImporter.import(c)
                assertEquals(emptyList(), back.warnings)
                storedModel.assertKeeps(diagram, back.diagram)
                query(server, c, back.diagram, TestCorpus.label(file).substringBeforeLast('.'))
            }
        } finally {
            server.corpusSlots.release()
        }
    }

    internal companion object {
        private const val COMPUTED = """
            CREATE TABLE item (
                id int NOT NULL PRIMARY KEY, a int, b int,
                total AS ([a]*[b]) PERSISTED,
                label AS ISNULL('AW' + CONVERT(varchar(10), [id]), '') PERSISTED NOT NULL CONSTRAINT item_label UNIQUE,
                state AS CASE WHEN a IS NULL THEN N'Gone' ELSE N'New' END,
                twice AS a * 2 PERSISTED CHECK (twice > 0)
            );
            CREATE TABLE part (id int NOT NULL PRIMARY KEY, item varchar(12) NOT NULL REFERENCES item (label));
        """

        const val PASSWORD = "Test1234!x"

        /** Connections that try the reserved words at the same time. */
        const val PARALLEL = 4

        /** Corpus models at the same time on one server. */
        const val CORPUS_PARALLEL = 4

        private val GO = Regex("""^\s*GO\s*(?:--.*)?$""", RegexOption.IGNORE_CASE)

        /** Batches of a script: split at lines that hold only `GO`. */
        fun batches(sql: String): List<String> {
            val result = mutableListOf<String>()
            val current = StringBuilder()
            // split after each line feed, so that a carriage return inside a comment stays
            for (line in sql.split(Regex("(?<=\n)"))) {
                if (GO.matches(line.trimEnd())) {
                    current.toString().trim().takeIf { it.isNotEmpty() }?.let(result::add)
                    current.clear()
                } else current.append(line)
            }
            current.toString().trim().takeIf { it.isNotEmpty() }?.let(result::add)
            return result
        }
    }
}
