package org.ermaster2.aiops

import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.ReferentialAction
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ModelOpsTest {

    private val id = ColumnSpec("id", "bigint", primaryKey = true, identity = "by_default")

    /** customer and orders, built only through the operations. */
    private fun shop(): Diagram {
        var d = Diagram()
        d = ModelOps.addTable(d, "customer", listOf(id, ColumnSpec("email", "varchar(254)", notNull = true, unique = true)), comment = "Buyers").diagram
        d = ModelOps.addTable(d, "orders", listOf(id, ColumnSpec("status", "varchar(20)", notNull = true, default = "'open'"))).diagram
        return ModelOps.addRelationship(d, "customer", "orders", onDelete = "cascade").diagram
    }

    @Test
    fun `tables, columns and a relationship by name`() {
        val d = shop()
        val customer = d.tables.single { it.name == "customer" }
        val orders = d.tables.single { it.name == "orders" }
        assertEquals(Identity.BY_DEFAULT, customer.columns.first().identity)
        assertTrue(customer.columns.first().notNull, "a primary key is NOT NULL")
        assertEquals(ColumnDefault.Expression("'open'"), orders.columns.single { it.name == "status" }.default)
        // the FK column follows the primary key of the parent and goes right after the child's key
        assertEquals(listOf("id", "customer_id", "status"), orders.columns.map { it.name })
        assertEquals("bigint", orders.columns[1].type)
        val r = d.relationships.single()
        assertEquals(ReferentialAction.CASCADE, r.onDelete)
        // placed apart from each other
        assertTrue(customer.bounds != orders.bounds)
    }

    @Test
    fun `summary and table description name everything`() {
        val d = shop()
        val summary = ModelOps.summary(d)
        assertContains(summary, "Database: PostgreSQL")
        assertContains(summary, "- customer: id bigint PK by default identity, email varchar(254) NOT NULL UNIQUE -- Buyers")
        assertContains(summary, "- orders -> customer (customer_id -> id) ON DELETE CASCADE")
        val described = ModelOps.describeTable(d, "ORDERS")
        assertContains(described, "Table orders")
        assertContains(described, "- status varchar(20) NOT NULL DEFAULT 'open'")
        assertContains(described, "Relationships:")
    }

    @Test
    fun `failures explain what exists`() {
        val d = shop()
        val unknownTable = assertFailsWith<AiOpException> { ModelOps.addColumns(d, "order", listOf(ColumnSpec("x", "int"))) }
        assertEquals("There is no table or view named \"order\". Existing: customer, orders.", unknownTable.message)
        val unknownColumn = assertFailsWith<AiOpException> { ModelOps.dropColumns(d, "customer", listOf("mail")) }
        assertEquals("customer has no column named \"mail\". Columns: id, email.", unknownColumn.message)
        assertFailsWith<AiOpException> { ModelOps.addTable(d, "Customer", listOf(id)) }
        assertFailsWith<AiOpException> { ModelOps.addColumns(d, "customer", listOf(ColumnSpec("EMAIL", "text"))) }
        val identity = assertFailsWith<AiOpException> {
            ModelOps.addTable(Diagram(database = Database.SQLITE), "t", listOf(ColumnSpec("id", "integer", primaryKey = true, identity = "always")))
        }
        assertContains(identity.message!!, "SQLite does not offer identity \"always\"")
        assertFailsWith<AiOpException> { ModelOps.addRelationship(d, "customer", "orders", onDelete = "explode") }
    }

    @Test
    fun `columns change, rename and drop with their dependents`() {
        var d = shop()
        d = ModelOps.updateColumn(d, "customer", "email", ColumnChange(newName = "mail", type = "text", unique = false)).diagram
        d = ModelOps.addIndex(d, "customer", listOf("mail"), unique = true).diagram
        val customer = d.tables.single { it.name == "customer" }
        assertEquals("mail", customer.columns[1].name)
        assertEquals("text", customer.columns[1].type)
        assertEquals("customer_mail_idx", customer.indexes.single().name)
        assertTrue(customer.indexes.single().unique)
        d = ModelOps.dropColumns(d, "customer", listOf("mail")).diagram
        assertTrue(d.tables.single { it.name == "customer" }.indexes.isEmpty(), "the index went along")
        d = ModelOps.updateColumn(d, "orders", "status", ColumnChange(default = "")).diagram
        assertEquals(null, d.tables.single { it.name == "orders" }.columns.last().default)
    }

    @Test
    fun `relationships over existing columns and dropping them`() {
        var d = shop()
        d = ModelOps.addTable(d, "invoice", listOf(id, ColumnSpec("order_id", "bigint", notNull = true))).diagram
        d = ModelOps.addRelationship(d, "orders", "invoice", columns = listOf("order_id" to "id")).diagram
        assertEquals(listOf("id", "order_id"), d.tables.single { it.name == "invoice" }.columns.map { it.name }, "no new column")
        d = ModelOps.dropRelationship(d, "orders", "invoice").diagram
        assertEquals(listOf("id", "order_id"), d.tables.single { it.name == "invoice" }.columns.map { it.name }, "existing columns stay")
        d = ModelOps.dropRelationship(d, "customer", "orders").diagram
        assertEquals(listOf("id", "status"), d.tables.single { it.name == "orders" }.columns.map { it.name }, "the created FK column goes")
        d = ModelOps.dropTables(d, listOf("invoice")).diagram
        assertEquals(listOf("customer", "orders"), d.tables.map { it.name })
    }

    @Test
    fun `notes and categories by table name`() {
        var d = shop()
        d = ModelOps.addNote(d, "Orders are never deleted", attachTo = listOf("orders")).diagram
        assertEquals(1, d.noteConnections.size)
        d = ModelOps.setCategory(d, "Sales", listOf("customer", "orders")).diagram
        assertEquals(listOf("customer", "orders"), d.categories.single().nodeIds.map { id -> d.table(id)!!.name })
        d = ModelOps.setCategory(d, "sales", listOf("customer"), remove = true).diagram
        assertEquals(listOf("orders"), d.categories.single().nodeIds.map { id -> d.table(id)!!.name })
    }

    @Test
    fun `validate and DDL are English and follow the database`() {
        var d = shop()
        assertEquals("hint: orders(customer_id) → customer: no index on the foreign key columns (add_foreign_key_indexes adds them)", ModelOps.validate(d))
        val indexed = ModelOps.addForeignKeyIndexes(d)
        assertEquals("Created orders_customer_id_idx on orders.", indexed.message)
        assertEquals("No problems found.", ModelOps.validate(indexed.diagram))
        assertEquals("Every foreign key has an index already.", ModelOps.addForeignKeyIndexes(indexed.diagram).message)
        d = ModelOps.addColumns(d, "orders", listOf(ColumnSpec("Total", "numeric(10,2)"))).diagram
        assertContains(ModelOps.validate(d), "warning: ")
        assertContains(ModelOps.validate(d), "needs quotes")
        val ddl = ModelOps.ddl(d)
        assertContains(ddl, "CREATE TABLE customer")
        assertContains(ddl, "/* Tables */")
    }
}
