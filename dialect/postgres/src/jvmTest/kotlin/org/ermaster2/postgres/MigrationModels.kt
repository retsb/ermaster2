package org.ermaster2.postgres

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
import org.ermaster2.model.Policy
import org.ermaster2.model.PolicyCommand
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import kotlin.random.Random

/** Two versions of a model with about every kind of change, and random changes to any model. */
internal object MigrationModels {
    private val where = Bounds(0, 0)
    private val key = Column("id", "id", "serial", notNull = true, primaryKey = true)
    private val status = SqlBlock("sql_status", "status", sql = "CREATE TYPE status AS ENUM ('open', 'done');")

    val before = Diagram(
        database = Database.POSTGRESQL,
        sqlBlocks = listOf(status),
        tables = listOf(
            Table(
                "customer", "kunde", where, comment = "Kunden",
                columns = listOf(
                    key,
                    Column("name", "name", "varchar(50)", comment = "Name"),
                    Column("zip", "plz", "varchar(10)", unique = true),
                    Column("amount", "menge", "integer", default = ColumnDefault.Expression("0")),
                    Column("twice", "doppelt", "integer", rawConstraint = "GENERATED ALWAYS AS (menge * 2) STORED"),
                    Column("free", "frei", "integer", rawConstraint = "CHECK (frei > 0)"),
                    Column("old", "alt", "text"),
                ),
                checkConstraints = listOf(CheckConstraint("k_amount", null, "menge >= 0"), CheckConstraint("k_two", null, "menge < 1000 OR name <> ''")),
                indexes = listOf(Index("i_name", "kunde_name_idx", columns = listOf(IndexColumn("name")), comment = "nach Name"), Index("i_lower", "kunde_lower_idx", columns = listOf(IndexColumn(null, expression = "lower(name)")), where = "menge > 0")),
                rowSecurity = RowSecurity(enabled = true, policies = listOf(Policy("p_all", "alle", using = "menge > 0"), Policy("p_gone", "weg", PolicyCommand.SELECT))),
            ),
            Table(
                "order", "auftrag", where,
                columns = listOf(
                    key.copy(type = "integer", identity = Identity.ALWAYS),
                    Column("customer", "kunde_id", "integer", notNull = true),
                    Column("price", "betrag", "numeric(10,2)"),
                    Column("note", "notiz", "varchar(200)", default = ColumnDefault.Literal("a")),
                    Column("counter", "zaehler", "integer"),
                ),
                uniqueConstraints = listOf(UniqueConstraint("u_two", null, listOf("customer", "price"))),
                rawConstraints = listOf("CONSTRAINT nicht_gleich EXCLUDE USING btree (notiz WITH =)"),
            ),
            Table("a", "links", where, columns = listOf(key, Column("x", "x", "integer"), Column("y", "y", "integer"))),
            Table("b", "rechts", where, columns = listOf(key, Column("z", "z", "text"))),
            Table("gone", "weg", where, columns = listOf(key, Column("customer", "kunde_id", "integer"))),
            Table("v1", "gross", where, view = ViewDefinition("SELECT id, menge FROM kunde WHERE menge > 10"), comment = "viele"),
            Table("v2", "groesser", where, view = ViewDefinition("SELECT id FROM gross WHERE menge > 100")),
            Table("v3", "summe", where, view = ViewDefinition("SELECT count(*) AS n FROM links", materialized = true)),
        ),
        relationships = listOf(
            Relationship("r_order", null, "customer", "order", listOf(ColumnPair("customer", "id"))),
            Relationship("r_gone", null, "customer", "gone", listOf(ColumnPair("customer", "id"))),
            Relationship("r_zip", "zip_fk", "customer", "b", listOf(ColumnPair("z", "zip"))),
        ),
    ).let { d -> d.copy(tables = d.tables.map { t -> if (t.id == "b") t.copy(columns = t.columns + Column("z2", "z2", "varchar(10)")) else t }, relationships = d.relationships.map { if (it.id == "r_zip") it.copy(columns = listOf(ColumnPair("z2", "zip"))) else it }) }

    val after = Diagram(
        database = Database.POSTGRESQL,
        sqlBlocks = listOf(status, SqlBlock("sql_kind", "kind", sql = "CREATE TYPE kind AS ENUM ('a', 'b');")),
        tables = listOf(
            // renamed, in another schema, wider types, everything that depends on them
            Table(
                "customer", "customer", where, schema = "sales", comment = "Customers",
                columns = listOf(
                    key.copy(type = "bigserial"),
                    Column("name", "full_name", "text", notNull = true, default = ColumnDefault.Literal("?")),
                    Column("zip", "plz", "varchar(20)", unique = true),
                    Column("kind", "kind", "kind", default = ColumnDefault.Literal("a"), comment = "new"),
                    Column("amount", "menge", "bigint", default = ColumnDefault.Expression("1")),
                    Column("twice", "doppelt", "bigint", rawConstraint = "GENERATED ALWAYS AS (menge * 2) STORED", comment = "computed"),
                    Column("free", "frei", "integer", rawConstraint = "CHECK (frei > 1)"),
                ),
                checkConstraints = listOf(CheckConstraint("k_amount", null, "menge >= 0"), CheckConstraint("k_two", "two", "menge < 1000 OR full_name <> ''")),
                indexes = listOf(Index("i_name", "customer_name_idx", columns = listOf(IndexColumn("name"))), Index("i_lower", "customer_lower_idx", unique = true, columns = listOf(IndexColumn(null, expression = "lower(full_name)")), where = "menge > 0", comment = "one")),
                rowSecurity = RowSecurity(forced = true, policies = listOf(Policy("p_all", "alle", using = "menge > 0"), Policy("p_new", "neu", PolicyCommand.INSERT, check = "true", comment = "new"))),
            ),
            Table(
                "order", "auftrag", where, primaryKeyName = "auftrag_pk",
                columns = listOf(
                    key.copy(type = "bigint", identity = Identity.BY_DEFAULT),
                    Column("customer", "customer_id", "bigint", notNull = true),
                    Column("price", "betrag", "numeric(12,2)", notNull = true),
                    Column("note", "notiz", "varchar(100)", collation = "C"),
                    Column("counter", "zaehler", "serial"),
                ),
                uniqueConstraints = listOf(UniqueConstraint("u_two", null, listOf("customer", "price"), deferrable = true)),
                rawConstraints = listOf("CONSTRAINT nicht_gleich EXCLUDE USING hash (notiz WITH =)"),
            ),
            // the two tables and two of the columns change names
            Table("a", "rechts", where, columns = listOf(key.copy(type = "integer"), Column("x", "y", "integer"), Column("y", "x", "integer"))),
            Table("b", "links", where, columns = listOf(key.copy(primaryKey = false, notNull = false, type = "integer"), Column("z", "z", "text", notNull = true, primaryKey = true), Column("z2", "z2", "varchar(20)"))),
            Table("new", "weg", where, columns = listOf(key, Column("status", "status", "status")), comment = "takes a name over"),
            Table("v1", "gross", where, view = ViewDefinition("SELECT id, menge FROM sales.customer WHERE menge > 10"), comment = "viele"),
            Table("v2", "groesser", where, view = ViewDefinition("SELECT id FROM gross WHERE menge > 100", securityInvoker = true)),
            Table("v4", "neue_summe", where, view = ViewDefinition("SELECT count(*) AS n FROM rechts", materialized = true)),
        ),
        relationships = listOf(
            Relationship("r_order", null, "customer", "order", listOf(ColumnPair("customer", "id")), onDelete = ReferentialAction.CASCADE),
            Relationship("r_zip", "zip_fk", "customer", "b", listOf(ColumnPair("z2", "zip"))),
            Relationship("r_self", null, "new", "new", listOf(ColumnPair("id", "id"))),
        ),
    )

    private fun table(id: String, name: String, vararg columns: Column) = Table(id, name, where, columns = columns.toList())
    private fun int(id: String, name: String = id, raw: String = "") = Column(id, name, "integer", rawConstraint = raw)
    private fun model(vararg tables: Table) = Diagram(database = Database.POSTGRESQL, tables = tables.toList())
    private fun view(id: String, sql: String) = Table(id, id, where, view = ViewDefinition(sql))
    private fun DdlOptions.of(d: Diagram) = d.copy(exportOptions = this)

    /** Single changes that are easy to get wrong, each tried in both directions. */
    val pairs: Map<String, Pair<Diagram, Diagram>> = buildMap {
        val two = table("t", "t", int("x", raw = "CHECK (x > 0) CHECK (x < 10)"))
        put("a check beside several as free text", model(two.copy(checkConstraints = listOf(CheckConstraint("k", null, "x <> 5")))) to model(two))

        fun rules(vararg columns: Column) = table("t", "t", *columns).copy(
            checkConstraints = listOf(CheckConstraint("k", null, "amount > 0")),
            indexes = listOf(Index("i", "t_abs", columns = listOf(IndexColumn(null, expression = "abs(amount)")))),
            rowSecurity = RowSecurity(enabled = true, policies = listOf(Policy("p", "p", using = "amount > 5"))),
        )
        val v = view("v", "SELECT amount FROM t")
        put("a name that goes over to a new column", model(rules(int("a", "amount")), v) to model(rules(int("a", "amount_old"), int("b", "amount")), v))
        put("a name of a dropped column", model(rules(int("a", "amount"), int("c")), v) to model(rules(int("c"), int("b", "amount")), v))
        put("two columns change names", model(rules(int("a", "amount"), int("b", "other")), v) to model(rules(int("a", "other"), int("b", "amount")), v))
        put("a name that goes over to a new table", model(table("a", "a", key), view("v", "SELECT * FROM a")) to model(table("a", "a_old", key), table("b", "a", key), view("v", "SELECT * FROM a")))
        put("SELECT * with a new column", model(table("a", "a", key), view("v", "SELECT * FROM a"), view("w", "SELECT * FROM v")) to model(table("a", "a", key, int("n")), view("v", "SELECT * FROM a"), view("w", "SELECT * FROM v")))

        val unique = listOf(UniqueConstraint("u", null, listOf("n")))
        fun full(id: String, name: String) = table(id, name, key, int("n")).copy(uniqueConstraints = unique)
        put("two tables change names", model(full("a", "a"), full("b", "b")) to model(full("a", "b"), full("b", "a")))
        put("a chain of table names", model(full("a", "a"), full("b", "b")) to model(full("a", "b"), full("b", "c")))
        fun named(constraint: String, index: String) = model(table("t", "t", int("n"), int("m")).copy(uniqueConstraints = listOf(UniqueConstraint("u", constraint, listOf("n"))), indexes = listOf(Index("i", index, columns = listOf(IndexColumn("m"))))))
        put("a key and an index change names", named("foo", "bar") to named("bar", "foo"))

        val doubled = "GENERATED ALWAYS AS (b * 2) STORED"
        put("a generated column before its source", model(table("t", "t", int("g", raw = doubled), int("b"))) to model(table("t", "t", int("g", raw = doubled), int("b").copy(type = "bigint"))))
        put("a generated column over a new one", model(table("t", "t", int("g", raw = doubled), int("b"))) to model(table("t", "t", int("g", raw = "GENERATED ALWAYS AS (c * 2) STORED"), int("b"), int("c"))))
        put("a new generated column over a new one", model(table("t", "t", key)) to model(table("t", "t", key, int("g", raw = doubled), int("b"))))
        put("a generated column becomes ordinary", model(table("t", "t", int("b"), int("g", raw = doubled).copy(comment = "twice"))) to model(table("t", "t", int("b").copy(type = "bigint"), int("g").copy(comment = "twice"))))

        val quote = view("v", "SELECT a -- the customer's amount\nFROM t WHERE s = 'x'")
        put("an apostrophe in a comment", model(table("t", "t", int("a"), Column("s", "s", "text")), quote) to model(table("t", "t", int("a").copy(type = "bigint"), Column("s", "s", "text")), quote))
        fun year(check: String?) = model(table("t", "t", Column("d", "d", "date"), int("year"), int("date")).copy(checkConstraints = listOfNotNull(check?.let { CheckConstraint("k", null, it) })))
        put("a check with a keyword like a column", year("extract(year FROM d) > 2000 AND d > '2000-01-01'::date") to year(null))

        fun keyed(name: String, o: DdlOptions, type: String = "integer", moved: Boolean = false) = o.of(
            model(
                table("p", "p", key.copy(type = "integer", primaryKey = !moved), int("n").copy(notNull = true, primaryKey = moved, comment = "n")),
                table("t", "t", Column("c", name, type), Column("s", "s", "serial")).copy(indexes = listOf(Index("i", "t_i", columns = listOf(IndexColumn("c")), comment = "i"))),
            ).copy(relationships = listOf(Relationship("r", null, "p", "t", listOf(ColumnPair("c", if (moved) "n" else "id"))))),
        )
        val none = DdlOptions(foreignKeys = false, indexes = false, comments = false)
        put("options switched on", keyed("p_id", none) to keyed("q_id", DdlOptions()))
        put("serial becomes identity", keyed("p_id", DdlOptions()) to keyed("p_id", DdlOptions(serialAsIdentity = true)))
        put("a foreign key moves to another key", keyed("p_id", DdlOptions()) to keyed("p_id", DdlOptions(), moved = true))

        fun indexed(id: String, name: String) = table(id, name, int("x")).copy(indexes = listOf(Index("i", "ix_e", columns = listOf(IndexColumn("x")))))
        put("the index name of a dropped table", model(indexed("a", "a")) to model(indexed("b", "b")))
        put("a check as free text gets a second one", model(table("t", "t", int("x", raw = "CHECK (x > 0)"))) to model(two))
        fun name(check: String?) = model(table("t", "t", Column("n", "name", "text"), Column("d", "d", "date"), int("date")).copy(checkConstraints = listOfNotNull(check?.let { CheckConstraint("k", null, it) })))
        put("a check with FROM behind the column", name("substring(name FROM 1 FOR 1) = 'A'") to name(null))
        put("a check with a typed literal", name("d > date '2000-01-01'") to name(null))
        fun Table.at(schema: String) = copy(schema = schema)
        put("a table of the same name in the old schema", model(full("a", "t").at("s1"), view("v", "SELECT id FROM s1.t")) to model(full("a", "t").at("s2"), full("b", "t").at("s1"), view("v", "SELECT id FROM s1.t")))
        put("two tables change schemas", model(full("a", "t").at("s1"), full("b", "t").at("s2")) to model(full("a", "t").at("s2"), full("b", "t").at("s1")))
        put("a schema with the same key names", model(full("a", "t").at("s1"), full("b", "t").at("s2")) to model(full("a", "t_old").at("s2"), full("b", "t").at("s2")))
        fun index(name: String) = listOf(Index("i", name, columns = listOf(IndexColumn("n"))))
        put("a schema with the same index name", model(full("a", "t").at("s1").copy(indexes = index("ix")), full("b", "u").at("s2").copy(indexes = index("ix"))) to model(full("a", "t").at("s2").copy(indexes = index("ix_t")), full("b", "u").at("s2").copy(indexes = index("ix"))))
        put("a table takes the name of its index", model(full("a", "t").copy(indexes = index("foo"))) to model(full("a", "foo").copy(indexes = index("foo_ix"))))
        put("NATURAL JOIN with a new common column", model(table("a", "a", int("x"), int("y")), table("b", "b", int("x")), view("v", "SELECT x FROM a NATURAL JOIN b")) to model(table("a", "a", int("x"), int("y")), table("b", "b", int("x"), int("y")), view("v", "SELECT x FROM a NATURAL JOIN b")))
        put("a schema of its own", model(table("a", "a", key).copy(schema = "s1")) to model(table("a", "a", key).copy(schema = "s2")))
    }

    /** [model] with IDs as the app gives them, which always count, unlike the counted ones of an import. */
    fun withAppIds(model: Diagram): Diagram {
        fun id(old: String) = "app-$old"
        return model.copy(
            tables = model.tables.map { t ->
                t.copy(
                    id = id(t.id), columns = t.columns.map { it.copy(id = id(it.id)) },
                    indexes = t.indexes.map { i -> i.copy(columns = i.columns.map { c -> c.copy(columnId = c.columnId?.let(::id)) }, includeColumnIds = i.includeColumnIds.map(::id)) },
                    uniqueConstraints = t.uniqueConstraints.map { u -> u.copy(columnIds = u.columnIds.map(::id)) },
                )
            },
            relationships = model.relationships.map { r -> r.copy(parentTableId = id(r.parentTableId), childTableId = id(r.childTableId), columns = r.columns.map { ColumnPair(id(it.childColumnId), id(it.parentColumnId)) }) },
        )
    }

    /** [model] after a few random edits, such as somebody would make in the app; the result may be invalid. */
    fun mutate(model: Diagram, random: Random): Diagram {
        var d = model
        var n = 0
        fun table(edit: (Table) -> Table) {
            val t = d.tables.filter { !it.isView }.randomOrNull(random) ?: return
            d = d.copy(tables = d.tables.map { if (it.id == t.id) edit(t) else it })
        }
        fun column(edit: (Column) -> Column) = table { t ->
            val c = t.columns.randomOrNull(random)
            t.copy(columns = t.columns.map { if (it === c) edit(it) else it })
        }
        repeat(random.nextInt(1, 7)) {
            n++
            when (random.nextInt(25)) {
                0 -> table { it.copy(name = "${it.name}_neu") }
                1 -> column { it.copy(name = "${it.name}_neu") }
                2 -> column { it.copy(type = "text", default = null, identity = null) }
                3 -> column { c -> if (c.type.startsWith("varchar(")) c.copy(type = "varchar(4000)") else if (c.type == "integer") c.copy(type = "bigint") else c }
                4 -> column { c -> mapOf("serial" to "integer", "bigserial" to "bigint", "integer" to "serial", "bigint" to "bigserial")[c.type]?.takeIf { c.default == null && c.identity == null }?.let { c.copy(type = it) } ?: c }
                5 -> column { it.copy(notNull = !it.notNull) }
                6 -> column { it.copy(unique = !it.unique, uniqueName = null) }
                7 -> column { it.copy(comment = if (it.comment.isBlank()) "It's new" else "") }
                8 -> column { if (it.default != null || it.identity != null || it.type.contains("serial")) it.copy(default = null) else it.copy(type = "integer", default = ColumnDefault.Expression("$n")) }
                9 -> table { it.copy(columns = it.columns + Column("new$n", "zusatz_$n", "varchar(30)", notNull = random.nextBoolean(), unique = random.nextBoolean(), comment = "added")) }
                10 -> table { it.copy(primaryKeyName = if (it.primaryKeyName == null) "${it.name}_schluessel" else null) }
                11 -> table { t -> t.copy(checkConstraints = t.checkConstraints + CheckConstraint("check$n", null, "${PostgresDdlGenerator.quoteIdentifier(t.columns.random(random).name)} IS NOT NULL")) }
                12 -> table { it.copy(indexes = it.indexes.drop(1) + Index("index$n", "${it.name}_index_$n", columns = listOf(IndexColumn(it.columns.random(random).id, descending = true)))) }
                13 -> d.relationships.randomOrNull(random)?.let { d = DiagramEdits.deleteRelationship(d, it.id) }
                14 -> d.relationships.randomOrNull(random)?.let { r -> d = d.copy(relationships = d.relationships.map { if (it === r) it.copy(name = null, onDelete = ReferentialAction.CASCADE) else it }) }
                15 -> d.tables.randomOrNull(random)?.let { d = DiagramEdits.delete(d, setOf(it.id)) }
                16 -> d.tables.filter { !it.isView }.randomOrNull(random)?.let { t -> d = DiagramEdits.deleteColumns(d, t.id, setOf(t.columns.random(random).id)) }
                17 -> table { it.copy(schema = "anderswo") }
                18 -> column { it.copy(primaryKey = !it.primaryKey) }
                20 -> d.tables.filter { !it.isView }.shuffled(random).take(2).takeIf { it.size == 2 }?.let { (a, b) ->
                    d = d.copy(tables = d.tables.map { if (it === a) it.copy(name = b.name, schema = b.schema) else if (it === b) it.copy(name = a.name, schema = a.schema) else it })
                }
                21 -> table { t ->
                    val (a, b) = t.columns.shuffled(random).let { it.first() to it.last() }
                    t.copy(columns = t.columns.map { if (it === a) it.copy(name = b.name) else if (it === b) it.copy(name = a.name) else it })
                }
                22 -> table { t -> val c = t.columns.random(random); t.copy(columns = t.columns.map { if (it === c) it.copy(name = "${it.name}_alt") else it } + Column("taken$n", c.name, c.type)) }
                23 -> table { t -> t.copy(columns = t.columns.shuffled(random)) }
                24 -> table { t ->
                    val source = t.columns.firstOrNull { it.type in setOf("integer", "bigint", "int") }
                    if (source == null) t else t.copy(columns = listOf(Column("gen$n", "berechnet_$n", "bigint", rawConstraint = "GENERATED ALWAYS AS (${PostgresDdlGenerator.quoteIdentifier(source.name)} * 2) STORED")) + t.columns)
                }
                19 -> d = d.copy(tables = d.tables + Table("table$n", "tabelle_$n", where, columns = listOf(key, Column("text", "text", "text")), comment = "added"))
            }
        }
        return d
    }
}
