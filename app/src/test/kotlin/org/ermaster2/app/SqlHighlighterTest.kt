package org.ermaster2.app

import kotlin.test.Test
import kotlin.test.assertEquals

class SqlHighlighterTest {

    private val keywords = org.ermaster2.dialect.DialectConfig.of(org.ermaster2.model.Database.POSTGRESQL).keywords

    private fun styled(sql: String) = SqlHighlighter.highlight(sql, keywords).let { a -> a.spanStyles.map { a.text.substring(it.start, it.end) } }

    @Test
    fun `text stays unchanged, only sections are styled`() {
        val sql = "/* Tabellen */\nCREATE TABLE \"Work\".task\n(\n\tname text DEFAULT 'it''s -- kein Kommentar' NOT NULL -- Hinweis\n);"
        assertEquals(sql, SqlHighlighter.highlight(sql, keywords).text)
        assertEquals(
            listOf("/* Tabellen */", "CREATE", "TABLE", "\"Work\"", "DEFAULT", "'it''s -- kein Kommentar'", "NOT", "NULL", "-- Hinweis"),
            styled(sql),
        )
    }

    @Test
    fun `lowercase identifiers are not keywords`() {
        assertEquals(listOf("COMMENT", "ON", "COLUMN", "IS"), styled("COMMENT ON COLUMN index.comment IS x"))
    }
}
