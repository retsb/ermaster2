package org.ermaster2.mysql

import org.ermaster2.edit.DiagramEdits
import org.ermaster2.model.Bounds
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
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import kotlin.random.Random

/** Two versions of a model with about every kind of change, single changes, and random ones to any model. */
internal class MigrationModels(private val database: Database) {
    private val where = Bounds(0, 0)
    private val isMysql = database == Database.MYSQL
    private val key = Column("id", "id", "int", notNull = true, primaryKey = true, identity = Identity.AUTOINCREMENT)
    private fun table(id: String, name: String, vararg columns: Column) = Table(id, name, where, columns = columns.toList())
    private fun int(id: String, name: String = id, raw: String = "") = Column(id, name, "int", rawConstraint = raw)
    private fun text(id: String, name: String = id, length: Int = 20) = Column(id, name, "varchar($length)")
    private fun view(id: String, sql: String) = Table(id, id, where, view = ViewDefinition(sql))
    private fun model(vararg tables: Table) = Diagram(database = database, tables = tables.toList())
    private fun index(id: String, name: String, vararg columns: String) = Index(id, name, columns = columns.map { IndexColumn(it) })
    private fun key(id: String, name: String?, parent: String, child: String, column: String, to: String = "id") = Relationship(id, name, parent, child, listOf(ColumnPair(column, to)))
    private fun lower(column: String, plain: String) = if (isMysql) IndexColumn(null, expression = "lower($column)") else IndexColumn(plain)

    val before = Diagram(
        database = database,
        tables = listOf(
            Table(
                "customer", "kunde", where, comment = "Kunden",
                columns = listOf(
                    key, text("name", length = 50).copy(comment = "Name"), text("zip", "plz", 10).copy(unique = true),
                    int("amount", "menge").copy(default = ColumnDefault.Expression("0")), int("twice", "doppelt", "GENERATED ALWAYS AS (menge * 2) STORED"),
                    int("free", "frei", "CHECK (frei > 0)"), Column("old", "alt", "text"),
                ),
                checkConstraints = listOf(CheckConstraint("k_amount", null, "menge >= 0"), CheckConstraint("k_two", null, "menge < 1000 OR name <> ''")),
                indexes = listOf(index("i_name", "kunde_name_idx", "name").copy(comment = "nach Name"), Index("i_lower", "kunde_lower_idx", columns = listOf(lower("name", "name"), IndexColumn("amount")))),
            ),
            table("order", "auftrag", key, int("customer", "kunde_id").copy(notNull = true), Column("price", "betrag", "decimal(10,2)"), text("note", "notiz", 200).copy(default = ColumnDefault.Literal("it's a")), int("counter", "zaehler"))
                .copy(uniqueConstraints = listOf(UniqueConstraint("u_two", null, listOf("customer", "price"))), rawConstraints = listOf("CONSTRAINT nicht_gleich CHECK (kunde_id <> 5)", "KEY frei_text (zaehler)")),
            table("a", "links", key, int("x"), int("y")),
            table("b", "rechts", key, text("z2", length = 10)),
            table("gone", "weg", key, int("customer", "kunde_id")),
            view("gross", "SELECT id, menge FROM kunde WHERE menge > 10"),
            view("summe", "SELECT count(*) AS n FROM links"),
        ),
        relationships = listOf(key("r_order", null, "customer", "order", "customer"), key("r_gone", null, "customer", "gone", "customer"), key("r_zip", "zip_fk", "customer", "b", "z2", "zip")),
    )

    val after = Diagram(
        database = database,
        tables = listOf(
            Table(
                "customer", "customer", where, comment = "Customers",
                columns = listOf(
                    key.copy(type = "bigint"), Column("kind", "kind", "enum('a','b')", default = ColumnDefault.Literal("a"), comment = "new"),
                    text("name", "full_name", 60).copy(notNull = true, default = ColumnDefault.Literal("?")), text("zip", "plz").copy(unique = true),
                    int("twice", "doppelt", "GENERATED ALWAYS AS (menge * 2) STORED").copy(type = "bigint", comment = "computed"),
                    Column("amount", "menge", "bigint", default = ColumnDefault.Expression("1")), int("free", "frei", "CHECK (frei > 1)"),
                ),
                checkConstraints = listOf(CheckConstraint("k_amount", null, "menge >= 0"), CheckConstraint("k_two", "two", "menge < 1000 OR full_name <> ''")),
                indexes = listOf(index("i_name", "customer_name_idx", "name"), Index("i_lower", "customer_lower_idx", unique = true, columns = listOf(lower("full_name", "name")), comment = "one")),
            ),
            table("order", "auftrag", key.copy(type = "bigint"), Column("customer", "customer_id", "bigint", notNull = true), Column("price", "betrag", "decimal(12,2)", notNull = true), text("note", "notiz", 100).copy(collation = "utf8mb4_bin"), int("counter", "zaehler"))
                .copy(uniqueConstraints = listOf(UniqueConstraint("u_two", "zwei", listOf("customer", "price"))), rawConstraints = listOf("CONSTRAINT nicht_gleich CHECK (customer_id <> 6)")),
            // the two tables and two of the columns change names
            table("a", "rechts", key, int("x", "y"), int("y", "x")),
            table("b", "links", key.copy(primaryKey = false, identity = null), text("z", "z", 30).copy(notNull = true, primaryKey = true), text("z2")),
            table("new", "weg", key, text("status"), int("up")).copy(comment = "takes a name over"),
            view("gross", "SELECT id, menge FROM customer WHERE menge > 10"),
            view("neue_summe", "SELECT count(*) AS n FROM rechts"),
        ),
        relationships = listOf(key("r_order", null, "customer", "order", "customer").copy(onDelete = ReferentialAction.CASCADE), key("r_zip", "zip_fk", "customer", "b", "z2", "zip"), key("r_self", null, "new", "new", "up")),
    )

    /** Single changes that are easy to get wrong, each tried in both directions. */
    val pairs: Map<String, Pair<Diagram, Diagram>> = buildMap {
        val two = table("t", "t", int("x", raw = "CHECK (x > 0) CHECK (x < 10)".takeIf { isMysql } ?: "CHECK (x > 0)"), int("y"))
        fun checks(vararg c: CheckConstraint) = model(two.copy(checkConstraints = c.toList()))
        val named = CheckConstraint("n", "stays", "x <> 7")
        put("a check without a name beside others", checks(CheckConstraint("k", null, "x <> 5"), CheckConstraint("l", null, "y <> 5"), named) to checks(CheckConstraint("l", null, "y <> 5"), named))
        put("a check gets a name", checks(CheckConstraint("k", null, "x <> 5")) to checks(CheckConstraint("k", "five", "x <> 5")))

        fun rules(vararg columns: Column) = table("t", "t", *columns).copy(checkConstraints = listOf(CheckConstraint("k", null, "amount > 0")), indexes = listOf(Index("i", "t_abs", columns = listOf(if (isMysql) IndexColumn(null, expression = "abs(amount)") else IndexColumn(columns.first { it.name.equals("amount", ignoreCase = true) }.id)))))
        val v = view("v", "SELECT amount FROM t")
        put("a name that goes over to a new column", model(rules(int("a", "amount")), v) to model(rules(int("a", "amount_old"), int("b", "amount")), v))
        put("a name of a dropped column", model(rules(int("a", "amount"), int("c")), v) to model(rules(int("c"), int("b", "amount")), v))
        put("two columns change names", model(rules(int("a", "amount"), int("b", "other")), v) to model(rules(int("a", "other"), int("b", "amount")), v))
        put("a name in other letters", model(rules(int("a", "amount")), v) to model(rules(int("a", "Amount")), v))
        put("a name that goes over to a new table", model(table("a", "a", key), view("v", "SELECT * FROM a")) to model(table("a", "a_old", key), table("b", "a", key, int("n")), view("v", "SELECT * FROM a")))
        put("SELECT * with a new column", model(table("a", "a", key), view("v", "SELECT * FROM a"), view("w", "SELECT * FROM v")) to model(table("a", "a", key, int("n")), view("v", "SELECT * FROM a"), view("w", "SELECT * FROM v")))

        val unique = listOf(UniqueConstraint("u", null, listOf("n")))
        fun full(id: String, name: String) = table(id, name, key, int("n")).copy(uniqueConstraints = unique)
        put("two tables change names", model(full("a", "a"), full("b", "b")) to model(full("a", "b"), full("b", "a")))
        put("a chain of table names", model(full("a", "a"), full("b", "b")) to model(full("a", "b"), full("b", "c")))
        fun names(constraint: String, index: String) = model(table("t", "t", int("n"), int("m")).copy(uniqueConstraints = listOf(UniqueConstraint("u", constraint, listOf("n"))), indexes = listOf(index("i", index, "m"))))
        put("a key and an index change names", names("foo", "bar") to names("bar", "foo"))

        val doubled = "GENERATED ALWAYS AS (b * 2) STORED"
        put("a generated column before its source", model(table("t", "t", int("g", raw = doubled), int("b"))) to model(table("t", "t", int("g", raw = doubled), int("b").copy(type = "bigint"))))
        put("a generated column over a new one", model(table("t", "t", int("g", raw = doubled), int("b"))) to model(table("t", "t", int("g", raw = "GENERATED ALWAYS AS (c * 2) STORED"), int("b"), int("c"))))
        put("a new generated column over a new one", model(table("t", "t", key)) to model(table("t", "t", key, int("g", raw = doubled), int("b"))))
        put("a generated column becomes ordinary", model(table("t", "t", int("b"), int("g", raw = doubled).copy(comment = "twice"))) to model(table("t", "t", int("b").copy(type = "bigint"), int("g").copy(comment = "twice"))))
        put("a virtual column becomes ordinary", model(table("t", "t", int("b"), int("g", raw = "AS (b * 2)"), int("h", raw = "AS (g + 1)"))) to model(table("t", "t", int("g"), int("b"), int("h", raw = "AS (g + 1)"))))
        put("a generated column over another whose source changes its name", model(table("t", "t", int("b"), int("g", raw = "AS (b * 2)"), int("h", raw = "AS (g + 1)")).copy(indexes = listOf(index("i", "t_h", "h")))) to
            model(table("t", "t", int("b", "c"), int("g", raw = "AS (c * 2)"), int("h", raw = "AS (g + 1)")).copy(indexes = listOf(index("i", "t_h", "h")))))

        fun keyed(name: String, o: DdlOptions, type: String = "int", moved: Boolean = false) = model(
            table("p", "p", key.copy(primaryKey = !moved, identity = key.identity.takeIf { !moved }), int("n").copy(notNull = true, primaryKey = moved, comment = "n")),
            table("t", "t", Column("c", name, type), int("s")).copy(indexes = listOf(index("i", "t_i", "s").copy(comment = "i"))),
        ).copy(relationships = listOf(key("r", null, "p", "t", "c", if (moved) "n" else "id")), exportOptions = o)
        put("options switched on", keyed("p_id", DdlOptions(foreignKeys = false, indexes = false, comments = false)) to keyed("q_id", DdlOptions()))
        put("a foreign key moves to another key", keyed("p_id", DdlOptions()) to keyed("p_id", DdlOptions(), moved = true))
        put("an index name of another table", model(table("a", "a", int("x")).copy(indexes = listOf(index("i", "ix", "x")))) to model(table("b", "b", int("x")).copy(indexes = listOf(index("i", "ix", "x")))))
        put("NATURAL JOIN with a new common column", model(table("a", "a", int("x"), int("y")), table("b", "b", int("x")), view("v", "SELECT x FROM a NATURAL JOIN b")) to model(table("a", "a", int("x"), int("y")), table("b", "b", int("x"), int("y")), view("v", "SELECT x FROM a NATURAL JOIN b")))

        // AUTO_INCREMENT needs a key all the time
        val plain = key.copy(primaryKey = false)
        put("numbers move to a unique key", model(table("t", "t", key, int("n"))) to model(table("t", "t", int("n").copy(primaryKey = true), plain.copy(unique = true))))
        put("numbers move to another column", model(table("t", "t", key, int("n").copy(notNull = true))) to model(table("t", "t", plain.copy(identity = null), int("n").copy(notNull = true, primaryKey = true, identity = Identity.AUTOINCREMENT))))
        put("numbers for a text column", model(table("t", "t", Column("c", "c", "varchar(20)"), int("x"))) to model(table("t", "t", int("x"), Column("c", "c", "int", notNull = true, primaryKey = true, identity = Identity.AUTOINCREMENT))))
        put("a key of another type and more columns", model(table("t", "t", key.copy(type = "bigint"), int("x"), text("y"))) to model(table("t", "t", int("x").copy(notNull = true), key, text("y")).let { t -> t.copy(columns = t.columns.map { if (it.id == "y") it.copy(primaryKey = true, notNull = true) else it }) }))
        put("a new numbered key in front", model(table("t", "t", text("x"), text("y").copy(primaryKey = true))) to model(table("t", "t", key, text("y"), text("x"))))

        // the index a foreign key brings with it
        fun child(name: String?, column: String = "p_id", vararg indexes: Index) = model(table("p", "p", key), table("t", "t", key, int("p", column), int("n")).copy(indexes = indexes.toList())).copy(relationships = listOf(key("r", name, "p", "t", "p")))
        val none = child(null).copy(relationships = emptyList())
        put("a foreign key without a name goes", child(null) to none)
        put("a foreign key goes", child("fk") to none)
        put("a foreign key gets a name", child(null) to child("fk"))
        put("a foreign key gets another name", child("fk") to child("fk2"))
        put("an index for a foreign key", child("fk") to child("fk", "q_id", index("i", "t_p", "p", "n")))
        val other = Relationship("r2", null, "p", "t", listOf(ColumnPair("p", "id")), onDelete = ReferentialAction.CASCADE)
        put("two foreign keys over one column", child("fk") to child("fk").let { it.copy(relationships = it.relationships + other) })
        val nullable = child("fk").let { d -> d.copy(relationships = d.relationships.map { it.copy(onDelete = ReferentialAction.SET_NULL) }) }
        put("a column of a foreign key becomes required", nullable to child("fk").let { d -> d.copy(tables = d.tables.map { t -> t.copy(columns = t.columns.map { if (it.id == "p") it.copy(notNull = true) else it }) }) })

        val many = (1..6).map { int("c$it") }
        put("columns in another order", model(table("t", "t", *many.toTypedArray())) to model(table("t", "t", many[4], many[0], int("n1"), many[3], many[1], int("n2"), many[5], many[2])))
        put("moved columns of narrower types", model(table("t", "t", int("a").copy(type = "bigint"), int("b"), int("c").copy(type = "text", notNull = true))) to model(table("t", "t", text("c", length = 5), int("b"), int("n"), int("a"))))
        put("everything about a column", model(table("t", "t", text("a").copy(notNull = true, comment = "it's\nC:\\", default = ColumnDefault.Literal("x")), Column("d", "d", "datetime"))) to
            model(table("t", "t", text("a").copy(type = "text", collation = "utf8mb4_bin"), Column("d", "d", "datetime(3)", default = ColumnDefault.Expression("CURRENT_TIMESTAMP(3)"), rawConstraint = "ON UPDATE CURRENT_TIMESTAMP(3)"))))
        put("numbers for a referenced column", child("fk") to child("fk").let { d -> d.copy(tables = d.tables.map { t -> if (t.id == "p") t.copy(columns = listOf(key.copy(identity = null))) else t }) })
        fun json(a: String, b: String) = model(table("t", "t", Column("a", a, "json"), Column("b", b, "json"), int("c")))
        put("two JSON columns change names", json("a", "b") to json("b", "a"))
        // keys as free text count as keys
        fun free(vararg constraints: String, column: Column = int("p", "p_id")) = child(null).let { d -> d.copy(tables = d.tables.map { t -> if (t.id == "t") t.copy(columns = listOf(key, column, int("n")), rawConstraints = constraints.toList()) else t }) }
        put("an index as free text stays without the foreign key", free("KEY mine (p_id)") to free("KEY mine (p_id)").copy(relationships = emptyList()))
        put("an index as free text goes, the foreign key stays", free("KEY mine (p_id)") to free())
        put("a primary key as free text", model(table("t", "t", int("a").copy(notNull = true), int("b")).copy(rawConstraints = listOf("CONSTRAINT pk PRIMARY KEY (a)"))) to model(table("t", "t", int("a").copy(notNull = true), int("b"))))
        fun numbered(name: String) = model(table("t", "t", plain.copy(name = name), int("n")).copy(rawConstraints = listOf("UNIQUE KEY u ($name)")))
        put("numbers with a key as free text", numbered("id") to numbered("nr"))

        // names that look like SQL, and quotes in names
        val quoted = int("k", "key").copy(notNull = true)
        fun odd(comment: String) = model(table("t", "t", quoted, int("g", raw = "GENERATED ALWAYS AS (`key` * 2) STORED").copy(comment = comment), int("c", raw = if (isMysql) "" else "CHECK (`key` > 0)")))
        put("a column named like a keyword", odd("") to odd("new"))
        fun ticks(unique: Boolean) = model(table("p", "p", key), table("t", "Ch'`ild", key, int("p", "a`b").copy(unique = unique))).copy(relationships = if (unique) listOf(key("r", null, "p", "t", "p")) else emptyList())
        put("names with quotes", ticks(true) to ticks(false))
        fun cased(a: String, b: String) = model(table("t", "t", int("x"), int("y")).copy(indexes = listOf(index("i", a, "x"), index("j", b, "y"))))
        put("index names in other letters", cased("foo", "Bar") to cased("bar", "baz"))
        put("a line comment in free text", model(table("t", "t", int("a"), int("g", raw = "GENERATED ALWAYS AS (a + 1) -- total\n STORED"))) to model(table("t", "t", int("a"), int("g", raw = "GENERATED ALWAYS AS (a + 1) -- total\n STORED").copy(comment = "c"), int("z"))))

        // what goes together goes in an order that works
        put("generated columns go with their source", model(table("t", "t", int("x"), int("a"), int("g1", raw = "AS (x + 1)"), int("g2", raw = "AS (g1 + 1)"))) to model(table("t", "t", int("a"))))
        put("a generated column goes, the one it uses stays", model(table("t", "t", int("x"), int("g1", raw = "AS (x + 1)"), int("g2", raw = "AS (g1 + 1)"))) to model(table("t", "t", int("x", "y"), int("g1", raw = "AS (y + 1)"))))
        put("a default goes with its source", model(table("t", "t", int("k"), int("a"), int("b").copy(default = ColumnDefault.Expression("a + 1")))) to model(table("t", "t", int("k"))))
        // MySQL takes only a check of the table for this
        if (!isMysql) put("a check of a column over one that goes", model(table("t", "t", int("x"), int("y", raw = "CHECK (y > x)"))) to model(table("t", "t", int("y"))))
        put("a narrower type and a default over a renamed column", model(table("t", "t", int("a"), int("b").copy(default = ColumnDefault.Expression("a + 1")))) to model(table("t", "t", int("a", "c"), int("b").copy(type = "smallint", default = ColumnDefault.Expression("c + 1")))))
        fun plusOne(name: String) = ColumnDefault.Expression("$name + 1")
        put("another type and a default that no longer uses the renamed column", model(table("t", "t", int("a"), int("b").copy(default = plusOne("a")))) to model(table("t", "t", int("a", "c"), text("b", length = 5).copy(default = ColumnDefault.Literal("1")))))
        put("a default of a removed column over a renamed one", model(table("t", "t", int("b"), int("a").copy(default = plusOne("b")))) to model(table("t", "t", int("b", "c"))))
        put("a key as free text with two names", model(table("t", "t", int("a")).copy(rawConstraints = listOf("CONSTRAINT c UNIQUE KEY k (a)"))) to model(table("t", "t", int("a"))))
        put("an index name in other letters", cased("Foo", "x") to cased("foo", "x"))
        put("an expression index as free text beside a foreign key", if (isMysql) free("KEY mine ((abs(p_id)))").let { it to it.copy(relationships = emptyList()) } else free() to free())
        if (!isMysql) {
            fun check(vararg columns: Column) = model(table("t", "t", *columns))
            put("a narrower type and a check over a column that goes", check(int("x"), int("y", raw = "CHECK (y > x)")) to check(int("y", raw = "CHECK (y > 0)").copy(type = "smallint")))
            put("a narrower type, another place and a check over a renamed column", check(int("x"), int("y", raw = "CHECK (y > x)")) to check(int("y", raw = "CHECK (y > z)").copy(type = "smallint"), int("x", "z")))
            put("a check and a default over a column that goes", check(int("x"), int("y", raw = "CHECK (y > x)").copy(default = plusOne("x"))) to check(int("y")))
            put("a check over a generated column, both go", check(int("i"), int("g", raw = "GENERATED ALWAYS AS (i + 1) STORED"), int("y", raw = "CHECK (y > g)")) to check(int("i")))
        }
        put("another character set", model(table("t", "t", text("a").copy(collation = "utf8mb4_bin"))) to model(table("t", "t", text("a").copy(collation = "latin1_swedish_ci"))))
        put("a default over a column that changes its name", model(table("t", "t", int("a"), int("b").copy(default = ColumnDefault.Expression("a + 1")))) to model(table("t", "t", int("a", "c"), int("b").copy(default = ColumnDefault.Expression("c + 1")))))
    }

    /** [model] after a few random edits, such as somebody would make in the app; the result may be invalid. */
    fun mutate(model: Diagram, random: Random): Diagram {
        var d = model
        var n = 0
        fun quote(name: String) = "`$name`"
        fun table(edit: (Table) -> Table) {
            val t = d.tables.filter { !it.isView }.randomOrNull(random) ?: return
            d = d.copy(tables = d.tables.map { if (it.id == t.id) edit(t) else it })
        }
        fun column(edit: (Column) -> Column) = table { t ->
            val c = t.columns.randomOrNull(random)
            t.copy(columns = t.columns.map { if (it === c) edit(it) else it })
        }
        fun relationship(edit: (Relationship) -> Relationship) {
            val r = d.relationships.randomOrNull(random)
            d = d.copy(relationships = d.relationships.map { if (it === r) edit(it) else it })
        }
        repeat(random.nextInt(1, 7)) {
            n++
            when (random.nextInt(25)) {
                0 -> table { it.copy(name = "${it.name}_neu") }
                1 -> column { it.copy(name = "${it.name}_neu") }
                2 -> column { it.copy(type = if (random.nextBoolean()) "text" else "varchar(100)", default = null, identity = null) }
                3 -> column { c -> if (c.type.startsWith("varchar(")) c.copy(type = "varchar(300)") else if (c.type == "int") c.copy(type = "bigint") else if (c.type == "bigint") c.copy(type = "int") else c }
                4 -> table { t -> t.copy(columns = t.columns.map { c -> if (c.identity != null) c.copy(identity = null) else if (c.primaryKey && c.type in setOf("int", "bigint") && t.columns.none { it.identity != null }) c.copy(identity = Identity.AUTOINCREMENT, default = null) else c }) }
                5 -> column { it.copy(notNull = !it.notNull) }
                6 -> column { it.copy(unique = !it.unique, uniqueName = null) }
                7 -> column { it.copy(comment = if (it.comment.isBlank()) "It's new" else "") }
                8 -> column { if (it.default != null || it.identity != null) it.copy(default = null) else it.copy(type = "int", default = ColumnDefault.Expression("$n")) }
                9 -> table { it.copy(columns = it.columns + Column("new$n", "zusatz_$n", "varchar(30)", notNull = random.nextBoolean(), unique = random.nextBoolean(), comment = "added")) }
                10 -> relationship { it.copy(name = if (it.name == null) "fk_neu_$n" else null) }
                11 -> table { t -> t.copy(checkConstraints = t.checkConstraints + CheckConstraint("check$n", null, "${quote(t.columns.random(random).name)} IS NOT NULL")) }
                12 -> table { it.copy(indexes = it.indexes.drop(1) + Index("index$n", "index_$n", unique = random.nextBoolean(), columns = listOf(IndexColumn(it.columns.random(random).id, descending = random.nextBoolean())))) }
                13 -> d.relationships.randomOrNull(random)?.let { d = DiagramEdits.deleteRelationship(d, it.id) }
                14 -> relationship { it.copy(onDelete = ReferentialAction.CASCADE) }
                15 -> d.tables.randomOrNull(random)?.let { d = DiagramEdits.delete(d, setOf(it.id)) }
                16 -> d.tables.filter { !it.isView }.randomOrNull(random)?.let { t -> d = DiagramEdits.deleteColumns(d, t.id, setOf(t.columns.random(random).id)) }
                17 -> column { it.copy(collation = if (it.type.startsWith("varchar") && it.collation == null) "utf8mb4_bin" else null) }
                18 -> column { it.copy(primaryKey = !it.primaryKey) }
                19 -> d = d.copy(tables = d.tables + Table("table$n", "tabelle_$n", where, columns = listOf(key, Column("text", "text", "text")), comment = "added"))
                20 -> d.tables.filter { !it.isView }.shuffled(random).take(2).takeIf { it.size == 2 }?.let { (a, b) ->
                    d = d.copy(tables = d.tables.map { if (it === a) it.copy(name = b.name) else if (it === b) it.copy(name = a.name) else it })
                }
                21 -> table { t ->
                    val (a, b) = t.columns.shuffled(random).let { it.first() to it.last() }
                    t.copy(columns = t.columns.map { if (it === a) it.copy(name = b.name) else if (it === b) it.copy(name = a.name) else it })
                }
                22 -> table { t -> val c = t.columns.random(random); t.copy(columns = t.columns.map { if (it === c) it.copy(name = "${it.name}_alt") else it } + Column("taken$n", c.name, c.type)) }
                23 -> table { t -> t.copy(columns = t.columns.shuffled(random)) }
                24 -> table { t ->
                    val source = t.columns.firstOrNull { it.type in setOf("int", "bigint") && it.identity == null }
                    if (source == null) t else t.copy(columns = listOf(Column("gen$n", "berechnet_$n", "bigint", rawConstraint = "GENERATED ALWAYS AS (${quote(source.name)} * 2) STORED")) + t.columns)
                }
            }
        }
        return d
    }
}
