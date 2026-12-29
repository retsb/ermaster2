package org.ermaster2.dialect

import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Txt

/** The model's own SQL ([Diagram.sqlBlocks]) in the export, the same for every database but for what its scripts need around a block. */
object OwnSql {

    /** `CREATE [OR REPLACE] TYPE|DOMAIN [IF NOT EXISTS] name`, the name as written, also qualified and quoted. */
    private val CREATE_TYPE = Regex(
        """\bCREATE\s+(?:OR\s+REPLACE\s+)?(?:(?:NON)?EDITIONABLE\s+)?(?:TYPE|DOMAIN)\s+(?:IF\s+NOT\s+EXISTS\s+)?((?:"[^"]+"|\[[^\]]+\]|[^\s.("\[;]+)(?:\s*\.\s*(?:"[^"]+"|\[[^\]]+\]|[^\s.("\[;]+))*+)""",
        RegexOption.IGNORE_CASE,
    )
    private val NAME_PART = Regex(""""[^"]+"|\[[^\]]+\]|[^\s.]+""")
    private val CREATE_ROUTINE = Regex("""\bCREATE\s+(?:OR\s+REPLACE\s+)?(?:FUNCTION|PROCEDURE)\b""", RegexOption.IGNORE_CASE)

    /** The section of the script for the blocks at [position], with its heading; empty without any. */
    fun section(diagram: Diagram, position: SqlPosition): String {
        val blocks = diagram.sqlBlocks.filter { it.position == position && it.sql.isNotBlank() }
        if (blocks.isEmpty()) return ""
        // CREATE FUNCTION and the like must be alone in their batch
        val batches = diagram.database == Database.SQLSERVER
        // a function may read what the script creates only later; at the end that can only be another function, else PostgreSQL may check it
        val routines = if (diagram.database != Database.POSTGRESQL) 0 else blocks.sumOf { CREATE_ROUTINE.findAll(SqlText.withoutComments(it.sql, diagram.database)).count() }
        val unchecked = routines > if (position == SqlPosition.AT_END) 1 else 0
        // SQL*Plus ends a statement at an empty line
        val blankLines = diagram.database == Database.ORACLE && blocks.any { hasBlankLines(it.sql) }
        return buildString {
            append("/* ").append(Txt.common.ownSql).append(" */\n\n")
            if (batches) append("GO\n")
            if (unchecked) append("SET check_function_bodies = false;\n\n")
            if (blankLines) append("SET SQLBLANKLINES ON\n\n")
            blocks.forEach { b ->
                // a line break in a name must not end the comment
                if (b.name.isNotBlank()) append("-- ").append(b.name.trim().replace(LINE_BREAK, " ")).append('\n')
                append(script(b.sql.replace("\r\n", "\n").trim(), diagram.database)).append('\n')
                if (batches) append("GO\n")
                append('\n')
            }
            if (unchecked) append("RESET check_function_bodies;\n\n")
            if (blankLines) append("SET SQLBLANKLINES OFF\n\n")
        }
    }

    /**
     * [sql] as the command line client of [database] needs it: a routine with `;` inside ends with `/` (SQL*Plus) or stands between
     * `DELIMITER` lines (mysql), and a forgotten `;` at the end would take the next statement along. What is there already stays.
     */
    private fun script(text: String, database: Database): String {
        val sql = if (database == Database.ORACLE) onOwnLines(text) else text
        val code = SqlText.withoutComments(sql, database, strings = true)
        val statements = SqlText.statements(code, database)
        val last = statements.lastOrNull()
        return when {
            last == null || database == Database.SQLSERVER -> sql
            (database == Database.MYSQL || database == Database.MARIADB) && SqlText.DELIMITER_LINE.containsMatchIn(code) -> flushed(sql, database, last.closed)
            (database == Database.MYSQL || database == Database.MARIADB) && statements.any { ';' in code.substring(it.start, it.end) } -> delimited(sql, statements)
            // a second `/` would run a plain statement twice
            last.closed || last.kind == SqlText.Kind.CLIENT -> sql
            last.kind == SqlText.Kind.ROUTINE -> "$sql\n/"
            // on a line of its own behind a comment, which would swallow the `;`
            else -> if (SqlText.withoutComments(sql, database).trimEnd().length == sql.length) "$sql;" else "$sql\n;"
        }
    }

    /** SQL*Plus takes a `;` or `/` as the end only with nothing behind it in the line, not even a comment. */
    private fun onOwnLines(sql: String): String {
        val code = SqlText.withoutComments(sql, Database.ORACLE, strings = true)
        val slashes = SqlText.SLASH_LINE.findAll(code).map { code.indexOf('/', it.range.first) }.toList()
        val breaks = slashes.filter { sql.substring(sql.lastIndexOf('\n', it) + 1, it).isNotBlank() } + slashes.map { it + 1 } +
            SqlText.statements(code, Database.ORACLE).filter { it.closed && it.kind == SqlText.Kind.PLAIN && code[it.next - 1] == ';' }.map { it.next }
        return buildString {
            var from = 0
            breaks.distinct().sorted().forEach { at ->
                append(sql, from, at)
                from = at
                var behind = at
                while (behind < sql.length && sql[behind] != '\n' && sql[behind].isWhitespace()) behind++
                if (behind < sql.length && sql[behind] != '\n') {
                    append('\n')
                    while (sql[from] == ' ' || sql[from] == '\t') from++
                }
            }
            append(sql, from, sql.length)
        }
    }

    private fun hasBlankLines(sql: String): Boolean = SqlText.statements(SqlText.withoutComments(sql, Database.ORACLE, strings = true), Database.ORACLE)
        .any { it.kind == SqlText.Kind.PLAIN && BLANK_LINE.containsMatchIn(sql.substring(it.start, it.end)) }

    private val BLANK_LINE = Regex("""\n[ \t\r]*\n""")

    /** Each statement between `DELIMITER` lines, for routines with a `;` inside. */
    private fun delimited(sql: String, statements: List<SqlText.Statement>): String = buildString {
        val delimiter = listOf("$$", "//", ";;", "@@@").firstOrNull { it !in sql } ?: "$$"
        append("DO 0;\nDELIMITER $delimiter\n")
        var from = 0
        statements.forEachIndexed { i, s ->
            // comments go with the statement behind them, the last ones with the one before
            append(sql.substring(from, if (s.closed) s.next - 1 else s.next).trimEnd().trimStart(*EMPTY))
            if (i == statements.lastIndex) sql.substring(s.next).trimEnd().trimStart(*EMPTY).let { if (it.isNotEmpty()) append(' ').append(it) }
            append("\n$delimiter\n")
            from = s.next
        }
        append("DELIMITER ;")
    }

    /**
     * The client of MySQL 9 keeps comments for the next statement and takes `DELIMITER` only with nothing before it: an empty
     * statement (`DO 0`) in front of each `DELIMITER` line that starts the block or follows a comment.
     * What follows needs the last statement ended ([closed]) and `;` as the delimiter again.
     */
    private fun flushed(sql: String, database: Database, closed: Boolean): String {
        val lines = sql.split('\n')
        val bare = SqlText.withoutComments(sql, database).split('\n')
        var delimiter = ";"
        var comment = true
        val script = lines.indices.joinToString("\n") { i ->
            val next = SqlText.DELIMITER_LINE.matchEntire(bare[i])?.groupValues?.get(1)
            val flush = if (next != null && comment) "DO 0$delimiter\n" else ""
            if (next != null) {
                delimiter = next
                comment = false
            } else if (lines[i].isNotBlank()) comment = bare[i].trimEnd().length != lines[i].trimEnd().length
            flush + lines[i]
        }
        val ended = if (closed) script else "$script\n$delimiter"
        return if (delimiter == ";") ended else ended + (if (closed && comment) "\nDO 0$delimiter" else "") + "\nDELIMITER ;"
    }

    /** Names of the types the blocks create before the tables, lower case and without schema. */
    fun createdTypes(diagram: Diagram): Set<String> = diagram.sqlBlocks.filter { it.position == SqlPosition.BEFORE_TABLES && DialectConfig.of(diagram.database).types.createTypes }
        .flatMap { b -> CREATE_TYPE.findAll(SqlText.withoutComments(b.sql, diagram.database)).map { simpleName(it.groupValues[1]) } }.toSet()

    /** The last part of a qualified name without quotes, array brackets and modifiers, for comparing with [createdTypes]. */
    fun simpleName(type: String): String =
        NAME_PART.findAll(type.trim().replace(MODIFIERS, "")).lastOrNull()?.value.orEmpty().trim('"', '[', ']').lowercase()

    /** Blanks and the `;` of empty statements. */
    private val EMPTY = charArrayOf(';', ' ', '\t', '\n')
    private val MODIFIERS = Regex("""\([^)]*\)|\[\d*\]""")
    private val LINE_BREAK = Regex("""\s*[\r\n]+\s*""")
}
