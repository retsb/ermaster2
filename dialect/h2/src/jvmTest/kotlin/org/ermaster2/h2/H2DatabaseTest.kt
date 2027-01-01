package org.ermaster2.h2

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.dbimport.H2Importer
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.dialect.ViewAnalysis
import org.ermaster2.dialect.ViewColumns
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
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.Driver
import java.sql.SQLException
import java.util.Properties
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Runs the generated DDL in a real H2 (in memory, inside the test process) and checks what H2 stores, in the oldest and
 * the newest supported version: [H2NewestDatabaseTest] uses the test dependency, [H2OldestDatabaseTest] loads the
 * oldest jar in a class loader of its own, as the app loads JDBC drivers.
 */
abstract class H2DatabaseTest {

    /** H2's JDBC driver of the version under test. */
    protected abstract val driver: Driver

    /** Short name of the version, for the output folder. */
    protected abstract val version: String

    private val config = H2Dialect.config
    private val outDir get() = Path.of("build/test-output/sql/h2-$version")

    /** A new private in-memory database. */
    private fun <T> db(block: (Connection) -> T): T = driver.connect("jdbc:h2:mem:", Properties()).use(block)

    /** A new database file in a temporary folder, as an application keeps its data; [block] may open it several times. */
    private fun <T> file(block: (open: () -> Connection) -> T): T {
        val dir = Files.createTempDirectory("h2-test")
        try {
            return block { driver.connect("jdbc:h2:${dir.resolve("db").toAbsolutePath()}", Properties()) }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    /** Runs a script with several statements, as H2's own RUNSCRIPT does. */
    private fun Connection.script(sql: String, name: String = "script") {
        Files.createDirectories(outDir)
        val file = outDir.resolve("$name.sql").toAbsolutePath()
        Files.writeString(file, sql)
        update("RUNSCRIPT FROM '$file'")
    }

    private fun Connection.rows(sql: String): List<List<Any?>> = createStatement().use { st ->
        st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add((1..rs.metaData.columnCount).map { rs.getObject(it) }) } }
    }

    private fun Connection.lines(sql: String): List<String> = rows(sql).map { it.joinToString(" ") }

    private fun Connection.update(sql: String) = createStatement().use { it.executeUpdate(sql) }

    /** The statement fails in H2. */
    private fun Connection.refuses(sql: String): Boolean = try {
        update(sql); false
    } catch (_: SQLException) {
        true
    }

    @Test
    fun `own SQL runs at its place`() = db { c ->
        val d = Diagram(
            database = Database.H2,
            tables = listOf(
                Table("t", "ticket", Bounds(0, 0), columns = listOf(Column("c1", "id", "int", primaryKey = true), Column("c2", "state", "state"))),
                Table("v", "answer", Bounds(0, 0), view = ViewDefinition("SELECT twice(id) AS n FROM ticket")),
            ),
            sqlBlocks = listOf(
                SqlBlock("s1", "state", SqlPosition.BEFORE_TABLES, "CREATE DOMAIN state AS varchar(10) DEFAULT 'new'"),
                SqlBlock("s2", "twice", SqlPosition.BEFORE_VIEWS, "CREATE ALIAS twice AS $$ int twice(int n) { return 2 * n; } $$"),
                SqlBlock("s3", "rights", SqlPosition.AT_END, "GRANT SELECT ON answer TO PUBLIC"),
            ),
        )
        assertEquals(emptyList(), ModelCheck.check(d).map { it.message })
        c.script(H2DdlGenerator.generate(d), "own-sql")
        c.update("INSERT INTO ticket (id) VALUES (21)")
        assertEquals(listOf("new 42"), c.lines("SELECT state, n FROM ticket, answer"))
    }

    @Test
    fun `own SQL of imported scripts runs again, also from what H2 writes itself`() = OwnSqlScripts.models(Database.H2).forEach { (file, d) ->
        val sql = H2DdlGenerator.generate(d)
        OwnSqlScripts.assertKeeps(d, sql)
        db { c ->
            c.script(sql, "own-sql-$file")
            val fromDump = DdlImporter.import(c.lines("SCRIPT NODATA").joinToString("\n"), Database.H2).diagram
            assertEquals(d.sqlBlocks.map { it.name }.sorted(), fromDump.sqlBlocks.map { it.name }.sorted(), file)
            db { it.script(H2DdlGenerator.generate(fromDump), "own-sql-dump-$file") }
        }
    }

    @Test
    fun `the import shows the order of the primary key`() = db { c ->
        KeyOrder.statements.forEach { c.update(it) }
        val back = H2Importer.import(c)
        KeyOrder.check(back.diagram, back.warnings, H2DdlGenerator.generate(back.diagram))
    }

    @Test
    fun `the sample model runs and H2 stores what the model says`() = file { open ->
        assertEquals(emptyList(), ModelCheck.check(H2Samples.diagram).filter { it.isError }.map { it.message })
        val sql = H2DdlGenerator.generate(H2Samples.diagram, DdlOptions(dropTables = true))
        open().use { c -> sample(c, sql) }
        // the file opens again with every table and view (H2's materialized views would break this, see the generator)
        open().use { c ->
            assertEquals(
                listOf("ACTIVE_CUSTOMER VIEW", "CUSTOMER BASE TABLE", "CUSTOMER_TOTAL VIEW", "PURCHASE BASE TABLE", "TAG BASE TABLE"),
                c.lines("SELECT TABLE_NAME, TABLE_TYPE FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = 'SHOP' ORDER BY 1"),
            )
            c.script(sql, "features")
        }
    }

    @Test
    fun `Japanese names need no quotes and come back unchanged`() = db { c ->
        val diagram = japaneseNames(Database.H2, "integer", "varchar(50)")
        val sql = H2DdlGenerator.generate(diagram, DdlOptions(dropTables = true))
        assertTrue("CREATE TABLE 顧客\n" in sql && '"' !in sql, sql)
        c.script(sql, "japanese")
        val back = H2Importer.import(c)
        assertEquals(emptyList(), back.warnings)
        storedModel.assertKeeps(diagram, back.diagram)
        ddlImport(c, sql, back.diagram, "japanese")
    }

    @Test
    fun `everything lands in the default schema of the diagram, whatever the connection works in`() = db { c ->
        val model = DefaultSchemaModel(Database.H2, "bigint", "varchar(200)")
        val sql = H2DdlGenerator.generate(model.diagram, DdlOptions(dropTables = true))
        c.script(sql, "default-schema")
        val back = H2Importer.import(c)
        assertEquals(emptyList(), back.warnings)
        model.check(back.diagram)
        storedModel.assertKeeps(model.diagram, back.diagram)
        ddlImport(c, sql, back.diagram, "default-schema")
        model.check(DdlImporter.import(sql, Database.H2).diagram)
        // a connection that works in archive: its current schema is the default
        c.createStatement().use { it.execute("SET SCHEMA archive") }
        assertEquals("archive", H2Importer.import(c).diagram.defaultSchema)
    }

    private fun sample(c: Connection, sql: String) {
        // DROP … IF EXISTS makes the script repeatable
        c.script(sql, "features")
        c.script(sql, "features")

        // the import reads back what the model says
        val back = H2Importer.import(c)
        assertEquals(emptyList(), back.warnings)
        assertEquals(Database.H2, back.diagram.database)
        storedModel.assertKeeps(H2Samples.diagram, back.diagram)
        ddlImport(c, sql, back.diagram, "features")

        assertEquals(
            listOf(
                "ID BIGINT NO YES BY DEFAULT null null", "EMAIL CHARACTER VARYING NO NO null null login",
                "CREATED TIMESTAMP YES NO null CURRENT_TIMESTAMP null", "STATUS CHARACTER VARYING YES NO null 'new' null",
                "Order INTEGER YES NO null null null", "value NUMERIC YES NO null null null", "TAGS ARRAY YES NO null null null",
                "MOOD ENUM YES NO null null null", "PROFILE JSON YES NO null null null", "UID UUID NO NO null RANDOM_UUID() null",
                "PLACE GEOMETRY YES NO null null null", "NICK VARCHAR_IGNORECASE YES NO null null null",
            ),
            c.lines(
                "SELECT COLUMN_NAME, DATA_TYPE, IS_NULLABLE, IS_IDENTITY, IDENTITY_GENERATION, COLUMN_DEFAULT, REMARKS FROM INFORMATION_SCHEMA.COLUMNS " +
                    "WHERE TABLE_SCHEMA = 'SHOP' AND TABLE_NAME = 'CUSTOMER' ORDER BY ORDINAL_POSITION",
            ),
        )
        assertEquals(
            listOf("ID INTEGER YES ALWAYS", "DURATION INTERVAL DAY TO SECOND", "PAID TIMESTAMP WITH TIME ZONE"),
            c.lines("SELECT COLUMN_NAME, DATA_TYPE, IS_IDENTITY, IDENTITY_GENERATION FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'PURCHASE' AND COLUMN_NAME = 'ID'") +
                c.lines("SELECT COLUMN_NAME, INTERVAL_TYPE FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'PURCHASE' AND COLUMN_NAME = 'DURATION'")
                    .map { it.replace("DURATION ", "DURATION INTERVAL ") } +
                c.lines("SELECT COLUMN_NAME, DATA_TYPE FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'PURCHASE' AND COLUMN_NAME = 'PAID'"),
        )
        val named = c.lines(
            "SELECT TABLE_NAME, CONSTRAINT_TYPE, CONSTRAINT_NAME, NULLS_DISTINCT FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS " +
                "WHERE TABLE_SCHEMA = 'SHOP' AND CONSTRAINT_NAME NOT LIKE 'CONSTRAINT_%' ORDER BY 1, 2, 3",
        )
        assertEquals(
            listOf(
                "CUSTOMER CHECK CUSTOMER_STATUS_KNOWN null", "CUSTOMER PRIMARY KEY CUSTOMER_PK null", "CUSTOMER UNIQUE CUSTOMER_EMAIL_UQ YES",
                "PURCHASE FOREIGN KEY PURCHASE_CUSTOMER null", "PURCHASE FOREIGN KEY PURCHASE_TAG null", "PURCHASE UNIQUE PURCHASE_CUSTOMER_AMOUNT NO",
            ),
            named,
        )
        assertEquals(
            listOf("PURCHASE_CUSTOMER NO ACTION CASCADE", "PURCHASE_TAG NO ACTION SET DEFAULT"),
            // a missing action reads RESTRICT in H2 2.3 and NO ACTION since 2.5; both act alike
            c.lines("SELECT CONSTRAINT_NAME, UPDATE_RULE, DELETE_RULE FROM INFORMATION_SCHEMA.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_NAME LIKE 'PURCHASE_%' ORDER BY 1")
                .map { it.replace(" RESTRICT ", " NO ACTION ") },
        )
        assertEquals(
            listOf("CUSTOMER_NICK UNIQUE INDEX NO null", "CUSTOMER_PLACE SPATIAL INDEX null null", "CUSTOMER_STATUS INDEX null for the status list", "CUSTOMER_UID UNIQUE HASH INDEX YES null"),
            c.lines("SELECT INDEX_NAME, INDEX_TYPE_NAME, NULLS_DISTINCT, REMARKS FROM INFORMATION_SCHEMA.INDEXES WHERE TABLE_NAME = 'CUSTOMER' AND INDEX_NAME LIKE 'CUSTOMER\\_%' ESCAPE '\\' AND INDEX_NAME NOT LIKE '%\\_INDEX\\_%' ESCAPE '\\' ORDER BY 1"),
        )
        assertEquals(
            listOf("STATUS ASC", "CREATED DESC"),
            c.lines("SELECT COLUMN_NAME, ORDERING_SPECIFICATION FROM INFORMATION_SCHEMA.INDEX_COLUMNS WHERE INDEX_NAME = 'CUSTOMER_STATUS' ORDER BY ORDINAL_POSITION"),
        )
        assertEquals(
            listOf("ACTIVE_CUSTOMER VIEW Who buys", "CUSTOMER BASE TABLE Customers\nof the shop", "CUSTOMER_TOTAL VIEW Turnover per customer"),
            c.lines("SELECT TABLE_NAME, TABLE_TYPE, REMARKS FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = 'SHOP' AND REMARKS IS NOT NULL ORDER BY 1"),
        )

        // view columns derived without a database match what H2 reports (H2 stores unquoted names in upper case)
        val derived = (ViewColumns.analyze(H2Samples.diagram, H2Samples.view) as ViewAnalysis.Columns).columns
        assertEquals(listOf("id bigint", "email varchar(200)", "since timestamp"), derived.map { "${it.name} ${it.type}" })
        assertEquals(
            listOf("ID BIGINT", "EMAIL CHARACTER VARYING", "SINCE TIMESTAMP"),
            c.lines("SELECT COLUMN_NAME, DATA_TYPE FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'ACTIVE_CUSTOMER' ORDER BY ORDINAL_POSITION"),
        )

        // behavior: identity, defaults, checks, unique constraints, foreign keys and their actions
        c.update("INSERT INTO shop.tag (name) VALUES ('none'), ('sale')")
        c.update("INSERT INTO shop.customer (email) VALUES ('a@example.org')")
        assertEquals(listOf(listOf(1L, "new")), c.rows("SELECT id, status FROM shop.customer").map { listOf((it[0] as Number).toLong(), it[1]) })
        assertTrue(c.rows("SELECT uid FROM shop.customer").single().single() != null, "RANDOM_UUID() as default")
        assertTrue(c.refuses("INSERT INTO shop.customer (email, status) VALUES ('b@example.org', 'odd')"), "check constraint")
        assertTrue(c.refuses("INSERT INTO shop.customer (email) VALUES ('a@example.org')"), "unique email")
        c.update("UPDATE shop.customer SET nick = 'Bob'")
        assertTrue(c.refuses("INSERT INTO shop.customer (email, nick) VALUES ('c@example.org', 'BOB')"), "VARCHAR_IGNORECASE ignores the case")
        c.update("UPDATE shop.customer SET nick = NULL")
        assertTrue(c.refuses("INSERT INTO shop.customer (email) VALUES ('d@example.org')"), "nulls not distinct: a second NULL nick")
        assertTrue(c.refuses("INSERT INTO shop.purchase (id, customer_id) VALUES (7, 1)"), "GENERATED ALWAYS refuses a value")
        assertTrue(c.refuses("INSERT INTO shop.purchase (customer_id) VALUES (42)"), "foreign key")
        c.update("INSERT INTO shop.purchase (customer_id, amount, tag_name) VALUES (1, 9.5, 'sale')")
        assertTrue(c.refuses("INSERT INTO shop.purchase (customer_id, amount) VALUES (1, 9.5)"), "unique (customer_id, amount)")
        c.update("DELETE FROM shop.tag WHERE name = 'sale'")
        assertEquals(listOf(listOf("none")), c.rows("SELECT tag_name FROM shop.purchase"), "ON DELETE SET DEFAULT")
        assertEquals(1, c.rows("SELECT * FROM shop.customer_total").size)
        c.update("DELETE FROM shop.customer WHERE id = 1")
        assertEquals(0L, (c.rows("SELECT COUNT(*) FROM shop.purchase").single().single() as Number).toLong(), "ON DELETE CASCADE")
    }

    /**
     * The DDL import reads the export (the same script again) and what H2's `SCRIPT NODATA` writes, the query of the website (the same as the
     * database import, [fromDatabase]).
     */
    private fun ddlImport(c: Connection, sql: String, fromDatabase: Diagram, name: String) {
        val fromFile = DdlImporter.import(sql, Database.H2)
        assertEquals(emptyList(), fromFile.warnings)
        assertEquals(sql, H2DdlGenerator.generate(fromFile.diagram, DdlOptions(dropTables = true)))
        val dump = SchemaQuery.run(c, Database.H2)
        Files.writeString(outDir.resolve("$name-dump.sql"), dump)
        assertEquals(Database.H2, DdlImporter.guessDatabase(dump))
        val fromDump = DdlImporter.import(dump, Database.H2)
        assertEquals(emptyList(), fromDump.warnings)
        storedModel.assertKeeps(fromDatabase, fromDump.diagram)
    }

    protected val storedModel = StoredModel(
        "H2",
        type = { config.typeSystem.normalize(it.type).let { t -> if (t == "char") "char(1)" else t } },
        // H2 writes a number compared with a column of another type as CAST(0.0 AS DOUBLE PRECISION), CAST(0 AS NUMERIC(1)),
        check = { e ->
            e.lowercase().replace(Regex("""[\s"]"""), "").removeSurrounding("(", ")")
                .replace(Regex("""cast\((-?[0-9.]+)as[a-z]+(\([0-9,]+\))?\)""")) { it.groupValues[1].toBigDecimal().stripTrailingZeros().toPlainString() }
                // and a date compared with a date column as DATE '1900-01-01'
                .replace(Regex("""\b(date|timestamp|time)'"""), "'")
                // and every operand of OR/AND in parentheses: (ended IS NULL) OR (ended > started)
                .replace(Regex("[()]"), "")
        },
        // H2 treats RESTRICT like NO ACTION, and 2.3 reports a missing action as RESTRICT
        action = { it?.takeIf { a -> a != ReferentialAction.NO_ACTION && a != ReferentialAction.RESTRICT } },
    )

    @Test
    fun `reserved words of the configuration are exactly those H2 refuses as plain names`() = db { c ->
        // the parser's own list holds no word the test does not try
        val parserKeywords = driver.javaClass.classLoader.loadClass("org.h2.util.ParserUtil").getDeclaredField("KEYWORDS")
            .apply { isAccessible = true }.get(null) as Map<*, *>
        assertEquals(emptyList(), parserKeywords.keys.map { it.toString() }.filter { it !in KEYWORDS }.sorted())
        val refused = KEYWORDS.filter { word ->
            listOf("CREATE TABLE T_$word ($word INT)", "CREATE TABLE $word (X INT)", "CREATE VIEW V_$word AS SELECT $word FROM T_$word").any { c.refuses(it) }
        }
        assertEquals(config.identifiers.reserved.sorted(), refused.sorted())
        // quoted, every keyword is a valid name
        KEYWORDS.forEach { c.update("CREATE TABLE \"q_${it.lowercase()}\" (\"${it.lowercase()}\" INT)"); c.update("CREATE TABLE \"${it.lowercase()}\" (x INT)") }
    }

    @Test
    fun `types judged by the configuration behave so in H2`() = db { c ->
        val types = config.typeSystem
        config.types.builtIn.forEachIndexed { i, type ->
            val plain = if (type in config.types.stringArguments) "$type('a')" else type
            c.update("CREATE TABLE t_$i (x $plain)")
            assertEquals(type in config.types.noArguments || type in config.types.freeArguments || type in config.types.stringArguments,
                c.refuses("CREATE TABLE m_$i (x $type(5))"), "$type takes (5)")
            assertEquals(types.notInKeys(plain), c.refuses("CREATE TABLE k_$i (x $plain PRIMARY KEY)"), "$type in a key")
            assertEquals(types.identityAllowed(plain), !c.refuses("CREATE TABLE g_$i (x $plain GENERATED BY DEFAULT AS IDENTITY)"), "$type with identity")
        }
        // every alias is stored like its built-in type
        fun stored(type: String): String {
            c.update("CREATE TABLE a (x $type)")
            return c.rows("SELECT DATA_TYPE FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'A'").single().single().toString()
                .also { c.update("DROP TABLE a") }
        }
        config.types.aliases.forEach { (alias, builtIn) -> assertEquals(stored(builtIn), stored(alias), "$alias is $builtIn") }
        // arrays and interval fields as the type system reads them
        listOf("integer array", "varchar(5) array", "integer array[3]", "interval year", "interval day to second", "interval hour to minute").forEach {
            assertTrue(types.classify(it) is TypeCheck.Known, it)
            c.update("CREATE TABLE a (x $it)")
            c.update("DROP TABLE a")
        }
        assertTrue(types.classify("geometry(point, 4326)") is TypeCheck.Known)
        c.update("CREATE TABLE a (x geometry(point, 4326))")
    }

    @Test
    fun `names of constraints and indexes are kept apart as the configuration says`() = db { c ->
        assertTrue(config.identifiers.constraintNamesPerSchema && config.features.indexNamesApartFromTables && config.features.foreignKeyIndexes)
        c.update("CREATE TABLE p (id INT PRIMARY KEY, n INT UNIQUE)")
        c.update("CREATE TABLE a (id INT, CONSTRAINT fk1 FOREIGN KEY (id) REFERENCES p (id))")
        // one set of names for all constraints of a schema
        assertTrue(c.refuses("CREATE TABLE b (id INT, CONSTRAINT fk1 FOREIGN KEY (id) REFERENCES p (id))"))
        assertTrue(c.refuses("CREATE TABLE b (id INT, CONSTRAINT fk1 CHECK (id > 0))"))
        assertTrue(c.refuses("CREATE TABLE b (id INT, CONSTRAINT fk1 PRIMARY KEY (id))"))
        assertTrue(c.refuses("CREATE TABLE b (id INT, CONSTRAINT fk1 UNIQUE (id))"))
        c.update("CREATE SCHEMA s")
        c.update("CREATE TABLE s.b (id INT, CONSTRAINT fk1 CHECK (id > 0))")
        // index names: unique among the indexes of a schema, apart from tables and constraints
        c.update("CREATE INDEX p ON a (id)")
        c.update("CREATE INDEX fk1 ON p (n)")
        assertTrue(c.refuses("CREATE INDEX p ON p (n)"))
        c.update("CREATE INDEX p ON s.b (id)")
        // H2 indexes a foreign key itself
        assertTrue(c.rows("SELECT INDEX_NAME FROM INFORMATION_SCHEMA.INDEX_COLUMNS WHERE TABLE_NAME = 'A' AND INDEX_NAME LIKE 'FK1_INDEX%'").isNotEmpty())
        assertTrue(c.refuses("CREATE TABLE " + "n".repeat(config.identifiers.maxChars!! + 1) + " (x INT)"))
        c.update("CREATE TABLE " + "n".repeat(config.identifiers.maxChars!!) + " (x INT)")
    }

    @TestFactory
    fun `all test models saved for H2 run in H2`(): List<DynamicTest> {
        val corpus = Path.of(System.getProperty("ermaster2.corpus"))
        assumeTrue(Files.isDirectory(corpus), "corpus/ not available")
        val files = TestCorpus.filesFor(Database.H2)
        return files.map { file ->
            DynamicTest.dynamicTest(TestCorpus.label(file)) {
                // most models are for PostgreSQL: saved for H2 as the app does it, without what the report lists for checking
                val diagram = TestCorpus.loadFor(file, Database.H2)
                assertEquals(emptyList(), ModelCheck.check(diagram).filter { it.isError }.map { it.message })
                val sql = H2DdlGenerator.generate(diagram, DdlOptions(dropTables = true))
                db { c ->
                    c.script(sql, TestCorpus.label(file).substringBeforeLast('.'))
                    c.script(sql, TestCorpus.label(file).substringBeforeLast('.'))
                    val back = H2Importer.import(c)
                    assertEquals(emptyList(), back.warnings)
                    val folded = diagram.withFoldedNames()
                    storedModel.assertKeeps(folded, back.diagram)
                    // the script that ran, with its names in capitals
                    val fromScript = DdlImporter.import(sql, Database.H2)
                    assertEquals(emptyList(), fromScript.warnings)
                    storedModel.assertKeeps(folded, fromScript.diagram)
                    ddlImport(c, H2DdlGenerator.generate(folded, DdlOptions(dropTables = true)), back.diagram, TestCorpus.label(file).substringBeforeLast('.'))
                }
            }
        }
    }

    private companion object {
        /** The keywords of H2's parser (`org.h2.util.ParserUtil.KEYWORDS`, the same in 2.3 and 2.6). */
        val KEYWORDS = """
            ALL AND ANY ARRAY AS ASYMMETRIC AUTHORIZATION BETWEEN BOTH CASE CAST CHECK CONSTRAINT CROSS CURRENT_CATALOG
            CURRENT_DATE CURRENT_PATH CURRENT_ROLE CURRENT_SCHEMA CURRENT_TIME CURRENT_TIMESTAMP CURRENT_USER DAY DEFAULT
            DISTINCT ELSE END EXCEPT EXISTS FALSE FETCH FOR FOREIGN FROM FULL GROUP GROUPS HAVING HOUR IF ILIKE IN INNER
            INTERSECT INTERVAL IS JOIN KEY LEADING LEFT LIKE LIMIT LOCALTIME LOCALTIMESTAMP MINUS MINUTE MONTH NATURAL NOT
            NULL OFFSET ON OR ORDER OVER PARTITION PRIMARY QUALIFY RANGE REGEXP RIGHT ROW ROWNUM ROWS SECOND SELECT
            SESSION_USER SET SOME SYMMETRIC SYSTEM_USER TABLE TO TOP TRAILING TRUE UESCAPE UNION UNIQUE UNKNOWN USER USING
            VALUE VALUES WHEN WHERE WINDOW WITH YEAR _ROWID_
        """.trim().split(Regex("""\s+"""))
    }
}

/** H2 of the test dependency (the newest supported version). */
class H2NewestDatabaseTest : H2DatabaseTest() {
    override val driver: Driver = org.h2.Driver()
    override val version = "newest"

    /** The app downloads the newest driver, whatever version wrote the user's file. */
    @Test
    fun `a file of the oldest version is read, and left as it is`(@TempDir dir: Path) {
        val file = dir.resolve("old.mv.db")
        val sql = H2DdlGenerator.generate(H2Samples.diagram)
        oldestDriver().connect("jdbc:h2:${dir.resolve("old").toAbsolutePath()}", Properties().apply { setProperty("user", "sa") }).use { c ->
            val script = Files.writeString(dir.resolve("old.sql"), sql).toAbsolutePath()
            c.createStatement().use { it.execute("RUNSCRIPT FROM '$script'") }
        }
        val before = Files.readAllBytes(file)
        val back = H2Importer.import(file, "sa", "", driver)
        assertEquals(emptyList(), back.warnings)
        storedModel.assertKeeps(H2Samples.diagram, back.diagram)
        assertContentEquals(before, Files.readAllBytes(file))
    }
}

internal fun oldestDriver(): Driver {
    val jar = Path.of(System.getProperty("ermaster2.h2.oldest") ?: error("ermaster2.h2.oldest is not set"))
    val loader = URLClassLoader(arrayOf(jar.toUri().toURL()), ClassLoader.getPlatformClassLoader())
    return loader.loadClass("org.h2.Driver").getDeclaredConstructor().newInstance() as Driver
}

/** The oldest supported H2, loaded from its jar (`ermaster2.h2.oldest`, set by the build). */
class H2OldestDatabaseTest : H2DatabaseTest() {
    override val driver: Driver = oldestDriver()
    override val version = "oldest"
}
