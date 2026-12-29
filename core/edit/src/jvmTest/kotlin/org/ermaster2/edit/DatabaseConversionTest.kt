package org.ermaster2.edit

import org.ermaster2.dialect.ModelCheck
import org.ermaster2.edit.DatabaseConversion.NoteKind
import org.ermaster2.model.Bounds
import org.ermaster2.model.Category
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Policy
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DatabaseConversionTest {

    private val at = Bounds(0, 0)

    private fun Diagram.t(name: String) = tables.single { it.name == name }
    private fun Table.c(name: String) = columns.single { it.name == name }
    private fun DatabaseConversion.Result.messages(kind: NoteKind) = notes.filter { it.kind == kind }.map { it.message }

    private val customer = Table(
        "t1", "customer", at, schema = "shop",
        columns = listOf(
            Column("c1", "id", "bigserial", notNull = true, primaryKey = true),
            Column("c2", "email", "text", notNull = true, unique = true),
            Column("c3", "created", "timestamptz", notNull = true, default = ColumnDefault.Expression("now()")),
            Column("c4", "tags", "text[]"),
            Column("c5", "settings", "jsonb", default = ColumnDefault.Expression("'{}'::jsonb")),
            Column("c6", "token", "uuid", default = ColumnDefault.Expression("gen_random_uuid()")),
            Column("c7", "nickname", "character varying"),
            Column("c8", "active", "boolean", default = ColumnDefault.Literal("FALSE")),
            Column("c9", "score", "numeric(10, 2)", default = ColumnDefault.Expression("random() * 10")),
            Column("c10", "counter", "serial"),
            Column("c11", "remark", "varchar"),
        ),
        indexes = listOf(
            Index("i1", "customer_settings", method = "gin", columns = listOf(IndexColumn("c5"))),
            Index("i2", "customer_active", unique = true, columns = listOf(IndexColumn("c2")), where = "active"),
            Index("i3", "customer_created", columns = listOf(IndexColumn("c3")), where = "active"),
        ),
        rawConstraints = listOf("CONSTRAINT customer_nick UNIQUE (nickname, email) DEFERRABLE"),
    )
    private val order = Table(
        "t2", "order", at, schema = "sales",
        columns = listOf(
            Column("d1", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.ALWAYS),
            Column("d2", "customer_id", "bigint", notNull = true),
        ),
    )
    private val sameName = Table("t3", "customer", at, schema = "archive", columns = listOf(Column("e1", "id", "bigint", primaryKey = true)))
    private val pg = Diagram(
        tables = listOf(customer, order, sameName, Table("v1", "big_customers", at, view = ViewDefinition("SELECT * FROM shop.customer", materialized = true))),
        relationships = listOf(
            Relationship("r1", "order_customer", "t1", "t2", listOf(ColumnPair("d2", "c1")), onDelete = ReferentialAction.SET_DEFAULT),
        ),
        database = Database.POSTGRESQL,
    )

    @Test
    fun `PostgreSQL to MySQL`() {
        val result = DatabaseConversion.convert(pg, Database.MYSQL)
        val d = result.diagram
        assertEquals(Database.MYSQL, d.database)
        assertEquals(listOf("customer", "order", "customer_2", "big_customers"), d.tables.map { it.name }, "schemas gone, the clash renamed")
        assertTrue(d.tables.all { it.schema == null })
        val c = d.t("customer")
        assertEquals(
            listOf("bigint", "varchar(255)", "datetime(6)", "json", "json", "char(36)", "varchar(255)", "boolean", "decimal(10,2)", "int", "longtext"),
            c.columns.map { it.type },
        )
        assertEquals(Identity.AUTOINCREMENT, c.c("id").identity)
        assertEquals(null, c.c("counter").identity, "MySQL generates one key per table")
        assertEquals(ColumnDefault.Expression("CURRENT_TIMESTAMP(6)"), c.c("created").default)
        assertEquals(ColumnDefault.Expression("'{}'"), c.c("settings").default)
        assertEquals(ColumnDefault.Expression("(uuid())"), c.c("token").default)
        assertEquals(ColumnDefault.Expression("FALSE"), c.c("active").default)
        assertEquals(ColumnDefault.Expression("random() * 10"), c.c("score").default, "kept, listed for checking")
        assertEquals(listOf("customer_created"), c.indexes.map { it.name }, "gin and the partial unique index removed")
        assertEquals(null, c.indexes.single().where)
        assertEquals(emptyList(), c.rawConstraints)
        assertEquals(listOf(listOf("c7", "c2") to false), c.uniqueConstraints.map { it.columnIds to it.deferrable })
        assertEquals(Identity.AUTOINCREMENT, d.t("order").c("id").identity)
        assertEquals(null, d.relationships.single().onDelete)
        assertEquals(false, d.t("big_customers").view!!.materialized)

        assertEquals(
            listOf(
                "Tabelle customer: Schema shop entfernt",
                "Tabelle customer: Index customer_settings entfernt (MySQL hat die Methode gin nicht)",
                "Tabelle customer: Index customer_active entfernt (MySQL hat keine Unique-Indizes mit WHERE)",
                "Tabelle customer: Unique-Constraint customer_nick: DEFERRABLE entfernt",
                "Tabelle order: Schema sales entfernt",
                "Tabelle customer: Schema archive entfernt",
                "Spalte customer.counter: Schlüsselerzeugung entfernt (in MySQL hier nicht möglich)",
            ),
            result.messages(NoteKind.REMOVED),
        )
        assertEquals(
            listOf(
                "Spalte customer.settings: Default '{}'::jsonb → '{}'",
                "Tabelle customer: Index customer_created: WHERE entfernt, der Index umfasst alle Zeilen",
                "Tabelle customer: umbenannt in customer_2",
                "Spalte customer.email: varchar(255) statt longtext, weil die Spalte in einem Schlüssel oder Index steht",
                "Spalte customer.nickname: varchar(255) statt longtext, weil die Spalte in einem Schlüssel oder Index steht",
                "Spalte customer.created: timestamptz → datetime(6) (die Zeitzone wird nicht gespeichert)",
                "Spalte customer.tags: text[] → json (das Array wird als JSON gespeichert)",
                "Spalte customer.token: uuid → char(36) (als Text gespeichert, ohne Prüfung des Formats)",
                "Beziehung order → customer: ON DELETE SET DEFAULT entfernt (MySQL kennt es nicht)",
                "View big_customers: wird eine normale View (MySQL hat keine materialisierten Views)",
            ).sorted(),
            result.messages(NoteKind.CHANGED).sorted(),
        )
        assertEquals(
            listOf("Spalte customer.score: Default „random() * 10“ prüfen", "View big_customers: Abfrage prüfen"),
            result.messages(NoteKind.CHECK),
        )
        assertEquals(emptyList(), result.issues.filter { it.isError }.map { it.message })
    }

    @Test
    fun `rules offer choices and apply them`() {
        val result = DatabaseConversion.convert(pg, Database.MYSQL)
        val rules = result.rules.associateBy { it.key }
        assertEquals(setOf("timestamptz", "array", "uuid", "varchar"), rules.keys, "text only in a key here: the choice cannot apply")
        assertEquals(1, rules.getValue("varchar").columns, "nickname is in a unique constraint")
        val time = rules.getValue("timestamptz")
        assertEquals("timestamptz", time.label)
        assertEquals(1, time.columns)
        assertEquals(
            listOf(
                DatabaseConversion.Option("datetime(6)", "die Zeitzone wird nicht gespeichert"),
                DatabaseConversion.Option("timestamp(6)", "in UTC umgerechnet, nur Zeitpunkte bis 2038"),
            ),
            time.options,
        )
        assertEquals(listOf("longtext", "varchar(255)"), rules.getValue("varchar").options.map { it.type }, "only varchar without length")

        val chosen = DatabaseConversion.convert(pg, Database.MYSQL, mapOf("timestamptz" to 1, "uuid" to 1, "varchar" to 1, "text" to 9))
        val c = chosen.diagram.t("customer")
        assertEquals("timestamp(6)", c.c("created").type)
        assertEquals("binary(16)", c.c("token").type)
        assertEquals("varchar(255)", c.c("nickname").type, "in a unique constraint: MySQL needs a varchar there")
        assertEquals("varchar(255)", c.c("remark").type, "the second choice")
        assertEquals(1, chosen.rules.single { it.key == "timestamptz" }.chosen)
    }

    @Test
    fun `text choices with sizes, and an index out of range takes the default`() {
        val d = Diagram(tables = listOf(Table("t1", "doc", at, columns = listOf(Column("c1", "body", "text")))), database = Database.POSTGRESQL)
        val rule = DatabaseConversion.convert(d, Database.MYSQL).rules.single()
        assertEquals(listOf("longtext", "mediumtext", "text"), rule.options.map { it.type })
        assertEquals(listOf("bis 4 GB", "bis 16 MB", "bis 64 KB"), rule.options.map { it.note })
        val chosen = DatabaseConversion.convert(d, Database.MYSQL, mapOf("text" to 9))
        assertEquals(0, chosen.rules.single().chosen)
        assertEquals("longtext", chosen.diagram.tables.single().columns.single().type)
    }

    private val mysql = Diagram(
        tables = listOf(
            Table(
                "t1", "item", at,
                columns = listOf(
                    Column("c1", "id", "int unsigned", notNull = true, primaryKey = true, identity = Identity.AUTOINCREMENT),
                    Column("c2", "views", "bigint unsigned"),
                    Column("c3", "created", "timestamp", default = ColumnDefault.Expression("CURRENT_TIMESTAMP")),
                    Column("c4", "changed", "datetime(3)"),
                    Column("c5", "body", "mediumtext"),
                    Column("c6", "name", "varchar(40)", collation = "utf8mb4_bin"),
                ),
                indexes = listOf(Index("i1", "by_name", columns = listOf(IndexColumn("c6")))),
                rawOptions = "ENGINE=InnoDB",
            ),
            Table(
                "t2", "tag", at,
                columns = listOf(Column("d1", "id", "int", primaryKey = true), Column("d2", "name", "varchar(40)")),
                indexes = listOf(Index("i2", "by_name", columns = listOf(IndexColumn("d2")))),
            ),
        ),
        database = Database.MYSQL,
    )

    @Test
    fun `MySQL to PostgreSQL`() {
        val result = DatabaseConversion.convert(mysql, Database.POSTGRESQL)
        val item = result.diagram.t("item")
        assertEquals(listOf("bigint", "numeric(20)", "timestamptz", "timestamp(3)", "text", "varchar(40)"), item.columns.map { it.type })
        assertEquals(Identity.BY_DEFAULT, item.c("id").identity)
        assertEquals(ColumnDefault.Expression("CURRENT_TIMESTAMP"), item.c("created").default)
        assertEquals(null, item.c("name").collation)
        assertEquals("", item.rawOptions)
        assertEquals(listOf("by_name", "by_name_2"), result.diagram.tables.flatMap { t -> t.indexes.map { it.name } }, "index names are per schema in PostgreSQL")
        assertEquals(
            listOf(
                "Spalte item.name: Sortierfolge utf8mb4_bin entfernt",
                "Tabelle item: Tabellenoptionen „ENGINE=InnoDB“ entfernt",
            ),
            result.messages(NoteKind.REMOVED),
        )
        assertEquals(listOf("Tabelle tag: Index by_name umbenannt in by_name_2"), result.messages(NoteKind.CHANGED))
        val unsigned = result.rules.single()
        assertEquals(DatabaseConversion.UNSIGNED, unsigned.key)
        assertEquals("int unsigned, bigint unsigned", unsigned.label)
        assertEquals(2, unsigned.columns)
        assertEquals(listOf("bigint, numeric(20)", "integer, bigint"), unsigned.options.map { it.type }, "each option names what the types become")

        val same = DatabaseConversion.convert(mysql, Database.POSTGRESQL, mapOf(DatabaseConversion.UNSIGNED to 1))
        assertEquals(listOf("integer", "bigint"), same.diagram.t("item").columns.take(2).map { it.type })
        assertTrue("Spalte item.id: int unsigned → integer (große Werte passen nicht mehr)" in same.messages(NoteKind.CHANGED))
        assertEquals(emptyList(), result.issues.filter { it.isError }.map { it.message })
    }

    @Test
    fun `PostgreSQL to SQLite`() {
        val result = DatabaseConversion.convert(pg, Database.SQLITE)
        val c = result.diagram.t("customer")
        assertEquals(
            listOf("INTEGER", "TEXT", "DATETIME", "TEXT", "TEXT", "TEXT", "VARCHAR", "BOOLEAN", "DECIMAL(10,2)", "INTEGER", "VARCHAR"),
            c.columns.map { it.type },
        )
        assertEquals(Identity.AUTOINCREMENT, c.c("id").identity)
        assertEquals(null, c.c("counter").identity, "AUTOINCREMENT only on the single primary key")
        assertEquals(null, c.c("token").default, "SQLite cannot generate a uuid")
        assertTrue("Spalte customer.token: Default gen_random_uuid() entfernt (SQLite kennt es nicht)" in result.messages(NoteKind.REMOVED))
        assertTrue("Spalte customer.tags: text[] → TEXT (das Array wird als Text gespeichert)" in result.messages(NoteKind.CHANGED))
        assertEquals(listOf("customer_active", "customer_created"), c.indexes.map { it.name }, "SQLite has partial indexes")
        assertEquals(emptyList(), result.issues.filter { it.isError }.map { it.message })
    }

    @Test
    fun `PostgreSQL to H2`() {
        val result = DatabaseConversion.convert(pg, Database.H2)
        val c = result.diagram.table("t1")!!
        assertEquals(
            listOf("bigint", "varchar", "timestamp with time zone", "clob array", "json", "uuid", "varchar", "boolean", "numeric(10,2)", "integer", "varchar"),
            c.columns.map { it.type },
        )
        assertEquals(listOf(Identity.BY_DEFAULT, Identity.BY_DEFAULT), listOf(c.c("id").identity, c.c("counter").identity))
        assertEquals(ColumnDefault.Expression("RANDOM_UUID()"), c.c("token").default)
        assertTrue("Spalte customer.email: varchar statt clob, weil die Spalte in einem Schlüssel oder Index steht" in result.messages(NoteKind.CHANGED), result.messages(NoteKind.CHANGED).toString())
        assertEquals(listOf("shop", "sales", "archive"), result.diagram.tables.take(3).map { it.schema }, "H2 has schemas")
        assertEquals(emptyList(), c.indexes.filter { it.where != null || it.method == "gin" }.map { it.name }, "no partial and no gin indexes in H2")
        assertEquals(false, result.diagram.tables.single { it.isView }.view!!.materialized, "H2's materialized views do not survive closing a file database")
        assertTrue("View big_customers: wird eine normale View (H2 hat keine materialisierten Views)" in result.messages(NoteKind.CHANGED), result.messages(NoteKind.CHANGED).toString())
        assertEquals(ReferentialAction.SET_DEFAULT, result.diagram.relationships.single().onDelete)
        assertEquals(emptyList(), result.issues.filter { it.isError }.map { it.message })
    }

    @Test
    fun `PostgreSQL to Oracle`() {
        val result = DatabaseConversion.convert(pg, Database.ORACLE)
        val c = result.diagram.table("t1")!!
        assertEquals(
            // nickname has no length but is in a unique constraint: varchar2(4000) instead of clob
            listOf("number(19)", "varchar2(4000)", "timestamp with time zone", "json", "json", "raw(16)", "varchar2(4000)", "boolean", "number(10,2)", "number(10)", "clob"),
            c.columns.map { it.type },
        )
        // one identity per table: the primary key keeps it
        assertEquals(listOf(Identity.BY_DEFAULT, null), listOf(c.c("id").identity, c.c("counter").identity))
        assertTrue("Spalte customer.counter: Schlüsselerzeugung entfernt (in Oracle hier nicht möglich)" in result.messages(NoteKind.REMOVED), result.messages(NoteKind.REMOVED).toString())
        assertEquals(ColumnDefault.Expression("SYS_GUID()"), c.c("token").default)
        assertEquals(listOf("shop", "sales", "archive"), result.diagram.tables.take(3).map { it.schema }, "schemas are users in Oracle")
        assertEquals(true, result.diagram.tables.single { it.isView }.view!!.materialized)
        // ON DELETE SET DEFAULT is not in Oracle
        assertEquals(null, result.diagram.relationships.single().onDelete)
        assertTrue("Beziehung order → customer: ON DELETE SET DEFAULT entfernt (Oracle kennt es nicht)" in result.messages(NoteKind.CHANGED), result.messages(NoteKind.CHANGED).toString())
        assertEquals(emptyList(), result.issues.filter { it.isError }.map { it.message })
    }

    @Test
    fun `PostgreSQL to SQL Server`() {
        val result = DatabaseConversion.convert(pg, Database.SQLSERVER)
        val c = result.diagram.table("t1")!!
        // text in a key cannot be nvarchar(max)
        assertEquals("nvarchar(255)", c.c("email").type)
        assertTrue("Spalte customer.email: nvarchar(255) statt nvarchar(max), weil die Spalte in einem Schlüssel oder Index steht" in result.messages(NoteKind.CHANGED), result.messages(NoteKind.CHANGED).toString())
        assertEquals("nvarchar(max)", c.c("settings").type)
        // no FALSE literal: bit takes 0
        assertEquals("bit" to ColumnDefault.Expression("0"), c.c("active").type to c.c("active").default)
        assertEquals(listOf("shop", "sales", "archive"), result.diagram.tables.take(3).map { it.schema }, "SQL Server has schemas")
        assertEquals(false, result.diagram.tables.single { it.isView }.view!!.materialized)
        // a nullable unique constraint becomes a filtered unique index
        assertTrue(c.uniqueConstraints.none { it.name == "customer_nick" })
        assertEquals("nickname IS NOT NULL", c.indexes.single { it.name == "customer_nick" }.where)
        assertEquals(emptyList(), result.issues.filter { it.isError }.map { it.message })
    }

    @Test
    fun `Oracle to PostgreSQL turns numbers into integers where they fit, and drops what Oracle refuses`() {
        val t = Table(
            "t1", "item", at,
            columns = listOf(
                Column("c1", "id", "number(9)", primaryKey = true, notNull = true, identity = Identity.BY_DEFAULT),
                Column("c2", "amount", "number(12,2)"),
                Column("c3", "big", "number(19)"),
                Column("c9", "count", "number(10)"),
                Column("c4", "name", "varchar2(40 char)"),
                Column("c5", "born", "date", default = ColumnDefault.Expression("SYSDATE")),
                Column("c6", "price", "binary_double"),
                Column("c7", "span", "interval day(3) to second(2)"),
                Column("c8", "code", "raw(16)", default = ColumnDefault.Expression("SYS_GUID()")),
            ),
        )
        val oracle = Diagram(tables = listOf(t), database = Database.ORACLE)
        assertEquals(emptyList(), ModelCheck.check(oracle).filter { it.isError }.map { it.message })
        val pg = DatabaseConversion.convert(oracle, Database.POSTGRESQL)
        assertEquals(
            listOf("integer", "numeric(12,2)", "numeric(19)", "bigint", "varchar(40)", "timestamp", "double precision", "interval", "bytea"),
            pg.diagram.t("item").columns.map { it.type },
        )
        assertEquals(ColumnDefault.Expression("CURRENT_TIMESTAMP"), pg.diagram.t("item").c("born").default)
        assertEquals(emptyList(), pg.issues.filter { it.isError }.map { it.message })
        // the other way, an index or unique constraint over the columns of another one goes
        val dup = Diagram(
            tables = listOf(Table("t1", "item", at, columns = listOf(Column("c1", "id", "bigint", primaryKey = true, unique = true), Column("c2", "x", "int")),
                indexes = listOf(Index("i1", "item_id", columns = listOf(IndexColumn("c1"))), Index("i2", "item_x", columns = listOf(IndexColumn("c2")))))),
            database = Database.POSTGRESQL,
        )
        val toOracle = DatabaseConversion.convert(dup, Database.ORACLE)
        assertEquals(listOf("item_x"), toOracle.diagram.t("item").indexes.map { it.name })
        assertEquals(false, toOracle.diagram.t("item").c("id").unique)
        assertEquals(
            listOf(
                "Unique-Constraint von item.id entfernt (dieselben Spalten wie der Primärschlüssel, das lehnt Oracle ab)",
                "Index item_id (item) entfernt (dieselben Spalten wie der Primärschlüssel, das lehnt Oracle ab)",
            ),
            toOracle.messages(NoteKind.REMOVED),
        )
        assertEquals(emptyList(), toOracle.issues.filter { it.isError }.map { it.message })
    }

    @Test
    fun `H2 to MySQL and back keeps the types H2 has`() {
        val t = Table(
            "t1", "item", at, schema = "shop",
            columns = listOf(
                Column("c1", "id", "bigint", primaryKey = true, notNull = true, identity = Identity.BY_DEFAULT),
                Column("c2", "nick", "varchar_ignorecase(30)"),
                Column("c3", "tags", "integer array"),
                Column("c4", "span", "interval day to second"),
                Column("c5", "since", "timestamp with time zone", default = ColumnDefault.Expression("CURRENT_TIMESTAMP")),
                Column("c6", "code", "uuid", default = ColumnDefault.Expression("RANDOM_UUID()")),
            ),
        )
        val h2 = Diagram(tables = listOf(t), database = Database.H2)
        assertEquals(emptyList(), ModelCheck.check(h2).filter { it.isError }.map { it.message })
        val mysql = DatabaseConversion.convert(h2, Database.MYSQL)
        assertEquals(listOf("bigint", "varchar(30)", "json", "varchar(64)", "datetime(6)", "char(36)"), mysql.diagram.t("item").columns.map { it.type })
        assertEquals(Identity.AUTOINCREMENT, mysql.diagram.t("item").c("id").identity)
        assertEquals(ColumnDefault.Expression("(uuid())"), mysql.diagram.t("item").c("code").default)
        assertEquals(emptyList(), mysql.issues.filter { it.isError }.map { it.message })
        val pg = DatabaseConversion.convert(h2, Database.POSTGRESQL)
        assertEquals(listOf("bigint", "varchar(30)", "integer[]", "interval", "timestamptz", "uuid"), pg.diagram.t("item").columns.map { it.type })
        assertEquals(ColumnDefault.Expression("gen_random_uuid()"), pg.diagram.t("item").c("code").default)
        assertEquals(emptyList(), pg.issues.filter { it.isError }.map { it.message })
    }

    @Test
    fun `within the MySQL family the SQL stays as it is`() {
        val mariadb = Diagram(
            tables = listOf(Table("t1", "a", at, columns = listOf(
                Column("c1", "id", "uuid", primaryKey = true, default = ColumnDefault.Expression("uuid()")),
                Column("c2", "n", "int", rawConstraint = "CHECK (n > 0)"),
            ))),
            database = Database.MARIADB,
        )
        val result = DatabaseConversion.convert(mariadb, Database.MYSQL)
        assertEquals("char(36)", result.diagram.t("a").c("id").type)
        assertEquals(ColumnDefault.Expression("uuid()"), result.diagram.t("a").c("id").default)
        assertEquals(listOf("Spalte a.id: uuid → char(36) (als Text gespeichert, ohne Prüfung des Formats)"), result.notes.map { it.message })
    }

    @Test
    fun `columns that lose the same are one line of the report`() {
        val d = Diagram(
            tables = listOf(
                Table("t1", "a", at, columns = listOf(Column("c1", "created", "timestamptz"), Column("c2", "changed", "timestamptz"))),
                Table("t2", "b", at, columns = listOf(Column("d1", "created", "timestamptz"), Column("d2", "at", "time with time zone"))),
            ),
            database = Database.POSTGRESQL,
        )
        assertEquals(
            listOf(
                "3 Spalten timestamptz → DATETIME (die Zeitzone wird nicht gespeichert): a.created, a.changed, b.created",
                "Spalte b.at: time with time zone → TEXT (als Text gespeichert, ohne Prüfung des Formats)",
            ),
            DatabaseConversion.convert(d, Database.SQLITE).messages(NoteKind.CHANGED),
        )
    }

    @Test
    fun `long names are shortened and stay unique`() {
        val long = "x".repeat(70)
        val d = Diagram(
            tables = listOf(Table("t1", long, at, columns = listOf(Column("c1", long, "integer"), Column("c2", long + "y", "integer")))),
            database = Database.POSTGRESQL,
        )
        val t = DatabaseConversion.convert(d, Database.MYSQL).diagram.tables.single()
        assertEquals("x".repeat(64), t.name)
        assertEquals(listOf("x".repeat(64), "x".repeat(62) + "_2"), t.columns.map { it.name })
    }

    @Test
    fun `the source database is refused as target`() {
        assertFailsWith<IllegalArgumentException> { DatabaseConversion.convert(pg, Database.POSTGRESQL) }
    }

    @Test
    fun `constraint names are made unique where the target keeps them apart`() {
        val p = Table("p", "p", at, columns = listOf(Column("p1", "id", "bigint", primaryKey = true)))
        fun child(id: String) = Table(id, id, at, columns = listOf(Column("${id}1", "p_id", "bigint"), Column("${id}2", "x", "integer")),
            checkConstraints = listOf(org.ermaster2.model.CheckConstraint("k$id", "positive", "x > 0")))
        val d = Diagram(
            tables = listOf(p, child("a"), child("b")),
            relationships = listOf(
                Relationship("ra", "fk_parent", "p", "a", listOf(ColumnPair("a1", "p1"))),
                Relationship("rb", "fk_parent", "p", "b", listOf(ColumnPair("b1", "p1"))),
                Relationship("rl", "f".repeat(70), "p", "b", listOf(ColumnPair("b1", "p1"))),
            ),
            database = Database.POSTGRESQL,
        )
        val result = DatabaseConversion.convert(d, Database.MYSQL)
        assertEquals(listOf("fk_parent", "fk_parent_2", "f".repeat(64)), result.diagram.relationships.map { it.name })
        assertEquals(listOf("positive", "positive_2"), result.diagram.tables.drop(1).map { it.checkConstraints.single().name })
        assertTrue("Fremdschlüssel fk_parent (b): umbenannt in fk_parent_2" in result.messages(NoteKind.CHANGED))
        assertEquals(emptyList(), result.issues.filter { it.isError }.map { it.message })

        // MySQL keeps a foreign key and a check of one table apart, PostgreSQL does not
        val mysql = Diagram(
            tables = listOf(p, child("a").copy(checkConstraints = listOf(org.ermaster2.model.CheckConstraint("ka", "same", "x > 0")))),
            relationships = listOf(Relationship("ra", "same", "p", "a", listOf(ColumnPair("a1", "p1")))),
            database = Database.MYSQL,
        )
        assertEquals(emptyList(), ModelCheck.check(mysql).filter { it.isError }.map { it.message })
        val pg = DatabaseConversion.convert(mysql, Database.POSTGRESQL)
        assertEquals("same_2", pg.diagram.relationships.single().name)
        assertEquals(emptyList(), pg.issues.filter { it.isError }.map { it.message })
    }

    @Test
    fun `within the MySQL family types the target knows stay as they are`() {
        val mysql = Diagram(
            tables = listOf(Table("t1", "a", at, columns = listOf(
                Column("c1", "id", "bigint unsigned", primaryKey = true, identity = Identity.AUTOINCREMENT),
                Column("c2", "small", "tinyint"),
                Column("c3", "body", "text"),
                Column("c4", "changed", "timestamp"),
                Column("c5", "count", "int(10) unsigned zerofill"),
            ))),
            database = Database.MYSQL,
        )
        val result = DatabaseConversion.convert(mysql, Database.MARIADB)
        val a = result.diagram.t("a")
        assertEquals(listOf("bigint unsigned", "tinyint", "text", "timestamp", "int(10) unsigned zerofill"), a.columns.map { it.type })
        assertEquals(Identity.AUTOINCREMENT, a.c("id").identity)
        assertEquals(emptyList(), result.notes.map { it.message })
        assertEquals(emptyList(), result.rules)
    }

    @Test
    fun `an unsigned key stays an integer`() {
        val parent = Table("t1", "p", at, columns = listOf(Column("p1", "id", "bigint unsigned", primaryKey = true, identity = Identity.AUTOINCREMENT)))
        val child = Table("t2", "c", at, columns = listOf(Column("c1", "id", "int unsigned", primaryKey = true), Column("c2", "p_id", "bigint unsigned"), Column("c3", "n", "bigint unsigned")))
        val d = Diagram(tables = listOf(parent, child), relationships = listOf(Relationship("r", null, "t1", "t2", listOf(ColumnPair("c2", "p1")))), database = Database.MYSQL)
        val result = DatabaseConversion.convert(d, Database.POSTGRESQL)
        assertEquals("bigint", result.diagram.t("p").c("id").type)
        assertEquals(Identity.BY_DEFAULT, result.diagram.t("p").c("id").identity, "key generation stays")
        assertEquals(listOf("bigint", "bigint", "numeric(20)"), result.diagram.t("c").columns.map { it.type }, "the foreign key follows its key; other columns widen")
        assertTrue("2 Spalten bigint unsigned → bigint (große Werte passen nicht mehr): p.id, c.p_id" in result.messages(NoteKind.CHANGED))
        assertEquals("int unsigned, bigint unsigned", result.rules.single().label)
        assertEquals(emptyList(), result.issues.filter { it.isError }.map { it.message })
    }

    @Test
    fun `keys are indexes in PostgreSQL and share the names of a schema`() {
        fun table(id: String, name: String) = Table(id, name, at, columns = listOf(Column("${id}1", "id", "int", primaryKey = true), Column("${id}2", "code", "varchar(10)")),
            uniqueConstraints = listOf(org.ermaster2.model.UniqueConstraint("u$id", "uk_code", listOf("${id}2"))))
        val d = Diagram(tables = listOf(table("a", "a"), table("b", "b"), Table("c", "uk_code_2", at, columns = listOf(Column("c1", "x", "int")))), database = Database.MYSQL)
        assertEquals(emptyList(), ModelCheck.check(d).filter { it.isError }.map { it.message }, "MySQL keeps unique names per table")
        val result = DatabaseConversion.convert(d, Database.POSTGRESQL)
        assertEquals(listOf("uk_code", "uk_code_3"), result.diagram.tables.take(2).map { it.uniqueConstraints.single().name }, "uk_code_2 is a table")
        assertTrue("Unique-Constraint uk_code (b): umbenannt in uk_code_3" in result.messages(NoteKind.CHANGED))
        assertEquals(emptyList(), result.issues.filter { it.isError }.map { it.message })
    }

    @Test
    fun `columns renamed for the target are named in the report with the SQL that uses them`() {
        val d = Diagram(
            tables = listOf(Table("t1", "a", at, columns = listOf(Column("c1", "Name", "text"), Column("c2", "name", "text")),
                checkConstraints = listOf(org.ermaster2.model.CheckConstraint("k", null, "length(name) > 0")))),
            database = Database.POSTGRESQL,
        )
        val result = DatabaseConversion.convert(d, Database.SQLITE)
        assertEquals(listOf("Name", "name_2"), result.diagram.t("a").columns.map { it.name }, "SQLite does not tell Name from name")
        assertTrue("Spalte a.name: umbenannt in name_2" in result.messages(NoteKind.CHANGED))
        assertTrue("Spalte a.name: SQL-Text mit dem alten Namen prüfen" in result.messages(NoteKind.CHECK))
    }

    @Test
    fun `names are shortened by bytes without splitting a character`() {
        val long = "ä".repeat(40) // 80 bytes
        val d = Diagram(
            tables = listOf(Table("t1", long, at, columns = listOf(Column("c1", "id", "int"))), Table("t2", long + "x", at, columns = listOf(Column("c2", "id", "int")))),
            database = Database.MYSQL,
        )
        val names = DatabaseConversion.convert(d, Database.POSTGRESQL).diagram.tables.map { it.name }
        assertEquals("ä".repeat(31), names[0], "63 bytes: 31 characters of 2 bytes")
        assertEquals("ä".repeat(30) + "_2", names[1])
        assertTrue(names.all { it.encodeToByteArray().size <= 63 })
    }

    @Test
    fun `numbers, times and texts without modifiers keep what they hold`() {
        val d = Diagram(
            tables = listOf(Table("t1", "a", at, columns = listOf(Column("c1", "amount", "numeric"), Column("c2", "at", "time"), Column("c3", "note", "varchar")))),
            database = Database.POSTGRESQL,
        )
        val result = DatabaseConversion.convert(d, Database.MYSQL)
        assertEquals(listOf("decimal(65,30)", "time(6)", "longtext"), result.diagram.t("a").columns.map { it.type })
        assertEquals(emptyList(), result.messages(NoteKind.CHANGED))
        val limited = DatabaseConversion.convert(d, Database.MYSQL, mapOf("varchar" to 1))
        assertEquals("varchar(255)", limited.diagram.t("a").c("note").type)
        assertEquals(listOf("Spalte a.note: varchar → varchar(255) (die Länge ist begrenzt, längere Werte passen nicht)"), limited.messages(NoteKind.CHANGED))
    }

    @Test
    fun `CURRENT_TIMESTAMP takes the precision of its column in MySQL`() {
        val now = ColumnDefault.Expression("now()")
        val d = Diagram(
            tables = listOf(Table("t1", "a", at, columns = listOf(
                Column("c1", "created", "timestamptz", default = now), Column("c2", "changed", "timestamp(3)", default = now), Column("c3", "day", "date", default = ColumnDefault.Expression("CURRENT_DATE")),
            ))),
            database = Database.POSTGRESQL,
        )
        val mysql = DatabaseConversion.convert(d, Database.MYSQL)
        assertEquals(
            listOf("datetime(6)" to "CURRENT_TIMESTAMP(6)", "datetime(3)" to "CURRENT_TIMESTAMP(3)", "date" to "(CURRENT_DATE)"),
            mysql.diagram.t("a").columns.map { it.type to (it.default as ColumnDefault.Expression).sql },
        )
        val back = DatabaseConversion.convert(mysql.diagram, Database.POSTGRESQL)
        assertEquals(listOf("CURRENT_TIMESTAMP", "CURRENT_TIMESTAMP", "CURRENT_DATE"), back.diagram.t("a").columns.map { (it.default as ColumnDefault.Expression).sql }, "recognized with its precision")
        assertEquals(emptyList(), back.messages(NoteKind.CHECK))
    }

    @Test
    fun `column names in checks and index expressions are written as the target's export writes them`() {
        val book = Table(
            "b", "book", at,
            columns = listOf(
                Column("y", "year", "smallint"),
                Column("n", "Name", "text"),
                Column("p", "pages", "integer"),
            ),
            checkConstraints = listOf(CheckConstraint("k", "book_year", "\"year\" BETWEEN 1450 AND 2100 AND \"Name\" <> 'a \"year\"' AND pages > 0")),
            indexes = listOf(Index("i", "book_name_idx", columns = listOf(IndexColumn(null, expression = "lower(\"Name\")")), where = "\"year\" > 0")),
        )
        val pg = Diagram(tables = listOf(book))
        fun converted(db: Database) = DatabaseConversion.convert(pg, db).diagram.table("b")!!
        val oracle = converted(Database.ORACLE)
        assertEquals("year BETWEEN 1450 AND 2100 AND \"Name\" <> 'a \"year\"' AND pages > 0", oracle.checkConstraints.single().expression)
        assertEquals("lower(\"Name\")", oracle.indexes.single().columns.single().expression)
        assertEquals("year > 0", converted(Database.SQLITE).indexes.single().where, "SQLite has partial indexes")
        val mysql = converted(Database.MYSQL)
        assertEquals("year BETWEEN 1450 AND 2100 AND Name <> 'a \"year\"' AND pages > 0", mysql.checkConstraints.single().expression)
    }

    @Test
    fun `a unique constraint over one column becomes a unique column where the database cannot tell them apart`() {
        val pg = Diagram(tables = listOf(Table(
            "m", "member", at,
            columns = listOf(Column("a", "public_id", "uuid", notNull = true), Column("b", "email", "text"), Column("c", "tenant", "integer")),
            uniqueConstraints = listOf(
                UniqueConstraint("u1", null, listOf("a")),
                UniqueConstraint("u2", "member_email_uq", listOf("b")),
                UniqueConstraint("u3", "member_tenant_email_uq", listOf("c", "b")),
            ),
        )))
        val mysql = DatabaseConversion.convert(pg, Database.MYSQL).diagram.table("m")!!
        assertEquals(listOf(true to null, true to "member_email_uq", false to null), mysql.columns.map { it.unique to it.uniqueName })
        assertEquals(listOf("member_tenant_email_uq"), mysql.uniqueConstraints.map { it.name })
        assertEquals(3, DatabaseConversion.convert(pg, Database.H2).diagram.table("m")!!.uniqueConstraints.size, "H2 tells them apart")
    }

    @Test
    fun `a column in a hash index takes a type the index can hold`() {
        val pg = Diagram(tables = listOf(Table(
            "b", "book", at,
            columns = listOf(Column("i", "id", "integer", primaryKey = true, notNull = true), Column("t", "title", "text")),
            indexes = listOf(Index("x", "book_title_idx", method = "hash", columns = listOf(IndexColumn("t")))),
        )))
        val result = DatabaseConversion.convert(pg, Database.H2)
        assertEquals("varchar", result.diagram.table("b")!!.c("title").type, "H2 refuses clob in an index")
        assertEquals(emptyList(), result.issues.filter { it.isError }.map { it.message })
    }

    @Test
    fun `a column a check compares takes a type the check can compare in Oracle`() {
        val pg = Diagram(tables = listOf(Table(
            "m", "member", at,
            columns = listOf(
                Column("s", "status", "text", rawConstraint = "CHECK (status IN ('active', 'left'))"),
                Column("n", "note", "text"),
                Column("c", "code", "text"),
            ),
            checkConstraints = listOf(CheckConstraint("k", null, "\"code\" <> ''")),
        )))
        val result = DatabaseConversion.convert(pg, Database.ORACLE)
        assertEquals(listOf("varchar2(4000)", "clob", "varchar2(4000)"), result.diagram.table("m")!!.columns.map { it.type })
        assertTrue("Spalte member.status: varchar2(4000) statt clob, weil ein Check-Constraint die Spalte vergleicht" in result.messages(NoteKind.CHANGED), result.notes.toString())
        assertEquals("text", DatabaseConversion.convert(pg, Database.MYSQL).diagram.table("m")!!.columns.first().type.lowercase().takeIf { it.endsWith("text") }?.let { "text" }, "MySQL compares text in checks")
    }

    @Test
    fun `an interval value as default becomes the target's literal`() {
        fun converted(value: String, target: Database, type: String = "interval") = DatabaseConversion.convert(
            Diagram(tables = listOf(Table("l", "loan", at, columns = listOf(Column("d", "due", type, default = ColumnDefault.Literal(value)))))),
            target,
        ).let { it.diagram.table("l")!!.columns.single() to it }
        assertEquals(ColumnDefault.Expression("INTERVAL '14 00:00:00' DAY TO SECOND"), converted("14 days", Database.ORACLE).first.default)
        assertEquals(ColumnDefault.Expression("INTERVAL '1 02:30:00' DAY TO SECOND"), converted("1 day 02:30:00", Database.H2).first.default)
        assertEquals(ColumnDefault.Expression("INTERVAL '0 03:15:00' DAY TO SECOND"), converted("3 hours 15 mins", Database.ORACLE).first.default)
        assertEquals(ColumnDefault.Expression("INTERVAL '14 00:00:00' DAY TO SECOND"), converted("P2W", Database.ORACLE).first.default)
        assertEquals(ColumnDefault.Expression("INTERVAL '1-2' YEAR TO MONTH"), converted("1 year 2 mons", Database.ORACLE, "interval year to month").first.default)
        assertEquals(ColumnDefault.Expression("INTERVAL '1-2' YEAR TO MONTH"), converted("P1Y2M", Database.H2, "interval year to month").first.default)
        assertEquals(ColumnDefault.Literal("14 days"), converted("14 days", Database.MYSQL).first.default, "the column becomes text, the value stays")
        val (months, result) = converted("1 mon", Database.ORACLE)
        assertEquals(null, months.default, "months do not fit a day-to-second interval")
        assertTrue("Spalte loan.due: Default '1 mon' entfernt (Oracle kennt es nicht)" in result.messages(NoteKind.REMOVED), result.notes.toString())
        assertEquals(null, converted("200 days", Database.ORACLE).first.default, "more days than interval day to second holds")
    }

    @Test
    fun `FALSE as the default of an integer column becomes 0`() {
        val sqlite = Diagram(tables = listOf(Table("s", "item", at, columns = listOf(
            Column("d", "done", "INTEGER", notNull = true, default = ColumnDefault.Expression("FALSE")),
        ))), database = Database.SQLITE)
        val result = DatabaseConversion.convert(sqlite, Database.POSTGRESQL)
        assertEquals(ColumnDefault.Expression("0"), result.diagram.table("s")!!.columns.single().default)
        assertTrue("Spalte item.done: Default FALSE → 0" in result.messages(NoteKind.CHANGED), result.notes.toString())
    }

    @Test
    fun `boolean values in checks and index conditions take the target's spelling`() {
        val sqlite = Diagram(tables = listOf(Table(
            "u", "cook", at,
            columns = listOf(Column("a", "is_admin", "BOOLEAN", notNull = true), Column("n", "name", "TEXT")),
            checkConstraints = listOf(CheckConstraint("k", null, "is_admin IN (0, 1)")),
            indexes = listOf(Index("i", "cook_admins", columns = listOf(IndexColumn("n")), where = "is_admin = 1")),
        )), database = Database.SQLITE)
        val pg = DatabaseConversion.convert(sqlite, Database.POSTGRESQL)
        val table = pg.diagram.table("u")!!
        assertEquals("is_admin IN (FALSE, TRUE)", table.checkConstraints.single().expression)
        assertEquals("is_admin = TRUE", table.indexes.single().where)
        assertTrue("Tabelle cook: is_admin IN (0, 1) → is_admin IN (FALSE, TRUE)" in pg.messages(NoteKind.CHANGED), pg.notes.toString())
        val sqlServer = DatabaseConversion.convert(pg.diagram, Database.SQLSERVER).diagram.table("u")!!
        assertEquals("is_admin IN (0, 1)", sqlServer.checkConstraints.single().expression)
        assertEquals("is_admin = 1", sqlServer.indexes.single().where)
    }

    @Test
    fun `defaults of epoch seconds and of the time with its offset are translated`() {
        val sqlite = Diagram(tables = listOf(Table("r", "recipe", at, columns = listOf(
            Column("c", "created", "INTEGER", notNull = true, default = ColumnDefault.Expression("(strftime('%s', 'now'))")),
        ))), database = Database.SQLITE)
        assertEquals("extract(epoch from CURRENT_TIMESTAMP)::bigint", (DatabaseConversion.convert(sqlite, Database.POSTGRESQL).diagram.table("r")!!.columns.single().default as ColumnDefault.Expression).sql)
        assertEquals("(unix_timestamp())", (DatabaseConversion.convert(sqlite, Database.MYSQL).diagram.table("r")!!.columns.single().default as ColumnDefault.Expression).sql)
        val sqlServer = Diagram(tables = listOf(Table("a", "appointment", at, columns = listOf(
            Column("b", "booked", "datetimeoffset(3)", notNull = true, default = ColumnDefault.Expression("SYSDATETIMEOFFSET()")),
        ))), database = Database.SQLSERVER)
        assertEquals("CURRENT_TIMESTAMP", (DatabaseConversion.convert(sqlServer, Database.POSTGRESQL).diagram.table("a")!!.columns.single().default as ColumnDefault.Expression).sql)
        assertEquals("CURRENT_TIMESTAMP", (DatabaseConversion.convert(sqlServer, Database.ORACLE).diagram.table("a")!!.columns.single().default as ColumnDefault.Expression).sql)
    }

    @Test
    fun `an interval default goes where the interval becomes text, and years to months stay so`() {
        val h2 = Diagram(tables = listOf(Table("v", "voucher", at, columns = listOf(
            Column("d", "valid_for", "interval year", default = ColumnDefault.Expression("INTERVAL '2' YEAR")),
        ))), database = Database.H2)
        val mysql = DatabaseConversion.convert(h2, Database.MYSQL)
        assertEquals(null, mysql.diagram.table("v")!!.columns.single().default)
        assertTrue("Spalte voucher.valid_for: Default INTERVAL '2' YEAR entfernt (MySQL kennt es nicht)" in mysql.messages(NoteKind.REMOVED), mysql.notes.toString())
        val oracle = DatabaseConversion.convert(h2, Database.ORACLE).diagram.table("v")!!.columns.single()
        assertEquals("interval year to month", oracle.type)
        assertEquals(ColumnDefault.Expression("INTERVAL '2' YEAR"), oracle.default)
    }

    @Test
    fun `index methods follow the target's rules for unique and NOT NULL`() {
        val h2 = Diagram(tables = listOf(Table(
            "p", "place", at,
            columns = listOf(Column("b", "barcode", "varchar(20)", notNull = true), Column("l", "location", "geometry")),
            indexes = listOf(
                Index("i1", "place_barcode", unique = true, method = "hash", columns = listOf(IndexColumn("b"))),
                Index("i2", "place_location", method = "spatial", columns = listOf(IndexColumn("l"))),
            ),
        )), database = Database.H2)
        val pg = DatabaseConversion.convert(h2, Database.POSTGRESQL)
        assertEquals(null, pg.diagram.table("p")!!.indexes.first().method)
        assertTrue("Tabelle place: Index place_barcode: hash → btree (PostgreSQL baut mit hash keine Unique-Indexe)" in pg.messages(NoteKind.CHANGED), pg.notes.toString())
        val mysql = DatabaseConversion.convert(h2, Database.MYSQL)
        assertTrue(mysql.diagram.table("p")!!.indexes.none { it.name == "place_location" })
        assertTrue("Tabelle place: Index place_location entfernt: spatial braucht in MySQL Spalten mit NOT NULL (location)" in mysql.messages(NoteKind.REMOVED), mysql.notes.toString())
    }

    @Test
    fun `a text column an index expression uses becomes varchar where expressions over LOBs fail`() {
        val sqlite = Diagram(tables = listOf(Table(
            "g", "ingredient", at,
            columns = listOf(Column("n", "name", "TEXT", notNull = true)),
            indexes = listOf(Index("i", "ingredient_lower_name", columns = listOf(IndexColumn(null, expression = "lower(name)")))),
        )), database = Database.SQLITE)
        val result = DatabaseConversion.convert(sqlite, Database.ORACLE)
        assertEquals("varchar2(4000)", result.diagram.table("g")!!.columns.single().type)
        assertTrue("Spalte ingredient.name: varchar2(4000) statt clob, weil ein Index-Ausdruck die Spalte verwendet" in result.messages(NoteKind.CHANGED), result.notes.toString())
    }

    @Test
    fun `within the MySQL family a unique text column and system versioning follow MySQL`() {
        val mariadb = Diagram(tables = listOf(Table(
            "d", "device", at, rawOptions = "WITH SYSTEM VERSIONING",
            columns = listOf(Column("n", "notes", "text", unique = true)),
        )), database = Database.MARIADB)
        val result = DatabaseConversion.convert(mariadb, Database.MYSQL)
        val table = result.diagram.table("d")!!
        assertEquals("varchar(255)", table.columns.single().type)
        assertEquals("", table.rawOptions)
        assertTrue("Tabelle device: Tabellenoptionen „WITH SYSTEM VERSIONING“ entfernt" in result.messages(NoteKind.REMOVED), result.notes.toString())
    }

    @Test
    fun `a random UUID for a binary column is written as its bytes`() {
        val oracle = Diagram(tables = listOf(Table("r", "rider", at, columns = listOf(
            Column("i", "id", "raw(16)", notNull = true, primaryKey = true, default = ColumnDefault.Expression("SYS_GUID()")),
        ))), database = Database.ORACLE)
        val pg = DatabaseConversion.convert(oracle, Database.POSTGRESQL).diagram.table("r")!!.columns.single()
        assertEquals("bytea", pg.type)
        assertEquals(ColumnDefault.Expression("uuid_send(gen_random_uuid())"), pg.default)
        assertEquals(null, DatabaseConversion.convert(oracle, Database.MARIADB).diagram.table("r")!!.columns.single().default, "MariaDB has no UUID as bytes")
    }

    @Test
    fun `Oracle gets typed date literals and no time zone in a unique key`() {
        val sqlServer = Diagram(tables = listOf(Table(
            "p", "patient", at,
            columns = listOf(Column("b", "born", "date", notNull = true), Column("s", "starts", "datetimeoffset(3)", notNull = true)),
            checkConstraints = listOf(CheckConstraint("k", null, "born >= '1900-01-01'")),
            uniqueConstraints = listOf(UniqueConstraint("u", null, listOf("b", "s"))),
        )), database = Database.SQLSERVER)
        val result = DatabaseConversion.convert(sqlServer, Database.ORACLE)
        val table = result.diagram.table("p")!!
        assertEquals("born >= DATE '1900-01-01'", table.checkConstraints.single().expression)
        assertEquals("timestamp(3) with local time zone", table.columns[1].type)
        assertTrue("Spalte patient.starts: timestamp(3) with local time zone statt timestamp(3) with time zone, weil die Spalte in einem Schlüssel oder Index steht" in result.messages(NoteKind.CHANGED), result.notes.toString())
        assertEquals("born >= '1900-01-01'", DatabaseConversion.convert(sqlServer, Database.POSTGRESQL).diagram.table("p")!!.checkConstraints.single().expression)
    }

    @Test
    fun `a nullable unique column a foreign key refers to admits one NULL in SQL Server`() {
        val sqlite = Diagram(
            tables = listOf(
                Table("g", "ingredient", at, columns = listOf(Column("i", "id", "INTEGER", primaryKey = true), Column("b", "barcode", "TEXT", unique = true))),
                Table("s", "stock", at, columns = listOf(Column("x", "barcode", "TEXT"))),
            ),
            relationships = listOf(Relationship("r", null, "g", "s", listOf(ColumnPair("x", "b")))),
            database = Database.SQLITE,
        )
        val table = DatabaseConversion.convert(sqlite, Database.SQLSERVER).diagram.table("g")!!
        assertEquals(false, table.column("b")!!.unique)
        assertEquals(listOf(listOf("b") to true), table.uniqueConstraints.map { it.columnIds to it.nullsNotDistinct })
    }

    @Test
    fun `common PostgreSQL SQL in checks and indexes takes the target's spelling`() {
        val pg = Diagram(tables = listOf(Table(
            "m", "member", at,
            columns = listOf(Column("s", "status", "varchar(10)"), Column("n", "name", "text"), Column("c", "code", "text")),
            checkConstraints = listOf(
                CheckConstraint("k1", null, "((status)::text = ANY ((ARRAY['active'::character varying, 'left'::character varying])::text[]))"),
                CheckConstraint("k2", null, "code ~ '^[A-Z]{3}$'"),
                CheckConstraint("k3", null, "length(name) > 1"),
            ),
            indexes = listOf(Index("i", "member_label", columns = listOf(IndexColumn(null, expression = "(name || '-' || code)")))),
        )))
        fun converted(target: Database) = DatabaseConversion.convert(pg, target).diagram.table("m")!!
        val mysql = converted(Database.MYSQL)
        assertEquals(listOf("((status) IN ('active', 'left'))", "REGEXP_LIKE(code, '^[A-Z]{3}$')", "char_length(name) > 1"), mysql.checkConstraints.map { it.expression })
        assertEquals("code REGEXP '^[A-Z]{3}$'", converted(Database.MARIADB).checkConstraints[1].expression)
        assertEquals("(CONCAT(name, '-', code))", mysql.indexes.single().columns.single().expression)
        val oracle = converted(Database.ORACLE)
        assertEquals(listOf("((status) IN ('active', 'left'))", "REGEXP_LIKE(code, '^[A-Z]{3}$')", "length(name) > 1"), oracle.checkConstraints.map { it.expression })
        assertEquals("(name || '-' || code)", oracle.indexes.single().columns.single().expression)
        assertEquals(listOf("((status) IN ('active', 'left'))", "len(name) > 1"), converted(Database.SQLSERVER).checkConstraints.map { it.expression }, "SQL Server has no regular expressions")
        val sqlite = DatabaseConversion.convert(pg, Database.SQLITE)
        assertEquals(2, sqlite.diagram.table("m")!!.checkConstraints.size)
        assertTrue("Tabelle member: code ~ '^[A-Z]{3}$' entfernt (SQLite hat keine regulären Ausdrücke)" in sqlite.messages(NoteKind.REMOVED), sqlite.notes.toString())
    }

    @Test
    fun `a sequence default is removed and an array value becomes JSON`() {
        val pg = Diagram(tables = listOf(Table("o", "orders", at, columns = listOf(
            Column("n", "no", "bigint", default = ColumnDefault.Expression("nextval('order_no_seq'::regclass)")),
            Column("t", "tags", "text[]", default = ColumnDefault.Expression("'{}'::text[]")),
            Column("s", "sizes", "integer[]", default = ColumnDefault.Literal("{1,2,NULL}")),
            Column("l", "labels", "text[]", default = ColumnDefault.Literal("{a,\"b, c\"}")),
        ))))
        val result = DatabaseConversion.convert(pg, Database.MYSQL)
        val columns = result.diagram.table("o")!!.columns
        assertEquals(listOf(null, ColumnDefault.Literal("[]"), ColumnDefault.Literal("[1,2,null]"), ColumnDefault.Literal("[\"a\",\"b, c\"]")), columns.map { it.default })
        assertTrue("Spalte orders.no: Default nextval('order_no_seq'::regclass) entfernt (MySQL kennt es nicht)" in result.messages(NoteKind.REMOVED), result.notes.toString())
        assertEquals(ColumnDefault.Literal("{1,2,NULL}"), DatabaseConversion.convert(pg, Database.H2).diagram.table("o")!!.columns[2].default, "H2 has arrays")
    }

    @Test
    fun `an enum becomes varchar with a check of its values`() {
        val mysql = Diagram(tables = listOf(Table("s", "shirt", at, columns = listOf(
            Column("z", "size", "enum('small','medium','large')", notNull = true),
            Column("c", "colors", "set('red','green')"),
            Column("y", "made", "year"),
        ))), database = Database.MYSQL)
        val result = DatabaseConversion.convert(mysql, Database.POSTGRESQL)
        val table = result.diagram.table("s")!!
        assertEquals(listOf("varchar(6)", "varchar(9)", "smallint"), table.columns.map { it.type })
        assertEquals(listOf("size IN ('small', 'medium', 'large')"), table.checkConstraints.map { it.expression })
        assertTrue("Spalte shirt.size: Check-Constraint size IN ('small', 'medium', 'large') ergänzt" in result.messages(NoteKind.CHANGED), result.notes.toString())
        assertEquals(mysql.tables.single().columns.first().type, DatabaseConversion.convert(mysql, Database.MARIADB).diagram.table("s")!!.columns.first().type, "within the family the enum stays")
    }

    @Test
    fun `a regular expression is rewritten only where its left side is a whole operand`() {
        fun oracle(check: String) = DatabaseConversion.convert(
            Diagram(tables = listOf(Table("m", "member", at, columns = listOf(Column("c", "code", "text")), checkConstraints = listOf(CheckConstraint("k", null, check))))),
            Database.ORACLE,
        ).diagram.table("m")!!.checkConstraints.single().expression
        assertEquals("(REGEXP_LIKE(code, '^a'))", oracle("(code ~ '^a')"))
        assertEquals("REGEXP_LIKE(lower(code), '^a')", oracle("lower(code) ~ '^a'"))
        assertEquals("REGEXP_LIKE((code), '^a')", oracle("(code) ~ '^a'"))
        assertEquals("NOT (REGEXP_LIKE(code, '^a'))", oracle("code !~ '^a'"))
    }

    @Test
    fun `free-text table constraints get the target's truth values and date literals`() {
        val sqlite = Diagram(tables = listOf(Table(
            "u", "cook", at,
            columns = listOf(Column("a", "is_admin", "BOOLEAN", notNull = true), Column("b", "born", "DATE")),
            rawConstraints = listOf("CHECK (is_admin IN (0, 1))", "CHECK (born >= '1900-01-01')"),
        )), database = Database.SQLITE)
        assertEquals(listOf("CHECK (is_admin IN (FALSE, TRUE))", "CHECK (born >= '1900-01-01')"), DatabaseConversion.convert(sqlite, Database.POSTGRESQL).diagram.table("u")!!.rawConstraints)
        assertEquals(listOf("CHECK (is_admin IN (FALSE, TRUE))", "CHECK (born >= DATE '1900-01-01')"), DatabaseConversion.convert(sqlite, Database.ORACLE).diagram.table("u")!!.rawConstraints)
    }

    @Test
    fun `the default schema is carried over, the usual one gets the target's name`() {
        fun table(id: String, schema: String?) = Table(id, id, at, schema = schema, columns = listOf(Column("$id-1", "id", "integer")))
        fun convert(default: String?, target: Database, vararg schemas: String?) =
            DatabaseConversion.convert(Diagram(tables = schemas.mapIndexed { i, s -> table("t$i", s) }, defaultSchema = default), target)
        fun schemas(r: DatabaseConversion.Result) = r.diagram.defaultSchema to r.diagram.tables.map { it.schema }

        assertEquals("sales" to listOf(null, "archive"), schemas(convert("sales", Database.H2, null, "archive")))
        val server = convert("public", Database.SQLSERVER, null, "archive")
        assertEquals("dbo" to listOf(null, "archive"), schemas(server))
        assertEquals(listOf("Standardschema public wird zu dbo"), server.messages(NoteKind.CHANGED).filter { "schema" in it })
        assertEquals("sales" to listOf(null, "dbo"), schemas(convert("sales", Database.SQLSERVER, null, "public")))
        // Oracle has no schema of a fixed name: the user's own
        assertEquals(null to listOf(null, "archive"), schemas(convert("public", Database.ORACLE, null, "archive")))
        assertEquals(null to listOf("sales", null), schemas(convert(null, Database.ORACLE, "sales", "public")))
        assertEquals("sales" to listOf(null, "public"), schemas(convert("sales", Database.ORACLE, null, "public")))
        val lite = convert("sales", Database.SQLITE, null)
        assertEquals(null to listOf(null), schemas(lite))
        assertEquals(listOf("Standardschema sales entfernt"), lite.messages(NoteKind.REMOVED))
        assertEquals(null to listOf(null), schemas(convert(null, Database.H2, null)))
    }

    @Test
    fun `the export options are carried over except those the target does not offer`() {
        val source = Diagram(exportOptions = DdlOptions(dropTables = true, indexes = false, createSchemas = false, extensions = false, serialAsIdentity = true))
        assertEquals(DdlOptions(dropTables = true, indexes = false), DatabaseConversion.convert(source, Database.MYSQL).diagram.exportOptions)
        assertEquals(DdlOptions(dropTables = true, indexes = false, createSchemas = false), DatabaseConversion.convert(source, Database.H2).diagram.exportOptions)
    }

    @Test
    fun `extensions stay behind when the target has none`() {
        val source = Diagram(extensions = listOf("postgis", "pg_trgm"))
        val result = DatabaseConversion.convert(source, Database.MYSQL)
        assertEquals(emptyList(), result.diagram.extensions)
        assertEquals(listOf("Erweiterungen entfernt: postgis, pg_trgm"), result.messages(NoteKind.REMOVED))
        // a category's view keeps them, and a change of them is named
        val category = source.copy(categories = listOf(Category("k", "k", emptyList())))
        assertEquals(source.extensions, CategoryEdits.view(category, "k").extensions)
        assertEquals(listOf("Erweiterungen geändert"), listOf(DiagramDiff.of(Diagram(), source).summary))
    }

    @Test
    fun `row-level security goes with a note for every table that loses it`() {
        val id = listOf(Column("c", "id", "bigint"))
        val d = Diagram(
            listOf(
                Table("t1", "doc", at, columns = id, rowSecurity = RowSecurity(true, true, listOf(Policy("p1", "a", using = "true"), Policy("p2", "b", using = "true")))),
                Table("t2", "log", at, columns = id, rowSecurity = RowSecurity(true)),
                Table("t3", "docs", at, columns = id, view = ViewDefinition("SELECT id FROM doc", securityInvoker = true)),
            ),
        )
        Database.entries.filter { it != Database.POSTGRESQL }.forEach { database ->
            val result = DatabaseConversion.convert(d, database)
            val removed = result.messages(NoteKind.REMOVED)
            assertTrue(removed.any { it.endsWith("doc: Row-Level Security mit den Policies a, b entfernt; die Tabelle ist nicht mehr geschützt") }, "$database: $removed")
            assertTrue(removed.any { it.endsWith("log: Row-Level Security entfernt; die Tabelle ist nicht mehr geschützt") }, "$database: $removed")
            assertTrue(removed.any { it.endsWith("docs: security_invoker entfernt") }, "$database: $removed")
            assertTrue(result.diagram.tables.all { it.rowSecurity == RowSecurity() && it.view?.securityInvoker != true }, "$database")
        }
    }

    /** One step of a regular expression per character ended in a StackOverflowError (#216). */
    @Test
    fun `long texts are taken over`() {
        val text = "'" + "a''b".repeat(2_000) + "'"
        val d = Diagram(database = Database.POSTGRESQL, tables = listOf(Table("t", "t", at, columns = listOf(
            Column("a", "a", "text", default = ColumnDefault.Expression(text)), Column("b", "b", "text", default = ColumnDefault.Expression("$text::text")),
        ), checkConstraints = listOf(CheckConstraint("c", "c", "a <> $text")))))
        for (target in Database.entries - Database.POSTGRESQL) {
            val t = DatabaseConversion.convert(d, target).diagram.t("t")
            assertTrue("a''b" in t.checkConstraints.single().expression && t.c("a").default != null, "$target")
        }
    }
}
