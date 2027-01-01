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
    fun `types used in the diagram come first, then built-in types`() {
        assertEquals(listOf("varchar(128)", "varchar(8)", "varchar", "varbit"), types.suggest("var", d))
        assertEquals(listOf("integer", "interval", "int4range", "int8range", "int4multirange", "int8multirange", "bigint", "smallint", "point"), types.suggest("int", d))
    }

    @Test
    fun `matches inside the name follow, the input itself is left out and blank input gives all`() {
        assertEquals(listOf("timestamptz", "timetz", "tstzrange", "tstzmultirange"), types.suggest("tz", d))
        assertTrue("text" !in types.suggest("TEXT", d))
        val all = types.suggest(" ", d)
        assertEquals(listOf("varchar(128)", "varchar(8)", "bigint"), all.take(3))
        assertTrue(all.containsAll(DialectConfig.of(Database.POSTGRESQL).types.builtIn), all.toString())
    }
}
