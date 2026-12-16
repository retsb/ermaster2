package org.ermaster2.edit

import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Note
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import kotlin.test.Test
import kotlin.test.assertEquals

class DiagramSearchTest {

    private val d = Diagram(
        tables = listOf(
            Table("t1", "customer", Bounds(0, 0), comment = "Buyers", columns = listOf(Column("c1", "id", "bigint"), Column("c2", "email", "text", comment = "login"))),
            Table("t2", "order", Bounds(0, 200), columns = listOf(Column("o1", "customer_id", "bigint"))),
        ),
        relationships = listOf(Relationship("r1", "fk_order_customer", "t1", "t2", listOf(ColumnPair("o1", "c1")))),
        notes = listOf(Note("n1", "Customers are\nprivate persons", Bounds(300, 0))),
    )

    @Test
    fun `finds tables, columns, notes and relationships ignoring case`() {
        assertEquals(
            listOf(
                DiagramSearch.Match("t1", "Tabelle customer"),
                DiagramSearch.Match("t2", "Spalte order.customer_id", "o1"),
                DiagramSearch.Match("n1", "Notiz „Customers are“"),
                DiagramSearch.Match("r1", "Beziehung fk_order_customer"),
            ),
            DiagramSearch.find(d, "CUSTOMER"),
        )
    }

    @Test
    fun `finds comments and ignores blank queries`() {
        assertEquals(listOf(DiagramSearch.Match("t1", "Tabelle customer (Kommentar)")), DiagramSearch.find(d, "buyer"))
        assertEquals(listOf(DiagramSearch.Match("t1", "Spalte customer.email (Kommentar)", "c2")), DiagramSearch.find(d, "login"))
        assertEquals(emptyList(), DiagramSearch.find(d, "  "))
    }
}
