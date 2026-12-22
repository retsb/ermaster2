package org.ermaster2.erm

import org.ermaster2.dialect.ModelCheck
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.ViewDefinition
import kotlin.test.assertEquals

/**
 * A model with the default schema `sales` and one table of its own schema `archive` (#89): the database tests run its
 * export while the connection works in another schema, and check that everything lands where the model says.
 */
class DefaultSchemaModel(database: Database, integer: String, text: String) {

    val diagram = Diagram(
        tables = listOf(
            Table(
                "t1", "customer", Bounds(0, 0), comment = "Buyers",
                columns = listOf(Column("c1", "id", integer, notNull = true, primaryKey = true), Column("c2", "email", text, comment = "login")),
                indexes = listOf(Index("i1", "customer_email", columns = listOf(IndexColumn("c2")))),
            ),
            Table(
                "t2", "invoice", Bounds(300, 0),
                columns = listOf(Column("d1", "id", integer, notNull = true, primaryKey = true), Column("d2", "customer_id", integer, notNull = true)),
            ),
            Table("t3", "old_invoice", Bounds(600, 0), schema = "archive", columns = listOf(Column("e1", "id", integer, notNull = true, primaryKey = true))),
            Table("v1", "customer_mail", Bounds(0, 300), view = ViewDefinition("SELECT c.email FROM sales.customer c")),
        ),
        relationships = listOf(Relationship("r1", "invoice_customer", parentTableId = "t1", childTableId = "t2", columns = listOf(ColumnPair("d2", "c1")))),
        database = database,
        defaultSchema = "sales",
    )

    init {
        assertEquals(emptyList(), ModelCheck.check(diagram).filter { it.isError }.map { it.message })
    }

    /** [back] is the model read from the database or a script: the same default schema, the same tables with one of their own. */
    fun check(back: Diagram) {
        assertEquals("sales", back.defaultSchema)
        assertEquals(diagram.tables.map { diagram.displayName(it) }.sorted(), back.tables.map { back.displayName(it) }.sorted())
        assertEquals(listOf("archive.old_invoice"), back.tables.filter { it.schema != null }.map { "${it.schema}.${it.name}" })
    }
}
