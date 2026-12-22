package org.ermaster2.oracle

import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.PortableKind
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

/** The Oracle rules of the model check and the type system, without a database ([OracleDatabaseTest] checks them against Oracle). */
class OracleModelCheckTest {

    private val types = OracleDialect.config.typeSystem

    private fun table(name: String, vararg columns: Column, primaryKeyName: String? = null, indexes: List<Index> = emptyList(), unique: List<UniqueConstraint> = emptyList()) =
        Table("t_$name", name, Bounds(0, 0), schema = "shop", columns = columns.toList(), primaryKeyName = primaryKeyName, indexes = indexes, uniqueConstraints = unique)

    private fun messages(vararg tables: Table, relationships: List<Relationship> = emptyList()) =
        ModelCheck.check(Diagram(tables = tables.toList(), relationships = relationships, database = Database.ORACLE)).map { "${it.severity} ${it.message}" }

    @Test
    fun `types with length units, interval fields, vectors and ranges`() {
        listOf("varchar2(10 char)", "varchar2(10 byte)", "char(3 char)", "interval day(3) to second(2)", "interval year to month", "timestamp(3) with local time zone",
            "number", "number(10,2)", "integer", "vector(3, float32)", "vector(*, *)", "float(126)", "nvarchar2(2000)", "raw(2000)", "long raw")
            .forEach { assertIs<TypeCheck.Known>(types.classify(it), it) }
        listOf("nvarchar2(10 char)", "varchar2(10 bytes)", "varchar2(4001)", "raw(2001)", "timestamp(10)", "float(127)", "clob(5)", "date(3)", "boolean(1)")
            .forEach { assertEquals(TypeCheck.Invalid, types.classify(it), it) }
        assertEquals(true, types.missingLength("varchar2"))
        assertEquals(true, types.missingLength("raw"))
        assertEquals(false, types.missingLength("char"))
        listOf("clob", "blob", "json", "vector(3)", "xmltype").forEach { assertEquals(true, types.notInKeys(it), it) }
        assertEquals(true, types.identityAllowed("number(19)"))
        assertEquals(true, types.identityAllowed("integer"))
        assertEquals(false, types.identityAllowed("varchar2(10)"))
    }

    @Test
    fun `numbers without scale come back as integers for other databases, dates as timestamps`() {
        assertEquals(PortableKind.INT16, types.portable("number(4)")!!.kind)
        assertEquals(PortableKind.INT32, types.portable("number(9,0)")!!.kind)
        assertEquals(PortableKind.INT64, types.portable("number(18)")!!.kind)
        assertEquals(PortableKind.DECIMAL to listOf("19"), types.portable("number(19)")!!.let { it.kind to it.arguments })
        assertEquals(PortableKind.DECIMAL to listOf("10", "2"), types.portable("number(10,2)")!!.let { it.kind to it.arguments })
        assertEquals(PortableKind.DECIMAL to null, types.portable("integer")!!.let { it.kind to it.arguments })
        assertEquals(PortableKind.TIMESTAMP, types.portable("date")!!.kind)
    }

    @Test
    fun `names longer than 128 bytes are refused`() {
        val long = "x".repeat(129)
        assertEquals(listOf("ERROR Tabelle $long: Name länger als 128 Byte, Oracle lehnt ihn ab"), messages(table(long, Column("c1", "id", "number"))))
        assertEquals(emptyList(), messages(table("x".repeat(128), Column("c1", "id", "number"))))
    }

    @Test
    fun `constraints share the names of a schema, keys share them with the indexes`() {
        val a = table("a", Column("a1", "id", "number", primaryKey = true), Column("a2", "x", "number"), primaryKeyName = "a_key",
            indexes = listOf(Index("i1", "a_key", columns = listOf(IndexColumn("a2")))))
        val b = table("b", Column("b1", "id", "number"), unique = listOf(UniqueConstraint("u1", "a_key", listOf("b1"))))
        assertEquals(
            listOf(
                "ERROR Primärschlüssel a_key (a): Name schon vergeben (Unique-Constraint a_key (b)); in Oracle teilen sich alle Constraints eines Schemas die Namen",
                "ERROR Unique-Constraint a_key (b): Name schon vergeben (Primärschlüssel a_key (a)); in Oracle teilen sich alle Constraints eines Schemas die Namen",
                "ERROR Primärschlüssel a_key (a): Name schon vergeben (Index a_key (a), Unique-Constraint a_key (b)); in Oracle heißt der Index eines Primärschlüssels oder Unique-Constraints wie dieser und teilt sich die Namen eines Schemas mit den Indizes",
                "ERROR Unique-Constraint a_key (b): Name schon vergeben (Primärschlüssel a_key (a), Index a_key (a)); in Oracle heißt der Index eines Primärschlüssels oder Unique-Constraints wie dieser und teilt sich die Namen eines Schemas mit den Indizes",
            ).sorted(),
            messages(a, b).sorted(),
        )
        // an index may be named like a table
        assertEquals(emptyList(), messages(table("c", Column("c1", "x", "number"), indexes = listOf(Index("i2", "d", columns = listOf(IndexColumn("c1"))))), table("d", Column("d1", "x", "number"))))
    }

    @Test
    fun `an index or unique constraint over the columns of another one is refused`() {
        val t = table(
            "t", Column("c1", "id", "number", primaryKey = true), Column("c2", "code", "varchar2(5)", unique = true), Column("c3", "name", "varchar2(20)"),
            Column("c4", "id2", "number", unique = true),
            indexes = listOf(
                Index("i1", "t_id", columns = listOf(IndexColumn("c1"))),
                Index("i2", "t_code_name", columns = listOf(IndexColumn("c2"), IndexColumn("c3"))),
                Index("i3", "t_code_name_u", unique = true, columns = listOf(IndexColumn("c2"), IndexColumn("c3"))),
                Index("i4", "t_name_code", columns = listOf(IndexColumn("c3"), IndexColumn("c2"))),
                Index("i5", "t_code_desc", columns = listOf(IndexColumn("c2", descending = true))),
                Index("i6", "t_lower", columns = listOf(IndexColumn(null, expression = "lower(name)"))),
                Index("i7", "t_lower_2", method = "bitmap", columns = listOf(IndexColumn(null, expression = "LOWER(name)"))),
            ),
            unique = listOf(UniqueConstraint("u1", "t_id_u", listOf("c1")), UniqueConstraint("u2", null, listOf("c4"))),
        )
        assertEquals(
            listOf(
                "ERROR Unique-Constraint t_id_u (t): dieselben Spalten wie der Primärschlüssel; Oracle lehnt das ab",
                "ERROR Unique-Constraint (t): dieselben Spalten wie Unique-Constraint von t.id2; Oracle lehnt das ab",
                "ERROR Index t_id (t): dieselben Spalten wie der Primärschlüssel; Oracle lehnt das ab",
                // the unique index stays, the plain one with its columns goes
                "ERROR Index t_code_name (t): dieselben Spalten wie Index t_code_name_u (t); Oracle lehnt das ab",
                "ERROR Index t_lower_2 (t): dieselben Spalten wie Index t_lower (t); Oracle lehnt das ab",
            ),
            messages(t),
        )
    }

    @Test
    fun `one identity per table, without a default`() {
        val t = table(
            "t", Column("c1", "id", "number", primaryKey = true, identity = Identity.BY_DEFAULT),
            Column("c2", "seq", "number", identity = Identity.ALWAYS, default = ColumnDefault.Expression("1")),
        )
        assertEquals(
            listOf(
                "ERROR Spalte t.id: Identity nur bei einer Spalte je Tabelle",
                "ERROR Spalte t.seq: Identity und Default schließen sich aus",
            ),
            messages(t),
        )
    }

    @Test
    fun `the empty string is NULL`() {
        val t = table("t", Column("c1", "a", "varchar2(5)", default = ColumnDefault.Literal("")), Column("c2", "b", "varchar2(5)", notNull = true, default = ColumnDefault.Literal("")))
        assertEquals(
            listOf(
                "WARNING Spalte t.a: Default '' ist in Oracle NULL",
                "ERROR Spalte t.b: Default '' ist in Oracle NULL und verletzt NOT NULL",
            ),
            messages(t),
        )
    }

    @Test
    fun `foreign key columns must have the type of their parent column`() {
        val p = table("p", Column("p1", "id", "number(5)", primaryKey = true))
        val c = table("c", Column("c1", "a", "integer"), Column("c2", "b", "varchar2(5)"))
        val ok = Relationship("r1", null, "t_p", "t_c", listOf(ColumnPair("c1", "p1")))
        val wrong = Relationship("r2", null, "t_p", "t_c", listOf(ColumnPair("c2", "p1")))
        assertEquals(emptyList(), messages(p, c, relationships = listOf(ok)))
        assertEquals(
            listOf("ERROR Beziehung c → p: c.b (varchar2(5)) passt nicht zu p.id (number(5)); Oracle lehnt den Fremdschlüssel ab"),
            messages(p, c, relationships = listOf(wrong)),
        )
    }

    @Test
    fun `timestamp with time zone cannot be in a unique key, an index takes it`() {
        assertEquals("timestamp(3) with local time zone", types.inUniqueKey("timestamp(3) with time zone"))
        assertEquals(null, types.inUniqueKey("timestamp(3)"))
        val starts = Column("s", "starts", "timestamp(3) with time zone", notNull = true)
        assertEquals(
            listOf("ERROR Spalte show.starts: Typ timestamp(3) with time zone geht in Oracle nicht in Primärschlüssel, Unique-Constraints und Fremdschlüssel (timestamp(3) with local time zone verwenden)"),
            messages(table("show", starts, unique = listOf(UniqueConstraint("u", null, listOf("s"))))),
        )
        assertEquals(emptyList(), messages(table("show", starts, indexes = listOf(Index("i", "show_starts", columns = listOf(IndexColumn("s")))))))
    }
}
