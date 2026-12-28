package org.ermaster2.app

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.Database
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SqlHighlighterTest {

    private fun styled(sql: String) = SqlHighlighter.highlight(sql, Database.POSTGRESQL).let { a -> a.spanStyles.map { a.text.substring(it.start, it.end) } }

    @Test
    fun `text stays unchanged, only sections are styled`() {
        val sql = "/* Tabellen */\nCREATE TABLE \"Work\".task\n(\n\tname text DEFAULT 'it''s -- kein Kommentar' NOT NULL -- Hinweis\n);"
        assertEquals(sql, SqlHighlighter.highlight(sql, Database.POSTGRESQL).text)
        assertEquals(
            listOf("/* Tabellen */", "CREATE", "TABLE", "\"Work\"", "DEFAULT", "'it''s -- kein Kommentar'", "NOT", "NULL", "-- Hinweis"),
            styled(sql),
        )
    }

    @Test
    fun `lowercase identifiers are not keywords`() {
        assertEquals(listOf("COMMENT", "ON", "COLUMN", "IS"), styled("COMMENT ON COLUMN index.comment IS x"))
    }

    private fun inField(sql: String, database: Database = Database.POSTGRESQL, script: Boolean = false): List<String> = buildList {
        SqlHighlighter.style(sql, database, SqlHighlighter.fieldWords(DialectConfig.of(database)), LightExtraColors, script) { _, start, end -> add(sql.substring(start, end)) }
    }

    @Test
    fun `fields color queries also in lower case, but no usual names`() {
        assertEquals(listOf("select", "as", "from", "join", "on", "where", "'open'"), inField("select key, comment as type from ticket t join größe on t.user = 1 where state = 'open'"))
        assertEquals(listOf("CREATE", "TYPE", "AS", "ENUM", "'a'"), inField("CREATE TYPE kind AS ENUM ('a')"))
    }

    @Test
    fun `the text between dollar quotes is colored like other SQL`() {
        assertEquals(
            listOf("CREATE", "FUNCTION", "RETURNS", "TRIGGER", "LANGUAGE", "AS", "\$\$", "BEGIN", "NEW", "RETURN", "NEW", "END", "\$\$"),
            inField("CREATE FUNCTION touch() RETURNS TRIGGER LANGUAGE plpgsql AS \$\$BEGIN NEW.at := now(); RETURN NEW; END\$\$;"),
        )
        assertEquals(listOf("\$body\$", "select", "\$body\$"), inField("\$body\$ select 1 \$body\$"))
    }

    @Test
    fun `every database knows the words of a query`() = Database.entries.forEach { database ->
        val words = "SELECT DISTINCT a FROM b LEFT JOIN c ON d WHERE e IN (1) AND f IS NOT NULL GROUP BY g HAVING h ORDER BY i"
        val expected = words.split(' ', '(', ')').filter { it.length > 1 }
        assertEquals(expected, inField(words, database), database.id)
        assertEquals(expected.map { it.lowercase() }, inField(words.lowercase(), database), database.id)
    }

    @Test
    fun `long and unfinished texts`() {
        val long = "'" + "x''".repeat(100_000) + "'"
        assertEquals(listOf(long), inField(long))
        // read to the end, as the database does
        assertEquals(listOf("select", "'open from"), inField("select 'open from"))
        assertEquals(listOf("select", "/* open"), inField("select /* open"))
        assertEquals(listOf("as", "\$\$", "select"), inField("as \$\$ select 1"))
        assertEquals(listOf("as", "\$"), inField("as \$\$").map { it.take(1).takeIf { c -> c == "\$" } ?: it })
        // typing: one coloring of the longest text that is still colored
        val sql = "SELECT a, 'b' FROM c WHERE d = 1 -- e\n".repeat(2000).take(MAX_COLORED_SQL)
        repeat(5) { inField(sql) }
        val millis = kotlin.time.measureTime { repeat(10) { inField(sql) } }.inWholeMilliseconds / 10
        println("coloring of ${sql.length} characters: $millis ms")
        assertTrue(millis < 100, "$millis ms")
    }

    @Test
    fun `an apostrophe that ends no string leaves the rest alone`() {
        assertEquals(listOf("SELECT", "E'it\\'s'", "FROM", "WHERE", "'x'"), inField("SELECT E'it\\'s', a FROM t WHERE b = 'x'"))
        assertEquals(listOf("SELECT", "'it\\'s'", "FROM", "WHERE", "'x'"), inField("SELECT 'it\\'s', a FROM t WHERE b = 'x'", Database.MYSQL))
        assertEquals(listOf("SELECT", "# don't", "FROM", "WHERE", "'x'"), inField("SELECT 1 # don't\nFROM t WHERE a = 'x'", Database.MARIADB))
        assertEquals(listOf("SELECT", "q'[it's]'", "FROM", "WHERE", "'x'"), inField("SELECT q'[it's]' FROM t WHERE a = 'x'", Database.ORACLE))
        assertEquals(listOf("SELECT", "/* a /* b */ don't */", "FROM"), inField("SELECT /* a /* b */ don't */ a FROM t"))
        // arrays are no names
        assertEquals(listOf("SELECT", "ARRAY", "'a'", "FROM"), inField("SELECT ARRAY['a'] FROM t"))
    }

    @Test
    fun `names in the quotes of the database, variables and temporary tables are no keywords`() {
        assertEquals(listOf("SELECT", "[Order Details]", "[order]", "FROM", "JOIN"), inField("SELECT [Order Details], [order], @table FROM #order JOIN dbo.user", Database.SQLSERVER))
        assertEquals(listOf("SELECT", "`order`", "FROM"), inField("SELECT `order` FROM t", Database.MYSQL))
        assertEquals("[order]", SqlHighlighter.highlight("CREATE TABLE [order]", Database.SQLSERVER).let { a -> a.spanStyles.last().let { a.text.substring(it.start, it.end) } })
    }

    @Test
    fun `the preview of a large script stays quick`() {
        Database.entries.forEach { database ->
            val sql = "CREATE TABLE a (id bigint NOT NULL, name varchar(20) DEFAULT 'x'); -- e\n".repeat(15_000)
            val millis = kotlin.time.measureTime { SqlHighlighter.highlight(sql, database) }.inWholeMilliseconds
            println("preview of ${sql.length} characters, ${database.id}: $millis ms")
            assertTrue(millis < 5_000, "${database.id}: $millis ms")
        }
    }

    @Test
    fun `few words between many strings`() {
        val rows = "INSERT INTO t VALUES\n" + "('2024-01-01', '12'),\n".repeat(50_000)
        val millis = kotlin.time.measureTime { SqlHighlighter.highlight(rows, Database.POSTGRESQL) }.inWholeMilliseconds
        println("coloring of ${rows.length} characters of rows: $millis ms")
        assertTrue(millis < 5_000, "$millis ms")
    }

    @Test
    fun `commands of the clients only in scripts`() {
        assertEquals(listOf("IN", "'ORDER'"), inField("host IN ('ORDER')", Database.ORACLE))
        assertEquals(listOf("REM create table it's", "CREATE", "TABLE"), inField("REM create table it's\nCREATE TABLE t", Database.ORACLE, script = true))
        assertEquals(listOf("\\echo it's", "CREATE"), inField("\\echo it's\nCREATE", script = true))
    }

    @Test
    fun `doubled quotes`() {
        assertEquals(listOf("[a]]'b]", "FROM"), inField("[a]]'b] FROM t", Database.SQLSERVER))
        assertEquals(listOf("E'a''b\\'c'", "FROM"), inField("E'a''b\\'c' FROM t"))
        assertEquals(listOf("''", "'a'", "'''x'", "\"a\"\"b\""), inField("'' 'a' '''x' \"a\"\"b\""))
    }
}
