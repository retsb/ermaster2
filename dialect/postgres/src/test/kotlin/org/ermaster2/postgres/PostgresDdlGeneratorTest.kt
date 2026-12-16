package org.ermaster2.postgres

import org.ermaster2.model.Bounds
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class PostgresDdlGeneratorTest {

    @Test
    fun `Bezeichner werden nur bei Bedarf gequotet`() {
        assertEquals("task", PostgresDdlGenerator.quoteIdentifier("task"))
        assertEquals("\"Task\"", PostgresDdlGenerator.quoteIdentifier("Task"))
        assertEquals("\"a\"\"b\"", PostgresDdlGenerator.quoteIdentifier("a\"b"))
    }

    @Test
    fun `Tabellen werden sortiert ausgegeben`() {
        val diagram = Diagram(tables = listOf(Table("1", "b", Bounds(0, 0)), Table("2", "a", Bounds(0, 0))))
        assertEquals("CREATE TABLE a (\n);\n\nCREATE TABLE b (\n);\n\n", PostgresDdlGenerator.generate(diagram))
    }
}
