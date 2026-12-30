package org.ermaster2.edit

import org.ermaster2.edit.TsvTables.Field
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import org.ermaster2.model.ViewDefinition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TsvTablesTest {

    private val customer = Table(
        "t1", "customer", Bounds(100, 100),
        columns = listOf(Column("c1", "id", "bigint", notNull = true, primaryKey = true), Column("c2", "name", "text")),
    )
    private val diagram = Diagram(tables = listOf(customer, Table("v1", "report", Bounds(400, 100), view = ViewDefinition("SELECT 1"))))

    @Test
    fun `a link or a sentence from the clipboard is no table, a list of names is`() {
        val link = TsvTables.plan("https://example.org/some/link?x=1", diagram, "customer")
        assertTrue(link.isEmpty)
        assertEquals(listOf("Zeile 1: „https://example.org/some/link?x=1“ ist kein Tabellenname, übersprungen."), link.messages)
        assertTrue(TsvTables.plan("Bitte bis morgen erledigen.\nwww.example.org\nCREATE TABLE a (id int);", diagram).isEmpty)
        val names = TsvTables.plan("orders\nsales.Order_Items\n顧客\n2024_orders\nhttps://example.org\ninvoice\tid", diagram)
        assertEquals(listOf(null to "orders", "sales" to "Order_Items", null to "顧客", null to "2024_orders", null to "invoice"), names.tables.map { it.schema to it.name })
    }

    @Test
    fun `a header in any order and language names the fields, new tables and new columns of existing ones`() {
        val rows = listOf(
            listOf("Beschreibung", "Spalte", "Tabelle", "Datentyp", "Länge", "Nachkommastellen", "NN", "PK", "Standardwert"),
            listOf("Kunde", "email", "customer", "varchar", "200", "", "x"),
            listOf("", "", "customer", "text"),
            listOf("Schlüssel", "id", "invoice", "bigint", "", "", "ja", "ja"),
            listOf("", "amount", "", "numeric", "10", "2"),
            listOf("", "total", "", "numeric(12,2)", "5", "", "nein", "", "0"),
            listOf("", "status", "", "text", "", "", "", "", "neu"),
            listOf("", "id", "customer", "bigint"),
        ).map { it.joinToString("\t") }
        val plan = TsvTables.plan(rows.joinToString("\n"), diagram)
        assertTrue(plan.header)
        assertEquals(
            listOf(Field.COMMENT, Field.COLUMN, Field.TABLE, Field.TYPE, Field.LENGTH, Field.SCALE, Field.NOT_NULL, Field.PRIMARY_KEY, Field.DEFAULT),
            plan.fields,
        )
        assertEquals(
            listOf(
                "Zeile 3: kein Spaltenname, übersprungen.",
                "Zeile 8: „customer.id“ gibt es schon, bleibt unverändert.",
            ),
            plan.messages,
        )
        assertEquals(listOf("customer" to "t1", "invoice" to null), plan.tables.map { it.name to it.existingId })
        assertEquals(1 to 5, plan.newTables to plan.newColumns)
        val email = plan.tables[0].columns.single()
        assertEquals(Column(email.id, "email", "varchar(200)", notNull = true, comment = "Kunde"), email)
        val invoice = plan.tables[1].columns
        assertEquals(listOf("id", "amount", "total", "status"), invoice.map { it.name })
        assertEquals(listOf("bigint", "numeric(10,2)", "numeric(12,2)", "text"), invoice.map { it.type })
        assertEquals(listOf(true, false, false, false), invoice.map { it.primaryKey })
        assertEquals(listOf(true, false, false, false), invoice.map { it.notNull })
        assertEquals(listOf(null, null, ColumnDefault.Expression("0"), ColumnDefault.Literal("neu")), invoice.map { it.default })

        val (after, touched) = TsvTables.apply(diagram, plan)
        val newTable = after.tables.single { it.name == "invoice" }
        assertEquals(setOf("t1", newTable.id), touched)
        assertEquals(listOf("id", "name", "email"), after.table("t1")!!.columns.map { it.name })
        assertEquals(Bounds(100, 100), after.table("t1")!!.bounds)
        // placed below the existing tables
        assertTrue(newTable.bounds.y > 100, "${newTable.bounds}")
    }

    @Test
    fun `without a header the default order applies and rows without a table go to the default table`() {
        val text = "\tphone\ttext\t\t\t\tPrivate number\nreport\tx\tint\nshop.item\tid\tbigint\tx\tx\n\nshop.item\tprice\tnumeric\tvielleicht"
        val plan = TsvTables.plan(text, diagram, defaultTable = "customer")
        assertFalse(plan.header)
        assertEquals(TsvTables.DEFAULT_ORDER, plan.fields)
        assertEquals(
            listOf(
                "Zeile 2: „report“ ist eine View, übersprungen.",
                "Zeile 5: „vielleicht“ unter NOT NULL als ja/nein nicht verstanden, gilt als nein.",
            ),
            plan.messages,
        )
        assertEquals(listOf(Triple(null, "customer", listOf("phone")), Triple("shop", "item", listOf("id", "price"))),
            plan.tables.map { Triple(it.schema, it.name, it.columns.map { c -> c.name }) })
        assertEquals("Private number", plan.tables[0].columns.single().comment)
    }

    @Test
    fun `SQLite matches names regardless of case and has no schemas, quoted cells keep tabs and line breaks`() {
        val sqlite = diagram.copy(database = Database.SQLITE)
        val text = "Table\tColumn\tType\tComment\nCUSTOMER\tNAME\tTEXT\tx\nCustomer\tnotes\tTEXT\t\"two\nlines \"\"quoted\"\"\"\nmain.thing\tid\tINTEGER"
        val plan = TsvTables.plan(text, sqlite)
        assertEquals(listOf("Zeile 2: „customer.NAME“ gibt es schon, bleibt unverändert."), plan.messages)
        assertEquals("two\nlines \"quoted\"", plan.tables[0].columns.single().comment)
        assertNull(plan.tables[1].schema)
        assertEquals("main.thing", plan.tables[1].name)
    }

    @Test
    fun `header cells and yes-no values are recognized loosely`() {
        assertEquals(Field.NOT_NULL, TsvTables.field(" Not_Null: "))
        assertEquals(Field.PRIMARY_KEY, TsvTables.field("Primary-Key"))
        assertEquals(Field.TYPE, TsvTables.field("Data Type"))
        assertNull(TsvTables.field("Anzahl"))
        assertEquals(listOf(true, true, false, null), listOf("X", "✓", "nein", "vielleicht").map(TsvTables::yesNo))
        assertTrue(TsvTables.plan("\n \n", diagram).isEmpty)
    }

    @Test
    fun `a Japanese table definition sheet is understood`() {
        val rows = listOf(
            listOf("テーブル名", "論理名", "カラム名", "データ型", "桁数", "必須", "主キー", "デフォルト", "備考"),
            listOf("orders", "注文番号", "order_no", "bigint", "", "○", "○", "", ""),
            listOf("", "顧客名", "customer_name", "varchar", "100", "×", "", "", "敬称なし"),
        ).map { it.joinToString("\t") }
        val plan = TsvTables.plan(rows.joinToString("\n"), diagram)
        assertTrue(plan.header)
        assertTrue(plan.messages.isEmpty(), "messages: ${plan.messages}")
        val table = plan.tables.single()
        assertEquals("orders", table.name)
        val (id, name) = table.columns
        assertEquals(listOf("order_no", "bigint", true, true), listOf(id.name, id.type, id.notNull, id.primaryKey))
        assertEquals(listOf("customer_name", "varchar(100)", false, false), listOf(name.name, name.type, name.notNull, name.primaryKey))
        assertTrue("顧客名" in name.comment.orEmpty() && "敬称なし" in name.comment.orEmpty(), name.comment)
    }

    @Test
    fun `the schema column is read against the default schema of the diagram`() {
        fun planned(d: Diagram, name: String) = TsvTables.plan("Tabelle\tSpalte\n$name\tx", d).tables.single().let { Triple(it.existingId, it.schema, it.name) }
        val sales = diagram.copy(defaultSchema = "sales")
        assertEquals(Triple("t1", null, "customer"), planned(sales, "customer"))
        assertEquals(Triple("t1", null, "customer"), planned(sales, "sales.customer"))
        assertEquals(Triple(null, "public", "customer"), planned(sales, "public.customer"))
        assertEquals(Triple(null, null, "invoice"), planned(sales, "sales.invoice"))
        // upper and lower case count as the same schema in SQL Server: one new table, not two
        val mixed = TsvTables.plan("Tabelle\tSpalte\ninvoice\ta\nSales.invoice\tb", sales.copy(database = Database.SQLSERVER))
        assertEquals(listOf(null to listOf("a", "b")), mixed.tables.map { t -> t.schema to t.columns.map { it.name } })
        // both exist: each spelling finds its own table
        val both = diagram.copy(tables = diagram.tables + customer.copy(id = "t9", schema = "public"))
        assertEquals("t1", planned(both, "customer").first)
        assertEquals("t9", planned(both, "public.customer").first)
        // without a default, the usual schema finds the table that names none; a new table keeps what is written
        assertEquals("t1", planned(diagram, "public.customer").first)
        assertEquals(Triple(null, "public", "invoice"), planned(diagram, "public.invoice"))
    }
}
