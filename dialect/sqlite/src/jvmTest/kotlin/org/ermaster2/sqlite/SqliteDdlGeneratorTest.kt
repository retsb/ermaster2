package org.ermaster2.sqlite

import org.ermaster2.dialect.DdlOptions
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.model.Bounds
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Model with the SQLite features; also used by [SqliteDatabaseTest]. */
internal object SqliteSamples {
    val customer = Table(
        "t1", "customer", Bounds(0, 0), comment = "Customers\nof the shop",
        columns = listOf(
            Column("c1", "id", "INTEGER", notNull = true, primaryKey = true, identity = Identity.AUTOINCREMENT),
            Column("c2", "email", "TEXT", notNull = true, unique = true, collation = "NOCASE", comment = "login"),
            Column("c3", "created", "TEXT", default = ColumnDefault.Expression("CURRENT_TIMESTAMP")),
            Column("c4", "status", "TEXT", default = ColumnDefault.Literal("new")),
            Column("c5", "Order", "INTEGER"),
        ),
        indexes = listOf(
            Index("i1", "customer_status", comment = "for the status list", columns = listOf(IndexColumn("c4"), IndexColumn("c3", descending = true)), where = "status <> 'gone'"),
            Index("i2", "customer_lower_email", unique = true, columns = listOf(IndexColumn(null, expression = "lower(email)"))),
        ),
        checkConstraints = listOf(CheckConstraint("k1", "status_known", "status IN ('new', 'active', 'gone')")),
    )
    val order = Table(
        "t2", "purchase", Bounds(300, 0), strict = true,
        columns = listOf(
            Column("o1", "id", "INTEGER", notNull = true, primaryKey = true),
            Column("o2", "customer_id", "INTEGER", notNull = true),
            Column("o3", "amount", "REAL"),
            Column("o4", "note", "ANY"),
        ),
        uniqueConstraints = listOf(UniqueConstraint("u1", "purchase_customer_amount", listOf("o2", "o3"))),
    )
    val tag = Table(
        "t3", "tag", Bounds(600, 0), withoutRowid = true,
        columns = listOf(Column("g1", "name", "TEXT", notNull = true, primaryKey = true), Column("g2", "parent", "TEXT")),
    )
    val view = Table(
        "v1", "active_customer", Bounds(0, 300), comment = "Who buys",
        view = ViewDefinition("SELECT c.id, c.email, CAST(c.created AS TEXT) AS since FROM customer c WHERE c.status = 'active'"),
    )
    val diagram = Diagram(
        tables = listOf(customer, order, tag, view),
        relationships = listOf(
            Relationship("r1", "purchase_customer", "t1", "t2", listOf(ColumnPair("o2", "c1")), onDelete = ReferentialAction.CASCADE),
            Relationship("r2", null, "t3", "t3", listOf(ColumnPair("g2", "g1")), onUpdate = ReferentialAction.CASCADE, onDelete = ReferentialAction.SET_NULL),
        ),
        database = Database.SQLITE,
    )
}

class SqliteDdlGeneratorTest {

    @Test
    fun `index names in capitals are unique in the whole database too`() {
        fun table(name: String, index: String) =
            Table(name, name, Bounds(0, 0), columns = listOf(Column("$name.a", "a", "integer")), indexes = listOf(Index("i$name", index, columns = listOf(IndexColumn("$name.a")))))
        fun errors(first: String, second: String) =
            ModelCheck.check(Diagram(listOf(table("t", first), table("u", second)), database = Database.SQLITE)).filter { it.isError }.map { it.elementId }
        assertEquals(listOf("t", "u"), errors("Idx_A", "idx_a"))
        assertEquals(emptyList(), errors("Idx_A", "Idx_B"))
    }

    @Test
    fun `tables carry their keys, foreign keys and comments inside CREATE TABLE`() {
        val sql = SqliteDdlGenerator.generate(SqliteSamples.diagram)
        assertTrue(sql.startsWith("/* Fremdschlüssel prüft SQLite nur mit PRAGMA foreign_keys = ON (je Verbindung) */\nPRAGMA foreign_keys = ON;\n"), sql)
        assertTrue(
            """
            CREATE TABLE customer
            (
            	-- Customers of the shop
            	id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            	email TEXT COLLATE NOCASE NOT NULL UNIQUE, -- login
            	created TEXT DEFAULT (CURRENT_TIMESTAMP),
            	status TEXT DEFAULT 'new',
            	"Order" INTEGER,
            	CONSTRAINT status_known CHECK (status IN ('new', 'active', 'gone'))
            );
            """.trimIndent() in sql, sql,
        )
        assertTrue(
            """
            CREATE TABLE purchase
            (
            	id INTEGER NOT NULL,
            	customer_id INTEGER NOT NULL,
            	amount REAL,
            	note ANY,
            	PRIMARY KEY (id),
            	CONSTRAINT purchase_customer_amount UNIQUE (customer_id, amount),
            	CONSTRAINT purchase_customer FOREIGN KEY (customer_id) REFERENCES customer (id) ON DELETE CASCADE
            ) STRICT;
            """.trimIndent() in sql, sql,
        )
        assertTrue("\tFOREIGN KEY (parent) REFERENCES tag (name) ON UPDATE CASCADE ON DELETE SET NULL\n) WITHOUT ROWID;" in sql, sql)
        assertTrue("-- for the status list\nCREATE INDEX customer_status ON customer (status, created DESC) WHERE status <> 'gone';" in sql, sql)
        assertTrue("CREATE UNIQUE INDEX customer_lower_email ON customer ((lower(email)));" in sql, sql)
        assertTrue("-- Who buys\nCREATE VIEW active_customer AS\nSELECT c.id" in sql, sql)
        assertTrue("COMMENT ON" !in sql && "ALTER TABLE" !in sql && "SCHEMA" !in sql, sql)
    }

    @Test
    fun `options leave out foreign keys, indexes and comments, drop children before parents`() {
        val sql = SqliteDdlGenerator.generate(SqliteSamples.diagram, DdlOptions(dropTables = true, foreignKeys = false, indexes = false, comments = false))
        assertTrue("PRAGMA" !in sql && "FOREIGN KEY" !in sql && "CREATE INDEX" !in sql && "--" !in sql, sql)
        assertTrue("DROP VIEW IF EXISTS active_customer;\nDROP TABLE IF EXISTS tag;\nDROP TABLE IF EXISTS purchase;\nDROP TABLE IF EXISTS customer;" in sql, sql)
    }

    @Test
    fun `the model check reports what SQLite cannot do`() {
        val pg = Table(
            "t9", "legacy", Bounds(0, 0), schema = "shop",
            columns = listOf(
                Column("x1", "id", "INTEGER", primaryKey = true, identity = Identity.BY_DEFAULT),
                Column("x2", "code", "TEXT"),
            ),
            indexes = listOf(Index("i9", "legacy_code", columns = listOf(IndexColumn("x2", operatorClass = "text_pattern_ops")), method = "gin", includeColumnIds = listOf("x1"))),
            uniqueConstraints = listOf(UniqueConstraint("u9", "legacy_code_key", listOf("x2"), deferrable = true)),
        )
        val strict = Table(
            "t8", "strict_table", Bounds(0, 0), strict = true, withoutRowid = true,
            columns = listOf(Column("s1", "id", "INTEGER", identity = Identity.AUTOINCREMENT), Column("s2", "at", "DATETIME")),
        )
        val messages = ModelCheck.check(Diagram(tables = listOf(pg, strict), database = Database.SQLITE)).map { "${it.severity} ${it.message}" }
        assertEquals(
            listOf(
                "WARNING Tabelle legacy: Schemas gibt es in SQLite nicht, wird beim Export ignoriert",
                "WARNING Spalte legacy.id: Identity gibt es in SQLite nicht, wird beim Export ignoriert",
                "WARNING Index legacy_code (legacy): die Methode gin gibt es in SQLite nicht, wird beim Export ignoriert",
                "WARNING Index legacy_code (legacy): Operator-Klassen gibt es in SQLite nicht, wird beim Export ignoriert",
                "WARNING Index legacy_code (legacy): INCLUDE gibt es in SQLite nicht, wird beim Export ignoriert",
                "WARNING Unique-Constraint legacy_code_key in legacy: DEFERRABLE gibt es in SQLite nicht, wird beim Export ignoriert",
                "ERROR Spalte strict_table.id: AUTOINCREMENT nur beim einzigen Primärschlüssel",
                "ERROR Spalte strict_table.at: in STRICT-Tabellen nur INT, INTEGER, REAL, TEXT, BLOB, ANY",
                "ERROR Tabelle strict_table: WITHOUT ROWID braucht einen Primärschlüssel",
            ),
            messages,
        )
        assertEquals(
            listOf("Spalte customer.Order: Name muss in SQL in Anführungszeichen stehen (Großbuchstaben, Sonderzeichen oder reserviertes Wort)"),
            ModelCheck.check(SqliteSamples.diagram).map { it.message },
        )
    }

    @Test
    fun `names differing in case collide, any type name is fine`() {
        val t = Table("t1", "Item", Bounds(0, 0), columns = listOf(Column("c1", "id", "INTEGER"), Column("c2", "ID", "my own type"), Column("c3", "x", "VARCHAR(20)")))
        val u = Table("t2", "item", Bounds(0, 0))
        val messages = ModelCheck.check(Diagram(tables = listOf(t, u), database = Database.SQLITE)).map { it.message }
        assertEquals(
            listOf(
                "Tabelle Item: Name kommt 2-mal vor", "Tabelle item: Name kommt 2-mal vor",
                "Spalte Item.id kommt 2-mal vor", "Spalte Item.ID kommt 2-mal vor",
            ),
            messages,
        )
    }
}
