package org.ermaster2.edit

import org.ermaster2.edit.SchemaDiff.Kind
import org.ermaster2.model.Bounds
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Note
import org.ermaster2.model.Policy
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SchemaDiffTest {
    private val customer = Table(
        "t_customer", "customer", Bounds(0, 0),
        columns = listOf(Column("c_id", "id", "bigint", notNull = true, primaryKey = true), Column("c_email", "email", "varchar(50)"), Column("c_fax", "fax", "text")),
        indexes = listOf(Index("i_email", "customer_email", columns = listOf(IndexColumn("c_email")))),
        uniqueConstraints = listOf(UniqueConstraint("u_1", null, listOf("c_email", "c_fax"))),
        checkConstraints = listOf(CheckConstraint("k_1", null, "id > 0")),
    )
    private val orders = Table(
        "t_orders", "orders", Bounds(300, 0),
        columns = listOf(Column("c_id", "id", "bigint", notNull = true, primaryKey = true), Column("c_customer", "customer_id", "bigint", notNull = true)),
    )
    private val fk = Relationship("r_1", null, "t_customer", "t_orders", listOf(ColumnPair("c_customer", "c_id")))
    private val names = Table("t_names", "names", Bounds(0, 300), columns = listOf(Column("v1", "id", "bigint")), view = ViewDefinition("SELECT id FROM customer"))
    private val shop = Diagram(listOf(customer, orders, names), listOf(fk), database = Database.POSTGRESQL)

    private fun Diagram.with(id: String, change: (Table) -> Table) = copy(tables = tables.map { if (it.id == id) change(it) else it })
    private fun Table.withColumn(id: String, change: (Column) -> Column) = copy(columns = columns.map { if (it.id == id) change(it) else it })

    /** The changes as lines: sign, element, name, and the properties as `property before>after`; what is within a table after its name. */
    private fun lines(before: Diagram, after: Diagram): List<String> {
        fun lines(c: SchemaDiff.Change, within: String): List<String> {
            val sign = mapOf(Kind.ADDED to "+", Kind.REMOVED to "-", Kind.CHANGED to "~").getValue(c.kind)
            val details = if (c.kind == Kind.CHANGED) c.details.joinToString("") { " ${it.property} ${it.before}>${it.after}" } else ""
            return (if (c.kind != Kind.CHANGED || c.details.isNotEmpty()) listOf("$sign $within${c.element} ${c.name}$details") else emptyList()) + c.children.flatMap { lines(it, "${c.name}/") }
        }
        val diff = SchemaDiff.of(before, after)
        return diff.changes.flatMap { lines(it, "") }.also { assertEquals(diff.count, it.size) }
    }

    /** Every ID replaced, as in a file that was imported or written anew. */
    private fun Diagram.withNewIds(id: (String) -> String): Diagram = copy(
        tables = tables.map { t ->
            t.copy(
                id = id(t.id), columns = t.columns.map { it.copy(id = id(t.id + it.id)) },
                indexes = t.indexes.map { i -> i.copy(id = id(t.id + i.id), columns = i.columns.map { it.copy(columnId = it.columnId?.let { c -> id(t.id + c) }) }) },
                uniqueConstraints = t.uniqueConstraints.map { u -> u.copy(id = id(t.id + u.id), columnIds = u.columnIds.map { id(t.id + it) }) },
                checkConstraints = t.checkConstraints.map { it.copy(id = id(t.id + it.id)) },
            )
        },
        relationships = relationships.map { r ->
            r.copy(
                id = id(r.id), parentTableId = id(r.parentTableId), childTableId = id(r.childTableId),
                columns = r.columns.map { ColumnPair(id(r.childTableId + it.childColumnId), id(r.parentTableId + it.parentColumnId)) },
            )
        },
    )

    /** IDs as an import counts them, over all elements. */
    private fun Diagram.numbered(): Diagram {
        val ids = HashMap<String, String>()
        return withNewIds { old -> ids.getOrPut(old) { "x${ids.size + 1}" } }
    }

    @Test
    fun `what does not reach the database is no difference`() {
        val moved = shop.with("t_customer") { it.copy(bounds = Bounds(5, 5)) }.copy(notes = listOf(Note("n1", "hello", Bounds(0, 0))), exportOptions = DdlOptions(dropTables = true))
        assertTrue(SchemaDiff.of(shop, moved).isEmpty)
        // other spellings of the same
        val spelled = shop.with("t_customer") { t -> t.withColumn("c_id") { it.copy(type = "INT8") }.withColumn("c_email") { it.copy(type = "character varying(50)") } }
            .copy(relationships = listOf(fk.copy(onDelete = ReferentialAction.NO_ACTION)))
            .with("t_names") { it.copy(view = ViewDefinition("SELECT id FROM customer\r\n")) }
        assertEquals(emptyList(), lines(shop, spelled))
    }

    @Test
    fun `columns are added, removed, renamed and changed`() {
        val after = shop.with("t_customer") { t ->
            t.withColumn("c_email") { it.copy(name = "mail", type = "varchar(100)", notNull = true, default = ColumnDefault.Literal("it's")) }
                .let { it.copy(columns = it.columns.filter { c -> c.id != "c_fax" } + Column("c_phone", "phone", "text"), uniqueConstraints = emptyList()) }
        }
        assertEquals(
            listOf(
                "~ customer/COLUMN mail NAME email>mail TYPE varchar(50)>varchar(100) NOT_NULL >yes DEFAULT >'it''s'",
                "+ customer/COLUMN phone",
                "- customer/COLUMN fax",
                "- customer/UNIQUE email, fax",
            ),
            lines(shop, after),
        )
        assertEquals("email", SchemaDiff.of(shop, after).changes.single().children.first().oldName)
    }

    @Test
    fun `a renamed table or key column does not change what refers to it`() {
        val after = shop.with("t_customer") { t -> t.copy(name = "client").withColumn("c_id") { it.copy(name = "no") } }
        assertEquals(listOf("~ TABLE client NAME customer>client", "~ client/COLUMN no NAME id>no"), lines(shop, after))
    }

    @Test
    fun `tables, views and relationships come and go`() {
        assertEquals(listOf("- TABLE orders", "- RELATIONSHIP orders → customer"), lines(shop, DiagramEdits.delete(shop, setOf("t_orders"))))
        assertEquals(listOf("+ TABLE orders", "+ VIEW names", "+ RELATIONSHIP orders → customer"), lines(shop.copy(tables = listOf(customer), relationships = emptyList()), shop))
        // a view in place of a table is another element
        assertEquals(listOf("- TABLE names", "+ VIEW names"), lines(shop.with("t_names") { it.copy(view = null) }, shop))
        assertEquals(
            listOf("~ RELATIONSHIP fk_customer NAME >fk_customer ON_DELETE >CASCADE"),
            lines(shop, shop.copy(relationships = listOf(fk.copy(name = "fk_customer", onDelete = ReferentialAction.CASCADE)))),
        )
    }

    @Test
    fun `keys, constraints, indexes and policies`() {
        val after = shop.with("t_customer") { t ->
            t.withColumn("c_email") { it.copy(primaryKey = true) }.copy(
                primaryKeyName = "customer_pk",
                indexes = listOf(t.indexes.single().copy(unique = true, columns = listOf(IndexColumn("c_email", descending = true), IndexColumn(null, expression = "lower(fax)")))),
                uniqueConstraints = listOf(t.uniqueConstraints.single().copy(name = "customer_unique")),
                checkConstraints = listOf(CheckConstraint("k_1", null, "id > 1")),
                rawConstraints = listOf("EXCLUDE (id WITH =)"),
                rowSecurity = RowSecurity(enabled = true, policies = listOf(Policy("p1", "own", using = "true"))),
            )
        }
        assertEquals(
            listOf(
                "~ TABLE customer ROW_SECURITY >yes",
                "~ customer/PRIMARY_KEY customer_pk NAME >customer_pk COLUMNS id>id, email",
                "~ customer/UNIQUE customer_unique NAME >customer_unique",
                "~ customer/CHECK id > 1 EXPRESSION id > 0>id > 1",
                "+ customer/CONSTRAINT EXCLUDE (id WITH =)",
                "~ customer/INDEX customer_email COLUMNS email>email DESC, lower(fax) UNIQUE >yes",
                "+ customer/POLICY own",
            ),
            lines(shop, after),
        )
    }

    @Test
    fun `unique at a column is the same as a constraint of the table`() {
        val column = shop.with("t_customer") { t -> t.withColumn("c_email") { it.copy(unique = true, uniqueName = "mail_once") } }
        val table = shop.with("t_customer") { t -> t.copy(uniqueConstraints = t.uniqueConstraints + UniqueConstraint("u_2", "mail_once", listOf("c_email"))) }
        assertEquals(emptyList(), lines(column, table))
        assertEquals(listOf("+ customer/UNIQUE mail_once"), lines(shop, column))
    }

    @Test
    fun `the order of columns counts, but not where a new one stands`() {
        val swapped = shop.with("t_customer") { it.copy(columns = listOf(it.columns[0], it.columns[2], it.columns[1])) }
        assertEquals(listOf("~ TABLE customer COLUMN_ORDER id, email, fax>id, fax, email"), lines(shop, swapped))
        val inserted = shop.with("t_customer") { it.copy(columns = listOf(Column("c_new", "code", "text")) + it.columns) }
        assertEquals(listOf("+ customer/COLUMN code"), lines(shop, inserted))
    }

    @Test
    fun `another default schema is one difference, not one per table`() {
        assertEquals(listOf("~ MODEL  DEFAULT_SCHEMA >shop"), lines(shop, shop.copy(defaultSchema = "shop")))
        assertEquals(listOf("~ TABLE sales.orders SCHEMA >sales"), lines(shop, shop.with("t_orders") { it.copy(schema = "sales") }))
        // the default schema said at the table is the same schema
        val default = shop.copy(defaultSchema = "shop")
        assertEquals(emptyList(), lines(default, default.with("t_orders") { it.copy(schema = "shop") }))
    }

    @Test
    fun `views, extensions and own SQL`() {
        val a = SqlBlock("b_a", "a", SqlPosition.AT_END, "GRANT 1")
        val b = SqlBlock("b_b", "b", SqlPosition.AT_END, "GRANT 2")
        val before = shop.copy(sqlBlocks = listOf(a, b))
        val after = before.with("t_names") { it.copy(view = ViewDefinition("SELECT 1"), columns = listOf(Column("v9", "id", "integer", comment = "key"))) }
            .with("t_customer") { t -> t.withColumn("c_fax") { it.copy(type = "citext") } }
            .copy(sqlBlocks = listOf(b, a))
        assertEquals(
            listOf(
                "~ MODEL  OWN_SQL_ORDER a, b>b, a", "+ EXTENSION citext", "~ customer/COLUMN fax TYPE text>citext",
                "~ VIEW names QUERY SELECT id FROM customer>SELECT 1", "~ names/COLUMN id COMMENT >key",
            ),
            lines(before, after),
        )
        assertEquals(listOf("~ OWN_SQL a SQL GRANT 1>GRANT 3", "- OWN_SQL b"), lines(before, before.copy(sqlBlocks = listOf(a.copy(sql = "GRANT 3")))))
        // the name of a block is only for the reader of the model
        assertEquals(emptyList(), lines(before, before.copy(sqlBlocks = listOf(a.copy(name = "rights"), b))))
    }

    @Test
    fun `models with other IDs are matched by name`() {
        val random = shop.withNewIds { "z" + it.hashCode().toUInt().toString(16).padStart(12, 'f') }
        assertEquals(emptyList(), lines(shop, random))
        assertFalse(SchemaDiff.of(shop, random).byNameOnly)
        // an ID of the app that happens to hold letters first and then digits
        assertFalse(SchemaDiff.of(shop, shop.withNewIds { "tabc" + it.hashCode().toUInt().toString().padStart(10, '0').takeLast(9) }).byNameOnly)
        // deleted and created again
        assertEquals(emptyList(), lines(shop, shop.with("t_customer") { t -> t.copy(columns = t.columns.map { if (it.id == "c_fax") it.copy(id = "c0123456789ab") else it }, uniqueConstraints = listOf(UniqueConstraint("u_1", null, listOf("c_email", "c0123456789ab")))) }))
    }

    @Test
    fun `counted IDs of two imports do not make up renames`() {
        val first = shop.numbered()
        // a table in front and a column in the middle shift every number behind them
        val log = Table("t_log", "log", Bounds(0, 0), columns = listOf(Column("c_l", "line", "text")))
        val second = shop.copy(tables = listOf(log) + shop.tables).numbered()
        assertEquals(listOf("+ TABLE log"), lines(first, second))
        assertTrue(SchemaDiff.of(first, second).byNameOnly)
        val column = shop.with("t_orders") { it.copy(columns = listOf(it.columns[0], Column("c_note", "note", "text"), it.columns[1])) }.numbered()
        assertEquals(listOf("+ orders/COLUMN note"), lines(first, column))
        assertEquals(listOf("- orders/COLUMN note"), lines(column, first))
        // edited on in the app, the numbers keep their meaning
        val x = first.tables.first()
        val renamed = first.with(x.id) { it.copy(name = "client") }.let { d -> d.copy(tables = d.tables + customer.copy(id = "t0123456789ab", indexes = emptyList())) }
        assertEquals(listOf("~ TABLE client NAME customer>client", "+ TABLE customer"), lines(first, renamed))
    }

    /** The IDs as the app gives them: random, so the same one is the same element. */
    private fun Diagram.edited() = withNewIds { "c" + it.hashCode().toUInt().toString(16).padStart(12, 'e') }

    @Test
    fun `a name used again does not hide the renames`() {
        // email deleted, fax renamed to email, id to no; also the names of two columns swapped
        fun edit(d: Diagram): Diagram {
            val t = d.tables.first()
            val (id, email, fax) = t.columns
            return d.with(t.id) { it.copy(columns = listOf(id.copy(name = "no"), fax.copy(name = "email")), indexes = emptyList(), uniqueConstraints = emptyList()) }
                .let { r -> r.copy(tables = r.tables.map { x -> x.copy(columns = x.columns.filter { c -> c.id != email.id }) }) }
        }
        val before = shop.edited()
        assertEquals(
            listOf("~ customer/COLUMN no NAME id>no", "~ customer/COLUMN email NAME fax>email", "- customer/COLUMN email", "- customer/UNIQUE email, fax", "- customer/INDEX customer_email"),
            lines(before, edit(before)),
        )
        val t = before.tables.first()
        val swapped = before.with(t.id) { it.copy(columns = listOf(t.columns[0], t.columns[1].copy(name = "fax"), t.columns[2].copy(name = "email"))) }
        assertEquals(listOf("~ customer/COLUMN fax NAME email>fax", "~ customer/COLUMN email NAME fax>email"), lines(before, swapped))
        assertFalse(SchemaDiff.of(before, swapped).byNameOnly)
    }

    @Test
    fun `counted IDs say nothing about keys and unrelated tables`() {
        fun relationship(id: String, name: String?, parent: String) = Relationship(id, name, parent, "t2", listOf(ColumnPair("c3", "c1")))
        val tables = listOf(
            Table("t1", "customer", Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint"))),
            Table("t2", "orders", Bounds(0, 0), columns = listOf(Column("c3", "id", "bigint")), indexes = listOf(Index("t2.i0", "a", columns = listOf(IndexColumn("c3"))), Index("t2.i1", "b", columns = listOf(IndexColumn(null, expression = "x"))))),
            Table("t4", "item", Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint"))),
        )
        val before = Diagram(tables, listOf(relationship("r9", "item_fk", "t4")))
        // a foreign key and an index in front take the numbers
        assertEquals(listOf("+ RELATIONSHIP cust_fk"), lines(before, before.copy(relationships = listOf(relationship("r9", "cust_fk", "t1"), relationship("r10", "item_fk", "t4")))))
        assertEquals(listOf("- orders/INDEX a"), lines(before, before.with("t2") { t -> t.copy(indexes = listOf(t.indexes[1].copy(id = "t2.i0"))) }))
        // another table of another import
        val log = Table("t2", "log", Bounds(0, 0), columns = listOf(Column("c3", "line", "text")))
        assertEquals(listOf("+ TABLE log", "- TABLE orders"), lines(before.copy(relationships = emptyList()), Diagram(listOf(tables[0], log, tables[2]))))
        // but renamed after the import
        assertEquals(listOf("~ TABLE purchase NAME orders>purchase"), lines(before, before.with("t2") { it.copy(name = "purchase") }))
    }

    @Test
    fun `duplicate names, and an element created in the app before, do not contradict the IDs`() {
        val t = Table("t1", "a", Bounds(0, 0), columns = listOf(Column("c1", "x", "int"), Column("c2", "x", "int"), Column("c3", "y", "int")))
        val model = Diagram(listOf(t, t.copy(id = "t4"), Table("t5", "v", Bounds(0, 0), view = ViewDefinition("SELECT 1"))))
        assertFalse(SchemaDiff.of(model, model).byNameOnly)
        assertEquals(emptyList(), lines(model, model))
        assertEquals(listOf("~ VIEW w NAME v>w"), lines(model, model.with("t5") { it.copy(name = "w") }))
        // y was deleted and created again in the app, x renamed; compared in both directions
        val before = Diagram(listOf(t.copy(columns = t.columns.drop(1))))
        val after = Diagram(listOf(t.copy(columns = listOf(Column("c2", "z", "int"), Column("c0123456789ab", "y", "int")))))
        assertEquals(listOf("~ a/COLUMN z NAME x>z"), lines(before, after))
        assertEquals(listOf("~ a/COLUMN x NAME z>x"), lines(after, before))
    }

    @Test
    fun `what stands in quotes in a type counts as it is`() {
        fun type(a: String, b: String, database: Database) =
            lines(shop.copy(database = database).with("t_customer") { t -> t.withColumn("c_fax") { it.copy(type = a) } }, shop.copy(database = database).with("t_customer") { t -> t.withColumn("c_fax") { it.copy(type = b) } })
        assertEquals(listOf("~ customer/COLUMN fax TYPE enum('New','x y')>enum('new','xy')"), type("enum('New','x y')", "enum('new','xy')", Database.MYSQL))
        assertEquals(emptyList(), type("ENUM('New', 'x y')", "enum('New','x y')", Database.MYSQL))
        assertEquals(1, type("\"Mood\"", "mood", Database.POSTGRESQL).size)
    }

    @Test
    fun `what the export leaves out is no difference`() {
        val drafts = shop.with("t_customer") { t ->
            t.copy(
                indexes = t.indexes.map { it.copy(method = "BTREE", nullsNotDistinct = true) } + Index("i_draft", "draft"),
                uniqueConstraints = t.uniqueConstraints.map { it.copy(initiallyDeferred = true) } + UniqueConstraint("u_draft", "draft", emptyList()),
                checkConstraints = t.checkConstraints + CheckConstraint("k_draft", "draft", " "),
            )
        }.with("t_names") { it.copy(view = it.view!!.copy(sql = it.view!!.sql + ";\n")) }
        assertEquals(emptyList(), lines(shop, shop.copy(sqlBlocks = listOf(SqlBlock("b_draft", "draft", sql = " ")))))
        assertEquals(emptyList(), lines(shop, drafts.copy(relationships = drafts.relationships + fk.copy(id = "r_draft", columns = emptyList()))))
        // MySQL has no names for primary keys
        val mysql = shop.copy(database = Database.MYSQL)
        assertEquals(emptyList(), lines(mysql, mysql.with("t_customer") { it.copy(primaryKeyName = "pk") }))
    }

    @Test
    fun `models for different databases are refused`() {
        assertFailsWith<IllegalArgumentException> { SchemaDiff.of(shop, shop.copy(database = Database.SQLITE)) }
    }
}
