package org.ermaster2.sqlserver

import org.ermaster2.dialect.ModelCheck
import org.ermaster2.edit.DatabaseConversion
import org.ermaster2.model.Bounds
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The SQL Server rules of the model check and the conversion, without Docker (the database test checks them against the server). */
class SqlServerModelCheckTest {

    private fun table(id: String, name: String, vararg columns: Column, indexes: List<Index> = emptyList()) =
        Table(id, name, Bounds(0, 0), columns = columns.toList(), indexes = indexes)

    private fun fk(id: String, parent: String, child: String, childColumn: String, parentColumn: String, onDelete: ReferentialAction? = null, onUpdate: ReferentialAction? = null) =
        Relationship(id, null, parent, child, listOf(ColumnPair(childColumn, parentColumn)), onDelete = onDelete, onUpdate = onUpdate)

    private fun messages(d: Diagram) = ModelCheck.check(d).map { it.message }

    @Test
    fun `cascading actions must not reference their own table, close a cycle or open a second path`() {
        val a = table("a", "a", Column("a1", "id", "int", primaryKey = true), Column("a2", "b", "int"))
        val b = table("b", "b", Column("b1", "id", "int", primaryKey = true), Column("b2", "a", "int"), Column("b3", "parent", "int"))
        val c = table("c", "c", Column("c1", "id", "int", primaryKey = true), Column("c2", "a", "int"), Column("c3", "b", "int"))
        val d = Diagram(
            tables = listOf(a, b, c),
            relationships = listOf(
                fk("r1", "a", "b", "b2", "a1", onDelete = ReferentialAction.CASCADE),
                // a second path from a to c (a → b → c besides a → c)
                fk("r2", "a", "c", "c2", "a1", onDelete = ReferentialAction.CASCADE),
                fk("r3", "b", "c", "c3", "b1", onDelete = ReferentialAction.SET_NULL),
                // the own table, and a cycle a → b → a
                fk("r4", "b", "b", "b3", "b1", onUpdate = ReferentialAction.CASCADE),
                fk("r5", "b", "a", "a2", "b1", onDelete = ReferentialAction.CASCADE),
            ),
            database = Database.SQLSERVER,
        )
        assertEquals(
            listOf(
                // in the order of the export (child table): b → a comes first, so a → b closes the cycle
                "Beziehung b → a: ON DELETE CASCADE ergibt mit den anderen Fremdschlüsseln einen Zyklus oder einen zweiten Weg zu einer Tabelle; SQL Server lehnt das ab, NO ACTION verwenden",
                "Beziehung c → b: ON DELETE SET NULL ergibt mit den anderen Fremdschlüsseln einen Zyklus oder einen zweiten Weg zu einer Tabelle; SQL Server lehnt das ab, NO ACTION verwenden",
                "Beziehung b → b: ON UPDATE CASCADE auf die eigene Tabelle lehnt SQL Server ab; NO ACTION verwenden",
            ),
            messages(d),
        )
        // ON DELETE and ON UPDATE are separate: an update path besides a delete path is fine
        val separate = d.copy(relationships = listOf(fk("r1", "a", "b", "b2", "a1", onDelete = ReferentialAction.CASCADE), fk("r2", "a", "c", "c2", "a1", onUpdate = ReferentialAction.CASCADE),
            fk("r3", "b", "c", "c3", "b1", onDelete = ReferentialAction.CASCADE)))
        assertEquals(emptyList(), messages(separate))
        // saving for SQL Server makes the refused actions NO ACTION
        val converted = DatabaseConversion.convert(d.copy(database = Database.POSTGRESQL), Database.SQLSERVER)
        assertEquals(emptyList(), converted.issues.map { it.message })
        assertEquals(
            listOf("r1 NO_ACTION null", "r2 CASCADE null", "r3 NO_ACTION null", "r4 null NO_ACTION", "r5 CASCADE null"),
            converted.diagram.relationships.map { "${it.id} ${it.onDelete} ${it.onUpdate}" },
        )
    }

    @Test
    fun `foreign key columns need exactly the type and collation of their parent column`() {
        val parent = table("p", "parent", Column("p1", "id", "decimal", primaryKey = true), Column("p2", "code", "varchar(10)", unique = true, collation = "Latin1_General_CS_AS"))
        val child = table("c", "child", Column("c1", "a", "decimal(18,0)"), Column("c2", "b", "numeric(18,0)"), Column("c3", "code", "varchar(10)"))
        val d = Diagram(
            tables = listOf(parent, child),
            relationships = listOf(fk("r1", "p", "c", "c1", "p1"), fk("r2", "p", "c", "c2", "p1"), fk("r3", "p", "c", "c3", "p2")),
            database = Database.SQLSERVER,
        )
        assertEquals(
            listOf(
                "Beziehung child → parent: child.b (numeric(18,0)) passt nicht zu parent.id (decimal); SQL Server lehnt den Fremdschlüssel ab",
                "Beziehung child → parent: child.code hat eine andere Collation als parent.code; SQL Server lehnt den Fremdschlüssel ab",
                "Unique-Constraint von parent.code: SQL Server lässt hier nur ein NULL zu (wie NULLS NOT DISTINCT); für mehrere NULLs einen Unique-Index mit WHERE … IS NOT NULL verwenden",
            ).sorted(),
            messages(d).sorted(),
        )
        // saving for SQL Server gives the child the parent's type: varchar(20) → varchar(10) would refuse the key
        val pg = Diagram(
            tables = listOf(
                table("p", "parent", Column("p1", "id", "varchar(10)", primaryKey = true)),
                table("c", "child", Column("c1", "id", "integer", primaryKey = true), Column("c2", "parent", "varchar(20)")),
            ),
            relationships = listOf(fk("r1", "p", "c", "c2", "p1")),
        )
        val converted = DatabaseConversion.convert(pg, Database.SQLSERVER)
        assertEquals(emptyList(), converted.issues.map { it.message })
        assertEquals("nvarchar(10)", converted.diagram.table("c")!!.column("c2")!!.type)
        assertTrue(converted.notes.any { it.message == "Spalte child.parent: nvarchar(10) wie parent.id (SQL Server verlangt bei Fremdschlüsseln denselben Typ)" }, converted.notes.toString())
    }

    @Test
    fun `a unique constraint over columns that may be NULL admits one NULL, saving makes it a filtered index`() {
        val t = Table(
            "t", "item", Bounds(0, 0),
            columns = listOf(Column("c1", "id", "int", primaryKey = true), Column("c2", "code", "varchar(10)", unique = true), Column("c3", "a", "int"), Column("c4", "b", "int", notNull = true)),
            uniqueConstraints = listOf(UniqueConstraint("u1", "item_ab", listOf("c3", "c4")), UniqueConstraint("u2", "item_ab_nnd", listOf("c3", "c4"), nullsNotDistinct = true)),
            indexes = listOf(Index("i1", "item_a", unique = true, columns = listOf(IndexColumn("c3"))), Index("i2", "item_a_set", unique = true, columns = listOf(IndexColumn("c3")), where = "a > 0")),
        )
        assertEquals(
            listOf(
                "Unique-Constraint von item.code: SQL Server lässt hier nur ein NULL zu (wie NULLS NOT DISTINCT); für mehrere NULLs einen Unique-Index mit WHERE … IS NOT NULL verwenden",
                "Unique-Constraint item_ab in item: SQL Server lässt hier nur ein NULL zu (wie NULLS NOT DISTINCT); für mehrere NULLs einen Unique-Index mit WHERE … IS NOT NULL verwenden",
                "Index item_a (item): SQL Server lässt hier nur ein NULL zu (wie NULLS NOT DISTINCT); für mehrere NULLs einen Unique-Index mit WHERE … IS NOT NULL verwenden",
            ),
            messages(Diagram(tables = listOf(t), database = Database.SQLSERVER)),
        )
        val converted = DatabaseConversion.convert(Diagram(tables = listOf(t)), Database.SQLSERVER)
        assertEquals(emptyList(), converted.issues.map { it.message })
        val item = converted.diagram.tables.single()
        assertEquals(listOf("item_ab_nnd"), item.uniqueConstraints.map { it.name })
        assertEquals(
            listOf("item_a unique a IS NOT NULL", "item_a_set unique a > 0", "item_code_key unique code IS NOT NULL", "item_ab unique a IS NOT NULL"),
            item.indexes.map { "${it.name} unique ${it.where}" },
        )
    }

    @Test
    fun `names of constraints and tables share the schema, key and index names the table`() {
        val t = Table(
            "t", "item", Bounds(0, 0), primaryKeyName = "item_key",
            columns = listOf(Column("c1", "id", "int", primaryKey = true), Column("c2", "code", "int")),
            indexes = listOf(Index("i1", "item_key", columns = listOf(IndexColumn("c2")))),
            checkConstraints = listOf(CheckConstraint("k1", "other", "code > 0")),
        )
        val other = table("o", "other", Column("o1", "id", "int", primaryKey = true), indexes = listOf(Index("i2", "item_key", columns = listOf(IndexColumn("o1")))))
        assertEquals(
            listOf(
                "Check-Constraint other (item): Name schon vergeben (Tabelle other); in SQL Server teilen sich Constraints die Namen eines Schemas mit Tabellen und Views",
                "Primärschlüssel item_key (item): Name schon vergeben (Index item_key (item)); in SQL Server heißt der Index eines Primärschlüssels oder Unique-Constraints wie dieser und teilt sich die Namen der Tabelle mit ihren Indizes",
            ),
            messages(Diagram(tables = listOf(t, other), database = Database.SQLSERVER)),
        )
    }

    @Test
    fun `one clustered index, no max types in keys, no TRUE, json only from 2025`() {
        val t = Table(
            "t", "item", Bounds(0, 0),
            columns = listOf(
                Column("c1", "id", "nvarchar(max)", primaryKey = true), Column("c2", "a", "int"), Column("c3", "flag", "bit", default = ColumnDefault.Expression("TRUE")),
                Column("c4", "data", "json"), Column("c5", "name", "nvarchar"),
            ),
            indexes = listOf(Index("i1", "item_a", method = "clustered", columns = listOf(IndexColumn("c2"))), Index("i2", "item_a2", method = "CLUSTERED", columns = listOf(IndexColumn("c2"), IndexColumn("c3")))),
        )
        assertEquals(
            listOf(
                "Spalte item.flag: SQL Server kennt TRUE nicht, 1 verwenden",
                "Spalte item.data: json gibt es erst ab SQL Server 2025",
                "Spalte item.name: nvarchar braucht eine Länge, z. B. nvarchar(255)",
                "Index item_a (item): Methode clustered höchstens 1-mal je Tabelle",
                "Index item_a2 (item): Methode clustered höchstens 1-mal je Tabelle",
                "Spalte item.id: Typ nvarchar(max) geht in SQL Server nicht in Schlüssel, Unique-Constraints, Indizes und Fremdschlüssel (einen Typ mit Länge verwenden, z. B. nvarchar(100))",
            ).sorted(),
            messages(Diagram(tables = listOf(t), database = Database.SQLSERVER)).sorted(),
        )
    }

    @Test
    fun `booleans become 1 and 0 when saving for SQL Server, and TRUE and FALSE again from it`() {
        val pg = Diagram(tables = listOf(table("t", "item", Column("c1", "id", "integer", primaryKey = true), Column("c2", "a", "boolean", default = ColumnDefault.Expression("true")),
            Column("c3", "b", "boolean", default = ColumnDefault.Literal("f")))))
        val mssql = DatabaseConversion.convert(pg, Database.SQLSERVER).diagram
        assertEquals(listOf("bit 1", "bit 0"), mssql.tables.single().columns.drop(1).map { "${it.type} ${(it.default as ColumnDefault.Expression).sql}" })
        val back = DatabaseConversion.convert(mssql.copy(tables = mssql.tables.map { t -> t.copy(columns = t.columns.map { c -> if (c.name == "a") c.copy(default = ColumnDefault.Expression("((1))")) else c }) }), Database.POSTGRESQL).diagram
        assertEquals(listOf("boolean TRUE", "boolean FALSE"), back.tables.single().columns.drop(1).map { "${it.type} ${(it.default as ColumnDefault.Expression).sql}" })
    }

    @Test
    fun `SET DEFAULT needs a default on the NOT NULL columns of the key`() {
        val venue = table("v", "venue", Column("v1", "id", "int", primaryKey = true))
        fun show(default: ColumnDefault?) = table("s", "show", Column("s1", "id", "int", primaryKey = true), Column("s2", "venue_id", "int", notNull = true, default = default))
        val key = fk("r", "v", "s", "s2", "v1", onDelete = ReferentialAction.SET_DEFAULT)
        val d = Diagram(tables = listOf(venue, show(null)), relationships = listOf(key), database = Database.SQLSERVER)
        assertTrue(
            "Beziehung show → venue: ON DELETE SET DEFAULT braucht in SQL Server einen Default für die Spalte venue_id (NOT NULL); Default angeben oder NO ACTION verwenden" in messages(d),
            messages(d).toString(),
        )
        assertTrue(messages(d.copy(tables = listOf(venue, show(ColumnDefault.Expression("0"))))).none { "SET DEFAULT" in it })
        val h2 = d.copy(database = Database.H2)
        val converted = DatabaseConversion.convert(h2, Database.SQLSERVER)
        assertEquals(ReferentialAction.NO_ACTION, converted.diagram.relationships.single().onDelete)
        assertTrue(converted.issues.none { "SET DEFAULT" in it.message }, converted.issues.toString())
    }

    @Test
    fun `cascades are checked in the order of the export, also with a default schema`() {
        fun table(id: String, schema: String? = null) = Table(id, id, Bounds(0, 0), schema = schema, columns = listOf(Column("$id-1", "id", "int", notNull = true, primaryKey = true), Column("$id-2", "a", "int"), Column("$id-3", "b", "int")))
        fun fk(id: String, parent: String, child: String, column: Int) = Relationship(id, id, parentTableId = parent, childTableId = child, columns = listOf(ColumnPair("$child-$column", "$parent-1")), onDelete = ReferentialAction.CASCADE)
        // root -> customer -> z and root -> z: the script adds the keys of archive.z before those of sales.customer
        val d = Diagram(
            tables = listOf(table("root"), table("customer"), table("z", "archive")),
            relationships = listOf(fk("r1", "root", "customer", 2), fk("r2", "customer", "z", 2), fk("r3", "root", "z", 3)),
            database = Database.SQLSERVER, defaultSchema = "sales",
        )
        assertEquals(listOf("r1"), ModelCheck.cascadeConflicts(d).map { it.first.id })
    }
}
