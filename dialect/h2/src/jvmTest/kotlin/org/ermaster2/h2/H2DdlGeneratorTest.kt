package org.ermaster2.h2

import org.ermaster2.dialect.DdlOptions
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class H2DdlGeneratorTest {

    @Test
    fun `the sample model gives the expected script`() {
        // Git on Windows checks the file out with CRLF
        val expected = javaClass.getResource("/h2-features.sql")!!.readText().replace("\r\n", "\n")
        assertEquals(expected.trimEnd(), H2DdlGenerator.generate(H2Samples.diagram, DdlOptions(dropTables = true)).trimEnd())
    }

    @Test
    fun `lower-case names stay unquoted, others are quoted`() {
        val sql = H2DdlGenerator.generate(H2Samples.diagram)
        assertTrue("CREATE TABLE shop.customer\n" in sql, sql)
        assertTrue("\t\"Order\" integer,\n" in sql && "\t\"value\" numeric(10,2),\n" in sql, sql)
    }

    @Test
    fun `options leave out what they switch off`() {
        val sql = H2DdlGenerator.generate(H2Samples.diagram, DdlOptions(createSchemas = false, foreignKeys = false, indexes = false, comments = false))
        listOf("CREATE SCHEMA", "DROP ", "FOREIGN KEY", "CREATE INDEX", "COMMENT ON").forEach { assertTrue(it !in sql, "$it in $sql") }
    }

    @Test
    fun `what H2 lacks is left out and reported by the model check`() {
        val t = Table(
            "t1", "item", Bounds(0, 0),
            columns = listOf(Column("c1", "id", "integer", primaryKey = true), Column("c2", "name", "varchar(20)", collation = "en"), Column("c3", "code", "varchar(5)")),
            indexes = listOf(
                Index("i1", "item_lower", columns = listOf(IndexColumn(null, expression = "lower(name)")), comment = "skipped"),
                Index("i2", "item_partial", columns = listOf(IndexColumn("c2")), includeColumnIds = listOf("c3"), where = "code <> ''", options = "fillfactor = 90"),
            ),
            uniqueConstraints = listOf(UniqueConstraint("u1", "item_code", listOf("c3"), deferrable = true)),
        )
        val mv = Table("v1", "item_count", Bounds(0, 0), view = ViewDefinition("SELECT COUNT(*) AS n FROM item", materialized = true))
        val d = Diagram(tables = listOf(t, mv), database = Database.H2)
        val sql = H2DdlGenerator.generate(d, DdlOptions(dropTables = true))
        assertTrue("CREATE VIEW item_count AS\n" in sql && "DROP VIEW IF EXISTS item_count CASCADE;" in sql, sql)
        assertTrue("\tname varchar(20),\n" in sql, sql)
        assertTrue("CONSTRAINT item_code UNIQUE (code)\n" in sql, sql)
        assertTrue("CREATE INDEX item_partial ON item (name);" in sql, sql)
        listOf("item_lower", "COLLATE", "INCLUDE", "WHERE", "WITH", "DEFERRABLE", "MATERIALIZED").forEach { assertTrue(it !in sql, "$it in $sql") }
        val messages = ModelCheck.check(d).map { it.message }
        listOf("Ausdrücke im Index", "INCLUDE", "WHERE", "Index-Optionen (WITH)", "COLLATE", "DEFERRABLE", "materialisierte Views gibt es in H2 nicht").forEach { word -> assertTrue(messages.any { word in it }, "$word: $messages") }
    }
}
