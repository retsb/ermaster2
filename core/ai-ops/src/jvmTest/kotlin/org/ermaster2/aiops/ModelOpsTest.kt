package org.ermaster2.aiops

import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Point
import org.ermaster2.model.Policy
import org.ermaster2.model.PolicyCommand
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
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

    @Test
    fun `views by query`() {
        var d = ModelOps.addView(shop(), "open_orders", "SELECT id, status FROM orders WHERE status = 'open'").diagram
        val view = d.tables.single { it.name == "open_orders" }
        assertEquals("SELECT id, status FROM orders WHERE status = 'open'", view.view!!.sql)
        assertTrue(view.bounds != d.tables.first().bounds, "placed apart")
        d = ModelOps.updateView(d, "open_orders", materialized = true).diagram
        assertEquals(true, d.tables.single { it.name == "open_orders" }.view!!.materialized)
        assertContains(ModelOps.summary(d), "- open_orders (materialized): ")
        assertEquals("customer is a table, not a view.", assertFailsWith<AiOpException> { ModelOps.updateView(d, "customer", query = "SELECT 1") }.message)
        assertFailsWith<AiOpException> { ModelOps.addView(d, "Orders", "SELECT 1") }
        assertFailsWith<AiOpException> { ModelOps.addUniqueConstraint(d, "open_orders", listOf("id")) }
    }

    @Test
    fun `unique and check constraints, by name or by content`() {
        var d = ModelOps.addColumns(shop(), "orders", listOf(ColumnSpec("number", "int"), ColumnSpec("total", "numeric(10,2)"))).diagram
        d = ModelOps.addUniqueConstraint(d, "orders", listOf("customer_id", "number"), name = "orders_number_key").diagram
        d = ModelOps.addUniqueConstraint(d, "orders", listOf("number")).diagram
        d = ModelOps.addCheckConstraint(d, "orders", "(total >= 0)").diagram
        val described = ModelOps.describeTable(d, "orders")
        assertContains(described, "Unique orders_number_key: (customer_id, number)")
        assertContains(described, "Unique: (number)")
        assertContains(described, "Check: total >= 0")
        assertContains(ModelOps.ddl(d), "CHECK (total >= 0)")
        assertFailsWith<AiOpException> { ModelOps.addUniqueConstraint(d, "orders", listOf("number")) }
        val unknown = assertFailsWith<AiOpException> { ModelOps.dropConstraint(d, "orders", name = "nope") }
        assertEquals("orders has no such constraint. Constraints: unique orders_number_key (customer_id, number); unique (number); check total >= 0.", unknown.message)
        d = ModelOps.dropConstraint(d, "orders", name = "ORDERS_NUMBER_KEY").diagram
        d = ModelOps.dropConstraint(d, "orders", columns = listOf("number")).diagram
        d = ModelOps.dropConstraint(d, "orders", expression = "total >= 0").diagram
        val orders = d.tables.single { it.name == "orders" }
        assertTrue(orders.uniqueConstraints.isEmpty() && orders.checkConstraints.isEmpty())
    }

    @Test
    fun `indexes are dropped by name`() {
        var d = ModelOps.addIndex(shop(), "orders", listOf("status")).diagram
        assertEquals("orders has no index named \"x\". Indexes: orders_status_idx.", assertFailsWith<AiOpException> { ModelOps.dropIndex(d, "orders", "x") }.message)
        d = ModelOps.dropIndex(d, "orders", "orders_status_idx").diagram
        assertTrue(d.tables.single { it.name == "orders" }.indexes.isEmpty())
    }

    /** What the descriptions of the tools promise (McpTools, #212). */
    @Test
    fun `SQL text stays when what it names is renamed or deleted`() {
        var d = ModelOps.addCheckConstraint(shop(), "orders", "status <> ''").diagram
        d = ModelOps.addView(d, "open_orders", "SELECT id FROM orders").diagram
        d = ModelOps.updateTable(d, "orders", newName = "purchase").diagram
        assertEquals("SELECT id FROM orders", d.tables.single { it.isView }.view!!.sql)
        assertEquals(1, d.relationships.size)
        d = ModelOps.dropColumns(d, "purchase", listOf("status")).diagram
        assertEquals("status <> ''", d.tables.single { it.name == "purchase" }.checkConstraints.single().expression)
        d = ModelOps.updateColumn(d, "customer", "id", ColumnChange(type = "integer")).diagram
        assertEquals("bigint", d.tables.single { it.name == "purchase" }.columns.single { it.name == "customer_id" }.type)
        d = ModelOps.dropTables(d, listOf("customer")).diagram
        assertEquals(listOf("id"), d.tables.single { it.name == "purchase" }.columns.map { it.name })
        d = ModelOps.dropTables(d, listOf("purchase")).diagram
        assertEquals(listOf("open_orders"), d.tables.map { it.name })
    }

    @Test
    fun `foreign key columns stay when the key they reference is deleted`() {
        val d = ModelOps.dropColumns(shop(), "customer", listOf("id")).diagram
        assertTrue(d.relationships.isEmpty())
        assertEquals(listOf("id", "customer_id", "status"), d.tables.single { it.name == "orders" }.columns.map { it.name })
    }

    @Test
    fun `a condition loses only parentheses around the whole of it`() {
        for ((given, kept) in listOf("(a > 0) OR (b > 0)" to "(a > 0) OR (b > 0)", " ((a > 0) OR (b > 0)) " to "(a > 0) OR (b > 0)", "(a <> ')')" to "a <> ')'")) {
            val d = ModelOps.addCheckConstraint(shop(), "orders", given).diagram
            assertEquals(kept, d.tables.single { it.name == "orders" }.checkConstraints.single().expression)
            // an import keeps the parentheses it finds
            val imported = d.copy(tables = d.tables.map { t -> t.copy(checkConstraints = t.checkConstraints.map { it.copy(expression = "($kept)") }) })
            for (model in listOf(d, imported)) assertTrue(ModelOps.dropConstraint(model, "orders", expression = given).diagram.tables.all { it.checkConstraints.isEmpty() })
        }
    }

    @Test
    fun `of a view's columns only comment and type can be changed`() {
        val view = ModelOps.addView(shop(), "v", "SELECT id FROM orders").diagram
        // the app derives the columns from the query
        val d = view.copy(tables = view.tables.map { if (it.isView) it.copy(columns = listOf(Column("c", "id", "bigint"))) else it })
        assertEquals("Key", ModelOps.updateColumn(d, "v", "id", ColumnChange(comment = "Key")).diagram.tables.single { it.isView }.columns.single().comment)
        for (change in listOf({ ModelOps.updateColumn(d, "v", "id", ColumnChange(newName = "x")) }, { ModelOps.dropColumns(d, "v", listOf("id")) })) {
            assertContains(assertFailsWith<AiOpException> { change() }.message!!, "v is a view")
        }
    }

    @Test
    fun `a taken index name gets a number, an index loses deleted columns`() {
        var d = ModelOps.addIndex(shop(), "customer", listOf("email", "id"), name = "i").diagram
        d = ModelOps.addIndex(d, "orders", listOf("status"), name = "i").diagram
        assertEquals(listOf("i", "i1"), d.tables.flatMap { t -> t.indexes.map { it.name } })
        d = ModelOps.dropColumns(d, "customer", listOf("email")).diagram
        assertEquals(1, d.tables.single { it.name == "customer" }.indexes.single().columns.size)
        d = ModelOps.dropColumns(d, "orders", listOf("status")).diagram
        assertTrue(d.tables.single { it.name == "orders" }.indexes.isEmpty())
    }

    @Test
    fun `elements move to positions, lines follow`() {
        var d = ModelOps.addNote(shop(), "Shop\nsecond line").diagram
        val r = d.relationships.single()
        d = d.copy(relationships = listOf(r.copy(bendpoints = listOf(Point(500, 500)))))
        assertContains(ModelOps.summary(d), "- note 1: Shop")
        // both tables move by the same distance: the bendpoint goes along
        val customer = d.tables.single { it.name == "customer" }.bounds
        val orders = d.tables.single { it.name == "orders" }.bounds
        var moved = ModelOps.moveElements(d, listOf(Position("customer", customer.x + 10, customer.y), Position("orders", orders.x + 10, orders.y), Position("note 1", 0, 0))).diagram
        assertEquals(listOf(Point(510, 500)), moved.relationships.single().bendpoints)
        assertEquals(Bounds(0, 0), moved.notes.single().bounds.copy(width = null, height = null))
        // only one table moves: the line is routed anew
        moved = ModelOps.moveElements(d, listOf(Position("customer", 900, 40))).diagram
        assertEquals(Bounds(900, 40), moved.tables.single { it.name == "customer" }.bounds.copy(width = null, height = null))
        assertTrue(moved.relationships.single().bendpoints.isEmpty())
        assertEquals("There is no note 2; the model has 1 note(s).", assertFailsWith<AiOpException> { ModelOps.moveElements(d, listOf(Position("note 2", 0, 0))) }.message)
    }

    @Test
    fun `imported tables get new IDs and may reference existing ones`() {
        val d = shop()
        val customer = d.tables.single { it.name == "customer" }
        // as DdlImporter returns it: its own short IDs, the existing customer referenced by its IDs
        val invoice = Table("t1", "invoice", Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint", primaryKey = true), Column("c2", "customer_id", "bigint")))
        val imported = Diagram(
            tables = listOf(invoice),
            relationships = listOf(Relationship("r1", parentTableId = customer.id, childTableId = "t1", columns = listOf(ColumnPair("c2", customer.columns.first().id)))),
        )
        val result = ModelOps.addImported(d, imported, listOf("Line 3: trigger not taken over."))
        assertEquals("Added invoice and 1 relationship(s).\nWarnings:\n- Line 3: trigger not taken over.", result.message)
        val added = result.diagram.tables.single { it.name == "invoice" }
        assertTrue(added.id != "t1" && added.columns.none { it.id == "c1" || it.id == "c2" }, "new IDs")
        val r = result.diagram.relationships.last()
        assertEquals(added.id, r.childTableId)
        assertEquals(ColumnPair(added.columns[1].id, customer.columns.first().id), r.columns.single())
        assertContains(ModelOps.ddl(result.diagram), "REFERENCES customer")
        assertFailsWith<AiOpException> { ModelOps.addImported(d, Diagram(), emptyList()) }
    }

    @Test
    fun `the default schema names the tables without one`() {
        assertContains(ModelOps.summary(shop()), "Default schema: none")
        var d = ModelOps.setDefaultSchema(shop(), "sales").diagram
        assertEquals("sales", d.defaultSchema)
        assertContains(ModelOps.summary(d), "Default schema: sales")
        assertContains(ModelOps.describeTable(d, "sales.customer"), "Table customer")
        assertContains(ModelOps.ddl(d), "CREATE TABLE sales.customer")
        assertFailsWith<AiOpException> { ModelOps.describeTable(d, "public.customer") }
        // the default schema is not written to the table, and the name is taken there
        d = ModelOps.addTable(d, "invoice", listOf(id), schema = "sales").diagram
        assertEquals(null, d.tables.last().schema)
        assertFailsWith<AiOpException> { ModelOps.addTable(d, "customer", listOf(id), schema = "sales") }
        d = ModelOps.addTable(d, "customer", listOf(id), schema = "archive").diagram
        assertFailsWith<AiOpException> { ModelOps.updateTable(d, "archive.customer", schema = "") }
        // the name alone means the table in the default schema
        assertContains(ModelOps.describeTable(d, "customer"), "email")
        assertContains(ModelOps.describeTable(d, "archive.customer"), "Table archive.customer")
        // without a default both spellings still find their own table
        val open = ModelOps.addTable(shop(), "customer", listOf(id), schema = "public").diagram
        assertContains(ModelOps.describeTable(open, "customer"), "email")
        assertContains(ModelOps.describeTable(open, "public.customer"), "Table public.customer")
        // a default schema that has the name already is refused
        assertContains(assertFailsWith<AiOpException> { ModelOps.setDefaultSchema(open, "public") }.message!!, "customer")
        // another default moves the tables without a schema; those in it lose their own
        d = ModelOps.updateTable(d, "archive.customer", newName = "old_customer").diagram
        d = ModelOps.setDefaultSchema(d, "archive").diagram
        assertEquals(listOf(null), d.tables.map { it.schema }.distinct())
        assertEquals(null, ModelOps.setDefaultSchema(d, " ").diagram.defaultSchema)
        assertFailsWith<AiOpException> { ModelOps.setDefaultSchema(Diagram(database = Database.SQLITE), "sales") }
    }

    @Test
    fun `every database exports with the options stored in the model`() {
        Database.entries.forEach { database ->
            val d = shop().copy(database = database)
            assertTrue("DROP " !in ModelOps.ddl(d), "$database")
            assertContains(ModelOps.ddl(d), "FOREIGN KEY", message = "$database")
            assertTrue("SQL export options" !in ModelOps.summary(d), "$database")
            val stored = d.copy(exportOptions = DdlOptions(dropTables = true, foreignKeys = false))
            assertContains(ModelOps.ddl(stored), "DROP ", message = "$database")
            assertTrue("FOREIGN KEY" !in ModelOps.ddl(stored), "$database")
            assertContains(ModelOps.summary(stored), "SQL export options stored in the model: drop_tables on, foreign_keys off\n", message = "$database")
            assertEquals(ModelOps.ddl(d), ModelOps.ddl(stored, DdlOptions()), "$database: options given win")
        }
        // an option the database does not offer has no effect and is not named
        assertTrue("SQL export options" !in ModelOps.summary(shop().copy(database = Database.SQLITE, exportOptions = DdlOptions(serialAsIdentity = true))))
    }

    @Test
    fun `own SQL of an imported script comes along, existing blocks stay`() {
        fun block(name: String, sql: String) = SqlBlock("s1", name, SqlPosition.AT_END, sql)
        val d = Diagram(sqlBlocks = listOf(block("f", "old"), block("same", "x"), block("Privileges", "GRANT SELECT ON a TO b;")))
        val result = ModelOps.addImported(d, Diagram(sqlBlocks = listOf(block("f", "new"), block("same", "x"), block("g", "y"), block("Privileges", "GRANT SELECT ON c TO b;"))), emptyList())
        assertEquals(listOf("f" to "old", "same" to "x", "Privileges" to "GRANT SELECT ON a TO b;", "g" to "y", "Privileges 2" to "GRANT SELECT ON c TO b;"), result.diagram.sqlBlocks.map { it.name to it.sql })
        assertEquals("Added no tables and 0 relationship(s). Own SQL: g, Privileges 2. Own SQL that exists already and was not changed (use set_own_sql): f.", result.message)
        assertEquals(2, result.diagram.sqlBlocks.takeLast(2).map { it.id }.distinct().size)
    }

    @Test
    fun `extensions are set as a list and come along with an imported script`() {
        val d = ModelOps.setExtensions(shop(), listOf("postgis", " PostGIS ", "")).diagram
        assertEquals(listOf("postgis"), d.extensions)
        assertContains(ModelOps.ddl(d), "CREATE EXTENSION IF NOT EXISTS postgis CASCADE;")
        assertContains(ModelOps.summary(d), "Extensions the DDL creates: postgis\n")
        val added = ModelOps.addImported(d, Diagram(extensions = listOf("postgis", "unaccent")), emptyList())
        assertEquals(listOf("postgis", "unaccent"), added.diagram.extensions)
        assertContains(added.message, "Extensions: unaccent.")
        assertEquals(emptyList(), ModelOps.setExtensions(d, emptyList()).diagram.extensions)
        assertFailsWith<AiOpException> { ModelOps.setExtensions(Diagram(database = Database.MYSQL), listOf("postgis")) }
    }

    @Test
    fun `row-level security and policies are set, shown and deleted`() {
        fun refused(part: String, call: () -> Unit) = assertContains(assertFailsWith<AiOpException> { call() }.message!!, part)
        val first = ModelOps.setPolicy(shop(), "customer", "own", "select", listOf("app", "current_user"), using = "(id > 0)")
        assertEquals("Created policy own on customer. Row-level security of customer is enabled now.", first.message)
        var d = first.diagram
        d = ModelOps.setPolicy(d, "customer", "own", command = "update", check = "(id > 1) AND (id < 9)", roles = listOf("PUBLIC"), newName = "mine", comment = "Only mine").diagram
        val policy = d.tables.single { it.name == "customer" }.rowSecurity.policies.single()
        assertEquals(Policy(policy.id, "mine", PolicyCommand.UPDATE, emptyList(), false, "id > 0", "(id > 1) AND (id < 9)", "Only mine"), policy)
        assertContains(ModelOps.describeTable(d, "customer"), "Row-level security: enabled\n- policy mine: permissive, for UPDATE, to everyone (PUBLIC), USING (id > 0), WITH CHECK ((id > 1) AND (id < 9))")
        assertContains(ModelOps.summary(d), "[row-level security]")
        refused("no WITH CHECK") { ModelOps.setPolicy(d, "customer", "mine", command = "delete") }
        refused("has no USING") { ModelOps.setPolicy(d, "customer", "mine", command = "insert") }
        refused("no condition") { ModelOps.setPolicy(d, "customer", "other") }
        refused("Unknown command") { ModelOps.setPolicy(d, "customer", "other", command = "merge", using = "true") }
        refused("there are: mine") { ModelOps.dropPolicy(d, "customer", "own") }
        refused("Give enabled or forced") { ModelOps.setRowSecurity(d, "customer") }
        refused("no row-level security") { ModelOps.setRowSecurity(d.copy(database = Database.MYSQL), "customer", true) }
        // switching it off on purpose stays, also when a policy changes
        d = ModelOps.setRowSecurity(d, "customer", enabled = false, forced = true).diagram
        d = ModelOps.setPolicy(d, "customer", "mine", using = "true").diagram
        assertEquals(false to true, d.tables.single { it.name == "customer" }.rowSecurity.let { it.enabled to it.forced })
        d = ModelOps.setRowSecurity(d, "customer", enabled = true).diagram
        val dropped = ModelOps.dropPolicy(d, "customer", "mine")
        assertEquals("Deleted policy mine from customer. Row-level security stays enabled.", dropped.message)
        assertEquals(RowSecurity(enabled = true, forced = true), dropped.diagram.tables.single { it.name == "customer" }.rowSecurity)
    }

    @Test
    fun `a view can read with the rights of its caller`() {
        var d = ModelOps.addView(shop(), "ids", "SELECT id FROM customer", securityInvoker = true).diagram
        assertContains(ModelOps.ddl(d), "CREATE VIEW ids WITH (security_invoker = true) AS")
        assertContains(ModelOps.describeTable(d, "ids"), "Query (security_invoker): SELECT")
        assertFailsWith<AiOpException> { ModelOps.updateView(d, "ids", materialized = true) }
        assertFailsWith<AiOpException> { ModelOps.setRowSecurity(d, "ids", true) }
        d = ModelOps.updateView(d, "ids", query = "SELECT email FROM customer").diagram
        assertEquals(true, d.tables.last().view!!.securityInvoker, "another query keeps the flag")
        assertEquals(false, ModelOps.updateView(d, "ids", securityInvoker = false).diagram.tables.last().view!!.securityInvoker)
        assertFailsWith<AiOpException> { ModelOps.addView(shop().copy(database = Database.SQLITE), "ids", "SELECT 1", securityInvoker = true) }
    }
}
