package org.ermaster2.edit

import org.ermaster2.edit.ReferenceKey.Kind
import org.ermaster2.model.Bounds
import org.ermaster2.model.Cardinality
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class ExistingColumnsRelationshipTest {

    private val customer = Table(
        "t1", "customer", Bounds(0, 0),
        columns = listOf(
            Column("a1", "id", "bigserial", notNull = true, primaryKey = true),
            Column("a2", "email", "text", notNull = true, unique = true),
            Column("a3", "tenant", "int", notNull = true),
            Column("a4", "number", "varchar(20)", notNull = true),
            Column("a5", "code", "text"),
        ),
        uniqueConstraints = listOf(
            UniqueConstraint("u1", "customer_tenant_number_uq", listOf("a3", "a4")),
            UniqueConstraint("u2", "customer_deferred_uq", listOf("a5"), deferrable = true),
            UniqueConstraint("u3", null, listOf("a4", "a3")), // same columns as u1
        ),
        indexes = listOf(
            Index("i1", "customer_code_idx", unique = true, columns = listOf(IndexColumn("a5"))),
            Index("i2", "customer_lower_idx", unique = true, columns = listOf(IndexColumn(null, expression = "lower(code)"))),
            Index("i3", "customer_partial_idx", unique = true, columns = listOf(IndexColumn("a4")), where = "tenant = 1"),
            Index("i4", "customer_plain_idx", columns = listOf(IndexColumn("a4"))),
        ),
    )
    private val order = Table(
        "t2", "orders", Bounds(300, 0),
        columns = listOf(
            Column("b1", "id", "bigint", notNull = true, primaryKey = true),
            Column("b2", "customer_id", "bigint", notNull = true),
            Column("b3", "tenant", "integer", notNull = true),
            Column("b4", "number", "varchar(20)"),
            Column("b5", "customerId", "text"),
        ),
    )
    private val base = Diagram(tables = listOf(customer, order))

    @Test
    fun `reference keys are the primary key, usable unique constraints, unique columns and plain unique indexes`() {
        val keys = ExistingColumnsRelationship.referenceKeys(customer)
        assertEquals(
            listOf(
                ReferenceKey(Kind.PRIMARY_KEY, listOf("a1")),
                ReferenceKey(Kind.UNIQUE_CONSTRAINT, listOf("a3", "a4"), "customer_tenant_number_uq"),
                ReferenceKey(Kind.UNIQUE_COLUMN, listOf("a2")),
                ReferenceKey(Kind.UNIQUE_INDEX, listOf("a5"), "customer_code_idx"),
            ),
            keys,
        )
        assertEquals(emptyList(), ExistingColumnsRelationship.referenceKeys(customer.copy(columns = customer.columns.drop(1).map { it.copy(unique = false) }, uniqueConstraints = emptyList(), indexes = emptyList())))
    }

    @Test
    fun `suggestions match parent-prefixed and equal names, prefer matching types, never the child's primary key`() {
        assertEquals(listOf("b2"), ExistingColumnsRelationship.suggest(base, "t1", "t2", listOf("a1")))
        assertEquals(listOf("b3", "b4"), ExistingColumnsRelationship.suggest(base, "t1", "t2", listOf("a3", "a4")))
        // "id" of the parent does not match the child's own primary key "id"
        val withoutFk = base.copy(tables = listOf(customer, order.copy(columns = order.columns.filter { it.id !in setOf("b2", "b5") })))
        assertEquals(listOf(null), ExistingColumnsRelationship.suggest(withoutFk, "t1", "t2", listOf("a1")))
        // without underscore: customerId; with two candidates the matching type wins
        val camel = base.copy(tables = listOf(customer, order.copy(columns = order.columns.filter { it.id != "b2" } + Column("b6", "customer_id", "bigint"))))
        assertEquals(listOf("b6"), ExistingColumnsRelationship.suggest(camel, "t1", "t2", listOf("a1")))
        // a self relationship never suggests the referenced column itself
        assertEquals(listOf(null), ExistingColumnsRelationship.suggest(base, "t1", "t1", listOf("a3")))
    }

    @Test
    fun `invalid assignments are reported`() {
        fun problem(vararg pairs: Pair<String, String>, parent: String = "t1", child: String = "t2", d: Diagram = base) =
            ExistingColumnsRelationship.problem(d, parent, child, pairs.map { ColumnPair(it.first, it.second) })
        assertNull(problem("b3" to "a3", "b4" to "a4"))
        assertEquals(ColumnPairProblem.INCOMPLETE, problem())
        assertEquals(ColumnPairProblem.INCOMPLETE, problem("" to "a1"))
        assertEquals(ColumnPairProblem.UNKNOWN_COLUMN, problem("x" to "a1"))
        assertEquals(ColumnPairProblem.DUPLICATE_COLUMN, problem("b3" to "a3", "b3" to "a4"))
        assertEquals(ColumnPairProblem.SAME_COLUMN, problem("a5" to "a5", parent = "t1", child = "t1"))
        val (d, _) = ExistingColumnsRelationship.add(base, "t1", "t2", listOf(ColumnPair("b2", "a1")))!!
        assertEquals(ColumnPairProblem.ALREADY_EXISTS, problem("b2" to "a1", d = d))
    }

    @Test
    fun `type mismatches ignore serial and spelling variants`() {
        val pairs = listOf(ColumnPair("b2", "a1"), ColumnPair("b3", "a3"), ColumnPair("b4", "a4"), ColumnPair("b5", "a2"))
        assertEquals(emptyList(), ExistingColumnsRelationship.typeMismatches(base, "t1", "t2", pairs))
        assertEquals(listOf(ColumnPair("b5", "a1")), ExistingColumnsRelationship.typeMismatches(base, "t1", "t2", listOf(ColumnPair("b5", "a1"))))
    }

    @Test
    fun `creates no columns, derives cardinalities, and deleting keeps the columns`() {
        val (d, rid) = ExistingColumnsRelationship.add(base, "t1", "t2", listOf(ColumnPair("b3", "a3"), ColumnPair("b4", "a4")))!!
        assertEquals(order.columns, d.table("t2")!!.columns)
        val r = d.relationships.single { it.id == rid }
        assertFalse(r.ownsColumns)
        assertEquals(Cardinality.ZERO_OR_ONE, r.parentCardinality) // number may be NULL
        assertEquals(Cardinality.ZERO_OR_MANY, r.childCardinality)

        val (d2, rid2) = ExistingColumnsRelationship.add(base, "t1", "t2", listOf(ColumnPair("b1", "a1")))!!
        val r2 = d2.relationships.single { it.id == rid2 }
        assertEquals(Cardinality.ONE, r2.parentCardinality)
        assertEquals(Cardinality.ZERO_OR_ONE, r2.childCardinality) // FK is the child's primary key: 1:1

        assertEquals(order.columns, DiagramEdits.deleteRelationship(d, rid).table("t2")!!.columns)
        assertEquals(order.columns, DiagramEdits.delete(d, setOf("t1")).table("t2")!!.columns)
        assertNull(ExistingColumnsRelationship.add(base, "t1", "t2", emptyList()))
    }
}
