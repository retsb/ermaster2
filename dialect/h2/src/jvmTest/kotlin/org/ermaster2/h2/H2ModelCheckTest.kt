package org.ermaster2.h2

import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.model.Bounds
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The H2 rules of the model check and the type system, without a database ([H2DatabaseTest] checks them against H2). */
class H2ModelCheckTest {

    private val types = H2Dialect.config.typeSystem

    private fun table(name: String, schema: String? = null, vararg columns: Column, indexes: List<Index> = emptyList(), checks: List<CheckConstraint> = emptyList(),
        unique: List<UniqueConstraint> = emptyList()) =
        Table("t_${schema.orEmpty()}$name", name, Bounds(0, 0), schema = schema, columns = columns.toList(), indexes = indexes, checkConstraints = checks, uniqueConstraints = unique)

    private fun messages(vararg tables: Table, relationships: List<Relationship> = emptyList()) =
        ModelCheck.check(Diagram(tables = tables.toList(), relationships = relationships, database = Database.H2)).map { "${it.severity} ${it.message}" }

    @Test
    fun `types with arrays, interval fields, time zones and words in the modifier`() {
        listOf("integer array", "varchar(5) array", "integer array[3]", "interval day to second", "interval year", "time(3) with time zone",
            "timestamp with time zone", "geometry(point, 4326)", "geometry", "enum('a', 'b')", "varchar_ignorecase(20)", "character varying(20)", "clob")
            .forEach { assertIs<TypeCheck.Known>(types.classify(it), it) }
        listOf("integer(5)", "uuid(3)", "boolean(1)", "enum").forEach { assertEquals(TypeCheck.Invalid, types.classify(it), it) }
        assertEquals(TypeCheck.Unknown, types.classify("interval"), "H2 needs an interval field")
        assertEquals(true, types.notInKeys("clob"))
        assertEquals(false, types.notInKeys("json"))
        assertEquals(true, types.identityAllowed("tinyint"))
        assertEquals(false, types.identityAllowed("integer array"))
        assertEquals(true, types.compatible("varchar_ignorecase(10)", "varchar(10)"))
    }

    @Test
    fun `all constraints of a schema share their names`() {
        val p = table("p", "shop", Column("p1", "id", "bigint", primaryKey = true))
        val a = table("a", "shop", Column("a1", "p_id", "bigint"), checks = listOf(CheckConstraint("ka", "same", "p_id > 0")))
        val b = table("b", "shop", Column("b1", "p_id", "bigint"), unique = listOf(UniqueConstraint("ub", "same", listOf("b1"))))
        val other = table("b", "archive", Column("o1", "p_id", "bigint"), unique = listOf(UniqueConstraint("uo", "same", listOf("o1"))))
        assertEquals(
            listOf(
                "ERROR Check-Constraint same (a): Name schon vergeben (Unique-Constraint same (b)); in H2 teilen sich alle Constraints eines Schemas die Namen",
                "ERROR Unique-Constraint same (b): Name schon vergeben (Check-Constraint same (a)); in H2 teilen sich alle Constraints eines Schemas die Namen",
            ),
            messages(p, a, b, other),
        )
        val fks = listOf(Relationship("r1", "fk_p", "t_shopp", "t_shopa", listOf(ColumnPair("a1", "p1"))), Relationship("r2", "fk_p", "t_shopp", "t_shopb", listOf(ColumnPair("b1", "p1"))))
        assertEquals(2, messages(p, a.copy(checkConstraints = emptyList()), b.copy(uniqueConstraints = emptyList()), relationships = fks).count { "fk_p" in it })
    }

    @Test
    fun `index names are unique among the indexes of a schema, apart from tables`() {
        val a = table("a", "shop", Column("a1", "x", "integer"), indexes = listOf(Index("i1", "b", columns = listOf(IndexColumn("a1")))))
        val b = table("b", "shop", Column("b1", "x", "integer"), indexes = listOf(Index("i2", "by_x", columns = listOf(IndexColumn("b1")))))
        val c = table("c", "archive", Column("c1", "x", "integer"), indexes = listOf(Index("i3", "by_x", columns = listOf(IndexColumn("c1")))))
        assertEquals(emptyList(), messages(a, b, c), "an index may be named like a table; another schema has its own names")
        val twice = a.copy(indexes = a.indexes + Index("i4", "by_x", columns = listOf(IndexColumn("a1"))))
        assertEquals(
            listOf(
                "ERROR Index by_x (a): Name schon vergeben (die Indizes eines Schemas teilen sich die Namen)",
                "ERROR Index by_x (b): Name schon vergeben (die Indizes eines Schemas teilen sich die Namen)",
            ),
            messages(twice, b, c),
        )
    }

    @Test
    fun `a parent without a schema is looked for in public`() {
        val customer = table("customer", null, Column("c1", "id", "bigint", primaryKey = true))
        val invoice = table("invoice", "sales", Column("i1", "customer_id", "bigint"))
        val d = Diagram(listOf(customer, invoice), listOf(Relationship("r1", null, customer.id, invoice.id, listOf(ColumnPair("i1", "c1")))), database = Database.H2)
        fun found(d: Diagram) = ModelCheck.check(d).filter { "hat kein Schema" in it.message }.map { it.elementId to it.isError }
        assertEquals(listOf("r1" to false), found(d))
        assertEquals(emptyList(), found(d.copy(defaultSchema = "shop")))
        assertEquals(emptyList(), found(d.copy(tables = listOf(customer, invoice.copy(schema = null)))))
        assertEquals(emptyList(), found(d.copy(database = Database.POSTGRESQL)), "PostgreSQL follows the search path")
    }
}
