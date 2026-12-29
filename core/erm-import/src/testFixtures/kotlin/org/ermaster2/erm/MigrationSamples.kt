package org.ermaster2.erm

import org.ermaster2.dialect.DialectConfig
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
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import java.sql.SQLException
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * Two versions of a model with about every kind of change, single changes that are easy to get wrong, and random ones, for the
 * databases whose migration is a `StepMigration`; the types are the ones of the database.
 */
class MigrationSamples(
    private val database: Database,
    private val int: String = "integer",
    private val bigint: String = "bigint",
    private val varchar: String = "varchar",
    private val identity: Identity = Identity.BY_DEFAULT,
    /** `null`: the model has no generated columns for this database; they are ordinary ones in the samples. */
    private val generated: ((String) -> String)? = { "GENERATED ALWAYS AS ($it)" },
    private val currentTimestamp: String = "CURRENT_TIMESTAMP",
    /** Schemas are created by the script. */
    private val schemas: Boolean = true,
) {
    private val where = Bounds(0, 0)
    private fun q(name: String) = DialectConfig.of(database).naming.quote(name)
    private val key = Column("id", "id", int, notNull = true, primaryKey = true, identity = identity)
    private val plain = key.copy(identity = null)
    private fun table(id: String, name: String, vararg columns: Column) = Table(id, name, where, columns = columns.toList())
    private fun int(id: String, name: String = id, raw: String = "") = Column(id, name, int, rawConstraint = raw)
    private fun text(id: String, name: String = id, length: Int = 50) = Column(id, name, "$varchar($length)")
    private fun computed(id: String, expression: String) = Column(id, id, int, rawConstraint = generated?.invoke(expression).orEmpty())
    private fun model(vararg tables: Table) = Diagram(database = database, tables = tables.toList())
    private fun view(id: String, sql: String) = Table(id, id, where, view = ViewDefinition(sql))
    private fun index(id: String, name: String, vararg columns: String, unique: Boolean = false) = Index(id, name, unique, columns = columns.map { IndexColumn(it) })
    private fun fk(id: String, name: String?, parent: String, child: String, column: String, to: String = "id") = Relationship(id, name, parent, child, listOf(ColumnPair(column, to)))
    private fun check(expression: String, name: String? = null, id: String = "k") = CheckConstraint(id, name, expression)

    val before = Diagram(
        database = database,
        tables = listOf(
            Table(
                "customer", "kunde", where, comment = "Kunden",
                columns = listOf(
                    key, text("name").copy(comment = "Name"), text("zip", "plz", 10).copy(unique = true), int("amount", "menge").copy(default = ColumnDefault.Expression("0")),
                    computed("doppelt", "menge * 2"), int("free", "frei", "CHECK (frei > 0)"), text("old", "alt"),
                ),
                checkConstraints = listOf(check("menge >= 0", id = "k1"), check("menge < 1000 OR name <> ''", "zwei", "k2")),
                indexes = listOf(index("i_name", "kunde_name_idx", "name").copy(comment = "nach Name")),
            ),
            Table(
                "order", "auftrag", where,
                columns = listOf(key, int("customer", "kunde_id").copy(notNull = true), int("price", "betrag"), text("note", "notiz", 200).copy(default = ColumnDefault.Literal("it's")), int("counter", "zaehler")),
                uniqueConstraints = listOf(UniqueConstraint("u_two", null, listOf("customer", "price"))), rawConstraints = listOf("CONSTRAINT positiv CHECK (betrag > 0)"),
            ),
            table("a", "links", key, int("x"), int("y")), table("b", "rechts", key, text("z"), text("z2", length = 10)),
            table("gone", "weg", key, int("customer", "kunde_id")),
            view("v1", "SELECT id, menge FROM kunde WHERE menge > 10").copy(name = "gross", comment = "viele"),
            view("v2", "SELECT id FROM gross WHERE menge > 100").copy(name = "groesser"),
        ),
        relationships = listOf(fk("r_order", null, "customer", "order", "customer"), fk("r_gone", null, "customer", "gone", "customer"), fk("r_zip", "zip_fk", "customer", "b", "z2", "zip")),
    )

    val after = Diagram(
        database = database,
        tables = listOf(
            Table(
                "customer", "customer", where, comment = "Customers",
                columns = listOf(
                    key.copy(type = bigint), text("name", "full_name", 80).copy(notNull = true, default = ColumnDefault.Literal("?")), text("zip", "plz", 20).copy(unique = true), text("kind", length = 5).copy(default = ColumnDefault.Literal("a"), comment = "new"),
                    int("amount", "menge").copy(type = bigint, default = ColumnDefault.Expression("1")), computed("doppelt", "menge * 2").copy(type = bigint, comment = "computed"), int("free", "frei", "CHECK (frei > 1)"),
                ),
                checkConstraints = listOf(check("menge >= 0", id = "k1"), check("menge < 1000 OR full_name <> ''", "two", "k2")),
                indexes = listOf(index("i_name", "customer_name_idx", "name"), index("i_two", "customer_two_idx", "amount", "free", unique = true).copy(comment = "one")),
            ),
            Table(
                "order", "auftrag", where, primaryKeyName = "auftrag_pk",
                columns = listOf(key.copy(type = bigint), int("customer", "customer_id").copy(type = bigint, notNull = true), int("price", "betrag").copy(notNull = true), text("note", "notiz", 100), int("counter", "zaehler")),
                uniqueConstraints = listOf(UniqueConstraint("u_two", "u_neu", listOf("customer", "price"))), rawConstraints = listOf("CONSTRAINT positiv CHECK (betrag > 1)"),
            ),
            // the two tables and two of the columns change names
            table("a", "rechts", plain, int("x", "y"), int("y", "x")),
            table("b", "links", plain.copy(primaryKey = false, notNull = false), text("z").copy(notNull = true, primaryKey = true), text("z2", length = 20)),
            table("new", "weg", plain, int("other")).copy(comment = "takes a name over"),
            view("v1", "SELECT id, menge FROM customer WHERE menge > 10").copy(name = "gross", comment = "viele"),
            view("v2", "SELECT id FROM gross WHERE menge > 100").copy(name = "groesser"),
        ),
        relationships = listOf(fk("r_order", null, "customer", "order", "customer").copy(onDelete = ReferentialAction.CASCADE), fk("r_zip", "zip_fk", "customer", "b", "z2", "zip"), fk("r_self", null, "new", "new", "other")),
    )

    /** Single changes, each tried in both directions. */
    val pairs: Map<String, Pair<Diagram, Diagram>> = buildMap {
        fun checked(name: String, vararg columns: Column, check: String? = "amount > 0") = put(name, pair(model(table("t", "t", int("a", "amount")).copy(checkConstraints = listOfNotNull(check?.let { check(it) })), view("v", "SELECT amount FROM t")), model(table("t", "t", *columns).copy(checkConstraints = listOfNotNull(check?.let { check(it) })), view("v", "SELECT amount FROM t"))))
        checked("a name that goes over to a new column", int("a", "amount_old"), int("b", "amount"))
        checked("a new column in front", int("n"), int("a", "amount"), int("m"))
        put("two columns change names", model(table("t", "t", int("a"), int("b")).copy(checkConstraints = listOf(check("a > 0")))) to model(table("t", "t", int("a", "b"), int("b", "a")).copy(checkConstraints = listOf(check("a > 0")))))
        val star = view("v", "SELECT * FROM a")
        put("a name that goes over to a new table", model(table("a", "a", plain), star) to model(table("a", "a_old", plain), table("b", "a", plain), star))
        put("SELECT * with a new column", model(table("a", "a", plain), star, view("w", "SELECT * FROM v")) to model(table("a", "a", plain, int("n")), star, view("w", "SELECT * FROM v")))

        // names of keys, checks and indexes, given or not
        fun unique(name: String?) = listOf(UniqueConstraint("u", name, listOf("n")))
        fun full(id: String, name: String) = table(id, name, plain, int("n")).copy(uniqueConstraints = unique(null))
        put("two tables change names", model(full("a", "a"), full("b", "b")) to model(full("a", "b"), full("b", "a")))
        put("a chain of table names", model(full("a", "a"), full("b", "b")) to model(full("a", "b"), full("b", "c")))
        for ((from, to) in listOf(null to "neu", "alt" to "neu", null to null)) {
            fun all(name: String?, column: String, checks: Int) = model(table("p", "p", plain), table("t", "t", plain, int("n", column), int("p", "p_id")).copy(
                primaryKeyName = name?.let { "pk_$it" }, uniqueConstraints = unique(name?.let { "u_$it" }), checkConstraints = (1..checks).map { check("$column > $it", if (it == 1) name?.let { n -> "k_$n" } else null, "k$it") },
            )).copy(relationships = listOf(fk("r", name?.let { "fk_$it" }, "p", "t", "p")))
            put("names of constraints: $from, $to", all(from, "n", 3) to all(to, "m", 2))
        }
        fun named(constraint: String, other: String) = model(table("t", "t", int("n"), int("m")).copy(uniqueConstraints = listOf(UniqueConstraint("u", constraint, listOf("n")), UniqueConstraint("w", other, listOf("m")))))
        put("two keys change names", named("foo", "bar") to named("bar", "foo"))
        fun indexed(a: String, b: String) = model(table("t", "t", int("n"), int("m")).copy(indexes = listOf(index("i", a, "n"), index("j", b, "m"))))
        put("two indexes change names", indexed("foo", "bar") to indexed("bar", "foo"))
        fun checks(vararg expressions: String) = model(table("t", "t", int("x"), int("y")).copy(checkConstraints = expressions.map { check(it, id = it) }))
        put("one of several checks without a name", checks("x > 0", "y > 0", "x < 10") to checks("x > 0", "x < 10"))
        // SQL Server takes only one check at a column
        if (database != Database.SQLSERVER) put("a check as free text gets a second one", model(table("t", "t", int("x", raw = "CHECK (x > 0)"))) to model(table("t", "t", int("x", raw = "CHECK (x > 0) CHECK (x < 10)"))))
        put("a column goes with its checks", model(table("t", "t", int("x", raw = "CHECK (x > 0)"), int("y", raw = "CHECK (y > 0)"))) to model(table("t", "t", int("y", raw = "CHECK (y > 0)"))))
        fun free(vararg constraints: String) = model(table("p", "p", plain), table("t", "t", plain, int("p", "p_id"), int("n")).copy(rawConstraints = constraints.toList()))
        put("keys as free text", free("UNIQUE (n)", "CONSTRAINT f FOREIGN KEY (p_id) REFERENCES p (id)") to free("CONSTRAINT u UNIQUE (n, p_id)", "FOREIGN KEY (p_id) REFERENCES p (id)", "CHECK (n > 0)"))

        // foreign keys and what they lean on
        fun child(type: String, column: String = "p_id", primary: Boolean = true, indexed: Boolean = true) = model(
            table("p", "p", plain.copy(type = type, primaryKey = primary), int("n").copy(notNull = true, primaryKey = !primary)).copy(uniqueConstraints = if (primary) emptyList() else listOf(UniqueConstraint("u", null, listOf("id")))),
            table("t", "t", Column("c", column, type), int("d")).copy(indexes = if (indexed) listOf(index("i", "t_i", "c", "d")) else emptyList()),
        ).copy(relationships = listOf(fk("r", null, "p", "t", "c")))
        put("the type of a foreign key", child(int) to child(bigint, "q_id"))
        put("a foreign key leans on another key", child(int) to child(int, primary = false))
        put("the index of a foreign key goes", child(int) to child(int, indexed = false))
        put("a foreign key to the table itself", model(table("t", "t", plain, int("p"))).let { it.copy(relationships = listOf(fk("r", null, "t", "t", "p"))) to it })

        // generated columns
        val source = table("t", "t", computed("g", "b * 2"), int("b"))
        put("a generated column before its source", model(source) to model(source.copy(columns = listOf(computed("g", "b * 2"), int("b").copy(type = bigint)))))
        put("a generated column goes with its source", model(table("t", "t", int("b"), int("a"), computed("g", "b * 2"))) to model(table("t", "t", int("a"))))
        put("a new generated column over a new one", model(table("t", "t", plain)) to model(table("t", "t", plain, computed("g", "b * 2"), int("b"))))
        put("a generated column over a renamed one", model(source) to model(source.copy(columns = listOf(computed("g", "c * 2"), int("b", "c")))))
        put("a generated column becomes ordinary", model(table("t", "t", int("b"), computed("g", "b * 2").copy(comment = "twice"))) to model(table("t", "t", int("b").copy(type = bigint), int("g").copy(comment = "twice"))))

        // identity, NOT NULL and defaults
        put("identity comes", model(table("t", "t", plain.copy(comment = "c"), int("n"))) to model(table("t", "t", key.copy(comment = "c"), int("n"))))
        put("identity comes with another type", model(table("t", "t", plain.copy(comment = "c"), int("n"))) to model(table("t", "t", key.copy(comment = "c", type = bigint), int("n"))))
        put("a key goes", model(table("t", "t", key, int("n"))) to model(table("t", "t", plain.copy(primaryKey = false, notNull = false), int("n"))))
        put("a key gets another column", model(table("t", "t", plain, int("n"))) to model(table("t", "t", plain, int("n").copy(primaryKey = true))))
        put("a default changes its type", model(table("t", "t", int("n").copy(default = ColumnDefault.Expression("5")))) to model(table("t", "t", text("n").copy(default = ColumnDefault.Literal("x")))))
        put("a required column with a default", model(table("t", "t", int("n"))) to model(table("t", "t", int("n").copy(notNull = true, default = ColumnDefault.Expression("5")), Column("d", "d", "timestamp".takeIf { database != Database.SQLSERVER } ?: "datetime2", notNull = true, default = ColumnDefault.Expression(currentTimestamp)))))

        // identity goes, together with a type in doubt
        put("identity becomes an ordinary text", model(table("t", "t", key.copy(primaryKey = false), int("n"))) to model(table("t", "t", text("id"), int("n"))))
        put("a new key without NOT NULL", model(table("t", "t", int("n"))) to model(table("t", "t", int("n"), plain.copy(notNull = false))))

        // what is only told apart by its columns, or by how its name is written
        fun two(vararg keys: List<String>) = model(table("t", "t", int("a").copy(notNull = true), int("b").copy(notNull = true)).copy(uniqueConstraints = keys.mapIndexed { i, k -> UniqueConstraint("u$i", null, k) }))
        put("keys over the same columns in another order", two(listOf("a", "b"), listOf("b", "a")) to two())
        for ((first, second) in listOf(listOf("a", "b") to listOf("a"), listOf("a") to listOf("a", "b"))) put("a key begins like another one: $first", two(first, second) to two(first))
        for (long in listOf(true, false)) {
            fun begins(vararg to: List<String>) = model(table("p", "p", int("a").copy(notNull = true, unique = true), int("b").copy(notNull = true)).copy(uniqueConstraints = listOf(UniqueConstraint("u", null, listOf("a", "b")))), table("t", "t", int("x"), int("y")))
                .copy(relationships = to.map { c -> Relationship("r${c.size}", null, "p", "t", c.zip(listOf("a", "b")).map { (child, parent) -> ColumnPair(child, parent) }) })
            put("a foreign key begins like another one: $long", begins(listOf("x"), listOf("x", "y")) to begins(if (long) listOf("x", "y") else listOf("x")))
        }
        fun primary(vararg columns: String, unique: String?) = model(table("t", "t", *listOf("a", "b").map { c -> int(c).copy(notNull = true, primaryKey = c in columns) }.toTypedArray()).copy(uniqueConstraints = listOf(UniqueConstraint("u", unique, listOf("a")))))
        for (name in listOf("u", null)) put("a key grows beside UNIQUE over its column: $name", primary("a", unique = name) to primary("a", "b", unique = name))
        put("an index and a key as free text", model(table("t", "t", int("n")).copy(indexes = listOf(index("i", "ix", "n", unique = true)), rawConstraints = listOf("CONSTRAINT uq UNIQUE (n)"))) to model(table("t", "t", int("n")).copy(rawConstraints = listOf("CONSTRAINT uq UNIQUE (n)"))))
        fun twice(vararg to: String) = model(table("p", "p", plain, int("alt").copy(notNull = true, unique = true)), table("t", "t", plain, int("p"))).copy(relationships = to.map { fk("r_$it", null, "p", "t", "p", it) })
        put("two foreign keys from the same column", twice("id", "alt") to twice("id"))
        put("two foreign keys from the same column, the other one", twice("id", "alt") to twice("alt"))
        fun written(vararg constraints: String, column: String = "") = model(table("t", "t", int("n", raw = column)).copy(rawConstraints = constraints.toList()))
        put("names as free text", written("CONSTRAINT \"my_u\" UNIQUE (n)", "CONSTRAINT Ck CHECK (n > 1)", column = "CONSTRAINT \"my_c\" CHECK (n > 2)") to written())
        fun shared(index: Boolean, unique: Boolean) = model(table("t", "t", int("n")).copy(indexes = if (index) listOf(index("i", "ix", "n", unique = true)) else emptyList(), uniqueConstraints = if (unique) listOf(UniqueConstraint("u", "uq", listOf("n"))) else emptyList()))
        put("an index and a key over the same column", shared(index = true, unique = true) to shared(index = false, unique = true))

        // options
        fun optional(name: String, o: DdlOptions) = child(int, name).let { d -> d.copy(exportOptions = o, tables = d.tables.map { t -> t.copy(comment = "c", indexes = t.indexes.map { it.copy(comment = "i") }) }) }
        put("options switched on", optional("p_id", DdlOptions(foreignKeys = false, indexes = false, comments = false)) to optional("q_id", DdlOptions()))

        // quotes
        put("names with quotes", model(table("t", "It's \"T\"", int("a", "a \"b\"")).copy(uniqueConstraints = listOf(UniqueConstraint("u", null, listOf("a"))), comment = "it's")) to model(table("t", "It's \"T\"", int("a", "a \"b\""), int("order", "order")).copy(comment = "that's")))

        if (schemas) {
            fun Table.at(schema: String) = copy(schema = schema)
            fun rich(id: String, name: String) = table(id, name, key.copy(comment = "c"), int("n")).copy(uniqueConstraints = unique(null), checkConstraints = listOf(check("n > 0")), indexes = listOf(index("i", "ix_$id", "n", "id")))
            fun named(id: String, name: String, schema: String?, key: String) = table(id, name, plain, int("n")).copy(schema = schema, primaryKeyName = "pk_$key", uniqueConstraints = unique("uq_$key"), checkConstraints = listOf(check("n > 0", "ck_$key")), indexes = listOf(index("i", "ix_$key", "n", "id")))
            put("named keys of two tables that change schemas", model(named("a", "t", "s1", "t"), named("b", "t", "s2", "t")) to model(named("a", "t", "s2", "t"), named("b", "t", "s1", "t")))
            put("names that stay in the old schema", model(named("a", "t", "s1", "t")) to model(named("a", "t", "s2", "t"), named("b", "t", "s1", "t")))
            put("names that go over to a table in the old schema", model(named("a", "a", "s1", "a"), named("b", "b", "s1", "b")) to model(named("a", "a", "s2", "a"), named("b", "b", "s1", "a")))
            fun written(id: String, schema: String) = table(id, "t", plain, int("n")).copy(schema = schema, rawConstraints = listOf("CONSTRAINT \"my_u\" UNIQUE (n)"))
            put("a name as free text that stays in the old schema", model(written("a", "s1")) to model(written("a", "s2"), written("b", "s1")))
            fun refers(schema: String) = table("c", "c", int("p")).copy(schema = "s3", rawConstraints = listOf("CONSTRAINT f FOREIGN KEY (p) REFERENCES $schema.a (id)"))
            put("a foreign key as free text to a table that changes schemas", model(named("a", "a", "s1", "a"), refers("s1")) to model(named("a", "a", "s2", "a"), named("b", "b", "s1", "a"), refers("s2")))
            val inSchemas = { a: Pair<String, String>, b: Pair<String, String> -> model(full("a", a.second).at(a.first), full("b", b.second).at(b.first)) }
            put("two tables change schemas and names", inSchemas("s1" to "x", "s2" to "y") to inSchemas("s2" to "y", "s1" to "x"))
            put("a table takes the name of another one that changes its schema", inSchemas("s1" to "x", "s2" to "x_neu") to inSchemas("s1" to "x_neu", "s1" to "x"))
            put("a schema of its own", model(rich("a", "a").at("s1"), table("c", "c", int("p"))).copy(relationships = listOf(fk("r", null, "a", "c", "p"))) to model(rich("a", "a").at("s2"), table("c", "c", int("p"))).copy(relationships = listOf(fk("r", null, "a", "c", "p"))))
            put("another schema and another name", model(rich("a", "a").at("s1"), table("z", "b", plain).at("s1")) to model(rich("a", "b").at("s2").let { it.copy(columns = it.columns + int("new")) }, table("z", "b", plain).at("s1")))
            put("two tables change schemas", model(full("a", "t").at("s1"), full("b", "t").at("s2")) to model(full("a", "t").at("s2"), full("b", "t").at("s1")))
            put("a table of the same name in the old schema", model(full("a", "t").at("s1"), view("v", "SELECT id FROM s1.t")) to model(full("a", "t").at("s2"), full("b", "t").at("s1"), view("v", "SELECT id FROM s1.t")))
        }
    }

    private fun pair(a: Diagram, b: Diagram) = a to b

    /** Before and after with rows, as a script and what is in the database afterwards: values survive, numbers go on behind the largest. */
    val rows: List<Rows> = run {
        fun t(vararg columns: Column) = model(table("t", "t", *columns))
        listOf(
            Rows("renamed and wider", t(plain, int("x"), text("s")) to t(plain, int("x", "y").copy(type = bigint), text("s", "u", 80), int("n")), listOf("INSERT INTO t (id, x, s) VALUES (1, 7, 'a')"), "SELECT id, y, u, n FROM t", listOf("1|7|a|null")),
            Rows("two columns change names", t(plain, int("x"), int("y")) to t(plain, int("x", "y"), int("y", "x")), listOf("INSERT INTO t (id, x, y) VALUES (1, 7, 8)"), "SELECT id, x, y FROM t", listOf("1|8|7")),
            Rows("generated", t(plain, int("x"), computed("g", "x * 2")) to t(plain, int("x", "z"), computed("g", "z * 3")), listOf("INSERT INTO t (id, x) VALUES (1, 7)"), "SELECT id, z, g FROM t", listOf("1|7|21")),
            Rows("wider numbers", t(plain, int("n")) to t(plain, int("n").copy(type = bigint)), listOf("INSERT INTO t (id, n) VALUES (1, 2147483647)"), "SELECT id, n FROM t", listOf("1|2147483647")),
            Rows("a default for a new column", t(plain) to t(plain, int("n").copy(notNull = true, default = ColumnDefault.Expression("5"))), listOf("INSERT INTO t (id) VALUES (0)"), "SELECT id, n FROM t", listOf("0|5")),
        ).filter { generated != null || it.name != "generated" }
    }

    class Rows(val name: String, val models: Pair<Diagram, Diagram>, val insert: List<String>, val select: String, val expected: List<String>)

    /** What own SQL created is not taken for something the database has named itself. */
    val ownCheck: Pair<Diagram, Diagram> = model(table("t", "t", int("n"))).copy(sqlBlocks = listOf(SqlBlock("s", "own", SqlPosition.AT_END, "ALTER TABLE t ADD CONSTRAINT own CHECK (n > 5);"))).let { d ->
        d.copy(tables = d.tables.map { it.copy(checkConstraints = listOf(check("n > 1"))) }) to d
    }

    /** [model] after a few random edits, such as somebody would make in the app; the result may be invalid. */
    fun mutate(model: Diagram, random: Random, prefix: Int = 0): Diagram {
        var d = model
        fun table(edit: (Table) -> Table) {
            val t = d.tables.filter { !it.isView && it.columns.isNotEmpty() }.randomOrNull(random) ?: return
            d = d.copy(tables = d.tables.map { if (it.id == t.id) edit(t) else it })
        }
        fun column(edit: (Column) -> Column) = table { t -> t.columns.random(random).let { c -> t.copy(columns = t.columns.map { if (it === c) edit(it) else it }) } }
        fun Column.isPlain() = default == null && identity == null && rawConstraint.isBlank()
        repeat(random.nextInt(1, 7)) { step ->
            // another one for each round of changes to the same model
            val n = prefix * 10 + step + 1
            when (random.nextInt(24)) {
                0 -> table { it.copy(name = "${it.name}_neu") }
                1 -> column { it.copy(name = "${it.name}_neu") }
                2 -> column { it.copy(type = "$varchar(4000)", default = null, identity = null) }
                3 -> column { if (it.isPlain()) it.copy(type = if (it.type == int) bigint else "$varchar(300)") else it }
                4 -> column { if (it.identity != null) it.copy(identity = null) else if (it.isPlain() && it.primaryKey) it.copy(type = bigint, identity = identity) else it }
                5 -> column { it.copy(notNull = !it.notNull) }
                6 -> column { it.copy(unique = !it.unique, uniqueName = null) }
                7 -> column { it.copy(comment = if (it.comment.isBlank()) "It's new" else "") }
                8 -> column { if (it.isPlain()) it.copy(type = int, default = ColumnDefault.Expression("$n")) else it.copy(default = null) }
                9 -> table { it.copy(columns = it.columns + Column("new$n", "zusatz_$n", "$varchar(30)", notNull = random.nextBoolean(), unique = random.nextBoolean(), comment = "added")) }
                10 -> table { it.copy(primaryKeyName = if (it.primaryKeyName == null) "${it.name}_schluessel" else null) }
                11 -> table { t -> t.copy(checkConstraints = t.checkConstraints + CheckConstraint("check$n", null, "${q(t.columns.random(random).name)} IS NOT NULL")) }
                12 -> table { it.copy(indexes = it.indexes.drop(1) + Index("index$n", "${it.name}_index_$n", columns = listOf(IndexColumn(it.columns.random(random).id, descending = true)))) }
                13 -> d.relationships.randomOrNull(random)?.let { d = DiagramEdits.deleteRelationship(d, it.id) }
                14 -> d.relationships.randomOrNull(random)?.let { r -> d = d.copy(relationships = d.relationships.map { if (it === r) it.copy(name = if (it.name == null) "fk_neu_$n" else null, onDelete = ReferentialAction.CASCADE) else it }) }
                15 -> d.tables.randomOrNull(random)?.let { d = DiagramEdits.delete(d, setOf(it.id)) }
                16 -> d.tables.filter { !it.isView && it.columns.isNotEmpty() }.randomOrNull(random)?.let { t -> d = DiagramEdits.deleteColumns(d, t.id, setOf(t.columns.random(random).id)) }
                17 -> if (schemas) table { it.copy(schema = "anderswo") }
                18 -> column { it.copy(primaryKey = !it.primaryKey) }
                19 -> d = d.copy(tables = d.tables + Table("table$n", "tabelle_$n", where, columns = listOf(key, text("text", "inhalt")), comment = "added"))
                20 -> d.tables.filter { !it.isView }.shuffled(random).take(2).takeIf { it.size == 2 }?.let { (a, b) ->
                    d = d.copy(tables = d.tables.map { if (it === a) it.copy(name = b.name, schema = b.schema) else if (it === b) it.copy(name = a.name, schema = a.schema) else it })
                }
                21 -> table { t ->
                    val (a, b) = t.columns.shuffled(random).let { it.first() to it.last() }
                    t.copy(columns = t.columns.map { if (it === a) it.copy(name = b.name) else if (it === b) it.copy(name = a.name) else it })
                }
                22 -> table { t -> val c = t.columns.random(random); t.copy(columns = t.columns.map { if (it === c) it.copy(name = "${it.name}_alt") else it } + Column("taken$n", c.name, c.type)) }
                23 -> table { t ->
                    val source = t.columns.firstOrNull { it.type in setOf(int, bigint, "int") && it.rawConstraint.isBlank() }
                    if (source == null) t else t.copy(columns = listOf(Column("gen$n", "berechnet_$n", bigint, rawConstraint = generated?.invoke("${q(source.name)} * 2").orEmpty())) + t.columns)
                }
            }
        }
        return d
    }
}

/** One connection of a test: creates the old schema, runs the migration and compares with the new schema created from scratch. */
class MigrationCheck(
    /** Creates a schema in an empty database; an [SQLException] means that the model itself is not valid. */
    private val create: (Diagram) -> Unit,
    private val run: (String) -> Unit,
    /** What the database says about its tables, a line for each fact (`column|schema|table|number|…`); names it gave itself masked. */
    private val catalog: (Diagram) -> List<String>,
    private val generate: (Diagram, Diagram) -> String,
    /** What stands in the script as a comment, but is SQL. */
    private val statement: Regex = Regex("^-- (ALTER|DROP|UPDATE|INSERT|EXEC|COMMENT|CREATE) "),
) {
    /** `false` if one of the two models is itself not valid, which [mayBeInvalid] after a random change. */
    fun check(before: Diagram, after: Diagram, mayBeInvalid: Boolean = false): Boolean {
        val created = try {
            create(after)
            catalog(after).also { create(before) }
        } catch (e: SQLException) {
            if (mayBeInvalid) return false
            throw e
        }
        val script = generate(before, after)
        // as generated it has to run too, unless it says itself that a commented statement is needed: for a name, or for a type
        val activated = activated(script)
        if (activated != script && "wird neu vergeben" !in script && "Spätere Anweisungen können den neuen Typ voraussetzen" !in script) {
            run(script, script)
            create(before)
        }
        run(activated, script)
        // columns that stay where they are: the script says so
        val sameOrder = "in anderer Reihenfolge" !in script
        fun List<String>.inOrder() = if (sameOrder) this else map { it.replace(COLUMN_NUMBER, "$1") }.sorted()
        val (expected, actual) = created.inOrder() to catalog(after).inOrder()
        if (expected != actual) fail("missing:\n${(expected - actual.toSet()).joinToString("\n")}\ntoo many:\n${(actual - expected.toSet()).joinToString("\n")}\nscript:\n$script")
        assertEquals("/* Für die Datenbank ändert sich nichts. */\n", generate(after, after))
        return true
    }

    private fun run(sql: String, script: String) = try {
        run(sql)
    } catch (e: SQLException) {
        fail("${e.message?.lines()?.joinToString(" ")?.take(500)}\nscript:\n$script")
    }

    fun rows(sample: MigrationSamples.Rows, select: (String) -> List<String>) {
        create(sample.models.first)
        sample.insert.forEach(run)
        run(generate(sample.models.first, sample.models.second))
        assertEquals(sample.expected, select(sample.select), sample.name)
    }

    /** Both directions of every pair; all failures at once. [refused]: pairs with a model the database does not take. */
    fun pairs(samples: MigrationSamples, refused: Set<String> = emptySet()) {
        val failures = samples.pairs.flatMap { (name, pair) ->
            listOf(pair, pair.second to pair.first).mapIndexedNotNull { i, (from, to) ->
                // without foreign keys in the export the ones that are there stay
                if (from.exportOptions.foreignKeys && !to.exportOptions.foreignKeys) return@mapIndexedNotNull null
                try { if (check(from, to, mayBeInvalid = name in refused) == name in refused) fail("the database takes it"); null } catch (e: Throwable) { "$name, ${if (i == 0) "there" else "back"}: ${e.message ?: e.stackTraceToString()}" }
            }
        }
        if (failures.isNotEmpty()) fail("${failures.size} failed\n" + failures.joinToString("\n\n"))
    }

    /** Random changes of [model]: how many could be checked, and what failed. */
    fun random(samples: MigrationSamples, label: String, model: Diagram, seed: Int): Pair<Int, List<String>> {
        val (old, changed) = MigrationCases.onlyChanged(model, samples.mutate(model, Random(seed)))
        val results = listOf(old to changed, changed to old).mapIndexed { i, (from, to) ->
            try { check(from, to, mayBeInvalid = true) to null } catch (e: Throwable) { false to "$label, seed $seed, ${if (i == 0) "there" else "back"}: ${e.message ?: e.stackTraceToString()}" }
        }
        return results.count { it.first } to results.mapNotNull { it.second }
    }

    /** Three migrations in a row that lead back to [model], as a database goes through many; `null` if one of the versions is not valid. */
    fun chain(samples: MigrationSamples, model: Diagram, seed: Int): Boolean? {
        val second = samples.mutate(model, Random(seed), 1)
        val third = samples.mutate(second, Random(seed + 1000), 2)
        val versions = listOf(model, second, third, model)
        try {
            create(third)
            create(second)
            create(model)
        } catch (_: SQLException) {
            return null
        }
        val expected = catalog(model)
        val scripts = versions.zipWithNext { a, b -> generate(a, b) }
        scripts.forEachIndexed { i, script -> run(activated(script), scripts.take(i + 1).joinToString("\n")) }
        fun List<String>.anyOrder() = map { it.replace(COLUMN_NUMBER, "$1") }.sorted()
        val actual = catalog(model).anyOrder()
        if (expected.anyOrder() != actual) fail("missing:\n${(expected.anyOrder() - actual.toSet()).joinToString("\n")}\ntoo many:\n${(actual - expected.anyOrder().toSet()).joinToString("\n")}\nscripts:\n${scripts.joinToString("\n")}")
        return true
    }

    private fun activated(script: String): String {
        // a string may go on in the next line
        var open = false
        return script.split("\n").joinToString("\n") { line ->
            if (!open && !statement.containsMatchIn(line)) return@joinToString line
            line.removePrefix("-- ").also { open = '\'' in ((if (open) "'" else "") + it).replace(QUOTED, "") }
        }
    }

    companion object {
        /** Strings and quoted names that end in the same line. */
        private val QUOTED = Regex("'(?:[^']|'')*'|\"(?:[^\"]|\"\")*\"")

        /** The place of a column in its table, in a line of the catalog. */
        private val COLUMN_NUMBER = Regex("^(column\\|[^|]*\\|[^|]*\\|)[0-9]+")

        /** Changes per model; more for a search by hand with the environment variable. */
        val SEEDS = System.getenv("ERMASTER2_MIGRATION_SEEDS")?.toInt() ?: 6
    }
}
