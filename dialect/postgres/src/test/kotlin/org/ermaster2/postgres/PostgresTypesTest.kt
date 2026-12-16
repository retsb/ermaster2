package org.ermaster2.postgres

import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PostgresTypesTest {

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
        assertEquals(listOf("varchar(128)", "varchar(8)", "varchar", "varbit"), PostgresTypes.suggest("var", d))
        assertEquals(listOf("integer", "interval", "int4range", "int8range", "int4multirange", "int8multirange", "bigint", "smallint", "point"), PostgresTypes.suggest("int", d))
    }

    @Test
    fun `matches inside the name follow, the input itself and blank input give nothing`() {
        assertEquals(listOf("timestamptz", "timetz", "tstzrange", "tstzmultirange"), PostgresTypes.suggest("tz", d))
        assertTrue("text" !in PostgresTypes.suggest("TEXT", d))
        assertEquals(emptyList(), PostgresTypes.suggest(" ", d))
    }
}
