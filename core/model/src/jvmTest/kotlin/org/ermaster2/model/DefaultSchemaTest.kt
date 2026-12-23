package org.ermaster2.model

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class DefaultSchemaTest {

    private fun table(name: String, schema: String?) = Table(name, name, Bounds(0, 0), schema = schema)
    private fun diagram(default: String?, vararg schemas: String?) =
        Diagram(tables = schemas.mapIndexed { i, s -> table("t$i", s) }, defaultSchema = default)

    @Test
    fun `a table is in its own schema, the default one or nobody knows`() {
        val d = diagram("sales", "archive", null, " ")
        assertEquals(listOf("archive", "sales", "sales"), d.tables.map(d::schemaOf))
        assertEquals(listOf("archive", "sales", "sales"), d.withSchemasResolved().tables.map { it.schema })
        val open = diagram(null, "archive", null)
        assertEquals(listOf("archive", null), open.tables.map(open::schemaOf))
        assertSame(open, open.withSchemasResolved())
    }

    @Test
    fun `the name shows the schema where it differs from the default`() {
        val d = diagram("sales", "archive", null, "sales")
        assertEquals(listOf("archive.t0", "t1", "t2"), d.tables.map(d::displayName))
        assertEquals("sales.t0", diagram(null, "sales").let { it.displayName(it.tables[0]) })
    }

    @Test
    fun `an import gets the current schema or the most frequent one as its default`() {
        fun result(d: Diagram) = d.defaultSchema to d.tables.map { it.schema }
        assertEquals("public" to listOf(null, "sales", "sales"), result(diagram(null, "public", "sales", "sales").withDefaultSchemaOfTables("public")))
        assertEquals("sales" to listOf("archive", null, null), result(diagram(null, "archive", "sales", "sales").withDefaultSchemaOfTables("public")))
        // a table whose schema is not known would move
        assertEquals(null to listOf("sales", null), result(diagram(null, "sales", null).withDefaultSchemaOfTables("sales")))
        assertEquals(null to emptyList(), result(Diagram().withDefaultSchemaOfTables("public")))
    }
}
