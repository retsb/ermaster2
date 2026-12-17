package org.ermaster2.mysql

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The MySQL rules of the model check and the type system, without a database (MysqlDatabaseTest checks them against MySQL). */
class MysqlModelCheckTest {

    private val types = DialectConfig.of(Database.MYSQL).typeSystem

    private fun table(name: String, vararg columns: Column, indexes: List<Index> = emptyList(), unique: List<UniqueConstraint> = emptyList()) =
        Table("t_$name", name, Bounds(0, 0), columns = columns.toList(), indexes = indexes, uniqueConstraints = unique)

    private fun messages(vararg tables: Table, relationships: List<Relationship> = emptyList()) =
        ModelCheck.check(Diagram(tables = tables.toList(), relationships = relationships, database = Database.MYSQL)).map { "${it.severity} ${it.message}" }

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
}
