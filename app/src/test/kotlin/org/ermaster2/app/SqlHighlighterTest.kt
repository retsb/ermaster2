package org.ermaster2.app

import kotlin.test.Test
import kotlin.test.assertEquals

class SqlHighlighterTest {

    private fun styled(sql: String) = SqlHighlighter.highlight(sql).let { a -> a.spanStyles.map { a.text.substring(it.start, it.end) } }

    @Test
    fun `Text bleibt unverändert, nur Abschnitte werden markiert`() {
        val sql = "/* Tabellen */\nCREATE TABLE \"Work\".task\n(\n\tname text DEFAULT 'it''s -- kein Kommentar' NOT NULL -- Hinweis\n);"
        assertEquals(sql, SqlHighlighter.highlight(sql).text)
        assertEquals(
            listOf("/* Tabellen */", "CREATE", "TABLE", "\"Work\"", "DEFAULT", "'it''s -- kein Kommentar'", "NOT", "NULL", "-- Hinweis"),
            styled(sql),
        )
    }

    @Test
    fun `kleingeschriebene Bezeichner sind keine Schlüsselwörter`() {
        assertEquals(listOf("COMMENT", "ON", "COLUMN", "IS"), styled("COMMENT ON COLUMN index.comment IS x"))
    }
}
