package org.ermaster2.postgres

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PostgresTypesTest {

    private val types = DialectConfig.of(Database.POSTGRESQL).typeSystem

    private val d = Diagram(
        tables = listOf(
            Table(
                "t1", "customer", Bounds(0, 0),
                columns = listOf(Column("c1", "name", "varchar(128)"), Column("c2", "mail", "varchar(128)"), Column("c3", "code", "varchar(8)")),
            ),
        ),
    )

    @Test
    fun `types are sorted by name, used ones among them, and the likeliest is one used or common`() {
        assertEquals(listOf("varbit", "varchar", "varchar(128)", "varchar(8)"), types.suggest("var", d))
        assertEquals("varchar(128)", types.likeliest("var", d))
        assertEquals(listOf("int4multirange", "int4range", "int8multirange", "int8range", "integer", "interval", "bigint", "point", "smallint"), types.suggest("int", d))
        assertEquals("integer", types.likeliest("int", d))
        assertEquals(null, types.likeliest("nothing like it", d))
    }

    @Test
    fun `matches inside the name follow, the input itself is left out and blank input gives all`() {
        assertEquals(listOf("timestamptz", "timetz", "tstzmultirange", "tstzrange"), types.suggest("tz", d))
        assertTrue("text" !in types.suggest("TEXT", d))
        val all = types.suggest(" ", d)
        assertEquals(all.sortedBy { it.lowercase() }, all)
        assertTrue("varchar(128)" in all, all.toString())
        assertTrue(all.containsAll(DialectConfig.of(Database.POSTGRESQL).types.builtIn), all.toString())
    }
}
