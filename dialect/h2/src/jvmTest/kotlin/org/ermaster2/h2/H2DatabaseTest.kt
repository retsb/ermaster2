package org.ermaster2.h2

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.dbimport.H2Importer
import org.ermaster2.dialect.DdlOptions
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.dialect.ViewAnalysis
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.ReferentialAction
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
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
        assertStored(diagram, back.diagram)
        ddlImport(c, sql, back.diagram, "japanese")
    }

    private fun sample(c: Connection, sql: String) {
        // DROP … IF EXISTS makes the script repeatable
        c.script(sql, "features")
        c.script(sql, "features")

        // the import reads back what the model says
        val back = H2Importer.import(c)
        assertEquals(emptyList(), back.warnings)
        assertEquals(Database.H2, back.diagram.database)
        assertStored(H2Samples.diagram, back.diagram)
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
            // a missing action reads RESTRICT in H2 2.3 and NO ACTION in 2.5; both act alike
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
     * The DDL import reads the export (the same script again) and what H2's `SCRIPT NODATA` writes (the same as the
     * database import, [fromDatabase]).
     */
    private fun ddlImport(c: Connection, sql: String, fromDatabase: Diagram, name: String) {
        val fromFile = DdlImporter.import(sql, Database.H2)
        assertEquals(emptyList(), fromFile.warnings)
        assertEquals(sql, H2DdlGenerator.generate(fromFile.diagram, DdlOptions(dropTables = true)))
        val dump = c.rows("SCRIPT NODATA NOPASSWORDS NOSETTINGS").joinToString("\n") { it.single().toString() }
        Files.writeString(outDir.resolve("$name-dump.sql"), dump)
        assertEquals(Database.H2, DdlImporter.guessDatabase(dump))
        val fromDump = DdlImporter.import(dump, Database.H2)
        assertEquals(emptyList(), fromDump.warnings)
        assertStored(fromDatabase, fromDump.diagram)
    }

    /** [actual] keeps what [expected] says; a failure lists only the lines that differ. */
    private fun assertStored(expected: Diagram, actual: Diagram) {
        val e = stored(expected)
        val a = stored(actual)
        assertEquals(e - a.toSet() to a - e.toSet(), emptyList<String>() to emptyList<String>(), "lines only in the model, lines only in H2")
        assertEquals(e, a)
    }

    /** What H2 keeps of a model, one line per element, independent of ids, order and spelling. */
    private fun stored(d: Diagram): List<String> {
        val tables = d.tables.associateBy { it.id }
        val columns = d.tables.flatMap { t -> t.columns.map { it.id to it.name } }.toMap()
        fun sql(text: String) = text.lowercase().replace(Regex("""[\s"]"""), "")
        fun type(t: String) = config.typeSystem.normalize(t).let { if (it == "char") "char(1)" else it }
        fun default(c: Column) = when (val v = c.default) {
            null -> ""
            is ColumnDefault.Literal -> "'${v.value}'"
            is ColumnDefault.Expression -> sql(v.sql)
        }
        fun columnCheck(raw: String) = Regex("""(?is)^\s*CHECK\s*\((.*)\)\s*$""").find(raw)?.groupValues?.get(1)

        // H2 treats RESTRICT like NO ACTION, and 2.3 reports a missing action as RESTRICT
        fun action(a: ReferentialAction?) = a?.takeIf { it != ReferentialAction.NO_ACTION && it != ReferentialAction.RESTRICT }
        return (d.tables.flatMap { t ->
            val name = listOfNotNull(t.schema, t.name).joinToString(".")
            if (t.isView) return@flatMap listOf("view $name -- ${t.comment}")
            listOf("table $name pk=${t.primaryKeyName} -- ${t.comment}") +
                t.columns.map { c ->
                    "column $name.${c.name} ${type(c.type)} nn=${c.notNull || c.primaryKey} pk=${c.primaryKey} ${c.identity} default=${default(c)} " +
                        "raw=${sql(c.rawConstraint.takeIf { columnCheck(it) == null }.orEmpty())} -- ${c.comment}"
                } +
                // H2 stores a CHECK on a column as one of the table
                t.columns.mapNotNull { c -> columnCheck(c.rawConstraint)?.let { "check $name null ${sql(it).removeSurrounding("(", ")")}" } } +
                (t.columns.filter { it.unique }.map { Triple(it.uniqueName, listOf(it.name), false) } +
                    t.uniqueConstraints.map { u -> Triple(u.name, u.columnIds.map(columns::getValue), u.nullsNotDistinct) })
                    .map { (n, cols, nnd) -> "unique $name $n $cols nnd=$nnd" } +
                t.checkConstraints.map { "check $name ${it.name} ${sql(it.expression).removeSurrounding("(", ")")}" } +
                // the export skips an index without columns (the model check warns)
                t.indexes.filter { it.columns.isNotEmpty() }.map { i ->
                    "index $name.${i.name} unique=${i.unique} method=${i.method} nnd=${i.nullsNotDistinct} " +
                        i.columns.map { columns.getValue(it.columnId!!) + if (it.descending) " DESC" else "" } + " -- ${i.comment}"
                }
        } + d.relationships.map { r ->
            "fk ${r.name} ${tables.getValue(r.childTableId).name} -> ${tables.getValue(r.parentTableId).name} " +
                r.columns.map { columns.getValue(it.childColumnId) + "=" + columns.getValue(it.parentColumnId) } + " ${action(r.onUpdate)} ${action(r.onDelete)}"
        }).sorted()
    }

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
        val files = TestCorpus.modelFiles()
        return files.map { file ->
            DynamicTest.dynamicTest(file.name) {
                // the corpus is PostgreSQL: saved for H2 as the app does it, without what the report lists for checking
                val diagram = TestCorpus.loadFor(file, Database.H2)
                assertEquals(emptyList(), ModelCheck.check(diagram).filter { it.isError }.map { it.message })
                val sql = H2DdlGenerator.generate(diagram, DdlOptions(dropTables = true))
                db { c ->
                    c.script(sql, file.nameWithoutExtension)
                    c.script(sql, file.nameWithoutExtension)
                    val back = H2Importer.import(c)
                    assertEquals(emptyList(), back.warnings)
                    assertStored(diagram, back.diagram)
                    ddlImport(c, sql, back.diagram, file.nameWithoutExtension)
                }
            }
        }
    }

    private companion object {
        /** The keywords of H2's parser (`org.h2.util.ParserUtil.KEYWORDS`, the same in 2.3 and 2.5). */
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
}

/** The oldest supported H2, loaded from its jar (`ermaster2.h2.oldest`, set by the build). */
class H2OldestDatabaseTest : H2DatabaseTest() {
    override val driver: Driver = run {
        val jar = Path.of(System.getProperty("ermaster2.h2.oldest") ?: error("ermaster2.h2.oldest is not set"))
        val loader = URLClassLoader(arrayOf(jar.toUri().toURL()), ClassLoader.getPlatformClassLoader())
        loader.loadClass("org.h2.Driver").getDeclaredConstructor().newInstance() as Driver
    }
    override val version = "oldest"
}
