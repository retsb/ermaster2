package org.ermaster2.oracle

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.dbimport.OracleImporter
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.erm.DatabaseVersions
import org.ermaster2.erm.DefaultSchemaModel
import org.ermaster2.erm.KeyOrder
import org.ermaster2.erm.OwnSqlScripts
import org.ermaster2.erm.SchemaQuery
import org.ermaster2.erm.StoredModel
import org.ermaster2.erm.TestCorpus
import org.ermaster2.erm.withFoldedNames
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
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
import org.testcontainers.images.builder.Transferable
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
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Runs the generated DDL in Oracle Database Free (Docker), in the newest supported version ([DatabaseVersions]: also
 * the oldest one), and checks what Oracle stores in its catalog; reads it back with the Oracle import and the DDL import (the export and what
 * `DBMS_METADATA` writes); tries the reserved words, type and name rules of `oracle.json` against the server.
 * Without Docker the test fails; without corpus/ only the feature tests run.
 *
 * The versions run at the same time, the feature tests on each server one after the other. The corpus runs beside them
 * on the newest version only (the oldest one adds nothing the sample does not check), two models at a time: a model uses one session,
 * Oracle Free two CPU threads.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OracleDatabaseTest {

    /** Oldest supported version (the first Oracle Database 23ai Free) and the newest one (26ai). */
    private val images = listOf("gvenzl/oracle-free:23.4-slim", "gvenzl/oracle-free:23.26.4-slim")

    private val config = OracleDialect.config
    private val corpus: Path = Path.of(System.getProperty("ermaster2.corpus"))
    private val containers = CopyOnWriteArrayList<GenericContainer<*>>()

    /** Words each server refuses as plain names. */
    private val refused = ConcurrentHashMap<String, Set<String>>()

    @AfterAll
    fun stop() = containers.forEach { it.stop() }

    private inner class Server(val container: GenericContainer<*>, val image: String) {
        private val users = AtomicInteger()

        /** Corpus models running on this server at the same time. */
        val corpusSlots = Semaphore(CORPUS_PARALLEL)

        /** One lock per schema that several tests use: each drops and creates its users. */
        val schemaLocks = ConcurrentHashMap<String, Any>()
        val outDir: Path = Path.of("build/test-output/sql/oracle-${image.substringAfter(':').removeSuffix("-slim")}")

        fun connect(user: String, password: String): Connection {
            val properties = Properties().apply { setProperty("user", user); setProperty("password", password) }
            return oracle.jdbc.OracleDriver().connect("jdbc:oracle:thin:@//${container.host}:${container.getMappedPort(1521)}/FREEPDB1", properties)
        }

        fun system(): Connection = connect("system", PASSWORD)

        /** A new user (= schema) with the privileges of a developer, so that the tests do not see each other's tables. */
        fun user(name: String = "u${users.incrementAndGet()}"): String {
            system().use { c ->
                c.run("DROP USER IF EXISTS $name CASCADE")
                c.run("CREATE USER $name IDENTIFIED BY $PASSWORD QUOTA UNLIMITED ON users")
                // CREATE TABLE directly as well: the owner of a materialized view that SYSTEM creates needs it without a role
                c.run("GRANT db_developer_role, CREATE MATERIALIZED VIEW, CREATE TABLE TO $name")
            }
            return name
        }

        /** Runs [block] while no other test uses [schemas]; locked in a fixed order, so that two tests cannot wait for each other. */
        fun locked(schemas: List<String>, block: () -> Unit) {
            fun lock(rest: List<String>) {
                if (rest.isEmpty()) block() else synchronized(schemaLocks.computeIfAbsent(rest.first()) { Any() }) { lock(rest.drop(1)) }
            }
            lock(schemas.map { it.uppercase() }.distinct().sorted())
        }

        fun <T> asUser(name: String = user(), block: (Connection) -> T): T = connect(name, PASSWORD).use(block)
    }

    private fun Connection.run(sql: String) = createStatement().use { it.execute(sql) }

    private fun Connection.lines(sql: String): List<String> = createStatement().use { st ->
        st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add((1..rs.metaData.columnCount).joinToString(" ") { "${rs.getString(it)}" }) } }
    }

    /** Runs a script statement by statement, as SQL*Plus does (JDBC takes one statement without `;`). */
    private fun Connection.script(sql: String, file: Path) {
        Files.createDirectories(file.parent)
        Files.writeString(file, sql)
        statements(sql).forEach { statement ->
            try {
                run(statement)
            } catch (e: SQLException) {
                throw AssertionError("${e.message}\n$statement", e)
            }
        }
    }

    private fun Connection.refuses(sql: String): Boolean = try {
        run(sql); false
    } catch (_: SQLException) {
        true
    }

    @TestFactory
    fun `Oracle runs the DDL and stores what the model says`(): List<DynamicNode> {
        check(DockerClientFactory.instance().isDockerAvailable) { "Docker is not available" }
        check(DockerClientFactory.instance().info.osType == "linux") { "Docker runs no Linux containers" }
        val files = if (!Files.isDirectory(corpus)) emptyList()
        else TestCorpus.filesFor(Database.ORACLE)
        val perVersion: List<DynamicNode> = DatabaseVersions.of(images).map { image ->
            val server by lazy {
                val container = GenericContainer(image)
                    .withEnv("ORACLE_PASSWORD", PASSWORD)
                    .withExposedPorts(1521)
                    .waitingFor(Wait.forLogMessage(".*DATABASE IS READY TO USE!.*\\s", 1).withStartupTimeout(Duration.ofMinutes(5)))
                container.start()
                containers += container
                Server(container, image)
            }
            DynamicContainer.dynamicContainer { c ->
                // the corpus beside the other tests: those wait for the server most of the time (DBMS_METADATA, one word at a time)
                c.displayName(image).childExecutionMode(ExecutionMode.CONCURRENT).children(
                    DynamicContainer.dynamicContainer { group ->
                        group.displayName("features").childExecutionMode(ExecutionMode.SAME_THREAD).children(
                            listOf(
                                DynamicTest.dynamicTest("sample model") { sample(server) },
                                DynamicTest.dynamicTest("Japanese names without quotes") { japaneseNames(server) },
                                DynamicTest.dynamicTest("default schema of the diagram") { defaultSchema(server) },
                                DynamicTest.dynamicTest("order of the primary key") { keyOrder(server) },
                                DynamicTest.dynamicTest("query of the website") { websiteQuery(server) },
                                DynamicTest.dynamicTest("own SQL") { ownSql(server) },
                                DynamicTest.dynamicTest("own SQL of imported scripts") { importedOwnSql(server) },
                                DynamicTest.dynamicTest("reserved words") { reservedWords(server) },
                                DynamicTest.dynamicTest("type rules") { typeRules(server) },
                                DynamicTest.dynamicTest("names and indexes") { names(server) },
                                DynamicTest.dynamicTest("keys and foreign keys") { keys(server) },
                            ),
                        )
                    },
                    DynamicContainer.dynamicContainer { group ->
                        group.displayName("test corpus").childExecutionMode(ExecutionMode.CONCURRENT)
                            .children(files.takeIf { image == images.last() }.orEmpty().map { file -> DynamicTest.dynamicTest(TestCorpus.label(file)) { corpusModel(server, file) } })
                    },
                )
            }
        }
        // the versions at the same time; the check over both afterwards (each version alone is checked in its own tests)
        val versions = DynamicContainer.dynamicContainer { c -> c.displayName("versions").childExecutionMode(ExecutionMode.CONCURRENT).children(perVersion) }
        val union = DynamicTest.dynamicTest("reserved words of the configuration are those of the servers together") {
            assertEquals(refused.values.flatten().toSortedSet(), config.identifiers.reserved.toSortedSet())
        }
        return listOfNotNull(versions, union.takeIf { DatabaseVersions.all })
    }

    // ------------------------------------------------------------ Sample model

    private fun sample(server: Server) = server.locked(listOf("shop")) {
        assertEquals(emptyList(), ModelCheck.check(OracleSamples.diagram).filter { it.isError }.map { it.message })
        val sql = OracleDdlGenerator.generate(OracleSamples.diagram, DdlOptions(dropTables = true))
        server.asUser(server.user("shop")) { c ->
            // DROP … IF EXISTS makes the script repeatable, also on an empty schema
            c.script(sql, server.outDir.resolve("features.sql"))
            c.script(sql, server.outDir.resolve("features.sql"))

            // the import reads back what the model says: another user names the schema, the owner reads its own
            val back = server.system().use { OracleImporter.import(it, listOf("shop")) }
            assertEquals(emptyList(), back.warnings)
            assertEquals(Database.ORACLE, back.diagram.database)
            storedModel(false).assertKeeps(OracleSamples.diagram, back.diagram)
            val own = OracleImporter.import(c)
            assertEquals("shop" to listOf(null), own.diagram.defaultSchema to own.diagram.tables.map { it.schema }.distinct())
            assertEquals(back.diagram.tables.map { it.name }, own.diagram.tables.map { it.name })

            assertEquals(
                listOf(
                    "ACTIVE_CUSTOMER VIEW", "CUSTOMER TABLE", "CUSTOMER_TOTAL MATERIALIZED VIEW", "CUSTOMER_TOTAL TABLE", "PURCHASE TABLE", "TAG TABLE",
                ),
                c.lines("SELECT object_name, object_type FROM user_objects WHERE object_type IN ('TABLE', 'VIEW', 'MATERIALIZED VIEW') ORDER BY 1, 2"),
            )
            assertEquals(
                listOf(
                    "ID NUMBER 19 0 N BY DEFAULT null", "EMAIL VARCHAR2 200 C N null null", "CREATED TIMESTAMP(6) null 6 Y null CURRENT_TIMESTAMP",
                    "STATUS VARCHAR2 10 B Y null 'new'", "Order NUMBER null 0 Y null null", "VALUE NUMBER 10 2 Y null null",
                    "ACTIVE BOOLEAN null null Y null TRUE", "PROFILE JSON null null Y null null", "uid RAW 16 null N null SYS_GUID()",
                    "EMBEDDING VECTOR null null Y null null", "NICK NVARCHAR2 30 C Y null null", "BORN DATE null null Y null null",
                ),
                c.lines(
                    """
                    SELECT c.column_name, c.data_type,
                           CASE WHEN c.data_type IN ('VARCHAR2', 'NVARCHAR2', 'CHAR', 'NCHAR') THEN TO_CHAR(c.char_length) WHEN c.data_type = 'RAW' THEN TO_CHAR(c.data_length) ELSE TO_CHAR(c.data_precision) END,
                           CASE WHEN c.data_type IN ('VARCHAR2', 'NVARCHAR2', 'CHAR', 'NCHAR') THEN c.char_used ELSE TO_CHAR(c.data_scale) END,
                           c.nullable, i.generation_type, CASE WHEN i.column_name IS NULL THEN TRIM(c.data_default_vc) END
                    FROM user_tab_columns c LEFT JOIN user_tab_identity_cols i ON i.table_name = c.table_name AND i.column_name = c.column_name
                    WHERE c.table_name = 'CUSTOMER' ORDER BY c.column_id
                    """.trimIndent(),
                ),
            )
            assertEquals(
                listOf(
                    "ID NUMBER 10 0 N ALWAYS", "CUSTOMER_ID NUMBER 19 0 N null", "AMOUNT NUMBER 10 2 Y null", "NOTE CLOB null null Y null",
                    "TAG_NAME VARCHAR2 null null Y null", "PAID TIMESTAMP(3) WITH TIME ZONE null 3 Y null", "DURATION INTERVAL DAY(3) TO SECOND(2) 3 2 Y null",
                    "PRICE BINARY_DOUBLE null null Y null", "DATA BLOB null null Y null",
                ),
                c.lines(
                    """
                    SELECT c.column_name, c.data_type, c.data_precision, c.data_scale, c.nullable, i.generation_type
                    FROM user_tab_columns c LEFT JOIN user_tab_identity_cols i ON i.table_name = c.table_name AND i.column_name = c.column_name
                    WHERE c.table_name = 'PURCHASE' ORDER BY c.column_id
                    """.trimIndent(),
                ),
            )
            // constraints: named ones keep their name, the others get SYS_C…; deferrable unique, delete rules
            assertEquals(
                listOf(
                    "CUSTOMER C CUSTOMER_STATUS_KNOWN NOT DEFERRABLE IMMEDIATE null", "CUSTOMER P CUSTOMER_PK NOT DEFERRABLE IMMEDIATE null",
                    "CUSTOMER U CUSTOMER_EMAIL_UQ NOT DEFERRABLE IMMEDIATE null",
                    "PURCHASE P SYS_C NOT DEFERRABLE IMMEDIATE null", "PURCHASE R PURCHASE_CUSTOMER NOT DEFERRABLE IMMEDIATE CASCADE",
                    "PURCHASE R PURCHASE_TAG NOT DEFERRABLE IMMEDIATE SET NULL", "PURCHASE U PURCHASE_CUSTOMER_AMOUNT DEFERRABLE DEFERRED null",
                    "TAG P SYS_C NOT DEFERRABLE IMMEDIATE null", "TAG R SYS_C NOT DEFERRABLE IMMEDIATE NO ACTION",
                ),
                c.lines(
                    """
                    SELECT table_name, constraint_type, CASE WHEN generated = 'GENERATED NAME' THEN 'SYS_C' ELSE constraint_name END, deferrable, deferred, delete_rule
                    FROM user_constraints WHERE constraint_type IN ('P', 'U', 'R') OR (constraint_type = 'C' AND search_condition_vc NOT LIKE '%IS NOT NULL')
                    ORDER BY 1, 2, 3
                    """.trimIndent(),
                ),
            )
            // indexes: the explicit ones with their kind, expressions as Oracle writes them back
            assertEquals(
                listOf(
                    "CUSTOMER_ACTIVE BITMAP NONUNIQUE 1 ACTIVE ASC", "CUSTOMER_NICK_LOWER FUNCTION-BASED NORMAL UNIQUE 1 SYS_NC ASC LOWER(\"NICK\")",
                    "CUSTOMER_STATUS FUNCTION-BASED NORMAL NONUNIQUE 1 STATUS ASC", "CUSTOMER_STATUS FUNCTION-BASED NORMAL NONUNIQUE 2 SYS_NC DESC \"CREATED\"",
                ),
                c.lines(
                    """
                    SELECT i.index_name, i.index_type, i.uniqueness, c.column_position, CASE WHEN c.column_name LIKE 'SYS_NC%' THEN 'SYS_NC' ELSE c.column_name END,
                           c.descend, e.column_expression
                    FROM user_indexes i JOIN user_ind_columns c ON c.index_name = i.index_name
                    LEFT JOIN user_ind_expressions e ON e.index_name = c.index_name AND e.column_position = c.column_position
                    WHERE i.index_name LIKE 'CUSTOMER\_%' ESCAPE '\' AND i.index_name <> 'CUSTOMER_PK' AND i.index_name <> 'CUSTOMER_EMAIL_UQ'
                    ORDER BY 1, 4
                    """.trimIndent(),
                ).map { it.replace(" null", "") },
            )
            assertEquals(
                listOf("ACTIVE_CUSTOMER VIEW Who buys", "CUSTOMER TABLE Customers\nof the shop", "CUSTOMER_TOTAL MATERIALIZED VIEW Turnover per customer"),
                c.lines("SELECT table_name, table_type, comments FROM user_tab_comments WHERE comments IS NOT NULL ORDER BY 1") +
                    c.lines("SELECT mview_name, 'MATERIALIZED VIEW', comments FROM user_mview_comments WHERE comments IS NOT NULL"),
            )
            assertEquals(
                listOf("ACTIVE_CUSTOMER ID the customer", "CUSTOMER EMAIL login"),
                c.lines("SELECT table_name, column_name, comments FROM user_col_comments WHERE comments IS NOT NULL ORDER BY 1, 2"),
            )
            ddlImport(c, sql, server, "features")
            // what the model check says about the empty string: Oracle stores it as NULL
            c.run("CREATE TABLE empty_text (a varchar2(5) DEFAULT '', b varchar2(5))")
            c.run("INSERT INTO empty_text (b) VALUES ('')")
            assertEquals(listOf("null null"), c.lines("SELECT a, b FROM empty_text"))
        }
    }

    /** Run by SQL*Plus, which needs a `/` behind PL/SQL. */
    private fun ownSql(server: Server) {
        val d = Diagram(
            database = Database.ORACLE,
            tables = listOf(
                Table("t", "ticket", Bounds(0, 0), columns = listOf(Column("c1", "id", "number(10)", notNull = true, primaryKey = true), Column("c2", "state", "varchar2(10)"), Column("c3", "place", "place"))),
                Table("v", "answer", Bounds(0, 0), view = ViewDefinition("SELECT twice(id) AS n, state FROM ticket")),
            ),
            sqlBlocks = listOf(
                SqlBlock("s1", "place", SqlPosition.BEFORE_TABLES, "CREATE TYPE place AS OBJECT (x number, y number);\n/ -- a comment\nCREATE TABLE spare (\n\n  a int\n); -- and another"),
                SqlBlock("s2", "ticket_no", SqlPosition.BEFORE_TABLES, "SET SERVEROUTPUT ON\nPROMPT it's\nCREATE PROCEDURE nothing IS\nBEGIN\n  NULL;\nEND;\n/\nCREATE SEQUENCE ticket_no START WITH 21 -- the first one"),
                SqlBlock("s3", "twice", SqlPosition.BEFORE_VIEWS, "CREATE OR REPLACE FUNCTION twice(n number) RETURN number IS\n  r number;\nBEGIN\n  r := 2 * n;\n  RETURN r;\nEND;"),
                SqlBlock("s4", "state", SqlPosition.AT_END, "CREATE TRIGGER ticket_state BEFORE INSERT ON ticket FOR EACH ROW\nBEGIN\n  :NEW.id := ticket_no.NEXTVAL;\n  :NEW.state := 'new';\nEND;\n/"),
                SqlBlock("s5", "first ticket", SqlPosition.AT_END, "INSERT INTO ticket (place) VALUES (place(1, 2));\nCOMMIT;"),
            ),
        )
        assertEquals(emptyList(), ModelCheck.check(d).map { it.message })
        server.connect(runBySqlPlus(server, d, "own-sql"), PASSWORD).use { c -> assertEquals(listOf("42 new"), c.lines("SELECT n, state FROM answer")) }
    }

    /** The export of [d] as a new user, whose name it returns; everything has to compile. */
    private fun runBySqlPlus(server: Server, d: Diagram, file: String): String {
        val user = server.user()
        val sql = OracleDdlGenerator.generate(d)
        Files.createDirectories(server.outDir)
        Files.writeString(server.outDir.resolve("$file.sql"), sql)
        server.container.copyFileToContainer(Transferable.of("WHENEVER SQLERROR EXIT FAILURE\n$sql\nEXIT\n"), "/tmp/$user.sql")
        val result = server.container.execInContainer("sqlplus", "-s", "$user/$PASSWORD@//localhost:1521/FREEPDB1", "@/tmp/$user.sql")
        assertEquals(0, result.exitCode, "$file: ${result.stdout}")
        server.connect(user, PASSWORD).use { c -> assertEquals(emptyList(), c.lines("SELECT name, text FROM user_errors"), file) }
        return user
    }

    private fun importedOwnSql(server: Server) = OwnSqlScripts.models(Database.ORACLE).forEach { (file, d) ->
        val user = runBySqlPlus(server, d, "own-sql-$file")
        OwnSqlScripts.assertKeeps(d, OracleDdlGenerator.generate(d))
        server.connect(user, PASSWORD).use { c ->
            val created = c.lines("SELECT LOWER(object_name) FROM user_objects WHERE object_type IN ('SEQUENCE', 'PACKAGE', 'FUNCTION', 'PROCEDURE', 'TRIGGER', 'TYPE') AND object_name NOT LIKE 'ISEQ$$%'")
            assertEquals(d.sqlBlocks.map { it.name.substringBefore(" (") }.sorted(), created.sorted(), file)
            // the query of the website: the tables as the import from the database reads them, and the sequences
            val fromQuery = SchemaQuery.import(c, Database.ORACLE, server.outDir.resolve("query-own-sql-$file")).diagram
            storedModel(false).assertKeeps(OracleImporter.import(c).diagram, fromQuery)
            val sequences = c.lines("SELECT LOWER(sequence_name) FROM user_sequences WHERE sequence_name NOT LIKE 'ISEQ$$%'")
            assertEquals(sequences.sorted(), fromQuery.sqlBlocks.map { it.name.substringAfterLast('.') }.sorted(), file)
        }
    }

    /** The session works in the schema of another user, where nothing may land. */
    private fun defaultSchema(server: Server) = server.locked(listOf("sales", "archive")) {
        val model = DefaultSchemaModel(Database.ORACLE, "number(10)", "varchar2(200 char)")
        val sql = OracleDdlGenerator.generate(model.diagram, DdlOptions(dropTables = true))
        val schemas = listOf(server.user("sales"), server.user("archive"))
        val elsewhere = server.user()
        server.system().use { c ->
            c.run("ALTER SESSION SET CURRENT_SCHEMA = $elsewhere")
            c.script(sql, server.outDir.resolve("default-schema.sql"))
            c.script(sql, server.outDir.resolve("default-schema.sql"))
            assertEquals("0", c.lines("SELECT COUNT(*) FROM all_objects WHERE owner = '${elsewhere.uppercase()}'").single())
            val back = OracleImporter.import(c, listOf(elsewhere) + schemas)
            assertEquals(emptyList(), back.warnings)
            model.check(back.diagram)
            storedModel(false).assertKeeps(model.diagram, back.diagram)
            model.check(DdlImporter.import(sql, Database.ORACLE).diagram)
        }
    }

    private fun japaneseNames(server: Server) = server.locked(listOf("nihon")) {
        val diagram = japaneseNames(Database.ORACLE, "number(10)", "varchar2(50 char)")
        assertEquals(emptyList(), ModelCheck.check(diagram).filter { it.isError }.map { it.message })
        val sql = OracleDdlGenerator.generate(diagram, DdlOptions(dropTables = true))
        assertTrue("CREATE TABLE 顧客\n" in sql && '"' !in sql, sql)
        server.asUser(server.user("nihon")) { c ->
            c.script(sql, server.outDir.resolve("japanese.sql"))
            val back = OracleImporter.import(c)
            assertEquals(emptyList(), back.warnings)
            // the tables are in the user's own schema, which the import enters as the default one
            storedModel(false).assertKeeps(diagram.copy(defaultSchema = "nihon"), back.diagram)
            ddlImport(c, sql, server, "japanese", listOf("nihon"))
        }
    }

    /**
     * The DDL import reads the export (the same script again) and what `DBMS_METADATA` writes for the schema (the same
     * as the database import).
     */
    private fun ddlImport(c: Connection, sql: String, server: Server, name: String, schemas: List<String> = listOf("shop")) {
        val fromFile = DdlImporter.import(sql, Database.ORACLE)
        assertEquals(emptyList(), fromFile.warnings)
        assertEquals(Database.ORACLE, DdlImporter.guessDatabase(sql))
        assertEquals(sql, OracleDdlGenerator.generate(fromFile.diagram, DdlOptions(dropTables = true)))
        val dump = metadataDump(c, schemas)
        Files.writeString(server.outDir.resolve("$name-dump.sql"), dump)
        assertEquals(Database.ORACLE, DdlImporter.guessDatabase(dump))
        val fromDump = DdlImporter.import(dump, Database.ORACLE)
        assertEquals(emptyList(), fromDump.warnings)
        val fromDatabase = server.system().use { OracleImporter.import(it, schemas) }
        storedModel(true).assertKeeps(fromDatabase.diagram, fromDump.diagram)
        // the query of the website reads the current schema, here as its owner
        SchemaQuery.assertReads(c, storedModel(true), fromDatabase.diagram, server.outDir.resolve("query-$name.sql"))
    }

    /** What `DBMS_METADATA.GET_DDL` writes for the tables, indexes, views and comments of [schemas], as SQL Developer exports it. */
    private fun metadataDump(c: Connection, schemas: List<String>): String {
        c.run("BEGIN DBMS_METADATA.SET_TRANSFORM_PARAM(DBMS_METADATA.SESSION_TRANSFORM, 'SQLTERMINATOR', TRUE); END;")
        val owners = schemas.joinToString(", ") { "'${it.uppercase()}'" }
        val objects = c.lines(
            """
            SELECT 'TABLE', owner, table_name FROM all_tables t WHERE owner IN ($owners)
                AND NOT EXISTS (SELECT 1 FROM all_mviews m WHERE m.owner = t.owner AND m.mview_name = t.table_name)
            UNION ALL SELECT 'INDEX', owner, index_name FROM all_indexes i WHERE owner IN ($owners) AND index_type <> 'LOB'
                AND NOT EXISTS (SELECT 1 FROM all_mviews m WHERE m.owner = i.table_owner AND m.mview_name = i.table_name)
                AND NOT EXISTS (SELECT 1 FROM all_constraints k WHERE k.index_owner = i.owner AND k.index_name = i.index_name)
            UNION ALL SELECT 'VIEW', owner, view_name FROM all_views WHERE owner IN ($owners)
            UNION ALL SELECT 'MATERIALIZED_VIEW', owner, mview_name FROM all_mviews WHERE owner IN ($owners)
            """.trimIndent(),
        )
        fun ddl(sql: String, vararg args: String): String? = c.prepareStatement(sql).use { st ->
            args.forEachIndexed { i, a -> st.setString(i + 1, a) }
            try {
                st.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
            } catch (_: SQLException) {
                null // ORA-31608: no comments
            }
        }
        return objects.joinToString("\n") { line ->
            val (type, owner, name) = line.split(" ")
            listOfNotNull(
                ddl("SELECT DBMS_METADATA.GET_DDL(?, ?, ?) FROM dual", type, name, owner),
                if (type == "TABLE" || type.endsWith("VIEW")) ddl("SELECT DBMS_METADATA.GET_DEPENDENT_DDL('COMMENT', ?, ?) FROM dual", name, owner) else null,
            ).joinToString("\n")
        }
    }

    private fun storedModel(indexComments: Boolean) = StoredModel(
        "Oracle",
        // the names of other databases Oracle understands: varchar, int, smallint, decimal(4,2)
        type = {
            OracleImporter.typeOf(it.type).replace(Regex("^varchar\\b"), "varchar2").replace(Regex("^(int|smallint|decimal|numeric)$"), "integer")
                .replace(Regex("^(decimal|numeric)\\("), "number(")
        },
        uniqueNullsNotDistinct = false,
        uniqueDeferrable = true,
        indexNullsNotDistinct = false,
        indexComment = indexComments,
        materialized = true,
    )

    /** Lines too long for a row, a key with an index of its own (for which Oracle writes three statements), an index-organized table. */
    private fun websiteQuery(server: Server) = server.asUser { c ->
        val long = "größer und ".repeat(280)
        c.run("CREATE TABLE item (id number(10) NOT NULL, note varchar2(20) DEFAULT 'a;b')")
        c.run("CREATE UNIQUE INDEX item_key ON item (id)")
        c.run("ALTER TABLE item ADD CONSTRAINT item_key PRIMARY KEY (id) USING INDEX item_key")
        c.run("CREATE TABLE tag (name varchar2(20) PRIMARY KEY, item_id number(10) REFERENCES item) ORGANIZATION INDEX")
        c.run("COMMENT ON TABLE item IS '$long'")
        val wide = "顧客".repeat(660)
        c.run("COMMENT ON TABLE tag IS '$wide'")
        c.run("CREATE VIEW item_text AS SELECT ${(1..600).joinToString(", ") { "id AS größe_$it" }} FROM item")
        val expected = OracleImporter.import(c)
        val back = SchemaQuery.import(c, Database.ORACLE, server.outDir.resolve("query-special.sql"))
        assertEquals(expected.warnings, back.warnings)
        assertEquals(wide, back.diagram.tables.single { it.name == "tag" }.comment.replace("\n", ""))
        fun Diagram.oneLine() = copy(tables = tables.map { it.copy(comment = it.comment.replace(Regex("\\s"), "")) })
        storedModel(false).assertKeeps(expected.diagram.oneLine(), back.diagram.oneLine())
        assertEquals(long, back.diagram.tables.single { it.name == "item" }.comment.replace("\n", " "))
        assertTrue("größe_600" in back.diagram.tables.single { it.isView }.view!!.sql.lowercase())
    }

    private fun keyOrder(server: Server) = server.asUser { c ->
        KeyOrder.statements.forEach { c.run(it) }
        val back = OracleImporter.import(c)
        KeyOrder.check(back.diagram, back.warnings, OracleDdlGenerator.generate(back.diagram))
    }

    // ------------------------------------------------------------ Names and types

    /**
     * Every keyword of `V$RESERVED_WORDS`, tried as a table and as a column name: several thousand DDL statements, so
     * spread over [PARALLEL] users (each with a connection of its own).
     */
    private fun reservedWords(server: Server) {
        val keywords = server.system().use { c -> c.lines("SELECT keyword FROM v\$reserved_words") }.filter { Regex("[A-Z][A-Z0-9_$#]*").matches(it) }
        val words = server.inParallel(keywords) { c, keyword ->
            // dropped by the quoted name: some words work in CREATE TABLE but not in DROP TABLE
            fun refusedAs(create: String, table: String) = c.refuses(create).also { refused -> if (!refused) c.run("DROP TABLE \"$table\" PURGE") }
            keyword.takeIf { refusedAs("CREATE TABLE $it (x int)", it) || refusedAs("CREATE TABLE t (x int, $it int)", "T") }
        }.filterNotNull().toSet()
        assertTrue(config.identifiers.reserved.containsAll(words), "not in the configuration: ${words - config.identifiers.reserved}")
        refused[server.image] = words
        // quoted, every reserved word is a valid name; ROWID stays the pseudo column even quoted
        server.inParallel(config.identifiers.reserved.toList()) { c, w ->
            val column = if (w == "ROWID") "x" else config.naming.quote(w)
            assertTrue(!c.refuses("CREATE TABLE ${config.naming.quote(w)} ($column int)"), w)
            c.run("DROP TABLE ${config.naming.quote(w)} PURGE")
        }
        server.asUser { c -> assertTrue(c.refuses("CREATE TABLE quoted_rowid (\"ROWID\" int)")) }
    }

    /** [check] for every item, spread over [PARALLEL] new users of [server]; the results in the order of [items]. */
    private fun <T, R> Server.inParallel(items: List<T>, check: (Connection, T) -> R): List<R> {
        val chunks = items.withIndex().groupBy { it.index % PARALLEL }.values
        val pool = Executors.newFixedThreadPool(chunks.size)
        try {
            val parts = chunks.map { chunk -> pool.submit<List<Pair<Int, R>>> { asUser { c -> chunk.map { (i, item) -> i to check(c, item) } } } }
            return parts.flatMap { it.get() }.sortedBy { it.first }.map { it.second }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun typeRules(server: Server) = server.asUser { c ->
        val types = config.typeSystem
        fun example(type: String) = when (type) {
            in config.types.lengthRequired -> "$type(20)"
            "vector" -> "vector(3, float32)"
            else -> type
        }
        config.types.builtIn.forEachIndexed { i, type ->
            // every suggested type works …
            c.run("CREATE TABLE types_$i (x ${example(type)})")
            // … with a number in parentheses only where the configuration allows it
            if (type in config.types.noArguments) {
                assertTrue(types.classify("$type(5)") == TypeCheck.Invalid, type)
                assertTrue(c.refuses("CREATE TABLE args_$i (x $type(5))"), type)
            }
            // … in a key exactly where the configuration allows it (long and long raw: one per table, no key anyway)
            val key = "CREATE TABLE keys_$i (x ${example(type)} NOT NULL PRIMARY KEY)"
            if (types.notInKeys(type)) assertTrue(c.refuses(key), type)
            else if (type !in setOf("rowid", "urowid", "timestamp with time zone")) assertTrue(!c.refuses(key), type)
            // … and identity where the type system says so
            val identity = "CREATE TABLE ident_$i (x ${example(type)} GENERATED BY DEFAULT AS IDENTITY)"
            if (types.identityAllowed(type)) assertTrue(!c.refuses(identity), type) else assertTrue(c.refuses(identity), type)
        }
        // a time zone cannot be in a key or unique constraint, but in a plain index
        assertTrue(c.refuses("CREATE TABLE tz_key (x timestamp with time zone PRIMARY KEY)"))
        // aliases, length units, intervals with their fields: types of the database
        (config.types.aliases.keys + listOf("varchar2(10 char)", "char(3 byte)", "interval day(3) to second(2)", "interval year(4) to month",
            "timestamp(3) with local time zone", "number(*)", "float(126)", "vector(*, *)")).forEachIndexed { i, type ->
            if (type != "number(*)" && type != "vector(*, *)") assertIs<TypeCheck.Known>(types.classify(type), type)
            c.run("CREATE TABLE alias_$i (x ${if (types.missingLength(type)) "$type(10)" else type})")
        }
        // ranges: both ends work, one beyond is refused
        config.types.argumentRanges.entries.forEachIndexed { i, (type, range) ->
            val spelled = { n: Int -> if (type.startsWith("timestamp")) type.replaceFirst("timestamp", "timestamp($n)") else "$type($n)" }
            c.run("CREATE TABLE range_${i}_a (x ${spelled(range[0])})")
            c.run("CREATE TABLE range_${i}_b (x ${spelled(range[1])})")
            assertEquals(TypeCheck.Invalid, types.classify(spelled(range[1] + 1)), type)
            assertTrue(c.refuses("CREATE TABLE range_${i}_c (x ${spelled(range[1] + 1)})"), type)
        }
        // what the type system refuses, the database refuses
        listOf("varchar2", "nvarchar2", "raw", "nvarchar2(10 char)", "nchar(5 char)", "varchar2(10 bytes)", "int unsigned", "text").forEachIndexed { i, type ->
            assertTrue(types.classify(type) !is TypeCheck.Known || types.missingLength(type), type)
            assertTrue(c.refuses("CREATE TABLE wrong_$i (x $type)"), type)
        }
        // foreign keys: the base types must be the same, precisions and lengths do not matter
        c.run("CREATE TABLE p (id number(5) PRIMARY KEY, code varchar2(10) UNIQUE, k char(3) UNIQUE, t timestamp UNIQUE)")
        listOf("number(19)" to "id", "integer" to "id", "varchar2(20)" to "code", "timestamp(3)" to "t").forEachIndexed { i, (type, parent) ->
            assertTrue(types.compatible(type, "number(5)".takeIf { parent == "id" } ?: "varchar2(10)".takeIf { parent == "code" } ?: "timestamp"), type)
            c.run("CREATE TABLE fk_ok_$i (x $type REFERENCES p ($parent))")
        }
        listOf("varchar2(5)" to "id", "char(10)" to "code", "varchar2(3)" to "k", "date" to "t", "nvarchar2(10)" to "code").forEachIndexed { i, (type, parent) ->
            val parentType = mapOf("id" to "number(5)", "code" to "varchar2(10)", "k" to "char(3)", "t" to "timestamp").getValue(parent)
            assertTrue(!types.compatible(type, parentType), type)
            assertTrue(c.refuses("CREATE TABLE fk_wrong_$i (x $type REFERENCES p ($parent))"), type)
        }
    }

    /** The name rules of the configuration, as Oracle enforces them. */
    private fun names(server: Server) = server.asUser { c ->
        val ids = config.identifiers
        // constraint names are unique in the schema …
        assertTrue(ids.constraintNamesPerSchema)
        c.run("CREATE TABLE na (x int CONSTRAINT same_name CHECK (x > 0))")
        assertTrue(c.refuses("CREATE TABLE nb (x int CONSTRAINT same_name CHECK (x > 0))"))
        // … apart from tables …
        assertTrue(!c.refuses("CREATE TABLE same_name (x int)"))
        // … but the index of a primary key or unique constraint takes its name, and indexes are apart from tables
        assertTrue(ids.keyNamesAreIndexNames && config.features.indexNamesApartFromTables)
        c.run("CREATE TABLE nc (x int CONSTRAINT nc_key PRIMARY KEY, y int, z int)")
        assertTrue(c.refuses("CREATE INDEX nc_key ON nc (y, z)"))
        assertTrue(!c.refuses("CREATE INDEX nc ON nc (y)"))
        // an index over the columns of another index, the primary key or a unique constraint is refused (in the same order)
        assertTrue(!config.features.sameColumnIndexes)
        assertTrue(c.refuses("CREATE INDEX nc_x ON nc (x)"))
        assertTrue(c.refuses("CREATE UNIQUE INDEX nc_y ON nc (y)"))
        assertTrue(!c.refuses("CREATE INDEX nc_zy ON nc (z, y)"))
        assertTrue(!c.refuses("CREATE INDEX nc_ydesc ON nc (y DESC, z)"))
        // names longer than 128 bytes are refused, not truncated
        assertTrue(ids.maxBytes == 128 && ids.maxBytesRefused)
        assertTrue(!c.refuses("CREATE TABLE ${"n".repeat(128)} (x int)"))
        assertTrue(c.refuses("CREATE TABLE ${"m".repeat(129)} (x int)"))
        assertTrue(c.refuses("CREATE TABLE \"${"ä".repeat(65)}\" (x int)"))
    }

    /** Identity, referential actions, deferrable constraints. */
    private fun keys(server: Server) = server.asUser { c ->
        // one identity column per table, and no default next to it
        assertTrue(config.features.singleKeyGeneration)
        assertTrue(c.refuses("CREATE TABLE k1 (a number GENERATED ALWAYS AS IDENTITY, b number GENERATED BY DEFAULT AS IDENTITY)"))
        assertTrue(c.refuses("CREATE TABLE k2 (a number DEFAULT 1 GENERATED ALWAYS AS IDENTITY)"))
        assertTrue(c.refuses("CREATE TABLE k3 (a number GENERATED ALWAYS AS IDENTITY DEFAULT 1)"))
        // only ON DELETE CASCADE and SET NULL; NO ACTION is written as nothing
        c.run("CREATE TABLE kp (id int PRIMARY KEY)")
        val allowed = config.features.referentialActions.map { it.sql }
        listOf("CASCADE", "SET NULL", "NO ACTION", "RESTRICT", "SET DEFAULT").forEachIndexed { i, action ->
            val sql = "CREATE TABLE kc_$i (p int REFERENCES kp (id) ON DELETE $action)"
            if (action in allowed && action != "NO ACTION") c.run(sql) else assertTrue(c.refuses(sql), action)
        }
        assertEquals(listOf("NO ACTION"), config.features.onUpdateActions.map { it.sql })
        assertTrue(c.refuses("CREATE TABLE ku (p int REFERENCES kp (id) ON UPDATE CASCADE)"))
        // deferrable unique constraints
        assertTrue(config.features.deferrableUnique)
        c.run("CREATE TABLE kd (a int, CONSTRAINT kd_a UNIQUE (a) DEFERRABLE INITIALLY DEFERRED)")
    }

    // ------------------------------------------------------------ Test corpus

    /**
     * A model of the corpus saved for Oracle as the app does it, without what the report lists for checking
     * (`TestCorpus.loadFor`).
     */
    private fun corpusModel(server: Server, file: Path) {
        server.corpusSlots.acquire()
        try {
            corpusModelInSlot(server, file)
        } finally {
            server.corpusSlots.release()
        }
    }

    private fun corpusModelInSlot(server: Server, file: Path) {
        val diagram = TestCorpus.loadFor(file, Database.ORACLE)
        assertEquals(emptyList(), ModelCheck.check(diagram).filter { it.isError }.map { it.message })
        // tables without a schema go into the user's own schema; the schemas of the model are users that must exist
        val schemas = diagram.tables.mapNotNull { diagram.schemaOf(it)?.takeIf(String::isNotBlank) }.distinct()

        server.locked(schemas) {
            schemas.forEach { server.user(config.naming.quote(it)) }
            corpusRun(server, file, diagram, schemas)
        }
    }

    private fun corpusRun(server: Server, file: Path, diagram: Diagram, schemas: List<String>) {
        val sql = OracleDdlGenerator.generate(diagram, DdlOptions(dropTables = true))
        server.system().use { c ->
            val user = server.user()
            c.run("ALTER SESSION SET CURRENT_SCHEMA = $user")
            c.script(sql, server.outDir.resolve(TestCorpus.label(file).substringBeforeLast('.') + ".sql"))
            c.script(sql, server.outDir.resolve(TestCorpus.label(file).substringBeforeLast('.') + ".sql"))
            // a materialized view keeps its rows in a table of the same name
            val tables = diagram.tables.count { !it.isView || it.view!!.materialized }
            assertEquals(
                tables.toString(),
                c.lines("SELECT COUNT(*) FROM all_tables WHERE owner IN ('${user.uppercase()}'${schemas.joinToString("") { ", '${it.uppercase()}'" }})").single(),
            )
            // the import reads it back: the current schema is where the tables without one went
            val back = OracleImporter.import(c, listOf(user) + schemas)
            assertEquals(emptyList(), back.warnings)
            storedModel(false).assertKeeps(diagram.withFoldedNames().let { it.copy(defaultSchema = it.defaultSchema ?: user.lowercase()) }, back.diagram)
        }
    }

    internal companion object {
        const val PASSWORD = "Test1234"

        /** Connections that try the reserved words at the same time (Oracle Free uses at most two CPU threads). */
        const val PARALLEL = 4

        /** Corpus models at the same time on one server. */
        const val CORPUS_PARALLEL = 2

        /** Statements of a script: split at `;` outside strings, quoted names and comments. */
        fun statements(sql: String): List<String> {
            val result = mutableListOf<String>()
            val current = StringBuilder()
            var k = 0
            while (k < sql.length) {
                val ch = sql[k]
                when {
                    ch == '\'' || ch == '"' -> {
                        val end = sql.indexOf(ch, k + 1).let { if (it < 0) sql.length - 1 else it }
                        current.append(sql, k, end + 1); k = end + 1; continue
                    }
                    sql.startsWith("--", k) -> {
                        val end = sql.indexOf('\n', k).let { if (it < 0) sql.length else it }
                        k = end; continue
                    }
                    sql.startsWith("/*", k) -> {
                        k = sql.indexOf("*/", k + 2).let { if (it < 0) sql.length else it + 2 }; continue
                    }
                    ch == ';' -> {
                        current.toString().trim().takeIf { it.isNotEmpty() }?.let(result::add)
                        current.clear()
                    }
                    else -> current.append(ch)
                }
                k++
            }
            current.toString().trim().takeIf { it.isNotEmpty() }?.let(result::add)
            return result
        }
    }
}
