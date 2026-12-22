package org.ermaster2.edit

import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ForeignKeyIndexesTest {

    private val customer = Table("t1", "customer", Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint", primaryKey = true)))
    private val order = Table(
        "t2", "order", Bounds(0, 200),
        columns = listOf(Column("o1", "id", "bigint", primaryKey = true), Column("o2", "customer_id", "bigint"), Column("o3", "region", "text")),
    )
    private val fk = Relationship("r1", parentTableId = "t1", childTableId = "t2", columns = listOf(ColumnPair("o2", "c1")))
    private fun diagram(order: Table) = Diagram(tables = listOf(customer, order), relationships = listOf(fk))

    @Test
    fun `a foreign key without index is reported`() {
        val d = diagram(order)
        assertEquals(listOf("r1"), ForeignKeyIndexes.missing(d).map { it.id })
        assertEquals(listOf("r1"), ForeignKeyIndexes.missing(d, "t2").map { it.id })
        assertEquals(emptyList(), ForeignKeyIndexes.missing(d, "t1"))
        assertEquals("order(customer_id) → customer: kein Index auf den Fremdschlüsselspalten", ForeignKeyIndexes.message(d, fk))
    }

    @Test
    fun `MySQL indexes foreign keys itself, so nothing is reported there`() {
        assertEquals(emptyList(), ForeignKeyIndexes.missing(diagram(order).copy(database = Database.MYSQL)))
    }

    @Test
    fun `leading index columns, keys and unique constraints cover a foreign key`() {
        fun covered(t: Table) = ForeignKeyIndexes.covered(Diagram(), t, setOf("o2"))
        assertTrue(covered(order.copy(indexes = listOf(Index("i", "x", columns = listOf(IndexColumn("o2"), IndexColumn("o3")))))))
        assertTrue(covered(order.copy(indexes = listOf(Index("i", "x", method = "hash", columns = listOf(IndexColumn("o2")))))))
        assertTrue(covered(order.copy(uniqueConstraints = listOf(UniqueConstraint("u", columnIds = listOf("o2", "o1"))))))
        assertTrue(covered(order.copy(columns = order.columns.map { if (it.id == "o2") it.copy(unique = true) else it })))
        assertTrue(covered(order.copy(columns = order.columns.map { it.copy(primaryKey = it.id == "o2") })))
        // only leading columns, no partial indexes, no expressions, no GIN
        assertFalse(covered(order.copy(indexes = listOf(Index("i", "x", columns = listOf(IndexColumn("o3"), IndexColumn("o2")))))))
        assertFalse(covered(order.copy(indexes = listOf(Index("i", "x", columns = listOf(IndexColumn("o2")), where = "region = 'eu'")))))
        assertFalse(covered(order.copy(indexes = listOf(Index("i", "x", columns = listOf(IndexColumn(null, expression = "abs(customer_id)")))))))
        assertFalse(covered(order.copy(indexes = listOf(Index("i", "x", method = "gin", columns = listOf(IndexColumn("o2")))))))
        // composite keys: any order of the leading columns
        assertTrue(ForeignKeyIndexes.covered(Diagram(), order.copy(columns = order.columns.map { it.copy(primaryKey = true) }), setOf("o2", "o1")))
    }

    @Test
    fun `the fix adds a named index that removes the hint`() {
        val (d, id) = ForeignKeyIndexes.addIndex(diagram(order), "r1")!!
        val index = d.table("t2")!!.indexes.single { it.id == id }
        assertEquals("order_customer_id_idx", index.name)
        assertEquals(listOf("o2"), index.columns.map { it.columnId })
        assertEquals(emptyList(), ForeignKeyIndexes.missing(d))
    }

    @Test
    fun `adding all keeps index names unique in the whole diagram`() {
        val taken = customer.copy(indexes = listOf(Index("x", "Order_customer_id_idx", columns = listOf(IndexColumn(customer.columns.first().id)))))
        val d = diagram(order)
        val result = ForeignKeyIndexes.addAll(d.copy(tables = d.tables.map { if (it.id == customer.id) taken else it }))
        val names = result.tables.flatMap { t -> t.indexes.map { it.name.lowercase() } }
        assertEquals(names.distinct(), names)
        assertEquals(emptyList(), ForeignKeyIndexes.missing(result))
    }

    @Test
    fun `adding all creates one index per column set`() {
        val twin = fk.copy(id = "r2", name = "second_fk_over_the_same_column")
        val d = ForeignKeyIndexes.addAll(diagram(order).copy(relationships = listOf(fk, twin)))
        assertEquals(1, d.table("t2")!!.indexes.size)
        assertEquals(emptyList(), ForeignKeyIndexes.missing(d))
    }
}
