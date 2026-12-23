package org.ermaster2.mysql

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.TypeCheck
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The MySQL and MariaDB rules of the model check and the type system, without a database (the database tests check them against the servers). */
class MysqlModelCheckTest {

    private val types = DialectConfig.of(Database.MYSQL).typeSystem

    private fun table(name: String, vararg columns: Column, indexes: List<Index> = emptyList(), unique: List<UniqueConstraint> = emptyList()) =
        Table("t_$name", name, Bounds(0, 0), columns = columns.toList(), indexes = indexes, uniqueConstraints = unique)

    private fun messages(vararg tables: Table, relationships: List<Relationship> = emptyList(), database: Database = Database.MYSQL) =
        ModelCheck.check(Diagram(tables = tables.toList(), relationships = relationships, database = database)).map { "${it.severity} ${it.message}" }

    @Test
    fun `types with suffixes, string values and lengths`() {
        listOf("int unsigned", "bigint(20) unsigned zerofill", "decimal(10,2) unsigned", "varchar(10) character set ascii collate ascii_bin",
            "enum('a', 'b,c', 'it''s')", "set('x')", "tinyint(1)", "double precision", "year").forEach { assertIs<TypeCheck.Known>(types.classify(it), it) }
        assertEquals(TypeCheck.Known("int"), types.classify("INTEGER UNSIGNED"))
        listOf("text unsigned", "int character set ascii", "enum(1, 2)", "enum", "date(3)", "json(10)", "point(4326)").forEach {
            assertEquals(TypeCheck.Invalid, types.classify(it), it)
        }
        assertEquals(TypeCheck.Unknown, types.classify("uuid"))
        assertEquals(true, types.missingLength("varchar"))
        assertEquals(false, types.missingLength("varchar(20)"))
        assertEquals(true, types.notInKeys("mediumtext"))
        assertEquals(false, types.compatible("int unsigned", "int"))
        assertEquals(true, types.compatible("bigint unsigned", "bigint(20) unsigned"))
        assertEquals(true, types.compatible("char(10)", "varchar(20)"))
        assertEquals(false, types.compatible("int", "bigint"))
    }

    @Test
    fun `MySQL has no own types, varchar needs a length, long names are refused`() {
        val long = "x".repeat(65)
        assertEquals(
            listOf(
                "ERROR Spalte t.a: unbekannter Typ „uuid“ (MySQL hat keine eigenen Typen)",
                "ERROR Spalte t.b: varchar braucht eine Länge, z. B. varchar(255)",
                "ERROR Spalte t.$long: Name länger als 64 Zeichen, MySQL lehnt ihn ab",
            ),
            messages(table("t", Column("a", "a", "uuid"), Column("b", "b", "varchar"), Column("c", long, "int"))),
        )
    }

    @Test
    fun `TEXT, BLOB and JSON stay out of keys and plain indexes, full-text indexes take them`() {
        val doc = table(
            "doc", Column("d1", "id", "text", primaryKey = true), Column("d2", "body", "mediumtext"), Column("d3", "data", "json"), Column("d4", "tag", "varchar(20)"),
            indexes = listOf(
                Index("i1", "doc_body", method = "fulltext", columns = listOf(IndexColumn("d2"))),
                Index("i2", "doc_data", columns = listOf(IndexColumn(null, expression = "cast(data->>'$.x' as char(20))"))),
                Index("i3", "doc_tag", columns = listOf(IndexColumn("d4"), IndexColumn("d3"))),
            ),
        )
        assertEquals(
            listOf(
                "ERROR Spalte doc.id: Typ text geht in MySQL nicht in Schlüssel, Unique-Constraints, Indizes und Fremdschlüssel (varchar verwenden oder einen Index über einen Ausdruck)",
                "ERROR Spalte doc.data: Typ json geht in MySQL nicht in Schlüssel, Unique-Constraints, Indizes und Fremdschlüssel (varchar verwenden oder einen Index über einen Ausdruck)",
            ),
            messages(doc),
        )
    }

    @Test
    fun `AUTO_INCREMENT once per table, on the first column of a key, without default`() {
        fun id(name: String, pk: Boolean = false, default: ColumnDefault? = null) =
            Column(name, name, "bigint", primaryKey = pk, identity = Identity.AUTOINCREMENT, default = default)
        assertEquals(emptyList(), messages(table("a", id("id", pk = true))))
        // second column of the primary key, but first of an index: allowed
        assertEquals(emptyList(), messages(table("b", Column("k", "k", "int", primaryKey = true), id("n", pk = true), indexes = listOf(Index("i", "b_n", columns = listOf(IndexColumn("n")))))))
        assertEquals(
            listOf("ERROR Spalte c.k: AUTO_INCREMENT nur bei der ersten Spalte des Primärschlüssels, eines Unique-Constraints oder eines Index"),
            messages(table("c", Column("x", "x", "int", primaryKey = true), id("k"))),
        )
        assertEquals(
            listOf("ERROR Spalte e.n: AUTO_INCREMENT und Default schließen sich aus"),
            messages(table("e", id("n", default = ColumnDefault.Expression("1")).copy(unique = true))),
        )
        assertEquals(
            listOf("ERROR Spalte d.a: AUTO_INCREMENT nur bei einer Spalte je Tabelle", "ERROR Spalte d.b: AUTO_INCREMENT nur bei einer Spalte je Tabelle"),
            messages(table("d", id("a", pk = true), id("b").copy(unique = true))),
        )
    }

    @Test
    fun `index names are unique per table, not per database`() {
        val a = table("a", Column("a1", "x", "int"), indexes = listOf(Index("i1", "by_x", columns = listOf(IndexColumn("a1"))), Index("i2", "a", columns = listOf(IndexColumn("a1")))))
        val b = table("b", Column("b1", "x", "int"), indexes = listOf(Index("i3", "by_x", columns = listOf(IndexColumn("b1")))))
        assertEquals(emptyList(), messages(a, b))
        val twice = b.copy(indexes = b.indexes + Index("i4", "BY_X", columns = listOf(IndexColumn("b1"))), uniqueConstraints = listOf(UniqueConstraint("u", "PRIMARY", listOf("b1"))))
        assertEquals(
            listOf(
                "ERROR Index by_x (b): Name schon vergeben (Indizes und Unique-Constraints einer Tabelle teilen sich die Namen)",
                "ERROR Index BY_X (b): Name schon vergeben (Indizes und Unique-Constraints einer Tabelle teilen sich die Namen)",
            ),
            messages(twice),
        )
    }

    @Test
    fun `foreign key columns must agree on signedness`() {
        val parent = table("p", Column("p1", "id", "int unsigned", primaryKey = true))
        val child = table("c", Column("c1", "p_id", "int"))
        assertEquals(
            listOf("WARNING Beziehung c → p: c.p_id (int) passt nicht zu p.id (int unsigned)"),
            messages(parent, child, relationships = listOf(Relationship("r", null, "t_p", "t_c", listOf(ColumnPair("c1", "p1"))))),
        )
    }

    @Test
    fun `a foreign key that changes its columns rules out CHECK constraints on them`() {
        val parent = table("p", Column("p1", "id", "int", primaryKey = true))
        val child = table("c", Column("c1", "p_id", "int", rawConstraint = "CHECK (`p_id` > 0)"), Column("c2", "q_id", "int"))
            .copy(checkConstraints = listOf(CheckConstraint("k", null, "q_id <> 3")))
        fun fk(column: String, onUpdate: ReferentialAction? = null, onDelete: ReferentialAction? = null) =
            Relationship("r_$column", "fk_$column", "t_p", "t_c", listOf(ColumnPair(column, "p1")), onUpdate = onUpdate, onDelete = onDelete)
        // ON DELETE CASCADE deletes the row, it does not change the column
        assertEquals(emptyList(), messages(parent, child, relationships = listOf(fk("c1", onDelete = ReferentialAction.CASCADE), fk("c2", ReferentialAction.RESTRICT))))
        for (database in listOf(Database.MYSQL, Database.MARIADB)) {
            val name = DialectConfig.of(database).name
            assertEquals(
                listOf(
                    "ERROR Beziehung c → p: c.p_id kommt in einem Check-Constraint vor; das erlaubt $name bei ON UPDATE CASCADE nicht",
                    "ERROR Beziehung c → p: c.q_id kommt in einem Check-Constraint vor; das erlaubt $name bei ON UPDATE SET NULL und ON DELETE SET NULL nicht",
                ),
                messages(parent, child, relationships = listOf(fk("c1", ReferentialAction.CASCADE), fk("c2", ReferentialAction.SET_NULL, ReferentialAction.SET_NULL)), database = database),
            )
        }
    }

    @Test
    fun `MariaDB has uuid and inet6, takes TEXT in unique constraints and indexes, but no index over an expression`() {
        val maria = DialectConfig.of(Database.MARIADB).typeSystem
        listOf("uuid", "inet4", "inet6", "vector(3)", "int(11)").forEach { assertIs<TypeCheck.Known>(maria.classify(it), it) }
        listOf("uuid(5)", "json(5)").forEach { assertEquals(TypeCheck.Invalid, maria.classify(it), it) }
        assertEquals(true, maria.missingLength("vector"))
        val doc = table(
            "doc", Column("d1", "id", "text", primaryKey = true), Column("d2", "body", "mediumtext", unique = true), Column("d3", "data", "json"),
            indexes = listOf(
                Index("i1", "doc_data", columns = listOf(IndexColumn("d3"))),
                Index("i2", "doc_lower", columns = listOf(IndexColumn(null, expression = "lower(body)"))),
            ),
        )
        assertEquals(
            listOf(
                "ERROR Spalte doc.id: Typ text geht in MariaDB nicht in Primär- und Fremdschlüssel (varchar verwenden)",
                "WARNING Index doc_lower (doc): Ausdrücke im Index gibt es in MariaDB nicht, wird beim Export ignoriert",
            ),
            messages(doc, database = Database.MARIADB),
        )
    }

    @Test
    fun `names of foreign keys and checks follow the servers' rules`() {
        val p = table("p", Column("p1", "id", "int", primaryKey = true))
        fun child(name: String, check: String) = table(name, Column("c_$name", "p_id", "int"), Column("x_$name", "x", "int"))
            .copy(checkConstraints = listOf(CheckConstraint("k_$name", check, "x > 0")))
        val a = child("a", "ck")
        val b = child("b", "ck").copy(indexes = listOf(Index("i_b", "fk", columns = listOf(IndexColumn("x_b")))))
        val fks = listOf(
            Relationship("r_a", "fk", "t_p", "t_a", listOf(ColumnPair("c_a", "p1"))),
            Relationship("r_b", "fk", "t_p", "t_b", listOf(ColumnPair("c_b", "p1"))),
            Relationship("r_c", "x".repeat(65), "t_p", "t_b", listOf(ColumnPair("c_b", "p1"))),
        )
        // MySQL: foreign key and check names apply to the whole database
        assertEquals(
            listOf(
                "ERROR Fremdschlüssel ${"x".repeat(65)} (b): Name länger als 64 Zeichen, MySQL lehnt ihn ab",
                "ERROR Check-Constraint ck (a): Name schon vergeben (Check-Constraint ck (b)); in MySQL gelten die Namen von Check-Constraints in der ganzen Datenbank",
                "ERROR Check-Constraint ck (b): Name schon vergeben (Check-Constraint ck (a)); in MySQL gelten die Namen von Check-Constraints in der ganzen Datenbank",
                "ERROR Fremdschlüssel fk (a): Name schon vergeben (Fremdschlüssel fk (b)); in MySQL gelten die Namen von Fremdschlüsseln in der ganzen Datenbank",
                "ERROR Fremdschlüssel fk (b): Name schon vergeben (Fremdschlüssel fk (a)); in MySQL gelten die Namen von Fremdschlüsseln in der ganzen Datenbank",
                "WARNING Fremdschlüssel fk (b): heißt wie Index fk (b); MySQL legt für einen Fremdschlüssel ohne passenden Index einen Index mit seinem Namen an",
            ).sorted(),
            messages(p, a, b, relationships = fks).filter { "Fremdschlüssel" in it || "Check-Constraint" in it }.sorted(),
        )
        // MariaDB: checks per table, but a check's name differs from the table's unique constraints and foreign keys
        val apart = "in MariaDB unterscheidet sich der Name eines Check-Constraints von den anderen Constraints der Tabelle"
        val shared = child("a", "same").copy(uniqueConstraints = listOf(UniqueConstraint("u", "same", listOf("x_a"))))
        assertEquals(
            listOf(
                "ERROR Unique-Constraint same (a): Name schon vergeben (Check-Constraint same (a)); $apart",
                "ERROR Check-Constraint same (a): Name schon vergeben (Unique-Constraint same (a)); $apart",
            ),
            messages(p, shared, child("b", "same"), database = Database.MARIADB).filter { "Constraint" in it },
        )
        val withFk = child("a", "fk_a")
        assertEquals(
            listOf(
                "ERROR Check-Constraint fk_a (a): Name schon vergeben (Fremdschlüssel fk_a (a)); $apart",
                "ERROR Fremdschlüssel fk_a (a): Name schon vergeben (Check-Constraint fk_a (a)); $apart",
            ),
            messages(p, withFk, relationships = listOf(Relationship("r_a", "fk_a", "t_p", "t_a", listOf(ColumnPair("c_a", "p1")))), database = Database.MARIADB)
                .filter { it.startsWith("ERROR") }.sorted(),
        )
        // a foreign key may share its name with a unique constraint, and an index with a check, as long as the foreign key has an index
        val fine = child("a", "nn").copy(
            uniqueConstraints = listOf(UniqueConstraint("u", "fk_u", listOf("x_a"))),
            indexes = listOf(Index("i", "nn", columns = listOf(IndexColumn("x_a"))), Index("j", "by_p", columns = listOf(IndexColumn("c_a")))),
        )
        assertEquals(
            emptyList(),
            messages(p, fine, relationships = listOf(Relationship("r_a", "fk_u", "t_p", "t_a", listOf(ColumnPair("c_a", "p1")))), database = Database.MARIADB)
                .filter { it.startsWith("ERROR") },
        )
    }

    @Test
    fun `a spatial index needs NOT NULL columns`() {
        val index = listOf(Index("i", "place_location", method = "spatial", columns = listOf(IndexColumn("l"))))
        assertEquals(
            listOf("ERROR Index place_location (place): Methode spatial braucht NOT NULL, Spalte location kann NULL sein"),
            messages(table("place", Column("l", "location", "geometry"), indexes = index)),
        )
        assertEquals(emptyList(), messages(table("place", Column("l", "location", "geometry", notNull = true), indexes = index)))
    }

    @Test
    fun `vector needs MariaDB 11_7`() {
        assertEquals("11.7", DialectConfig.of(Database.MARIADB).typeSystem.minimumVersion("vector(3)"))
        assertEquals(1, messages(table("item", Column("v", "embedding", "vector(3)", notNull = true)), database = Database.MARIADB).count { it.startsWith("WARNING") && "11.7" in it })
    }
}
