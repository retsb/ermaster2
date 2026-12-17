package org.ermaster2.mysql

import org.ermaster2.dialect.ModelCheck
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The MySQL sample for MariaDB, without the index over an expression, plus what MariaDB has of its own; also used by [MariadbDatabaseTest]. */
internal object MariadbSamples {
    val document = Table(
        "t4", "document", Bounds(0, 600), comment = "Documents, versioned",
        columns = listOf(
            Column("d1", "id", "uuid", notNull = true, primaryKey = true, default = ColumnDefault.Expression("uuid()")),
            Column("d2", "customer_id", "bigint"),
            Column("d3", "address", "inet6"),
            Column("d4", "body", "text", unique = true, comment = "unique over TEXT: a hash index"),
            Column("d5", "data", "json", default = ColumnDefault.Literal("{}")),
            Column("d6", "pages", "int", notNull = true, default = ColumnDefault.Expression("1"), rawConstraint = "CHECK (pages > 0)"),
        ),
        indexes = listOf(Index("i4", "document_body", columns = listOf(IndexColumn("d4")))),
        rawOptions = "WITH SYSTEM VERSIONING",
    )
    val customer = MysqlSamples.customer.copy(indexes = MysqlSamples.customer.indexes.filter { i -> i.columns.all { it.expression == null } })
    val diagram = MysqlSamples.diagram.copy(
        database = Database.MARIADB,
        tables = MysqlSamples.diagram.tables.map { if (it.id == customer.id) customer else it } + document,
        relationships = MysqlSamples.diagram.relationships +
            Relationship("r3", "document_customer", "t1", "t4", listOf(ColumnPair("d2", "c1")), onDelete = ReferentialAction.SET_NULL),
    )
}

class MariadbDdlGeneratorTest {

    private val sql = MysqlDdlGenerator.generate(MariadbSamples.diagram).also {
        java.nio.file.Files.createDirectories(java.nio.file.Path.of("build/test-output/sql/mariadb"))
        java.nio.file.Files.writeString(java.nio.file.Path.of("build/test-output/sql/mariadb/features-preview.sql"), it)
    }

    @Test
    fun `MariaDB takes literal defaults for TEXT and JSON as they are`() {
        assertTrue("\tnote text DEFAULT 'none',\n" in sql, sql)
        assertTrue("\tdata json DEFAULT '{}',\n" in sql, sql)
        assertTrue("\tid uuid NOT NULL DEFAULT (uuid()),\n" in sql, sql)
        assertTrue("\tpages int NOT NULL DEFAULT 1 CHECK (pages > 0),\n" in sql, sql)
        assertTrue(") COMMENT = 'Documents, versioned' WITH SYSTEM VERSIONING;\n" in sql, sql)
    }

    @Test
    fun `an index over an expression is left out, with a warning`() {
        val d = MariadbSamples.diagram.copy(tables = MariadbSamples.diagram.tables.map { if (it.id == "t1") MysqlSamples.customer else it })
        val out = MysqlDdlGenerator.generate(d)
        assertTrue("customer_lower_email" !in out, out)
        assertTrue("CREATE INDEX customer_status ON customer (status, created DESC) COMMENT 'for the status list';" in out, out)
        assertEquals(
            listOf("Index customer_lower_email (customer): Ausdrücke im Index gibt es in MariaDB nicht, wird beim Export ignoriert"),
            ModelCheck.check(d).map { it.message }.filter { "lower_email" in it },
        )
    }

    @Test
    fun `the sample model passes the model check`() {
        assertEquals(
            listOf("Spalte customer.Order: Name muss in SQL in Anführungszeichen stehen (Großbuchstaben, Sonderzeichen oder reserviertes Wort)"),
            ModelCheck.check(MariadbSamples.diagram).map { it.message },
        )
    }
}
