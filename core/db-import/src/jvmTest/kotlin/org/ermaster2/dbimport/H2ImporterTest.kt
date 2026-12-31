package org.ermaster2.dbimport

import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import java.nio.file.Files
import java.security.MessageDigest
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What the H2 import makes of the catalog, in H2 2.6 in-process. The round trip of the export (sample model and test
 * corpus, H2 2.3 and 2.6) is in the database test of `dialect/h2`.
 */
class H2ImporterTest {

    private fun import(vararg statements: String, schemas: List<String> = emptyList()): DbImportResult =
        DriverManager.getConnection("jdbc:h2:mem:", "sa", "").use { c ->
            c.run(*statements)
            H2Importer.import(c, schemas)
        }

    private fun Connection.run(vararg statements: String) = createStatement().use { st -> statements.forEach { st.execute(it) } }

    private fun Diagram.t(name: String): Table = tables.single { it.name == name }

    @Test
    fun `types are spelled as in the configuration`() {
        val result = import(
            "CREATE TABLE t (a char, b char(5), c varchar, d varchar(10), e decfloat, f decfloat(10), g time, h time(3), i timestamp(0), " +
                "j timestamp, k time with time zone, l timestamp(3) with time zone, m binary(4), n varbinary, o varbinary(8), p blob, q clob(1000), " +
                "r json, s json(200), u numeric, v numeric(5), w numeric(4,1), x double precision, y float(10), z geometry(point, 4326), " +
                "aa geometry, ab interval year, ac interval hour(4) to second(3), ad integer array[3], ae varchar(5) array array, " +
                "af enum('a', 'it''s'), ag tinyint, ah uuid, ai varchar_ignorecase(20), aj java_object, ak interval day to second)",
        )
        assertEquals(
            listOf(
                "char(1)", "char(5)", "varchar", "varchar(10)", "decfloat", "decfloat(10)", "time", "time(3)", "timestamp(0)", "timestamp",
                "time with time zone", "timestamp(3) with time zone", "binary(4)", "varbinary", "varbinary(8)", "blob", "clob(1000)", "json", "json(200)",
                "numeric", "numeric(5)", "numeric(4,1)", "double precision", "real", "geometry(point,4326)", "geometry", "interval year",
                "interval hour(4) to second(3)", "integer array[3]", "varchar(5) array array", "enum('a','it''s')", "tinyint", "uuid",
                "varchar_ignorecase(20)", "java_object", "interval day to second",
            ),
            result.diagram.t("t").columns.map { it.type },
        )
        assertEquals(emptyList(), result.warnings)
    }

    @Test
    fun `names H2 folded to upper case come back in lower case, others stay`() {
        val result = import(
            "CREATE SCHEMA shop",
            "CREATE TABLE shop.item (id integer, \"Order\" integer, \"value\" integer, \"VALUE\" integer, \"x-y\" integer, " +
                "CONSTRAINT item_pk PRIMARY KEY (id), CONSTRAINT \"Positive\" CHECK (\"Order\" > 0 AND id > 0 AND \"value\" > 0))",
            "CREATE TABLE \"lower\" (x integer)",
            "CREATE TABLE plain (y integer)",
        )
        val item = result.diagram.t("item")
        assertEquals("shop", item.schema)
        assertEquals("item_pk", item.primaryKeyName)
        assertEquals(listOf("id", "Order", "value", "VALUE", "x-y"), item.columns.map { it.name })
        assertEquals("Positive", item.checkConstraints.single().name)
        assertEquals("\"Order\" > 0 AND id > 0 AND \"value\" > 0", item.checkConstraints.single().expression.replace(Regex("[()]"), "").replace(Regex("""\s+"""), " "))
        assertNull(result.diagram.t("plain").schema, "PUBLIC is the default schema")
        // a lower-case name created with quotes does not survive the export: the import says so
        assertEquals(
            listOf("1 Name(n) in Kleinbuchstaben angelegt: lower. Der Export schreibt sie ohne Anführungszeichen; H2 legt sie dann in Großbuchstaben an."),
            result.warnings,
        )
    }

    @Test
    fun `defaults, generated columns and ON UPDATE`() {
        val c = import(
            "CREATE SEQUENCE seq",
            "CREATE TABLE t (a varchar(5) DEFAULT 'it''s', b integer DEFAULT 0, c boolean DEFAULT TRUE, d timestamp DEFAULT CURRENT_TIMESTAMP, " +
                "e integer array DEFAULT ARRAY[1, 2], f integer GENERATED ALWAYS AS (b + 1), g timestamp ON UPDATE CURRENT_TIMESTAMP, " +
                "h integer DEFAULT NEXT VALUE FOR seq, i bigint GENERATED ALWAYS AS IDENTITY)",
        )
        val cols = c.diagram.t("t").columns.associateBy { it.name }
        assertEquals(ColumnDefault.Literal("it's"), cols.getValue("a").default)
        assertEquals(ColumnDefault.Expression("0"), cols.getValue("b").default)
        assertEquals(ColumnDefault.Expression("TRUE"), cols.getValue("c").default)
        assertEquals(ColumnDefault.Expression("CURRENT_TIMESTAMP"), cols.getValue("d").default)
        assertEquals(ColumnDefault.Expression("ARRAY [1, 2]"), cols.getValue("e").default)
        assertEquals(null to "GENERATED ALWAYS AS (b + 1)", cols.getValue("f").default to cols.getValue("f").rawConstraint)
        assertEquals("ON UPDATE CURRENT_TIMESTAMP", cols.getValue("g").rawConstraint)
        assertTrue((cols.getValue("h").default as ColumnDefault.Expression).sql.contains("seq", ignoreCase = true))
        assertEquals("ALWAYS", cols.getValue("i").identity?.name)
        assertEquals(listOf("1 Sequenz(en) nicht übernommen: PUBLIC.SEQ"), c.warnings)
    }

    @Test
    fun `objects the model has no place for are reported`() {
        val result = import(
            "CREATE DOMAIN email AS varchar(100) CHECK (VALUE LIKE '%@%')",
            "CREATE TABLE person (id integer PRIMARY KEY, mail email)",
            "CREATE SYNONYM people FOR person",
            "CREATE CONSTANT answer VALUE 42",
            "CREATE TABLE src (id integer)",
            "CREATE MATERIALIZED VIEW mv AS SELECT id FROM src",
        )
        assertEquals("email", result.diagram.t("person").columns.last().type)
        assertEquals(listOf("mv", "person", "src"), result.diagram.tables.map { it.name }.sorted(), "the storage MV\$1 of the materialized view stays out")
        val mv = result.diagram.t("mv")
        assertEquals(true to "", mv.view!!.materialized to mv.view!!.sql)
        assertEquals(
            listOf(
                "1 Domain(s) nicht übernommen (Spalten behalten den Namen als Typ): EMAIL",
                "Materialisierte View „public.mv“: H2 gibt ihre Abfrage nicht heraus; bitte im Modell eintragen.",
                "1 Synonym(e) nicht übernommen: PUBLIC.PEOPLE",
                "1 Konstante(n) nicht übernommen: PUBLIC.ANSWER",
            ),
            result.warnings,
        )
    }

    @Test
    fun `an index with another place of the NULLs is reported`() {
        val result = import(
            "CREATE TABLE t (a integer, b integer)",
            "CREATE INDEX usual ON t (a NULLS FIRST, b DESC NULLS LAST)",
            "CREATE INDEX other ON t (a NULLS LAST, b DESC NULLS FIRST)",
        )
        assertEquals(listOf("Index „other“ (public.t): COLLATE und NULLS FIRST/LAST werden nicht übernommen: a NULLS LAST, b DESC NULLS FIRST"), result.warnings)
    }

    @Test
    fun `only the chosen schemas are read, given as in the model`() {
        val statements = arrayOf("CREATE SCHEMA a", "CREATE SCHEMA b", "CREATE TABLE a.x (id integer)", "CREATE TABLE b.y (id integer)")
        assertEquals(listOf("x"), import(*statements, schemas = listOf("a")).diagram.tables.map { it.name })
        assertEquals(listOf("y"), import(*statements, schemas = listOf("B")).diagram.tables.map { it.name })
        assertEquals(listOf("Schema nicht gefunden: c"), import(*statements, schemas = listOf("c")).warnings)
    }

    @Test
    fun `a database file is read without being changed, and none is created where there is none`() {
        val dir = Files.createTempDirectory("h2-import")
        try {
            val base = dir.resolve("app")
            DriverManager.getConnection("jdbc:h2:$base", "sa", "").use { it.run("CREATE TABLE item (id integer PRIMARY KEY)") }
            val file = dir.resolve("app.mv.db")
            fun hash() = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)).toList()
            val before = hash()
            val driver = org.h2.Driver()
            assertEquals(listOf("item"), H2Importer.import(file, "sa", "", driver).diagram.tables.map { it.name })
            assertEquals(before, hash())
            // also while another connection has the file open
            DriverManager.getConnection("jdbc:h2:$base", "sa", "").use {
                assertEquals(listOf("item"), H2Importer.import(file, "sa", "", driver).diagram.tables.map { t -> t.name })
            }
            assertFailsWith<SQLException> { H2Importer.import(file, "sa", "wrong", driver) }
            assertFailsWith<SQLException> { H2Importer.import(dir.resolve("missing.mv.db"), "sa", "", driver) }
            assertFalse(Files.exists(dir.resolve("missing.mv.db")))
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `server URL`() {
        assertEquals("jdbc:h2:tcp://db.example.org:9092/~/app;ACCESS_MODE_DATA=r;IFEXISTS=TRUE", H2Importer.url(ServerConnection("db.example.org", 9092, "~/app")))
        assertEquals(Database.H2, import("CREATE TABLE t (x integer)").diagram.database)
    }
}
