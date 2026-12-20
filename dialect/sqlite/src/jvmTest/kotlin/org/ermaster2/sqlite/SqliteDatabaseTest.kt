package org.ermaster2.sqlite

import org.ermaster2.dialect.DdlOptions
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.edit.DatabaseConversion
import org.ermaster2.dialect.ViewAnalysis
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.dbimport.SqliteImporter
import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.erm.ErmImporter
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.ReferentialAction
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.sqlite.SQLiteConnection
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Runs the generated DDL in a real SQLite (in-memory, inside the test process) and reads the result back. */
class SqliteDatabaseTest {

    private val config = SqliteDialect.config
    private val outDir = Path.of("build/test-output/sql")

    private fun <T> db(block: (Connection) -> T): T = DriverManager.getConnection("jdbc:sqlite::memory:").use(block)

    /** Runs a script with several statements. */
    private fun Connection.script(sql: String) {
        (this as SQLiteConnection).database._exec(sql)
    }

    private fun Connection.rows(sql: String): List<Map<String, Any?>> = createStatement().use { st ->
        st.executeQuery(sql).use { rs ->
            val names = (1..rs.metaData.columnCount).map { rs.metaData.getColumnName(it) }
            buildList { while (rs.next()) add(names.associateWith { rs.getObject(it) }) }
        }
    }

    private fun Connection.update(sql: String) = createStatement().use { it.executeUpdate(sql) }

    @Test
    fun `the sample model runs and SQLite stores what the model says`() = db { c ->
        val sql = SqliteDdlGenerator.generate(SqliteSamples.diagram, DdlOptions(dropTables = true))
        Files.createDirectories(outDir)
        Files.writeString(outDir.resolve("features.sql"), sql)
        c.script(sql)
        c.script(sql) // DROP … IF EXISTS makes the script repeatable

        val tables = c.rows("PRAGMA table_list").associateBy { it["name"] }
        assertEquals(1, tables.getValue("purchase")["strict"])
        assertEquals(1, tables.getValue("tag")["wr"])
        assertEquals(0, tables.getValue("customer")["strict"])

        val columns = c.rows("PRAGMA table_info(customer)").map { "${it["name"]} ${it["type"]} nn=${it["notnull"]} pk=${it["pk"]} default=${it["dflt_value"]}" }
        assertEquals(
            listOf(
                "id INTEGER nn=1 pk=1 default=null", "email TEXT nn=1 pk=0 default=null", "created TEXT nn=0 pk=0 default=CURRENT_TIMESTAMP",
                "status TEXT nn=0 pk=0 default='new'", "Order INTEGER nn=0 pk=0 default=null",
            ),
            columns,
        )
        val fks = c.rows("PRAGMA foreign_key_list(purchase)").map { "${it["table"]} ${it["from"]}→${it["to"]} ${it["on_delete"]}" }
        assertEquals(listOf("customer customer_id→id CASCADE"), fks)
        val selfFk = c.rows("PRAGMA foreign_key_list(tag)").single()
        assertEquals(listOf("tag", "parent", "name", "CASCADE", "SET NULL"), listOf(selfFk["table"], selfFk["from"], selfFk["to"], selfFk["on_update"], selfFk["on_delete"]))
        val indexes = c.rows("PRAGMA index_list(customer)").associateBy { it["name"] }
        assertEquals(1, indexes.getValue("customer_status")["partial"])
        assertEquals(1, indexes.getValue("customer_lower_email")["unique"])
        val stored = c.rows("SELECT sql FROM sqlite_schema WHERE name = 'customer'").single()["sql"] as String
        assertTrue("-- login" in stored && "-- Customers of the shop" in stored, "comments are kept in the schema: $stored")

        // behavior: AUTOINCREMENT, STRICT, foreign keys (the script switched them on), defaults, check constraint
        c.update("INSERT INTO customer (email) VALUES ('a@example.org')")
        assertEquals(1, c.rows("SELECT seq FROM sqlite_sequence WHERE name = 'customer'").single()["seq"])
        assertEquals("new", c.rows("SELECT status FROM customer").single()["status"])
        c.update("INSERT INTO purchase (customer_id, amount, note) VALUES (1, 9.5, x'00')")
        assertFailsWith<SQLException> { c.update("INSERT INTO purchase (customer_id, amount) VALUES (1, 'nine')") }
        assertFailsWith<SQLException> { c.update("INSERT INTO purchase (customer_id) VALUES (42)") }
        assertFailsWith<SQLException> { c.update("INSERT INTO customer (email, status) VALUES ('b@example.org', 'odd')") }
        assertFailsWith<SQLException> { c.update("INSERT INTO customer (email) VALUES ('A@EXAMPLE.ORG')") } // NOCASE unique
        c.update("DELETE FROM customer")
        assertEquals(0, c.rows("SELECT count(*) AS n FROM purchase").single()["n"])

        // view columns derived without a database match what SQLite reports
        val derived = (ViewColumns.analyze(SqliteSamples.diagram, SqliteSamples.view) as ViewAnalysis.Columns).columns
        val actual = c.rows("PRAGMA table_info(active_customer)").map { it["name"] to it["type"] }
        assertEquals(actual, derived.map { it.name to (it.type ?: "") })
    }

    @Test
    fun `reserved words of the configuration are exactly those SQLite refuses as plain names`() = db { c ->
        val refused = KEYWORDS.filter { word ->
            listOf("CREATE TABLE t_$word ($word INTEGER)", "CREATE TABLE $word (x INTEGER)").any { sql ->
                try {
                    c.update(sql); false
                } catch (_: SQLException) {
                    true
                } finally {
                    c.script("DROP TABLE IF EXISTS t_$word; DROP TABLE IF EXISTS \"$word\";")
                }
            }
        }.toSet()
        assertEquals(refused.sorted(), config.identifiers.reserved.sorted())
        // quoted, every keyword is a valid name
        KEYWORDS.forEach { c.update("CREATE TABLE ${config.naming.quote(it)} (${config.naming.quote(it)} INTEGER)") }
    }

    @Test
    fun `types judged by the configuration behave so in SQLite`() = db { c ->
        // AUTOINCREMENT exactly where the type system allows it
        listOf("INTEGER", "integer", "INT", "BIGINT", "TEXT").forEachIndexed { i, type ->
            val sql = "CREATE TABLE auto_$i (x $type PRIMARY KEY AUTOINCREMENT)"
            if (config.typeSystem.identityAllowed(type)) c.update(sql) else assertFailsWith<SQLException>(type) { c.update(sql) }
        }
        // STRICT tables accept exactly the configured types
        config.types.strictTypes.forEachIndexed { i, type -> c.update("CREATE TABLE strict_$i (x $type) STRICT") }
        listOf("VARCHAR(10)", "DATETIME", "BOOLEAN", "NUMERIC").forEachIndexed { i, type ->
            assertTrue(!config.typeSystem.allowedInStrictTable(type), type)
            assertFailsWith<SQLException>(type) { c.update("CREATE TABLE not_strict_$i (x $type) STRICT") }
        }
        // every suggested type works in a normal table, and its affinity is what SQLite says
        config.types.builtIn.forEachIndexed { i, type ->
            c.update("CREATE TABLE types_$i (x $type)")
            c.update("INSERT INTO types_$i VALUES ('12')")
            val stored = c.rows("SELECT typeof(x) AS t FROM types_$i").single()["t"]
            val expected = when (config.typeSystem.affinity(type)) {
                "INTEGER", "NUMERIC" -> "integer"
                "REAL" -> "real"
                else -> "text"
            }
            assertEquals(expected, stored, type)
        }
    }

    @TestFactory
    fun `all test models run in SQLite and are read back by the SQLite import`(): List<DynamicTest> {
        val testdata = Path.of(System.getProperty("ermaster2.testdata"))
        assumeTrue(Files.isDirectory(testdata), "testdata/ nicht vorhanden")
        val files = Files.walk(testdata).use { s -> s.filter { it.extension == "erm" }.sorted().toList() }
        return files.map { file ->
            DynamicTest.dynamicTest(file.name) {
                // the corpus is PostgreSQL: saved for SQLite as the app does it; free-text constraints left are listed for
                // checking (the corpus has one over a column that does not exist) and stay out
                val converted = DatabaseConversion.convert(ErmImporter.import(file).diagram, Database.SQLITE).diagram
                val diagram = converted.copy(tables = converted.tables.map { it.copy(rawConstraints = emptyList()) })
                val errors = ModelCheck.check(diagram).filter { it.isError }
                val sql = SqliteDdlGenerator.generate(diagram)
                Files.createDirectories(outDir)
                Files.writeString(outDir.resolve(file.name.removeSuffix(".erm") + ".sql"), sql)
                assertEquals(emptyList(), errors.map { it.message })
                val (back, schema) = db { c ->
                    c.script(sql)
                    SqliteImporter.import(c) to c.rows("SELECT sql FROM sqlite_schema WHERE sql IS NOT NULL").joinToString(";\n") { it["sql"].toString() }
                }
                assertEquals(emptyList(), back.warnings)
                assertEquals(stored(diagram), stored(back.diagram))
                // the DDL file import reads the export (same script again) and what SQLite stored (like sqlite3 .schema)
                val fromFile = DdlImporter.import(sql, Database.SQLITE)
                assertEquals(emptyList(), fromFile.warnings)
                assertEquals(sql, SqliteDdlGenerator.generate(fromFile.diagram))
                val fromSchema = DdlImporter.import(schema, Database.SQLITE)
                assertEquals(emptyList(), fromSchema.warnings)
                assertEquals(stored(back.diagram), stored(fromSchema.diagram))
            }
        }
    }

    @Test
    fun `Japanese names need no quotes and come back unchanged`() {
        val diagram = japaneseNames(Database.SQLITE, "INTEGER", "TEXT")
        val sql = SqliteDdlGenerator.generate(diagram, DdlOptions(dropTables = true))
        assertTrue("CREATE TABLE 顧客\n" in sql && '"' !in sql, sql)
        val (back, schema) = db { c ->
            c.script(sql)
            SqliteImporter.import(c) to c.rows("SELECT sql FROM sqlite_schema WHERE sql IS NOT NULL").joinToString(";\n") { it["sql"].toString() }
        }
        assertEquals(emptyList(), back.warnings)
        assertEquals(stored(diagram), stored(back.diagram))
        val fromFile = DdlImporter.import(sql, Database.SQLITE)
        assertEquals(emptyList(), fromFile.warnings)
        assertEquals(sql, SqliteDdlGenerator.generate(fromFile.diagram, DdlOptions(dropTables = true)))
        val fromSchema = DdlImporter.import(schema, Database.SQLITE)
        assertEquals(emptyList(), fromSchema.warnings)
        assertEquals(stored(back.diagram), stored(fromSchema.diagram))
    }

    /** What SQLite keeps of a model, one line per element, independent of ids, order and what the export leaves out. */
    private fun stored(d: Diagram): List<String> {
        val tables = d.tables.associateBy { it.id }
        val columns = d.tables.flatMap { t -> t.columns.map { it.id to it.name } }.toMap()
        fun action(a: ReferentialAction?) = a?.takeIf { it != ReferentialAction.NO_ACTION }
        return (d.tables.flatMap { t ->
            listOf("table ${t.name} -- ${t.comment.trim().replace(Regex("""\s*\R\s*"""), " ")}") +
                t.columns.map { c ->
                    "column ${t.name}.${c.name} ${c.type} nn=${c.notNull} pk=${c.primaryKey} -- ${c.comment.trim().replace(Regex("""\s*\R\s*"""), " ")}"
                } +
                (t.columns.filter { it.unique }.map { setOf(it.name) } + t.uniqueConstraints.map { u -> u.columnIds.map(columns::getValue).toSet() })
                    // UNIQUE on exactly the primary key is redundant: SQLite keeps no index for it
                    .filter { it != t.primaryKey.map { c -> c.name }.toSet() }
                    .map { "unique ${t.name} ${it.sorted()}" } +
                t.checkConstraints.filter { it.expression.isNotBlank() }.map { "check ${t.name} ${it.name} ${it.expression.trim()}" } +
                t.indexes.filter { it.columns.isNotEmpty() }.map { i ->
                    "index ${t.name}.${i.name} unique=${i.unique} " + i.columns.map { (it.columnId?.let(columns::getValue) ?: it.expression) + if (it.descending) " DESC" else "" } + " where=${i.where}"
                }
        } + d.relationships.map { r ->
            "fk ${tables.getValue(r.childTableId).name} -> ${tables.getValue(r.parentTableId).name} " +
                r.columns.map { columns.getValue(it.childColumnId) + "=" + columns.getValue(it.parentColumnId) } + " ${action(r.onUpdate)} ${action(r.onDelete)}"
        }).sorted()
    }

    private companion object {
        /** All keywords of SQLite (https://sqlite.org/lang_keywords.html). */
        val KEYWORDS = """
            ABORT ACTION ADD AFTER ALL ALTER ALWAYS ANALYZE AND AS ASC ATTACH AUTOINCREMENT BEFORE BEGIN BETWEEN BY CASCADE
            CASE CAST CHECK COLLATE COLUMN COMMIT CONFLICT CONSTRAINT CREATE CROSS CURRENT CURRENT_DATE CURRENT_TIME
            CURRENT_TIMESTAMP DATABASE DEFAULT DEFERRABLE DEFERRED DELETE DESC DETACH DISTINCT DO DROP EACH ELSE END ESCAPE
            EXCEPT EXCLUDE EXCLUSIVE EXISTS EXPLAIN FAIL FILTER FIRST FOLLOWING FOR FOREIGN FROM FULL GENERATED GLOB GROUP
            GROUPS HAVING IF IGNORE IMMEDIATE IN INDEX INDEXED INITIALLY INNER INSERT INSTEAD INTERSECT INTO IS ISNULL JOIN
            KEY LAST LEFT LIKE LIMIT MATCH MATERIALIZED NATURAL NO NOT NOTHING NOTNULL NULL NULLS OF OFFSET ON OR ORDER
            OTHERS OUTER OVER PARTITION PLAN PRAGMA PRECEDING PRIMARY QUERY RAISE RANGE RECURSIVE REFERENCES REGEXP REINDEX
            RELEASE RENAME REPLACE RESTRICT RETURNING RIGHT ROLLBACK ROW ROWS SAVEPOINT SELECT SET TABLE TEMP TEMPORARY THEN
            TIES TO TRANSACTION TRIGGER UNBOUNDED UNION UNIQUE UPDATE USING VACUUM VALUES VIEW VIRTUAL WHEN WHERE WINDOW
            WITH WITHOUT
        """.trim().split(Regex("""\s+"""))
    }
}
