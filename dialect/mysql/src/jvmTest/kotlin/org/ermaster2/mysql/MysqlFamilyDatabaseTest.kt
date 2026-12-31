package org.ermaster2.mysql

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.dbimport.MysqlImporter
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.dialect.ViewAnalysis
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.erm.DatabaseVersions
import org.ermaster2.erm.KeyOrder
import org.ermaster2.erm.OwnSqlScripts
import org.ermaster2.erm.SchemaQuery
import org.ermaster2.erm.StoredModel
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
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
import org.testcontainers.images.builder.Transferable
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
 * back with the import, from the database and from the DDL (export and the dump tool). Without Docker the test
 * fails; without corpus/ only the feature tests run.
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

        fun connect(database: String = "", user: String = "root"): Connection {
            val driver = org.mariadb.jdbc.Driver()
            val properties = Properties().apply {
                setProperty("user", user); setProperty("password", PASSWORD); setProperty("sslMode", sslMode); setProperty("allowMultiQueries", "true")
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
        check(DockerClientFactory.instance().isDockerAvailable) { "Docker is not available" }
        check(DockerClientFactory.instance().info.osType == "linux") { "Docker runs no Linux containers" }
        val files = if (!Files.isDirectory(corpus)) emptyList()
        else TestCorpus.filesFor(database)
        val perVersion: List<DynamicNode> = DatabaseVersions.of(images).map { image ->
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
                        DynamicTest.dynamicTest("order of the primary key") { keyOrder(server) },
                        DynamicTest.dynamicTest("query of the website") { websiteQuery(server, image) },
                        DynamicTest.dynamicTest("own SQL") { ownSql(server) },
                        DynamicTest.dynamicTest("own SQL of imported scripts") { importedOwnSql(server, image) },
                        DynamicTest.dynamicTest("reserved words") { reservedWords(server, image) },
                        DynamicTest.dynamicTest("type rules") { typeRules(server, image) },
                        DynamicTest.dynamicTest("check constraints and foreign key actions") { checksAndActions(server) },
                        DynamicTest.dynamicTest("names of constraints") { constraintNames(server, image) },
                        DynamicContainer.dynamicContainer { group ->
                            group.displayName("test corpus").childExecutionMode(ExecutionMode.CONCURRENT)
                                .children(files.map { file -> DynamicTest.dynamicTest(TestCorpus.label(file)) { corpusModel(server, image, file) } })
                        },
                    ),
                )
            }
        }
        // the versions at the same time; the checks over all of them afterwards (each version alone is checked in its own tests)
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
        return if (DatabaseVersions.all) listOf(versions, union, names) else listOf(versions)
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
            storedModel.assertKeeps(sample, back.diagram)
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
            storedModel.assertKeeps(back.diagram, fromDump.diagram)
            query(c, image, back.diagram, "features")
        }
    }

    /** The query of the website reads what the import from the database reads ([expected]). */
    private fun query(c: Connection, image: String, expected: Diagram, name: String) =
        SchemaQuery.assertReads(c, storedModel, expected, outDir.resolve("query-${image.substringAfter(':')}").resolve("$name.sql"))

    /** Quotes and backslashes in expressions, generated values, partitions, views: the same as from the dump, also under another `sql_mode`. */
    private fun websiteQuery(server: Server, image: String) {
        val db = server.database()
        server.connect(db).use { c ->
            c.run(
                """
                CREATE TABLE item (
                    id int PRIMARY KEY, a varchar(20) DEFAULT 'x\\y''z' CHECK (a REGEXP '^\\d+\\.''x'), b varchar(20) DEFAULT (concat('\\', '''')),
                    c varchar(50) GENERATED ALWAYS AS (concat(a, '\\n''"')) STORED, d varchar(9) DEFAULT 'NULL',
                    at timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3), place point, flags bit(4) DEFAULT b'101', KEY a_start (a(4))
                );
                CREATE TABLE part (id int NOT NULL PRIMARY KEY) PARTITION BY HASH (id) PARTITIONS 4;
                CREATE TABLE part_range (id int NOT NULL PRIMARY KEY) PARTITION BY RANGE (id) (PARTITION low VALUES LESS THAN (10), PARTITION `the rest` VALUES LESS THAN MAXVALUE);
                CREATE TABLE part_list (id int NOT NULL, kind varchar(5) NOT NULL, PRIMARY KEY (id, kind)) PARTITION BY LIST COLUMNS (kind) (PARTITION a VALUES IN ('a', 'b'), PARTITION c VALUES IN ('c'));
                CREATE VIEW item_text AS SELECT item.id, 'x\\y''z' AS text FROM item;
                """.trimIndent(),
            )
            val fromDump = DdlImporter.import(server.dump(db), database)
            fun List<String>.withoutLines() = map { it.replace(Regex("^Zeile \\d+: "), "") }.sorted()
            fun views(d: Diagram) = d.tables.filter { it.isView }.map { it.name to it.view!!.sql }
            fun check(name: String) {
                val back = SchemaQuery.import(c, database, outDir.resolve("query-${image.substringAfter(':')}").resolve("$name.sql"))
                assertEquals(fromDump.warnings.withoutLines(), back.warnings.withoutLines())
                assertEquals(1, back.warnings.size, "the prefix length: ${back.warnings}")
                storedModel.assertKeeps(fromDump.diagram, back.diagram)
                assertEquals(views(fromDump.diagram), views(back.diagram))
            }
            check("special")
            // the partitions are options of the table: exported they are created again
            val partitions = "SELECT TABLE_NAME, PARTITION_NAME, PARTITION_METHOD, PARTITION_EXPRESSION, PARTITION_DESCRIPTION FROM information_schema.PARTITIONS " +
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'part%' ORDER BY TABLE_NAME, PARTITION_ORDINAL_POSITION"
            val back = SchemaQuery.import(c, database, outDir.resolve("query-${image.substringAfter(':')}").resolve("special.sql")).diagram
            server.connect(server.database()).use { again ->
                again.run(MysqlDdlGenerator.generate(back.copy(tables = back.tables.filter { it.name.startsWith("part") }, relationships = emptyList())))
                assertEquals(8, c.rows(partitions).size)
                assertEquals(c.rows(partitions), again.rows(partitions))
            }
            c.run("SET SESSION sql_mode = 'NO_BACKSLASH_ESCAPES'")
            check("special-no-escapes")
            // an account that may read data, but not the queries of views, and in MariaDB not what foreign keys do
            c.run("CREATE TABLE part_parent (id int PRIMARY KEY, CHECK (id > 0))")
            c.run("CREATE TABLE item_ref (a int PRIMARY KEY, CONSTRAINT item_ref_fk FOREIGN KEY (a) REFERENCES part_parent (id) ON DELETE CASCADE)")
            c.run("CREATE USER IF NOT EXISTS reader IDENTIFIED BY '$PASSWORD'")
            c.run("GRANT SELECT ON $db.* TO reader")
            server.connect(db, "reader").use { reader ->
                val back = SchemaQuery.import(reader, database, outDir.resolve("query-${image.substringAfter(':')}").resolve("special-reader.sql"))
                assertTrue(Txt.ddlImporter.queryHidden(names = if (database == Database.MARIADB) "item_text, ON DELETE, ON UPDATE" else "item_text") in back.warnings, "${back.warnings}")
                assertEquals(setOf("item", "part", "part_range", "part_list", "part_parent", "item_ref"), back.diagram.tables.map { it.name }.toSet())
                assertEquals(1, back.diagram.relationships.size)
                assertEquals(1, back.diagram.tables.single { it.name == "part_parent" }.checkConstraints.size)
            }
            if (database == Database.MARIADB) versioned(server, image)
            // a table named like the database
            c.run("CREATE TABLE $db (id int)")
            c.run("CREATE VIEW same_name AS SELECT id FROM $db")
            assertTrue(SchemaQuery.run(c, database).lines().any { it.startsWith("CREATE VIEW `same_name`") && "from `$db`.`$db`" in it })
        }
    }

    /** MariaDB: tables with a history. */
    private fun versioned(server: Server, image: String) {
        val db = server.database()
        server.connect(db).use { c ->
            c.run("CREATE TABLE plain (id int PRIMARY KEY) WITH SYSTEM VERSIONING")
            c.run("CREATE TABLE named (id int PRIMARY KEY, s timestamp(6) GENERATED ALWAYS AS ROW START, e timestamp(6) GENERATED ALWAYS AS ROW END, PERIOD FOR SYSTEM_TIME (s, e)) WITH SYSTEM VERSIONING")
            val fromDump = DdlImporter.import(server.dump(db), database)
            val back = SchemaQuery.import(c, database, outDir.resolve("query-${image.substringAfter(':')}").resolve("versioned.sql"))
            fun said(d: Diagram) = d.tables.map { t -> listOf(t.name, "WITH SYSTEM VERSIONING" in t.rawOptions, t.columns.map { it.name + it.rawConstraint }, t.rawConstraints) }
            assertEquals(said(fromDump.diagram), said(back.diagram))
            assertEquals(emptyList(), fromDump.warnings + back.warnings)
            val named = back.diagram.tables.single { it.name == "named" }
            assertEquals(listOf("id", "s", "e"), named.columns.map { it.name })
            assertEquals(listOf("GENERATED ALWAYS AS ROW START", "GENERATED ALWAYS AS ROW END"), named.columns.drop(1).map { it.rawConstraint })
            assertEquals(named.columns.map { it.rawConstraint }, MysqlImporter.import(c, expected = database).diagram.tables.single { it.name == "named" }.columns.map { it.rawConstraint })
            // the export creates them again
            server.connect(server.database()).use { again ->
                again.run(MysqlDdlGenerator.generate(back.diagram))
                assertEquals(SchemaQuery.run(c, database), SchemaQuery.run(again, database))
            }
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
            storedModel.assertKeeps(diagram, back.diagram)
            val fromFile = DdlImporter.import(sql, database)
            assertEquals(emptyList(), fromFile.warnings)
            assertEquals(sql, MysqlDdlGenerator.generate(fromFile.diagram, DdlOptions(dropTables = true)))
            val dump = server.dump(db)
            output("japanese-dump-${image.substringAfter(':')}.sql", dump)
            val fromDump = DdlImporter.import(dump, database)
            assertEquals(emptyList(), fromDump.warnings)
            storedModel.assertKeeps(back.diagram, fromDump.diagram)
            query(c, image, back.diagram, "japanese")
        }
    }

    private fun keyOrder(server: Server) = server.connect(server.database()).use { c ->
        KeyOrder.statements.forEach { c.run(it) }
        val back = MysqlImporter.import(c)
        KeyOrder.check(back.diagram, back.warnings, MysqlDdlGenerator.generate(back.diagram))
    }

    /** Run by the server's own client: `DELIMITER` is its command, the server does not know it. */
    private fun ownSql(server: Server) {
        val d = Diagram(
            database = database,
            tables = listOf(
                Table("t", "ticket", Bounds(0, 0), columns = listOf(Column("c1", "id", "int", notNull = true, primaryKey = true), Column("c2", "state", "varchar(10)"))),
                Table("v", "answer", Bounds(0, 0), view = ViewDefinition("SELECT twice(id) AS n, state FROM ticket")),
            ),
            sqlBlocks = listOf(
                SqlBlock("s1", "twice", SqlPosition.BEFORE_VIEWS, "CREATE FUNCTION twice(n int) RETURNS int DETERMINISTIC\nBEGIN\n  DECLARE r int;\n  SET r = 2 * n;\n  RETURN r;\nEND"),
                SqlBlock("s2", "state", SqlPosition.AT_END, "CREATE TRIGGER ticket_state BEFORE INSERT ON ticket FOR EACH ROW\nBEGIN\n  SET NEW.state = 'new';\nEND;"),
                SqlBlock("s4", "own delimiter", SqlPosition.AT_END, "-- mine\r\nDELIMITER ;;\r\nCREATE PROCEDURE p()\r\nBEGIN\r\n  SELECT 1;\nEND;;\n-- done"),
                SqlBlock("s5", "without BEGIN", SqlPosition.AT_END, "CREATE TRIGGER ticket_id BEFORE UPDATE ON ticket FOR EACH ROW IF NEW.id < 0 THEN SET NEW.id = 0; END IF ;\n-- two in one block\nCREATE TRIGGER ticket_gone BEFORE DELETE ON ticket FOR EACH ROW SET @gone = OLD.id;;"),
                SqlBlock("s3", "first ticket", SqlPosition.AT_END, "INSERT INTO ticket (id) VALUES (21) -- the answer"),
            ),
        )
        server.connect(runByClient(server, d, "own-sql")).use { c -> assertEquals(listOf("42", "new"), c.rows("SELECT n, state FROM answer").single().values.map { it.toString() }) }
    }

    /** The export of [d] in a new database, whose name it returns. */
    private fun runByClient(server: Server, d: Diagram, file: String): String {
        val name = server.database()
        val sql = MysqlDdlGenerator.generate(d)
        output("${file.removeSuffix(".sql")}.sql", sql)
        server.container.copyFileToContainer(Transferable.of(sql), "/tmp/$name.sql")
        val client = dumpTool.removeSuffix("dump").removeSuffix("-")
        val result = server.container.execInContainer("sh", "-c", "$client -uroot -p$PASSWORD $name < /tmp/$name.sql")
        assertEquals(0, result.exitCode, "$file: ${result.stderr}")
        return name
    }

    private fun importedOwnSql(server: Server, image: String) = OwnSqlScripts.models(database).forEach { (file, model) ->
        // Sakila's view actor_info names the database
        val d = knownTo(image, model.copy(tables = model.tables.map { t -> t.copy(view = t.view?.let { it.copy(sql = it.sql.replace("sakila.", "")) }) }))
        val name = runByClient(server, d, "own-sql-$file")
        OwnSqlScripts.assertKeeps(d, MysqlDdlGenerator.generate(d))
        val created = server.connect(name).use { c ->
            c.rows("SELECT ROUTINE_NAME AS n FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = '$name' UNION ALL SELECT TRIGGER_NAME FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA = '$name' " +
                "UNION ALL SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = '$name' AND TABLE_TYPE = 'SEQUENCE'").map { it.values.single().toString() }
        }
        assertEquals(d.sqlBlocks.map { it.name.substringBefore(" (") }.sorted(), created.sorted(), file)
        // what the server's own tool writes holds the same objects (sequences and triggers; routines only with --routines)
        val dump = server.container.execInContainer(dumpTool, "-uroot", "-p$PASSWORD", "--no-data", "--routines", name).stdout
        val fromDump = DdlImporter.import(dump, database).diagram
        assertEquals(d.sqlBlocks.map { it.name }.sorted(), fromDump.sqlBlocks.map { it.name }.sorted(), file)
        runByClient(server, fromDump, "own-sql-dump-$file")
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

    /** [d] without the columns whose types only newer versions know, on the oldest one. */
    private fun knownTo(image: String, d: Diagram): Diagram = if (image != images.first()) d else d.tables.fold(d) { left, t ->
        DiagramEdits.deleteColumns(left, t.id, t.columns.filter { (config.typeSystem.classify(it.type) as? TypeCheck.Known)?.base in newerTypes }.mapTo(HashSet()) { it.id })
    }

    /**
     * A model of the corpus saved for the database as the app does it, without what the report lists for
     * checking (`TestCorpus.loadFor`).
     */
    private fun corpusModel(server: Server, image: String, file: Path) {
        val saved = TestCorpus.loadFor(file, database)
        val diagram = knownTo(image, saved)
        val errors = ModelCheck.check(diagram).filter { it.isError }
        val sql = MysqlDdlGenerator.generate(diagram)
        output(TestCorpus.label(file).substringBeforeLast('.') + ".sql", sql)
        assertEquals(emptyList(), errors.map { it.message })
        val db = server.database()
        server.connect(db).use { c ->
            c.run(sql)
            val back = MysqlImporter.import(c)
            assertEquals(emptyList(), back.warnings)
            storedModel.assertKeeps(diagram, back.diagram)
            val fromFile = DdlImporter.import(sql, database)
            assertEquals(emptyList(), fromFile.warnings)
            assertEquals(sql, MysqlDdlGenerator.generate(fromFile.diagram))
            if (image == images.last()) {
                val fromDump = DdlImporter.import(server.dump(db), database)
                assertEquals(emptyList(), fromDump.warnings)
                storedModel.assertKeeps(back.diagram, fromDump.diagram)
            }
            query(c, image, back.diagram, TestCorpus.label(file).substringBeforeLast('.'))
        }
    }

    // ------------------------------------------------------------ Comparison

    private val storedModel by lazy {
        val types = config.typeSystem

        // MariaDB writes current_timestamp(), ucase, lcase
        fun sql(text: String) = text.lowercase().replace(Regex("""[\s`]|_utf8mb4"""), "").replace("current_timestamp()", "current_timestamp")
            .replace("ucase(", "upper(").replace("lcase(", "lower(")

        // plain unique indexes: MySQL does not tell them from unique constraints
        fun plainUnique(i: Index) = i.unique && i.method == null && i.comment.isBlank() && i.columns.all { it.columnId != null && !it.descending }
        StoredModel(
            config.name,
            tableName = { it.name },
            // a precision of 0 is the default (datetime(0) is stored as datetime)
            type = { c ->
                types.normalize(c.type).let { if (it == "decimal") "decimal(10,0)" else it.replace(Regex("^(tinyint|smallint|mediumint|int|bigint)\\(\\d+\\)"), "$1") }
                    .replace(Regex("^(datetime|timestamp|time)\\(0\\)"), "$1").replace("year(4)", "year") // MariaDB: year(4)
            },
            sql = ::sql,
            // MySQL puts the operands of a check in parentheses: ((died is null) or (died >= born)); MariaDB stores TRUE and FALSE as 1 and 0
            check = { sql(it.replace(Regex("(?i)\\btrue\\b"), "1").replace(Regex("(?i)\\bfalse\\b"), "0")).replace(Regex("[()]"), "") },
            default = { d ->
                when (d) {
                    is ColumnDefault.Literal -> "'${d.value}'"
                    // MySQL keeps a default of a TEXT column as an expression: _utf8mb4'Einkauf' is the literal
                    is ColumnDefault.Expression if TEXT_LITERAL.matches(d.sql.trim()) -> TEXT_LITERAL.find(d.sql.trim())!!.groupValues[1].let { "'$it'" }
                    // a standard expression by its name: MySQL stores (CURRENT_DATE) as curdate()
                    is ColumnDefault.Expression -> types.standardExpression(d.sql)?.let { "standard $it" } ?: sql(d.sql).removeSurrounding("(", ")").let {
                        when (it) {
                            "false" -> "0"
                            "true" -> "1"
                            else -> it.toBigDecimalOrNull()?.let(BigDecimal::stripTrailingZeros)?.toPlainString() ?: it
                        }
                    }
                }
            },
            collation = true,
            rawConstraint = { it },
            primaryKeyName = false,
            // a unique key named after its first column is MySQL's own name
            uniqueName = { name, cols -> name.takeUnless { it != null && it.equals(cols.first(), ignoreCase = true) } },
            uniqueNullsNotDistinct = false,
            indexAsUnique = ::plainUnique,
            // BTREE is the default, which the import leaves unset
            indexMethod = { it?.takeUnless { m -> m == "btree" } },
            indexNullsNotDistinct = false,
            // InnoDB treats NO ACTION and RESTRICT alike; MariaDB reports a missing action as RESTRICT
            action = { it?.takeIf { a -> a != ReferentialAction.NO_ACTION && !(database == Database.MARIADB && a == ReferentialAction.RESTRICT) } },
            viewComment = false,
        )
    }

    /** MariaDB writes display widths: `bigint(21)` is `bigint`. */
    private fun withoutWidth(type: String) = type.replace(Regex("^(tinyint|smallint|mediumint|int|bigint)\\(\\d+\\)"), "$1")

    protected companion object {
        /** A default that is only a text literal, as MySQL keeps it for a TEXT column: `_utf8mb4'text'`, also in parentheses. */
        val TEXT_LITERAL = Regex("""^\(?(?:_utf8mb4)?'((?:[^']|'')*)'\)?$""")
        const val PASSWORD = "test"
        val GEOMETRY = setOf("geometry", "point", "linestring", "polygon", "multipoint", "multilinestring", "multipolygon", "geometrycollection")
    }
}
