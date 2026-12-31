package org.ermaster2.dbimport

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.lowercaseAscii
import org.ermaster2.model.Bounds
import org.ermaster2.model.Cardinality
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Policy
import org.ermaster2.model.PolicyCommand
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition

/**
 * Reads a DDL script into a new model for a database, without connecting to one: `CREATE TABLE`, `ALTER TABLE`
 * (constraints, columns, defaults, identity), `CREATE INDEX`, `CREATE [MATERIALIZED] VIEW`, `COMMENT ON`, sequences owned
 * by a column (`serial`); MySQL: keys and indexes inside `CREATE TABLE`, `AUTO_INCREMENT`, `COMMENT '…'`, executable
 * comments (`/*!50001 … */`), `DELIMITER`; H2: `CREATE CACHED TABLE … COMMENT …`, `COMMENT` on columns, qualified
 * constraint and index names, `HASH`/`SPATIAL` indexes, `NOCHECK`, `U&'…'` strings; Oracle: `BITMAP` indexes, identity
 * and storage options, constraint states (`ENABLE`), `USING INDEX …`, `FORCE EDITIONABLE` views, PL/SQL blocks ended by
 * `/`. Scripts of ERMaster2's export and of `pg_dump --schema-only` / `sqlite3 .schema` / `mysqldump --no-data` / H2's
 * `SCRIPT NODATA` / Oracle's `DBMS_METADATA.GET_DDL` are read completely. A later `DROP TABLE`/`DROP VIEW` removes what an
 * earlier statement created (mysqldump creates every view twice). Statements that do not describe the model are skipped: silently if they change nothing a diagram shows
 * (SET, DROP, OWNER TO …), otherwise with a warning (data, anything not understood). Types, standalone sequences, roles,
 * functions, triggers and grants become the model's own SQL ([ScriptObjects]).
 *
 * Unquoted names are stored as the database stores them (PostgreSQL: lower case); H2 names come as the H2 import
 * reads them (`CUSTOMER` and `customer` as `customer`, see [UpperCaseNames]), Oracle names likewise. Comments:
 * `COMMENT ON` where the database has it; otherwise `--` comments as SQLite keeps them (behind an item or on the line
 * before it, and on the lines directly before `CREATE VIEW`/`CREATE INDEX`); Oracle has no index comments, so the
 * `--` lines before `CREATE INDEX` are its comment, as the export writes them.
 */
object DdlImporter {

    /**
     * Reads [sql] for [database]. [existing] are tables and views of a model the script is added to: foreign keys may
     * reference them (also `ALTER TABLE <existing> ADD FOREIGN KEY …`, keeping their IDs), but they are not part of the
     * result; a script that creates, drops or changes one of them gets a warning instead. [defaultSchema] is the default
     * schema of that model, where unqualified names of the script belong; without [existing] tables the script decides
     * (`SET search_path`, `SET SCHEMA`, `CURRENT_SCHEMA`, or its qualified names: the usual schema, else the one most tables name).
     */
    fun import(sql: String, database: Database, existing: List<Table> = emptyList(), defaultSchema: String? = null): DbImportResult =
        copiedResult(sql).let { text -> Reader(text, database, existing, defaultSchema).read().let { it.copy(warnings = queryNotes(text) + it.warnings) } }

    /**
     * Storage parameters of an index (`m='16'`, `m = 16` or `m=16` each) in the model's spelling `m = 16, ef_construction = 64`:
     * name in lower case, simple values without quotes, so that the database import and the DDL import agree.
     */
    internal fun indexOptions(parameters: List<String>): String = parameters.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ") { p ->
        if ('=' !in p) return@joinToString p.lowercase()
        val name = p.substringBefore('=').trim().removeSurrounding("\"").lowercase()
        var value = p.substringAfter('=').trim()
        if (value.length >= 2 && value.startsWith("'") && value.endsWith("'")) value = value.substring(1, value.length - 1).replace("''", "'")
        "$name = " + if (SIMPLE_VALUE.matches(value)) value else "'" + value.replace("'", "''") + "'"
    }

    private val SIMPLE_VALUE = Regex("""[A-Za-z0-9_.+-]+""")
    private val GENERATED_ORACLE = Regex("sys_c\\d+")
    private val QUALIFIED_IN_DUMP = Regex("""^(public|pg_catalog)\.""", RegexOption.IGNORE_CASE)

    /**
     * The database a script is most likely written for (by the `ddlMarkers` of the configurations); `null` = no hint.
     * The result of a query of the website names it in its heading.
     * Different markers count first: one that several databases share (`COMMENT ON`) may appear a hundred times.
     */
    fun guessDatabase(sql: String): Database? {
        QUERY_HEADING.find(copiedResult(sql.take(HEADING_LENGTH)))?.let { m -> Database.entries.firstOrNull { DialectConfig.of(it).name == m.groupValues[1] }?.let { return it } }
        // searching for a word is much faster than the expression, above all in the browser (#244); MySQL and MariaDB share markers
        val text = withoutData(sql)
        val lower = text.lowercaseAscii()
        val found = mutableMapOf<String, Int>()
        fun count(marker: String) = found.getOrPut(marker) {
            if (startOf(marker)?.let { it.lowercaseAscii() !in lower } == true) 0 else Regex(marker, RegexOption.IGNORE_CASE).findAll(text).count()
        }
        return Database.entries
            .map { db -> db to DialectConfig.of(db).ddlMarkers.map { count(it) } }
            .filter { (_, counts) -> counts.any { it > 0 } }
            .maxWithOrNull(compareBy({ (_, counts) -> counts.count { it > 0 } }, { (_, counts) -> counts.sum() }))?.first
    }

    /** [sql] for [guessDatabase]: of the data in a dump only the start of each statement, and no more than [GUESS_LENGTH] characters. */
    private fun withoutData(sql: String): String {
        val text = StringBuilder()
        var data = false
        var copy = false
        var starts = 0
        for (line in sql.lineSequence()) {
            if (text.length >= GUESS_LENGTH) break
            if (copy) {
                copy = line.trimEnd() != "\\."
                continue
            }
            // not every script ends an INSERT with a semicolon
            if (data && AFTER_DATA.matchesAt(line, 0)) data = false
            if (data) {
                data = !line.trimEnd().endsWith(";")
                continue
            }
            val start = DATA_START.matchAt(line, 0)
            if (start == null || starts++ < DATA_STARTS) text.append(if (start == null) line else VALUES.split(line.take(DATA_LENGTH), 2).first()).append('\n')
            if (start == null) continue
            if (start.value.trimStart().startsWith("COPY", ignoreCase = true)) copy = line.trimEnd().endsWith("stdin;", ignoreCase = true)
            else data = !line.trimEnd().endsWith(";")
        }
        return text.toString()
    }

    /**
     * The result of a query in `site/queries/` (#244) as tools copy it, without what they add: quotes around every row (pgAdmin), the number of
     * rows below, the heading of H2's `SCRIPT`. Every line stays in its place. Any other script stays as it is.
     */
    private fun copiedResult(sql: String): String {
        var text = sql
        if (text.firstOrNull { !it.isWhitespace() } == '"') {
            val lines = text.split("\n").map { it.trim() }
            // a row may be cut off at the end of [sql]
            if (lines.dropLast(1).all { it.isEmpty() || isQuotedRow(it) }) text = lines.joinToString("\n") { unquoted(it) }
        }
        // some tools quote only the rows with a comma or a quote
        if (QUERY_HEADING.containsMatchIn(text) || QUERY_END.containsMatchIn(text)) text = text.split("\n").joinToString("\n") { row -> row.trim().let { if (isQuotedRow(it)) unquoted(it) else row } }
        if (H2_HEADING.containsMatchIn(text)) text = text.replaceFirst("SCRIPT", "")
        else if (!QUERY_HEADING.containsMatchIn(text) && !H2_START.containsMatchIn(text) && !QUERY_END.containsMatchIn(text)) return text
        return ROW_COUNT.replace(text, "")
    }

    private fun unquoted(row: String) = row.removePrefix("\"").removeSuffix("\"").replace("\"\"", "\"")

    /** In quotes, with those inside doubled; no expression, since those overflow the stack in a long row. */
    private fun isQuotedRow(row: String): Boolean {
        if (row.length < 2 || row.first() != '"' || row.last() != '"') return false
        var i = 1
        while (i < row.length - 1) {
            if (row[i] == '"') {
                if (row[i + 1] != '"' || i + 1 == row.length - 1) return false
                i++
            }
            i++
        }
        return true
    }

    /** What the result of a query in `site/queries/` says about itself: tools show only so many rows, and an account may not see everything. */
    private fun queryNotes(result: String): List<String> {
        val hidden = QUERY_HIDDEN.findAll(result).map { it.groupValues[1].trim() }.toList()
        return listOfNotNull(
            Txt.ddlImporter.queryResultCutOff.takeIf { QUERY_HEADING.containsMatchIn(result) && !QUERY_END.containsMatchIn(result) },
            if (hidden.isEmpty()) null else Txt.ddlImporter.queryHidden(names = hidden.joinToString(", ")),
        )
    }

    private val QUERY_END = Regex("""(?m)^[ \t]*-- ERMaster2: end[ \t]*\r?$""")
    private val QUERY_HIDDEN = Regex("""(?m)^[ \t]*-- ERMaster2: hidden ([^\r\n]+)""")

    /** The heading of the result: it says which database wrote the statements. */
    private val QUERY_HEADING = Regex("""^\s*-- ERMaster2: (\w+(?: \w+)?)[ \t]*(?:\r?\n|$)""")
    private val H2_HEADING = Regex("""^\s*SCRIPT[ \t]*\r?\n(?=\s*-- H2 )""")
    private val H2_START = Regex("""^\s*-- H2 \d""")

    /** `(12 rows)`, `(12 rows, 3 ms)`, `(12 rows affected)`, `(12 Zeilen)`, `12 rows selected.` */
    private val ROW_COUNT = Regex("""\n[ \t]*(\(\d+ rows?(\(s\))?( affected|, \d+ ms)?\)|\(\d+ [^()\r\n]{1,40}\)|\d+ rows selected\.)\s*$""")
    private const val HEADING_LENGTH = 1000
    private const val GUESS_LENGTH = 200_000
    private const val DATA_LENGTH = 200
    private const val DATA_STARTS = 200
    private val VALUES = Regex("""\bVALUES\b""", RegexOption.IGNORE_CASE)
    private val DATA_START = Regex("""\s*(INSERT|COPY)\s""", RegexOption.IGNORE_CASE)
    private val AFTER_DATA = Regex("""\s*((CREATE|ALTER|INSERT|COMMENT|SET|DROP)\s|GO\s*$|/\s*$)""", RegexOption.IGNORE_CASE)

    /** The plain text every match of [marker] starts with; `null` = none that is certain (alternatives, options). */
    private fun startOf(marker: String): String? {
        if ('|' in marker.replace(Regex("""\([^()]*\)"""), "")) return null
        val rest = marker.removePrefix("\\b")
        val text = rest.takeWhile { it.isLetterOrDigit() || it in "_ `:" }
        return (if (rest.getOrNull(text.length)?.let { it in "?*{" } == true) text.dropLast(1) else text).ifEmpty { null }
    }

    private val SQL_PLUS = Regex("""\s*(REM(ARK)?|PRO(MPT)?|SET|CONN(ECT)?|DEF(INE)?|UNDEF(INE)?|WHENEVER|SPO(OL)?|SHO(W)?|ACC(EPT)?|COL(UMN)?|EXIT|QUIT|PAUSE|CLEAR|TTITLE|BTITLE|VAR(IABLE)?|HOST|START|EXEC(UTE)?(?!\s+IMMEDIATE\b)|DESC(RIBE)?|DISC(ONNECT)?|BRE(AK)?|TIMI(NG)?|@@?\S*)(\s.*|;)?""", RegexOption.IGNORE_CASE)

    private val SQL_PLUS_TEXT = Regex("""^\s*(REM(ARK)?|PRO(MPT)?)\b""", RegexOption.IGNORE_CASE)
    private val PLSQL_START = Regex(
        """^\s*(BEGIN|DECLARE|CREATE\s+(OR\s+REPLACE\s+)?((NON)?EDITIONABLE\s+)?(FUNCTION|PROCEDURE|TRIGGER|PACKAGE|TYPE))\b""", RegexOption.IGNORE_CASE,
    )

    /** `CREATE OR REPLACE`, and what it creates on the next line. */
    private val CREATE_LINE = Regex("""\s*CREATE(\s+OR)?(\s+REPLACE)?(\s+(NON)?EDITIONABLE)?\s*""", RegexOption.IGNORE_CASE)

    /**
     * Commands of SQL*Plus between the statements (`rem`, `prompt`, `set …`) become empty lines: they have no `;` and may
     * hold a single quote. A line inside a string, a comment or a PL/SQL block (up to its `/`) is none, whatever it starts
     * with. A command goes on in the next line behind a `-`.
     */
    private fun withoutSqlPlus(sql: String): String {
        var between = true
        // what ends the string, quoted name or comment the current line starts in
        var until: String? = null
        var block = false
        var continued = false
        val lines = sql.split("\n")
        val lastSlash = lines.indexOfLast { it.trim() == "/" }
        return lines.withIndex().joinToString("\n") { (n, line) ->
            if (between && until == null && !block) {
                if (continued || SQL_PLUS.matches(line.trimEnd())) {
                    // not a line of dashes: prompt -----
                    continued = Regex(""".*\s-""").matches(line.trimEnd()) && !SQL_PLUS_TEXT.containsMatchIn(line)
                    return@joinToString ""
                }
                block = n < lastSlash && PLSQL_START.containsMatchIn(if (CREATE_LINE.matches(line)) lines.subList(n, minOf(n + 5, lines.size)).joinToString("\n") else line)
            }
            if (line.trim() == "/") {
                // whatever q'[it's]' looked like
                if (block) until = null
                block = false
            }
            var last: Char? = null
            var k = 0
            while (k < line.length) {
                val end = until
                if (end != null) {
                    val at = line.indexOf(end, k)
                    if (at < 0) break
                    k = at + end.length
                    until = null
                    continue
                }
                when {
                    line.startsWith("--", k) -> break
                    line.startsWith("/*", k) -> { until = "*/"; k += 2 }
                    line[k] == '\'' || line[k] == '"' -> { until = line[k].toString(); last = line[k]; k++ }
                    else -> { if (!line[k].isWhitespace()) last = line[k]; k++ }
                }
            }
            if (last != null) between = last == ';' || line.trim() == "/"
            line
        }
    }

    /**
     * psql meta commands (`\connect`, `\restrict` …) and the data of `COPY … FROM stdin` become empty lines. MySQL has [mysqlCode].
     */
    private fun clean(sql: String, h2: Boolean = false, oracle: Boolean = false, sqlServer: Boolean = false): Pair<String, Int> {
        // sqlcmd and SSMS end a batch with a line holding only `GO`; `:setvar name value` is a command of sqlcmd
        if (sqlServer) return clean(sql.split("\n").joinToString("\n") { if (GO.matches(it)) ";" else if (SQLCMD.matches(it)) "" else it })
        // SQL*Plus ends a PL/SQL block with a line holding only `/`
        if (oracle) return clean(withoutSqlPlus(sql).split("\n").joinToString("\n") { if (it.trim() == "/") ";" else it })
        if (h2) return clean(unicodeStrings(sql))
        var copies = 0
        var inCopy = false
        val copy = Regex("""^\s*COPY\b.*\bFROM\s+stdin\b.*;\s*$""", RegexOption.IGNORE_CASE)
        // split at \n only: line breaks inside strings (comments) keep their \r
        val text = sql.split("\n").joinToString("\n") { line ->
            when {
                inCopy -> { if (line.trim() == "\\.") inCopy = false; "" }
                line.trimStart().startsWith("\\") -> ""
                copy.matches(line) -> { inCopy = true; copies++; "" }
                else -> line
            }
        }
        return text to copies
    }

    /** [text]: without `DELIMITER` lines, every delimiter as `;`; [lines]: where another delimiter than `;` is set (from 1); [ends]: where those delimiters stand in [text]. */
    private class MysqlCode(val text: String, val lines: Set<Int>, val ends: Set<Int>)

    private fun mysqlCode(sql: String): MysqlCode {
        val out = StringBuilder(sql.length)
        val lines = mutableSetOf<Int>()
        val ends = mutableSetOf<Int>()
        var delimiter = ";"
        var line = 1
        var since = 1
        var lineStart = true
        var i = 0
        fun copyTo(end: Int) {
            for (k in i until end) if (sql[k] == '\n') line++
            out.append(sql, i, end)
            i = end
        }
        fun behind(close: String, from: Int) = sql.indexOf(close, from).let { if (it < 0) sql.length else it + close.length }
        while (i < sql.length) {
            val c = sql[i]
            val command = if (lineStart) DELIMITER_COMMAND.matchAt(sql, i) else null
            lineStart = c == '\n'
            if (command != null) {
                if (delimiter != ";") lines += since..line
                delimiter = command.groupValues[1]
                since = line
                i += command.value.length
                continue
            }
            val dollar = if (c == '$' && '$' !in delimiter) DOLLAR.matchAt(sql, i)?.value else null
            when {
                delimiter != ";" && sql.startsWith(delimiter, i) -> {
                    ends += out.length
                    out.append(';')
                    i += delimiter.length
                }
                c == '#' || (sql.startsWith("--", i) && (i + 2 >= sql.length || sql[i + 2].isWhitespace())) -> copyTo(sql.indexOf('\n', i).let { if (it < 0) sql.length else it })
                sql.startsWith("/*", i) && !sql.startsWith("/*!", i) -> copyTo(behind("*/", i + 2))
                c == '\'' || c == '"' || c == '`' -> {
                    var end = i + 1
                    while (end < sql.length && sql[end] != c) end += if (c != '`' && sql[end] == '\\') 2 else 1
                    copyTo(minOf(end + 1, sql.length))
                }
                // JavaScript functions of MySQL 9
                dollar != null && sql.indexOf(dollar, i + dollar.length) > 0 -> copyTo(behind(dollar, i + dollar.length))
                else -> copyTo(i + 1)
            }
        }
        if (delimiter != ";") lines += since..line
        // /*!50001 CREATE VIEW … */ → CREATE VIEW …, with blanks, so that [ends] stays right (outside strings; dumps write them only between statements)
        val text = out.toString()
        val code = StringBuilder(text.length)
        var from = 0
        while (from < text.length) {
            val start = EXECUTABLE.find(text, from) ?: break
            val end = text.indexOf("*/", start.range.last + 1).let { if (it < 0) text.length else it }
            code.append(text, from, start.range.first).append(" ".repeat(start.value.length))
            code.append(text, start.range.last + 1, end)
            if (end < text.length) code.append("  ")
            from = minOf(end + 2, text.length)
        }
        return MysqlCode(code.append(text, minOf(from, text.length), text.length).toString(), lines, ends)
    }

    private val DELIMITER_COMMAND = Regex("""[ \t]*DELIMITER[ \t]+(\S+)[^\n]*""", RegexOption.IGNORE_CASE)
    private val DOLLAR = Regex("""\$(?:[A-Za-z_][A-Za-z0-9_]*)?\$""")
    private val EXECUTABLE = Regex("""/\*!\d*""")
    private val SQLCMD = Regex("""\s*:(setvar|on\s+error|connect|r|out|error|exit|quit)\b.*""", RegexOption.IGNORE_CASE)
    private val GO = Regex("""\s*GO\s*\d*\s*""", RegexOption.IGNORE_CASE)

    /** H2 writes strings with line breaks as `U&'…\000a…'`: they become plain strings. */
    private fun unicodeStrings(sql: String): String = UNICODE_STRING.replace(sql) { m ->
        val body = m.groupValues[1].replace("''", "'")
        val text = StringBuilder()
        var k = 0
        while (k < body.length) {
            val ch = body[k]
            when {
                ch == '\\' && body.startsWith("\\\\", k) -> { text.append('\\'); k += 2 }
                ch == '\\' && k + 1 < body.length && body[k + 1] == '+' && k + 8 <= body.length -> {
                    text.append(codePoint(body.substring(k + 2, k + 8).toInt(16))); k += 8
                }
                ch == '\\' && k + 5 <= body.length -> { text.append(body.substring(k + 1, k + 5).toInt(16).toChar()); k += 5 }
                else -> { text.append(ch); k++ }
            }
        }
        "'" + text.toString().replace("'", "''") + "'"
    }

    /** A number as SQL writes it. */
    private val NUMBER = Regex("""[+-]?([0-9]+(\.[0-9]*)?|\.[0-9]+)([eE][+-]?[0-9]+)?""")

    private val UNICODE_STRING = Regex("""\bU&'((?:[^']|'')*+)'""")

    private val CONSTRAINT_START = setOf("CONSTRAINT", "PRIMARY", "UNIQUE", "CHECK", "FOREIGN", "EXCLUDE")

    /** MySQL: indexes stand inside CREATE TABLE. */
    private val MYSQL_CONSTRAINT_START = CONSTRAINT_START + setOf("KEY", "INDEX", "FULLTEXT", "SPATIAL")
    private val COLUMN_KEYWORDS = setOf("CONSTRAINT", "PRIMARY", "NOT", "NULL", "UNIQUE", "CHECK", "DEFAULT", "COLLATE", "REFERENCES", "GENERATED", "AS")
    private val H2_COLUMN_KEYWORDS = COLUMN_KEYWORDS + setOf("COMMENT", "ON", "INVISIBLE", "VISIBLE", "SELECTIVITY")

    /** Oracle: constraint states and column options. */
    private val ORACLE_STATES = setOf("ENABLE", "DISABLE", "VALIDATE", "NOVALIDATE", "RELY", "NORELY", "VISIBLE", "INVISIBLE", "USING")
    private val ORACLE_COLUMN_KEYWORDS = COLUMN_KEYWORDS + ORACLE_STATES

    /** SQL Server: identity, clustering of keys, column options. */
    private val SQL_SERVER_COLUMN_KEYWORDS = COLUMN_KEYWORDS + setOf("IDENTITY", "ROWGUIDCOL", "SPARSE", "FILESTREAM", "MASKED", "PERSISTED", "FOREIGN", "WITH", "INDEX")

    /** What ends the expression of a computed column of SQL Server. */
    private val COMPUTED_ENDS = setOf("CONSTRAINT", "PRIMARY", "UNIQUE", "CHECK", "REFERENCES", "FOREIGN", "INDEX")

    /** What may follow an index behind a column of SQL Server. */
    private val AFTER_COLUMN_INDEX = setOf("CONSTRAINT", "PRIMARY", "NOT", "NULL", "DEFAULT", "CHECK", "REFERENCES", "FOREIGN", "INDEX")
    private val MYSQL_COLUMN_KEYWORDS = COLUMN_KEYWORDS + setOf("CHARACTER", "CHARSET", "AUTO_INCREMENT", "COMMENT", "ON", "INVISIBLE", "VISIBLE",
        "KEY", "SRID", "STORAGE", "COLUMN_FORMAT", "ENGINE_ATTRIBUTE", "SECONDARY_ENGINE_ATTRIBUTE")
    private val SILENT = setOf("SET", "RESET", "SELECT", "BEGIN", "COMMIT", "END", "ROLLBACK", "START", "SAVEPOINT", "RELEASE", "PRAGMA",
        "ANALYZE", "VACUUM", "REINDEX", "REFRESH", "CLUSTER", "CHECKPOINT", "DISCARD", "LOCK", "SECURITY",
        "UNLOCK", "USE", "FLUSH")

    /** Behind it stands a password. */
    private val SECRET = Regex("password|passwd|pwd|identified|secret|addlogin|srvlogin", RegexOption.IGNORE_CASE)

    /** Modes of MySQL and MariaDB under which a routine reads differently. */
    private val SQL_MODES = Regex("ANSI|ORACLE|PIPES_AS_CONCAT|NO_BACKSLASH_ESCAPES", RegexOption.IGNORE_CASE)

    private val GRANTS = setOf("GRANT", "REVOKE", "DENY")
    private val USUAL_GRANT = Regex(
        """(GRANT|REVOKE) (ALL|USAGE) ON SCHEMA "?public"? (TO|FROM) (PUBLIC|postgres|pg_database_owner)""", RegexOption.IGNORE_CASE,
    )

    /** What `CREATE` makes that is no routine, although a word such as `event` or `type` may follow. */
    private val NO_ROUTINE = setOf("TABLE", "VIEW", "INDEX", "SEQUENCE", "SYNONYM")

    /** What ends the tables of a `FROM`. */
    private val FROM_ENDS = listOf("WHERE", "GROUP", "HAVING", "ORDER", "LIMIT", "OFFSET", "FETCH", "WINDOW", "UNION", "INTERSECT", "EXCEPT")

    /** Roles that every database has. */
    private val EVERYWHERE = setOf("public", "postgres", "current_user", "session_user", "current_role", "dbo", "guest")

    private val QUOTED_NAME = Regex("^\"(?:[^\"]|\"\")++\"")

    /** Of the second block with the same name. */
    private val NUMBER_BEHIND = Regex(""" \d+$""")
    private val TRAILING_WITH = Regex("""\s+WITH$""", RegexOption.IGNORE_CASE)

    /** The heading SQL Server Management Studio writes before every object. */
    private val SSMS_HEADING = Regex("""^/\*{4,}\s*Object:""")

    /** Options of the T-SQL statement `SET`. */
    private val SESSION_OPTIONS = arrayOf(
        "ANSI_DEFAULTS", "ANSI_NULLS", "ANSI_NULL_DFLT_ON", "ANSI_PADDING", "ANSI_WARNINGS", "ARITHABORT", "CONCAT_NULL_YIELDS_NULL", "DATEFORMAT",
        "IDENTITY_INSERT", "LANGUAGE", "NOCOUNT", "NOEXEC", "NUMERIC_ROUNDABORT", "QUOTED_IDENTIFIER", "TRANSACTION", "XACT_ABORT",
    )

    /** Stands for the table of a `REVOKE` on the schema `public` for everyone, until a `GRANT` takes it back. */
    private const val PUBLIC_REVOKED = "schema public"
    private val DEFINITIONS = setOf("TABLE", "INDEX", "TYPE", "SEQUENCE", "ROLE")
    private val DATA = setOf("INSERT", "UPDATE", "DELETE", "REPLACE", "COPY", "MERGE", "UPSERT", "TRUNCATE", "BULK")

    /**
     * Whether the element of an index (its [tokens]) has a collation or a place of the NULLs that differs from the usual
     * one; the model has no field for either (#118). [usualCollation]: the one the element has without `COLLATE`, null:
     * any `COLLATE` differs. [nullsHigh]: NULLs count as larger than every value (PostgreSQL), so they come last in
     * ascending order; elsewhere they count as smaller.
     */
    internal fun losesOrdering(tokens: List<Token>, usualCollation: String?, nullsHigh: Boolean): Boolean {
        var depth = 0
        var collation: String? = null
        var nullsFirst: Boolean? = null
        var descending = false
        for ((k, t) in tokens.withIndex()) {
            if (t.isSymbol("(")) depth++
            if (t.isSymbol(")")) depth--
            if (depth > 0) continue
            when {
                t.isWord("COLLATE") -> {
                    var n = k + 1
                    while (tokens.getOrNull(n + 1)?.isSymbol(".") == true) n += 2
                    collation = tokens.getOrNull(n)?.name
                }
                t.isWord("DESC") -> descending = true
                t.isWord("NULLS") -> nullsFirst = tokens.getOrNull(k + 1)?.isWord("FIRST")
            }
        }
        return (collation != null && !collation.equals(usualCollation, ignoreCase = true)) ||
            (nullsFirst != null && nullsFirst != (descending == nullsHigh))
    }

    /** A statement: its tokens with comments, and those without. */
    private class Statement(val tokens: List<Token>) {
        val code = tokens.filter { !it.isComment }
        val line get() = code.first().line
    }

    /** Position in the code tokens of a statement or part of it. */
    private class Cursor(val sql: String, val t: List<Token>, var k: Int = 0) {
        fun peek(offset: Int = 0) = t.getOrNull(k + offset)
        fun at(vararg words: String) = words.withIndex().all { (i, w) -> peek(i)?.isWord(w) == true }
        fun accept(vararg words: String) = at(*words).also { if (it) k += words.size }
        fun isSymbol(s: String) = peek()?.isSymbol(s) == true
        fun acceptSymbol(s: String) = isSymbol(s).also { if (it) k++ }
        val done get() = k >= t.size
        fun next(): Token = t.getOrNull(k++) ?: throw IllegalArgumentException("unexpected end")
        fun rest(): List<Token> = t.subList(minOf(k, t.size), t.size)
        fun restText(): String = SqlTokens.text(sql, rest())

        /** The tokens inside the parentheses at the cursor; moves behind them. */
        fun group(): List<Token> {
            require(isSymbol("(")) { "( expected" }
            val close = SqlTokens.closing(t, k)
            return t.subList(k + 1, close).also { k = close + 1 }
        }
    }

    private class Fk(
        val name: String?, val writtenName: String?, val child: Holder, val columns: List<String>, val parentSchema: String?, val parentName: String,
        val parentColumns: List<String>, val onUpdate: ReferentialAction?, val onDelete: ReferentialAction?, val line: Int,
    )

    /** [external]: a table of the model the script is added to, as it was before (not part of the result). */
    private class Holder(var table: Table, val external: Table? = null) {
        val fks = mutableListOf<Fk>()

        /** Attached as a partition (pg_dump: CREATE TABLE, then ALTER TABLE … ATTACH PARTITION): left out at the end. */
        var partition = false

        /** The schemas the script had set when it created the table, if the first is not the usual one. */
        var searched = emptyList<String>()

        /** The schemas the script had set when it wrote the USING and the WITH CHECK of a policy (by its ID), like [searched]. */
        val usingSearched = mutableMapOf<String, List<String>>()
        val checkSearched = mutableMapOf<String, List<String>>()

        fun rowSecurity(change: (RowSecurity) -> RowSecurity) {
            table = table.copy(rowSecurity = change(table.rowSecurity))
        }
    }

    private class Reader(source: String, val database: Database, val existing: List<Table>, val defaultSchema: String?) {
        private val config = DialectConfig.of(database)

        /** MySQL and MariaDB. */
        private val mysql = config.family == "mysql"
        private val mariadb = database == Database.MARIADB
        private val h2 = database == Database.H2
        private val oracle = database == Database.ORACLE
        private val sqlServer = database == Database.SQLSERVER
        private val sqlite = database == Database.SQLITE
        private val sql: String
        private val copies: Int

        /**
         * Oracle: the script ends PL/SQL blocks with `/` lines, SQL Server: batches with `GO` lines (both become `;`), so a
         * routine ends only there.
         */
        private var slashScript = false

        /** Lines (from 1) with only `/` or `GO`, where routines end. */
        private val slashLines: Set<Int> = source.split("\n").withIndex()
            .filter { (oracle && it.value.trim() == "/") || (sqlServer && GO.matches(it.value)) }.map { it.index + 1 }.toSet()

        /** MySQL and MariaDB: lines between `DELIMITER $$` and `DELIMITER ;`, and where the delimiters stand: only there a routine ends. */
        private val delimitedLines: Set<Int>
        private val delimiters: Set<Int>

        /** SQL Server: identity columns with another start or step than (1,1). */
        private val identitySteps = mutableListOf<String>()

        /** H2 and Oracle store unquoted names in upper case; the model keeps them as the database import reads them. */
        private val upperNames = if (h2) H2Spelling.names else if (oracle) OracleSpelling.names else null
        private fun modelSql(text: String) = upperNames?.modelSql(text) ?: text
        private val constraintStart = if (mysql) MYSQL_CONSTRAINT_START else CONSTRAINT_START
        private val columnKeywords = if (mysql) MYSQL_COLUMN_KEYWORDS else if (h2) H2_COLUMN_KEYWORDS else if (oracle) ORACLE_COLUMN_KEYWORDS
        else if (sqlServer) SQL_SERVER_COLUMN_KEYWORDS else COLUMN_KEYWORDS
        init {
            val code = if (mysql) mysqlCode(source) else null
            val (text, count) = code?.let { it.text to 0 } ?: clean(source, h2, oracle, sqlServer)
            slashScript = slashLines.isNotEmpty()
            sql = text
            copies = count
            delimitedLines = code?.lines.orEmpty()
            delimiters = code?.ends.orEmpty()
        }

        /** SQLite keeps `--` comments; databases with `COMMENT ON` get comments from there. */
        private val inlineComments = !config.features.comments
        private val postgres = database == Database.POSTGRESQL

        /** Written by pg_dump, by its heading. */
        private val dump = postgres && "-- PostgreSQL database dump" in source
        private val serialOf = config.types.autoIncrement.entries.associate { (serial, base) -> base to serial }

        private val warnings = mutableListOf<String>()
        private var nextId = 0
        private fun id(prefix: String) = prefix + ++nextId
        private fun warn(line: Int?, text: String) {
            warnings += if (line == null) text else Txt.ddlImporter.atLine(line = line, text = text)
        }

        private var constraintComments = 0
        private val tables = LinkedHashMap<String, Holder>()
        private val sequencesOwned = mutableMapOf<String, Pair<String, String>>()
        private val sequences = mutableListOf<Pair<String, String>>()
        private val own = ScriptObjects(database)
        private val schemas = linkedMapOf<String, String>()
        private val roles = mutableSetOf<String>()
        private val grantees = linkedSetOf<String>()
        private val passwords = linkedSetOf<String>()
        private val secured = mutableListOf<String>()
        private val policies = mutableListOf<String>()
        private val partitions = mutableListOf<String>()

        /** Keys of the partitions. */
        private val partitionTables = mutableSetOf<String>()
        private val partitioned = mutableListOf<String>()
        private val virtualTables = mutableListOf<String>()
        private val synonyms = mutableListOf<String>()
        private val others = mutableListOf<String>()
        private var data = 0
        private val extensions = linkedSetOf<String>()

        /** Schema of unqualified names: the last `SET search_path` (or the like) of the script; `null` = not known. */
        private var currentSchema: String? = defaultSchema?.ifBlank { null }

        /** The schemas of the last `SET search_path`, [currentSchema] first. */
        private var searchPath = emptyList<String>()

        /** The statement that set it, if it is not the usual schema: own SQL needs it too, since the names in it stay as they are. MySQL: `SET sql_mode`. */
        private var schemaSetting: String? = null

        init {
            existing.forEach { tables[key(schemaOf(it.schema), it.name)] = Holder(it, external = it) }
        }

        fun read(): DbImportResult {
            for (statement in statements()) {
                try {
                    statement(statement)
                } catch (e: RuntimeException) {
                    warn(statement.line, Txt.ddlImporter.statementNotUnderstoodSkipped(statement = start(statement)))
                }
            }
            serials()
            if (postgres || h2) tables.values.filter { it.searched.isNotEmpty() && it.external == null }.forEach { qualify(it, it.searched) }
            if (mysql) tables.values.filter { it.external == null }.forEach(::dropForeignKeyIndexes)
            if (h2) dropMaterializedStorage()
            if (oracle) tables.values.filter { it.external == null }.forEach(::dropKeyIndexes)
            if (sqlServer) tables.values.filter { it.external == null }.forEach(::sqlServerUniques)
            if (identitySteps.isNotEmpty()) warn(null, Txt.sqlServerImporter.identityStartStepNotTaken(columns = identitySteps.joinToString(", ")))
            if (postgres) tables.values.filter { it.external == null }.forEach { h ->
                h.usingSearched.forEach { (id, schemas) -> changePolicy(h, id) { it.copy(using = qualified(it.using, schemas, relations = true)) } }
                h.checkSearched.forEach { (id, schemas) -> changePolicy(h, id) { it.copy(check = qualified(it.check, schemas, relations = true)) } }
            }
            tables.filterValues { it.partition }.forEach { (key, holder) ->
                val name = display(holder.table.schema to holder.table.name)
                holder.table.rowSecurity.let { if (it.enabled || it.forced) secured += name }
                holder.table.rowSecurity.policies.forEach { policies += display(holder.table.schema to it.name) + " (${holder.table.name})" }
                partitions += display(holder.table.schema to holder.table.name)
                partitionTables += key
            }
            tables.values.removeAll { it.partition }
            val relationships = tables.values.flatMap { foreignKeys(it) }
            tables.values.filter { it.external != null && it.table != it.external }.forEach {
                warn(null, Txt.ddlImporter.changesExistingTableNotTaken(tableName = it.table.name))
            }
            val sqlBlocks = sqlBlocks()
            report()
            val diagram = Diagram(tables = tables.values.filter { it.external == null }.map { it.table }, relationships = relationships, database = database, extensions = extensions.toList(), sqlBlocks = sqlBlocks)
            return DbImportResult(withDefaultSchema(diagram), warnings)
        }

        /** Tables of the default schema lose their own; a new model gets its default from the script. */
        private fun withDefaultSchema(d: Diagram): Diagram = when {
            defaultSchema.isNullOrBlank() && existing.isEmpty() -> d.withDefaultSchemaOfTables(currentSchema ?: config.identifiers.defaultSchema)
            else -> d.copy(defaultSchema = defaultSchema, tables = d.tables.map { if (it.schema == defaultSchema) it.copy(schema = null) else it })
        }

        private fun start(s: Statement): String {
            // a password and what follows stay out of the notes
            val secret = s.code.indexOfFirst { SECRET.containsMatchIn(it.text) }
            val shown = if (secret < 0) s.code else s.code.take(if (s.code[secret].kind == Token.Kind.WORD) secret + 1 else secret)
            val text = SqlTokens.text(sql, shown).replace(Regex("""\s+"""), " ") + if (secret < 0) "" else " …"
            return if (text.length > 60) text.take(60) + " …" else text
        }

        // ------------------------------------------------------------ Statements

        /** Splits at `;`; bodies of triggers and SQL functions (`BEGIN … END`) stay whole. */
        private fun statements(): List<Statement> {
            val result = mutableListOf<Statement>()
            var current = mutableListOf<Token>()
            var depth = 0
            var block = 0
            var routine = false
            var opened = false
            var lastEnd = -1
            // the first tokens of the current statement without comments (all of them would make long INSERTs quadratic)
            val code = mutableListOf<Token>()
            val tokens = SqlTokens.tokenize(sql, mysql)
            for ((i, t) in tokens.withIndex()) {
                fun next(): Token? = (i + 1 until tokens.size).firstOrNull { !tokens[it].isComment }?.let { tokens[it] }
                fun nextIs(vararg words: String): Boolean = next()?.let { next -> words.any { next.isWord(it) } } == true
                // a comment behind the `;` of the previous statement belongs to it, not to the next one
                if (t.isComment && current.isEmpty() && t.line == lastEnd) continue
                // SQL Server needs no `;` between statements
                if (sqlServer && !routine && depth <= 0 && code.isNotEmpty() && startsStatement(code, current, t, ::next)) {
                    result += Statement(current)
                    current = mutableListOf()
                    code.clear()
                    depth = 0
                }
                // MySQL: CREATE DEFINER=`root`@`%` TRIGGER …
                // … but not CREATE TABLE event (type …)
                if (!t.isComment && code.size in 1..8 && code.none { c -> NO_ROUTINE.any { c.isWord(it) } } && (code[0].isWord("CREATE") || (sqlServer && code.size == 1 && code[0].isWord("ALTER"))) &&
                    (t.isWord("TRIGGER") || t.isWord("FUNCTION") || t.isWord("PROCEDURE") || (mysql && t.isWord("EVENT")) || (sqlServer && t.isWord("PROC")) ||
                        (oracle && (t.isWord("PACKAGE") || (slashScript && t.isWord("TYPE")))) || (mariadb && t.isWord("PACKAGE")))) {
                    // a package has an END, but no BEGIN
                    if (mariadb && !routine && t.isWord("PACKAGE")) block = 1
                    routine = true
                }
                // Oracle with `/` lines, SQL Server with `GO` lines, MySQL with another delimiter: a routine ends there, not at the `;` inside
                val delimited = routine && t.line in delimitedLines
                val wholeBatch = routine && (slashScript || delimited)
                when {
                    t.isSymbol("(") -> depth++
                    t.isSymbol(")") -> depth--
                    wholeBatch -> Unit
                    routine && ((t.isWord("BEGIN") && opensBlock(current, depth, block, next())) || (block > 0 && t.isWord("CASE") && current.lastOrNull { !it.isComment }?.isWord("END") != true)) -> {
                        block++
                        opened = true
                    }
                    // END IF; closes no BEGIN (SQL Server has no END IF, but may go on with an IF after an END)
                    routine && block > 0 && t.isWord("END") && !(sqlite && next()?.isSymbol("=") == true) && (sqlServer || !nextIs("IF", "LOOP", "WHILE", "REPEAT", "FOR")) -> block--
                }
                val ends = if (delimited) t.isSymbol(";") && t.start in delimiters
                else if (wholeBatch) t.isSymbol(";") && t.line in slashLines
                // T-SQL without GO lines: a body that is no BEGIN … END reaches to the end of the script
                else t.isSymbol(";") && depth <= 0 && block == 0 && !(sqlServer && routine && !opened)
                if (ends) {
                    if (current.any { !it.isComment }) result += Statement(current)
                    current = mutableListOf()
                    code.clear()
                    depth = 0
                    block = 0
                    routine = false
                    opened = false
                    lastEnd = t.line
                } else {
                    current += t
                    if (!t.isComment && code.size <= 8) code += t
                }
            }
            if (current.any { !it.isComment }) result += Statement(current)
            return result
        }

        /** Whether a `BEGIN` opens a block; [depth]: open parentheses, [block]: open blocks. */
        private fun opensBlock(current: List<Token>, depth: Int, block: Int, next: Token?): Boolean = when {
            // a parameter or column of the name
            depth > 0 || current.lastOrNull { !it.isComment }?.isSymbol(".") == true -> false
            postgres -> next?.isWord("ATOMIC") == true
            // UPDATE t SET begin = 1 within the only block a trigger has
            sqlite -> block == 0
            sqlServer -> next == null || listOf("TRAN", "TRANSACTION", "DISTRIBUTED").none { next.isWord(it) }
            else -> true
        }

        /**
         * SQL Server: whether [t] begins a new statement behind [current], without a `;` between them; [code]: the first
         * tokens of [current] without comments.
         */
        private fun startsStatement(code: List<Token>, current: List<Token>, t: Token, next: () -> Token?): Boolean {
            val first = code[0]
            val nextIs = { words: Array<out String> -> next()?.let { n -> words.any { n.isWord(it) } } == true }
            val definition = (first.isWord("CREATE") || first.isWord("ALTER")) && code.any { c -> DEFINITIONS.any { c.isWord(it) } } && code.none { it.isWord("VIEW") }
            if (definition || first.isWord("EXEC") || first.isWord("EXECUTE")) {
                val previous = current.last { !it.isComment }
                when {
                    t.isWord("PRINT") || t.isWord("DECLARE") || t.isWord("RAISERROR") || t.isWord("COMMIT") || t.isWord("SELECT") || t.isWord("BEGIN") -> return true
                    // not ON UPDATE CASCADE
                    t.isWord("UPDATE") || t.isWord("DELETE") -> return !previous.isWord("ON")
                    // not DROP COLUMN IF EXISTS c
                    t.isWord("IF") -> return !(nextIs(arrayOf("EXISTS")) && (previous.isWord("COLUMN") || previous.isWord("CONSTRAINT")))
                    // not ON DELETE SET NULL, ALTER TABLE t SET (…)
                    t.isWord("SET") -> return nextIs(SESSION_OPTIONS) || next()?.isSymbol("@") == true || next()?.text?.startsWith("@") == true
                    // IF … BEGIN ALTER TABLE … END, not a computed column with CASE … END
                    t.isWord("END") || t.isWord("ELSE") -> return current.none { it.isWord("CASE") }
                }
            }
            // IF … EXEC(…) stays one, but a comment behind IF … PRINT '…' is a statement of its own
            if (first.isWord("IF") && (t.isWord("EXEC") || t.isWord("EXECUTE"))) {
                val comment = next()?.name?.lowercase() in setOf("sys", "sp_addextendedproperty")
                return comment && current.any { c -> listOf("PRINT", "RAISERROR", "SET", "EXEC", "EXECUTE").any { c.isWord(it) } }
            }
            return startsStatement(first, t, nextIs, afterOr = code.size == 2 && code[1].isWord("OR"),
                granteeNamed = GRANTS.any { first.isWord(it) } && current.any { it.isWord("TO") || it.isWord("FROM") })
        }

        private fun startsStatement(first: Token, t: Token, nextIs: (Array<out String>) -> Boolean, afterOr: Boolean, granteeNamed: Boolean): Boolean = when {
            // CREATE OR ALTER VIEW
            afterOr -> false
            // GRANT CREATE TABLE TO …: what stands before TO or FROM belongs to it
            GRANTS.any { first.isWord(it) } && !granteeNamed -> false
            // not WITH GRANT OPTION, REVOKE GRANT OPTION FOR
            GRANTS.any { t.isWord(it) } -> !nextIs(arrayOf("OPTION"))
            t.isWord("CREATE") -> true
            t.isWord("BULK") -> nextIs(arrayOf("INSERT"))
            t.isWord("INSERT") -> !first.isWord("BULK")
            // not ALTER TABLE t ALTER COLUMN c, ALTER TABLE t DROP CONSTRAINT c
            t.isWord("ALTER") || t.isWord("DROP") -> nextIs(arrayOf("TABLE", "VIEW", "INDEX", "PROCEDURE", "PROC", "FUNCTION", "TRIGGER"))
            t.isWord("EXEC") || t.isWord("EXECUTE") -> true
            else -> false
        }

        private fun statement(s: Statement) {
            val c = Cursor(sql, s.code)
            val first = c.peek()!!
            val word = first.text.uppercase()
            when {
                first.kind != Token.Kind.WORD -> other(s)
                word == "CREATE" -> create(s, c.also { it.k = 1 })
                word == "ALTER" -> alter(s, c.also { it.k = 1 })
                word == "COMMENT" && c.at("COMMENT", "ON") -> comment(s, c.also { it.k = 2 })
                word in DATA -> data++
                // the Oracle export writes this one itself, for a foreign key into another schema
                oracle && c.at("GRANT", "REFERENCES", "ON") -> Unit
                postgres && usualGrant(s) -> if (!dump && s.code.last().isWord("PUBLIC")) {
                    if (word == "REVOKE") own.addRight(SqlTokens.text(sql, s.code), null, PUBLIC_REVOKED) else own.dropRights(PUBLIC_REVOKED)
                }
                word in GRANTS -> grant(s)
                sqlServer && word == "DISABLE" && c.accept("DISABLE", "TRIGGER") -> extend(s, ScriptObjects.Kind.TRIGGER, triggerName(c).key)
                sqlServer && c.at("ENABLE", "TRIGGER") -> Unit
                word == "DROP" -> drop(c.also { it.k = 1 })
                word == "SET" || word == "RESET" -> sessionSchema(c)
                word in SILENT -> Unit
                // MySQL and MariaDB: DO evaluates expressions (mariadb-dump: DO SETVAL for sequences)
                mysql && word == "DO" -> Unit
                // SQL Server: variables, conditions (IF SCHEMA_ID(…) IS NULL EXEC(…)), messages
                sqlServer && word in setOf("DECLARE", "IF", "ELSE", "PRINT", "RAISERROR") -> Unit
                sqlServer && (word == "EXEC" || word == "EXECUTE") -> execute(s, c.also { it.k = 1 })
                else -> other(s)
            }
        }

        /**
         * `GRANT`/`REVOKE … ON SCHEMA public` for everyone or the usual owners: pg_dump writes them by itself where the schema
         * has other rights than its version expects, also if nobody has ever granted anything. In a script written by hand a `REVOKE` for everyone that stays is meant.
         */
        private fun usualGrant(s: Statement): Boolean =
            USUAL_GRANT.matches(SqlTokens.text(sql, s.code).replace(Regex("""\s+"""), " "))

        /**
         * The schema of the names that follow: PostgreSQL `SET search_path TO a, b` (the first one that can hold tables)
         * and `SET SCHEMA 'a'`, H2 `SET SCHEMA a`, Oracle `ALTER SESSION SET CURRENT_SCHEMA = a`. Other settings do not matter.
         */
        private fun sessionSchema(c: Cursor) {
            if (mysql) {
                val mode = c.t.indexOfFirst { it.isWord("sql_mode") }.takeIf { it >= 0 && c.t.getOrNull(it + 1)?.isSymbol("=") == true } ?: return
                schemaSetting = c.t.getOrNull(mode + 2)?.takeIf { it.kind == Token.Kind.STRING && SQL_MODES.containsMatchIn(it.text) }?.let { "SET sql_mode = ${it.text}" }
                return
            }
            val reset = c.accept("RESET")
            if (!reset && !c.accept("SET")) return
            if (postgres && !c.accept("SESSION")) c.accept("LOCAL")
            val known = when {
                postgres -> c.accept("search_path") || (!reset && c.accept("SCHEMA"))
                h2 -> !reset && c.accept("SCHEMA")
                oracle -> !reset && c.accept("CURRENT_SCHEMA")
                else -> false
            }
            if (!known) return
            if (!c.acceptSymbol("=")) c.accept("TO")
            // DEFAULT and "$user" depend on the connection: the model's default schema, if it has one
            val setting = SqlTokens.text(sql, c.t)
            searchPath = if (reset || c.at("DEFAULT")) emptyList() else SqlTokens.splitTopLevel(c.rest()).mapNotNull { it.firstOrNull() }.map { ident(it) }.filter { it.isNotBlank() && !it.startsWith("pg_") }
            currentSchema = searchPath.firstOrNull()?.takeIf { it != "\$user" } ?: defaultSchema?.ifBlank { null }
            schemaSetting = setting.takeIf { !oracle && currentSchema != null && key(currentSchema, "") != key(null, "") }
        }

        /** `DROP TABLE|VIEW [IF EXISTS] a, b`: removes what the script created before (mysqldump creates views twice). */
        private fun drop(c: Cursor) {
            if (postgres && c.accept("EXTENSION")) {
                c.accept("IF", "EXISTS")
                do extensions -= ident(c.next()) while (c.acceptSymbol(","))
                return
            }
            if (postgres && c.accept("POLICY")) {
                c.accept("IF", "EXISTS")
                val name = ident(c.next())
                if (!c.accept("ON")) return
                val table = qualifiedName(c)
                table(table)?.rowSecurity { it.copy(policies = it.policies.filter { p -> p.name != name }) }
                if (key(table.first, table.second) in partitionTables) policies -= partitionPolicy(table, name)
                return
            }
            if (!(c.accept("TABLE") || c.accept("VIEW") || c.accept("MATERIALIZED", "VIEW"))) {
                val kind = objectKind(c) ?: return
                c.accept("IF", "EXISTS")
                do {
                    val key = objectKey(kind, c) ?: return
                    own.drop(kind, key)
                    sequences.removeAll { kind == ScriptObjects.Kind.SEQUENCE && it.second == key }
                } while (c.acceptSymbol(","))
                return
            }
            c.accept("IF", "EXISTS")
            while (!c.done && c.peek()!!.kind != Token.Kind.SYMBOL) {
                val name = qualifiedName(c)
                if (table(name)?.external != null) {
                    warn(null, Txt.ddlImporter.existsModelNotDropped(name = display(name)))
                } else {
                    tables.remove(key(name.first, name.second))
                    own.dropTable(key(name.first, name.second))
                }
                if (!c.acceptSymbol(",")) break
            }
        }

        private fun other(s: Statement) {
            others += Txt.ddlImporter.line(text = start(s), line = s.line)
        }

        private fun create(s: Statement, c: Cursor) {
            c.accept("OR", "REPLACE")
            if (sqlServer) c.accept("OR", "ALTER")
            var unlogged = false
            while (true) {
                when {
                    c.accept("TEMP") || c.accept("TEMPORARY") || c.accept("GLOBAL") || c.accept("LOCAL") ||
                        c.accept("RECURSIVE") || c.accept("CONSTRAINT") -> Unit
                    c.accept("UNLOGGED") -> unlogged = true
                    // H2: CREATE CACHED TABLE, CREATE FORCE VIEW
                    h2 && (c.accept("CACHED") || c.accept("MEMORY") || c.accept("FORCE")) -> Unit
                    // Oracle: CREATE OR REPLACE FORCE EDITIONABLE VIEW
                    oracle && (c.accept("FORCE") || c.accept("NOFORCE") || c.accept("NO", "FORCE") || c.accept("EDITIONABLE") ||
                        c.accept("NONEDITIONABLE") || c.accept("EDITIONING")) -> Unit
                    // MySQL: CREATE ALGORITHM=UNDEFINED DEFINER=`root`@`%` SQL SECURITY DEFINER VIEW …
                    mysql && c.accept("ALGORITHM") -> { c.acceptSymbol("="); c.next() }
                    mysql && c.accept("DEFINER") -> {
                        c.acceptSymbol("=")
                        c.next()
                        if (c.acceptSymbol("@")) c.next()
                        // CURRENT_USER()
                        if (c.isSymbol("(")) c.group()
                    }
                    mysql && c.accept("SQL", "SECURITY") -> c.next()
                    else -> break
                }
            }
            val head = c.k
            if (c.at("TABLE") || c.rest().take(4).any { it.isWord("INDEX") }) own.usedByTables(s.code)
            when {
                c.accept("TABLE") -> createTable(s, c, unlogged)
                h2 && (c.at("UNIQUE") || c.at("HASH") || c.at("SPATIAL")) -> {
                    // H2: CREATE [UNIQUE [NULLS [NOT] DISTINCT]] [HASH | SPATIAL] INDEX
                    val unique = c.accept("UNIQUE")
                    val nullsNotDistinct = c.accept("NULLS", "NOT", "DISTINCT").also { if (!it) c.accept("NULLS", "DISTINCT") }
                    val method = if (c.accept("HASH")) "hash" else if (c.accept("SPATIAL")) "spatial" else null
                    require(c.accept("INDEX"))
                    createIndex(s, c, unique, method, nullsNotDistinct)
                }
                sqlServer && (c.at("UNIQUE") || c.at("CLUSTERED") || c.at("NONCLUSTERED")) -> {
                    // SQL Server: CREATE [UNIQUE] [CLUSTERED | NONCLUSTERED] INDEX
                    val unique = c.accept("UNIQUE")
                    val method = if (c.accept("CLUSTERED")) "clustered" else null.also { c.accept("NONCLUSTERED") }
                    require(c.accept("INDEX"))
                    createIndex(s, c, unique, method)
                }
                c.accept("UNIQUE", "INDEX") -> createIndex(s, c, unique = true)
                oracle && c.accept("BITMAP", "INDEX") -> createIndex(s, c, unique = false, method = "bitmap")
                c.accept("INDEX") -> createIndex(s, c, unique = false)
                mysql && c.accept("FULLTEXT", "INDEX") -> createIndex(s, c, unique = false, method = "fulltext")
                mysql && c.accept("SPATIAL", "INDEX") -> createIndex(s, c, unique = false, method = "spatial")
                c.accept("MATERIALIZED", "VIEW") -> createView(s, c, materialized = true)
                c.accept("VIEW") -> createView(s, c, materialized = false)
                c.accept("SEQUENCE") -> createSequence(s, c)
                c.accept("VIRTUAL", "TABLE") -> { c.accept("IF", "NOT", "EXISTS"); virtualTables += display(qualifiedName(c)) }
                c.accept("TRIGGER") -> trigger(s, c, head)
                postgres && c.accept("EVENT", "TRIGGER") -> qualifiedName(c).let { own.add(ScriptObjects.Kind.TRIGGER, key(it.first, it.second), it.second, it.second, objectSql(s, it.second, head), schemaSetting) }
                postgres && c.accept("POLICY") -> createPolicy(s, c)
                (mysql && c.accept("AGGREGATE", "FUNCTION")) || c.accept("FUNCTION") || c.accept("PROCEDURE") || (sqlServer && c.accept("PROC")) || c.accept("AGGREGATE") || c.accept("EVENT") -> {
                    ownObject(s, c, ScriptObjects.Kind.ROUTINE, head)
                }
                c.accept("TYPE") || c.accept("DOMAIN") -> ownObject(s, c, ScriptObjects.Kind.TYPE, head)
                (postgres && !c.at("USER", "MAPPING") && (c.accept("USER") || c.accept("GROUP"))) || c.accept("ROLE") -> role(s, c)
                // H2: functions are aliases of Java methods; users are not part of a model
                h2 && c.accept("ALIAS") -> ownObject(s, c, ScriptObjects.Kind.ROUTINE, head)
                h2 && c.accept("USER") -> Unit
                (oracle || mariadb) && c.accept("PACKAGE") -> ownObject(s, c, ScriptObjects.Kind.ROUTINE, head)
                oracle && (c.accept("SYNONYM") || c.accept("PUBLIC", "SYNONYM")) -> synonyms += display(qualifiedName(c))
                oracle && (c.accept("USER") || c.accept("DIRECTORY") || c.accept("DATABASE", "LINK")) -> Unit
                postgres && c.accept("EXTENSION") -> extension(s, c)
                c.accept("SCHEMA") -> schema(s, c)
                c.accept("DATABASE") -> Unit
                // without what follows: it may be a password
                c.at("USER") || c.at("LOGIN") -> others += Txt.ddlImporter.line(text = SqlTokens.text(sql, s.code.take(head + 2)), line = s.line)
                else -> other(s)
            }
        }

        // ------------------------------------------------------------ Own SQL

        /** The kind of object that `ALTER`, `DROP` or `COMMENT ON` is about; the cursor moves behind it. */
        private fun objectKind(c: Cursor): ScriptObjects.Kind? = when {
            c.accept("TYPE") || c.accept("DOMAIN") -> ScriptObjects.Kind.TYPE
            c.accept("SEQUENCE") -> ScriptObjects.Kind.SEQUENCE
            c.accept("EVENT", "TRIGGER") || c.accept("TRIGGER") -> ScriptObjects.Kind.TRIGGER
            listOf("FUNCTION", "PROCEDURE", "PROC", "ROUTINE", "AGGREGATE", "EVENT", "PACKAGE", "ALIAS").any { c.accept(it) } -> ScriptObjects.Kind.ROUTINE
            c.accept("ROLE") || (postgres && (c.accept("USER") || c.accept("GROUP"))) -> ScriptObjects.Kind.ROLE
            else -> null
        }

        /** The object at the cursor, which moves behind its name; `null` for a part of one (`PACKAGE BODY`). */
        private fun objectKey(kind: ScriptObjects.Kind, c: Cursor): String? = when (kind) {
            ScriptObjects.Kind.ROLE -> ident(c.next()).lowercase()
            ScriptObjects.Kind.TRIGGER -> triggerName(c).key
            else -> if (oracle && c.at("BODY") && c.peek(1)?.isSymbol(".") != true) null else qualifiedName(c).let { key(it.first, it.second) } + if (kind == ScriptObjects.Kind.ROUTINE) parameters(c) else ""
        }

        /** PostgreSQL has functions of the same name with other parameters. */
        private fun parameters(c: Cursor): String =
            if (postgres && c.isSymbol("(")) c.group().joinToString(" ", "(", ")") { it.text.lowercase() } else ""

        private class TriggerName(val key: String, val name: String, val title: String, val table: String?)

        /** `trigger (table)`, in the schema of its table, as the database import names it. */
        private fun triggerName(c: Cursor): TriggerName {
            c.accept("IF", "NOT", "EXISTS")
            val name = qualifiedName(c)
            val behind = c.k
            while (!c.done && !c.at("ON")) c.k++
            if (!c.accept("ON")) {
                c.k = behind
                return TriggerName(key(name.first, name.second), name.second, display(name), null)
            }
            val table = qualifiedName(c)
            // only in PostgreSQL a name may belong to triggers of several tables
            return TriggerName(
                if (postgres) key(table.first, table.second) + "." + name.second else key(name.first, name.second),
                name.second, display(table.first to name.second) + " (${table.second})", key(table.first, table.second),
            )
        }

        private fun trigger(s: Statement, c: Cursor, head: Int) {
            val t = triggerName(c)
            own.add(ScriptObjects.Kind.TRIGGER, t.key, t.name, t.title, objectSql(s, t.title, head), schemaSetting, t.table)
        }

        private fun ownObject(s: Statement, c: Cursor, kind: ScriptObjects.Kind, head: Int) {
            if (c.at("BODY") && c.peek(1)?.isSymbol(".") != true) {
                // PACKAGE BODY, TYPE BODY: goes with what it belongs to
                c.k++
                val name = qualifiedName(c)
                val key = key(name.first, name.second)
                val text = objectSql(s, display(name), head)
                if (!own.extend(kind, key, text, schemaSetting)) own.add(kind, key, name.second, display(name), text, schemaSetting)
                return
            }
            c.accept("IF", "NOT", "EXISTS")
            val name = qualifiedName(c)
            val key = key(name.first, name.second) + if (kind == ScriptObjects.Kind.ROUTINE) parameters(c) else ""
            val words = if (kind == ScriptObjects.Kind.TYPE) s.code.filter { it.kind == Token.Kind.WORD || it.kind == Token.Kind.QUOTED }.map { it.name.lowercase() }.toSet() else emptySet()
            val needsTable = words.isNotEmpty() && tables.values.any { it.table.name.lowercase() in words }
            own.add(kind, key, name.second, display(name), objectSql(s, display(name), head), schemaSetting, needsTable = needsTable)
        }

        /** Adds [s] to the block of the object it is about, if the script creates that. */
        private fun extend(s: Statement, kind: ScriptObjects.Kind, key: String) {
            own.extend(kind, key, SqlTokens.text(sql, s.code), schemaSetting)
        }

        /**
         * The text of a statement that creates [title], with the comments on the lines before it, but not the name the export writes there; [head]: the index of what it creates
         * (`FUNCTION`), before that MySQL names the owner (`DEFINER`), who is left out like every owner.
         */
        private fun objectSql(s: Statement, title: String, head: Int): String {
            val from = s.code[head].start
            val definer = if (mysql) (0 until head).firstOrNull { s.code[it].isWord("DEFINER") } else null
            val text = if (!mysql) SqlTokens.text(sql, s.code)
            else s.code.take(definer ?: head).joinToString("") { it.text + " " } + sql.substring(from, s.code.last().end)
            // SQL Server: ALTER PROCEDURE stands for the definition too, a CREATE before it for an empty one
            val created = if (sqlServer && s.code[0].isWord("ALTER")) "CREATE" + text.substring(5) else text
            val comments = commentsBefore(s).filterNot { it.commentText.replace(NUMBER_BEHIND, "") == title || it.commentText == title || SSMS_HEADING.containsMatchIn(it.text) }
            return comments.joinToString("") { it.text + "\n" } + created
        }

        /** [tokens] without passwords, whose owners ([who]) are noted. */
        private fun withoutPasswords(tokens: List<Token>, who: String, role: Boolean): String {
            val text = StringBuilder()
            var from = tokens.first().start
            var k = 0
            fun cut(first: Int, next: Int) {
                passwords += who
                text.append(sql.substring(from, tokens[first].start).trimEnd()).append(' ')
                from = tokens.getOrNull(next)?.start ?: tokens.last().end
                k = next
            }
            while (k < tokens.size) {
                val encrypted = if (tokens[k].isWord("ENCRYPTED") || tokens[k].isWord("UNENCRYPTED")) 1 else 0
                val value = tokens.getOrNull(k + encrypted + 1)
                when {
                    role && tokens.getOrNull(k + encrypted)?.isWord("PASSWORD") == true && (value?.kind == Token.Kind.STRING || value?.isWord("NULL") == true) -> cut(k, k + encrypted + 2)
                    // IDENTIFIED BY 'x', IDENTIFIED WITH plugin AS 'x' (MySQL, MariaDB, Oracle)
                    tokens[k].isWord("IDENTIFIED") && listOf("BY", "WITH", "VIA").any { tokens.getOrNull(k + 1)?.isWord(it) == true } -> cut(k, (k + 2 until tokens.size).firstOrNull { n -> tokens[n].isSymbol(",") || listOf("WITH", "REQUIRE", "ACCOUNT").any { tokens[n].isWord(it) } } ?: tokens.size)
                    else -> k++
                }
            }
            return text.append(sql, from, tokens.last().end).toString().trim().replace(" ,", ",").replace(TRAILING_WITH, "")
        }

        private fun role(s: Statement, c: Cursor) {
            c.accept("IF", "NOT", "EXISTS")
            val name = ident(c.next())
            // every server has it
            if (postgres && name == "postgres") return
            roles += name.lowercase()
            // MySQL: CREATE ROLE a, b@'%'
            c.rest().zipWithNext().forEach { (a, b) -> if (mysql && a.isSymbol(",")) roles += ident(b).lowercase() }
            own.add(ScriptObjects.Kind.ROLE, name.lowercase(), name, name, withoutPasswords(withoutOwner(s.code), name, role = true), null)
        }

        /** SQL Server: `CREATE ROLE r AUTHORIZATION owner`. */
        private fun withoutOwner(code: List<Token>): List<Token> = code.indexOfFirst { it.isWord("AUTHORIZATION") }.let { if (sqlServer && it > 0) code.take(it) else code }

        private fun schema(s: Statement, c: Cursor) {
            c.accept("IF", "NOT", "EXISTS")
            if (c.done || c.at("AUTHORIZATION")) return
            val name = c.next()
            schemas[ident(name)] = when {
                sqlServer -> SqlTokens.text(sql, withoutOwner(s.code))
                postgres || h2 -> "CREATE SCHEMA IF NOT EXISTS ${name.text}"
                else -> return
            }
        }

        private fun grant(s: Statement) {
            val on = s.code.indexOfFirst { it.isWord("ON") }
            val to = s.code.indexOfLast { it.isWord("TO") || it.isWord("FROM") }
            val names = if (to < 0) emptyList() else grantees(s.code.drop(to + 1))
            grantees += names
            // PostgreSQL: GRANT reader TO app
            if (postgres && on < 0 && to > 1) grantees += grantees(s.code.subList(1, to))
            val target = if (on < 0) null else runCatching {
                val c = Cursor(sql, s.code, on + 1)
                c.accept("TABLE")
                qualifiedName(c).takeIf { !c.isSymbol(",") }?.let { key(it.first, it.second) }
            }.getOrNull()
            own.addRight(withoutPasswords(s.code, names.joinToString(", "), role = false), schemaSetting, target)
        }

        /** `a, "b", 'c'@'%' WITH GRANT OPTION`: the names, without those every database has. */
        private fun grantees(tokens: List<Token>): List<String> = buildList {
            val c = Cursor(sql, tokens)
            do {
                c.accept("GROUP")
                if (c.done || c.peek()!!.kind !in setOf(Token.Kind.WORD, Token.Kind.QUOTED, Token.Kind.STRING)) break
                val name = ident(c.next())
                val host = if (mysql && c.acceptSymbol("@") && !c.done) "@" + ident(c.next()) else ""
                if (name.lowercase() !in EVERYWHERE && !name.startsWith("pg_")) add(name + host)
                while (!c.done && !c.isSymbol(",")) c.k++
            } while (c.acceptSymbol(","))
        }

        /** What the script creates besides the diagram, with notes about it. */
        private fun sqlBlocks(): List<SqlBlock> {
            own.removeFor(partitionTables, serialSequences)
            val views = tables.values.mapNotNull { h -> h.table.view?.let { h.table.name to it.sql } }
            val used = tables.values.mapNotNull { it.table.schema }.map { it.lowercase() }.toSet() + listOfNotNull(config.identifiers.defaultSchema)
            schemas.filterKeys { it.lowercase() !in used && own.names(it) }.forEach { (name, text) -> own.add(ScriptObjects.Kind.SCHEMA, name, name, name, text, null) }
            return own.blocks(views, Txt.ddlImporter.rights, Txt.ddlImporter.defaultRights) { id("s") }
        }

        /** The schema with a dot, the first of [schemas] that has [name] among [keys]; `null`: none has it, or the usual one, which needs no name. */
        private fun prefix(name: String, keys: Set<String>, schemas: List<String>): String? =
            schemas.firstOrNull { key(it, name) in keys }?.takeIf { key(it, "") != key(null, "") }?.let { config.naming.quote(it) + "." }

        /** For every token the index of the parenthesis around it, for a closing one that of its own opening one; -1: none. */
        private fun opening(code: List<Token>): IntArray {
            val open = mutableListOf(-1)
            return IntArray(code.size) { k ->
                open.last().also {
                    if (code[k].isSymbol("(")) open += k
                    if (code[k].isSymbol(")") && open.size > 1) open.removeLast()
                }
            }
        }

        /**
         * Where a table, a view or a function stands that a query in [code] reads: behind `FROM`, `JOIN` and the commas of a `FROM`, not behind the
         * `FROM` of `extract(year FROM a)` or `IS DISTINCT FROM b`. Names of a `WITH` in it are none of them.
         */
        private fun sources(code: List<Token>): Set<Int> {
            class Level(var query: Boolean, var from: Boolean, var expected: Boolean)
            val levels = mutableListOf(Level(query = false, from = false, expected = false))
            val opening = opening(code)
            // the names of WITH, each with the tokens where it hides a table: RECURSIVE its own query too, up to the end of the level
            val withNames = code.indices.mapNotNull { k ->
                if (!code[k].isWord("AS")) return@mapNotNull null
                val body = (k + 1 until code.size).firstOrNull { !code[it].isWord("NOT") && !code[it].isWord("MATERIALIZED") }?.takeIf { code[it].isSymbol("(") } ?: return@mapNotNull null
                // name AS (…), name (a, b) AS (…)
                val at = if (code.getOrNull(k - 1)?.isSymbol(")") == true) opening[k - 1] - 1 else k - 1
                val name = code.getOrNull(at)?.takeIf { it.kind == Token.Kind.WORD || it.kind == Token.Kind.QUOTED } ?: return@mapNotNull null
                val before = code.getOrNull(at - 1)
                if (before == null || !(before.isWord("WITH") || before.isWord("RECURSIVE") || before.isSymbol(","))) return@mapNotNull null
                val with = (at - 1 downTo 0).firstOrNull { opening[it] == opening[at] && code[it].isWord("WITH") } ?: return@mapNotNull null
                fun end(from: Int, level: Int) = (from until code.size).firstOrNull { code[it].isSymbol(")") && opening[it] == level } ?: code.size
                ident(name) to (if (code[with + 1].isWord("RECURSIVE")) at else end(body + 1, body))..end(body + 1, opening[at])
            }
            return buildSet {
                code.forEachIndexed { k, t ->
                    val level = levels.last()
                    when {
                        // FROM (a JOIN b ON …) goes on inside; a SELECT there starts anew
                        t.isSymbol("(") -> levels += Level(level.expected, level.expected, level.expected).also { level.expected = false }
                        t.isSymbol(")") -> if (levels.size > 1) levels.removeLast()
                        t.isSymbol(",") -> level.expected = level.from
                        t.isWord("SELECT") -> { level.query = true; level.from = false; level.expected = false }
                        // the commas between the rows are no commas of a FROM
                        t.isWord("VALUES") -> { level.from = false; level.expected = false }
                        t.isWord("FROM") -> if (level.query && code.getOrNull(k - 1)?.isWord("DISTINCT") != true) { level.from = true; level.expected = true }
                        t.isWord("JOIN") -> level.expected = true
                        FROM_ENDS.any { t.isWord(it) } -> { level.from = false; level.expected = false }
                        level.expected && !t.isWord("ONLY") && !t.isWord("LATERAL") -> {
                            if ((t.kind == Token.Kind.WORD || t.kind == Token.Kind.QUOTED) && withNames.none { (name, hides) -> name == ident(t) && k in hides }) add(k)
                            level.expected = false
                        }
                    }
                }
            }
        }

        /** [sql] with the schema before types, functions and sequences of the script, with [relations] also before its tables and views in subqueries. */
        private fun qualified(sql: String, schemas: List<String>, relations: Boolean = false): String {
            val types = own.keys(ScriptObjects.Kind.TYPE)
            val routines = own.keys(ScriptObjects.Kind.ROUTINE)
            val sequences = own.keys(ScriptObjects.Kind.SEQUENCE)
            fun prefix(name: String, keys: Set<String>) = prefix(name, keys, schemas)
            val code = SqlTokens.tokenize(sql).filter { !it.isComment }
            val sources = if (relations) sources(code) else emptySet()
            val opening = opening(code)

            // CAST(a AS type); anywhere else AS gives a name
            fun inCast(k: Int) = code.getOrNull(opening[k] - 1)?.isWord("CAST") == true
            val places = code.withIndex().mapNotNull { (k, t) ->
                val before = code.getOrNull(k - 1)
                val next = code.getOrNull(k + 1)
                val keys = when {
                    before?.isSymbol(".") == true || next?.isSymbol(".") == true -> null
                    t.kind == Token.Kind.WORD || t.kind == Token.Kind.QUOTED -> {
                        if (k in sources) (if (next?.isSymbol("(") == true) routines else tables.keys)
                        else if (before?.isSymbol("::") == true || (before?.isWord("AS") == true && inCast(k))) types
                        else if (before?.isWord("FOR") == true && code.getOrNull(k - 2)?.isWord("VALUE") == true) sequences
                        else if (next?.isSymbol("(") == true) routines else null
                    }
                    // nextval('s')
                    t.kind == Token.Kind.STRING && t.text.startsWith("'") && before?.isSymbol("(") == true &&
                        code.getOrNull(k - 2)?.let { f -> listOf("nextval", "currval", "setval").any { f.isWord(it) } } == true -> sequences
                    else -> null
                } ?: return@mapNotNull null
                if (t.kind == Token.Kind.STRING) prefix(t.name, keys)?.let { t.start + 1 to it.replace("'", "''") } else prefix(ident(t), keys)?.let { t.start to it }
            }
            return places.foldRight(sql) { (at, prefix), text -> text.substring(0, at) + prefix + text.substring(at) }
        }

        /**
         * The export writes tables without the `SET search_path` they were created under: types, functions and sequences of the script that they
         * use get their schema instead, the first of [schemas] that has them.
         */
        private fun qualify(holder: Holder, schemas: List<String>) {
            val types = own.keys(ScriptObjects.Kind.TYPE)
            fun prefix(name: String, keys: Set<String>) = prefix(name, keys, schemas)

            fun type(written: String): String {
                // the type has lost its quotes, unless something follows it: My State, "My State"[]
                val part = if (schemas.any { key(it, written) in types }) written else QUOTED_NAME.find(written)?.value ?: written.takeWhile { it !in " [(" }
                val name = part.removeSurrounding("\"").replace("\"\"", "\"")
                prefix(name, types)?.let { return it + config.naming.quote(name) + written.substring(part.length) }
                return prefix(name.lowercase(), types).orEmpty() + written
            }

            fun expression(sql: String) = qualified(sql, schemas)
            holder.table = holder.table.let { t ->
                t.copy(
                    columns = t.columns.map { c ->
                        c.copy(type = type(c.type), default = c.default.let { if (it is ColumnDefault.Expression) ColumnDefault.Expression(expression(it.sql)) else it }, rawConstraint = expression(c.rawConstraint))
                    },
                    indexes = t.indexes.map { i -> i.copy(columns = i.columns.map { it.copy(expression = it.expression?.let(::expression)) }, where = i.where?.let(::expression)) },
                    checkConstraints = t.checkConstraints.map { it.copy(expression = expression(it.expression)) },
                    rawConstraints = t.rawConstraints.map(::expression),
                )
            }
        }

        // ------------------------------------------------------------ Extensions, policies

        /** `CREATE EXTENSION [IF NOT EXISTS] name [WITH] [SCHEMA s] [VERSION v] [CASCADE]`: its name; every database has `plpgsql`. */
        private fun extension(s: Statement, c: Cursor) {
            c.accept("IF", "NOT", "EXISTS")
            val name = ident(c.next())
            if (name == PostgresSpelling.LANGUAGE_EXTENSION) return
            extensions += name
            // WITH, VERSION and CASCADE may stand before it
            while (!c.done && !c.at("SCHEMA")) c.k++
            if (!c.accept("SCHEMA")) return
            val schema = ident(c.next())
            if (schema != config.identifiers.defaultSchema && schema != "pg_catalog") warn(s.line, Txt.common.extensionSchemaNotTakenOver(name = name, schema = schema))
        }

        /** `name ON table`: the policy's name and its table; `null` with a note if the script has not created that. */
        private fun policyOn(s: Statement, c: Cursor): Pair<String, Holder>? {
            val name = ident(c.next())
            require(c.accept("ON"))
            val table = qualifiedName(c)
            table(table)?.let { return name to it }
            // CREATE TABLE … PARTITION OF: the partition is left out, and so are its policies
            if (key(table.first, table.second) in partitionTables) {
                val policy = partitionPolicy(table, name)
                if (s.code.first().isWord("CREATE") && policy !in policies) policies += policy
                return null
            }
            return null.also { warn(s.line, Txt.ddlImporter.policyTableNotFound(name = name, table = display(table))) }
        }

        private fun partitionPolicy(table: Pair<String?, String>, name: String) = display(table.first to name) + " (${table.second})"

        private fun changePolicy(holder: Holder, id: String, change: (Policy) -> Policy) =
            holder.rowSecurity { r -> r.copy(policies = r.policies.map { if (it.id == id) change(it) else it }) }

        /** `CREATE POLICY name ON table [AS PERMISSIVE|RESTRICTIVE] [FOR command] [TO roles] [USING (…)] [WITH CHECK (…)]`. */
        private fun createPolicy(s: Statement, c: Cursor) {
            val (name, holder) = policyOn(s, c) ?: return
            val restrictive = c.accept("AS") && c.next().isWord("RESTRICTIVE")
            val command = if (c.accept("FOR")) PolicyCommand.valueOf(c.next().text.uppercase()) else PolicyCommand.ALL
            val policy = policyParts(c, holder, Policy(id("p"), name, command, restrictive = restrictive))
            require(c.done)
            holder.rowSecurity { it.copy(policies = it.policies.filter { p -> p.name != name } + policy) }
        }

        /** `ALTER POLICY name ON table RENAME TO n` or new roles and conditions. */
        private fun alterPolicy(s: Statement, c: Cursor) {
            val (name, holder) = policyOn(s, c) ?: return
            val policy = holder.table.rowSecurity.policies.firstOrNull { it.name == name } ?: return other(s)
            val changed = if (c.accept("RENAME", "TO")) policy.copy(name = ident(c.next())) else policyParts(c, holder, policy)
            require(c.done)
            changePolicy(holder, policy.id) { changed }
        }

        private fun policyParts(c: Cursor, holder: Holder, policy: Policy): Policy {
            var p = policy
            if (c.accept("TO")) {
                val roles = mutableListOf<String>()
                do {
                    c.accept("GROUP")
                    roles += ident(c.next())
                } while (c.acceptSymbol(","))
                // together with PUBLIC the others do not count
                p = p.copy(roles = if ("public" in roles) emptyList() else roles.distinct())
            }
            fun condition() = SqliteSpelling.stripParentheses(SqlTokens.text(sql, c.group()))
            fun searched(by: MutableMap<String, List<String>>) = if (schemaSetting != null) by[p.id] = searchPath else by -= p.id
            if (c.accept("USING")) {
                p = p.copy(using = condition())
                searched(holder.usingSearched)
            }
            if (c.accept("WITH", "CHECK")) {
                p = p.copy(check = condition())
                searched(holder.checkSearched)
            }
            return p
        }

        /** Options of a view in parentheses, `security_invoker = true, security_barrier`: only the first is in the model, the others are named. */
        private fun viewOptions(name: Pair<String?, String>, options: List<Token>): Boolean? {
            var invoker: Boolean? = null
            val others = SqlTokens.splitTopLevel(options).filter { it.isNotEmpty() }.filter { option ->
                val value = option.last().name.lowercase()
                if (!option[0].isWord("security_invoker")) true
                else { invoker = option.size == 1 || postgresTrue(value); false }
            }
            if (others.isNotEmpty()) warn(null, Txt.common.viewOptionsNotTakenOver(view = display(name), options = others.joinToString(", ") { SqlTokens.text(sql, it) }))
            return invoker
        }

        /** `ALTER VIEW name SET (…)` and `RESET (…)`; false for anything else. */
        private fun alterViewOptions(c: Cursor): Boolean {
            c.accept("MATERIALIZED")
            if (!c.accept("VIEW")) return false
            c.accept("IF", "EXISTS")
            return setViewOptions(qualifiedName(c), c)
        }

        private fun setViewOptions(name: Pair<String?, String>, c: Cursor): Boolean {
            val reset = c.accept("RESET")
            if ((!reset && !c.accept("SET")) || !c.isSymbol("(")) return false
            val holder = table(name)?.takeIf { it.external == null } ?: return true
            val options = c.group()
            val invoker = if (reset) false.takeIf { options.any { it.isWord("security_invoker") } } else viewOptions(name, options)
            if (invoker != null) holder.table = holder.table.copy(view = holder.table.view?.copy(securityInvoker = invoker))
            return true
        }

        // ------------------------------------------------------------ Names

        /** A name as the database stores it: quoted as written, unquoted folded where the database folds. */
        private fun ident(t: Token): String = when (t.kind) {
            Token.Kind.QUOTED, Token.Kind.STRING -> upperNames?.modelName(t.name) ?: t.name
            Token.Kind.WORD -> if (upperNames != null) t.text.lowercase() else when (config.identifiers.unquotedCase) {
                "lower" -> t.text.lowercaseAscii()
                "upper" -> t.text.uppercase()
                else -> t.text
            }
            else -> throw IllegalArgumentException("name expected")
        }

        /** `name` or `schema.name`; an unqualified name is in [currentSchema]. */
        private fun qualifiedName(c: Cursor): Pair<String?, String> {
            val parts = mutableListOf(ident(c.next()))
            while (c.isSymbol(".")) { c.k++; parts += ident(c.next()) }
            return schemaOf(parts.dropLast(1).lastOrNull()) to parts.last()
        }

        /** The schema a name belongs to; databases without schemas have none (SQLite `main`). */
        private fun schemaOf(written: String?): String? = (written ?: currentSchema).takeIf { config.features.schemas }

        /** While the current schema is not known, the usual one stands for it: scripts name a table both ways. */
        private fun sameSchema(a: String?, b: String?) = key(a, "") == key(b, "")

        private fun key(schema: String?, name: String) =
            "${(schema ?: config.identifiers.defaultSchema).orEmpty()}.$name".let { if (config.identifiers.caseInsensitive) it.lowercase() else it }

        /** For messages: the usual schema is left out. */
        private fun display(name: Pair<String?, String>) = name.first?.takeIf { it != config.identifiers.defaultSchema }?.let { "$it.${name.second}" } ?: name.second

        private fun table(name: Pair<String?, String>): Holder? = tables[key(name.first, name.second)]

        private fun Holder.column(name: String): Column? =
            table.columns.firstOrNull { it.name == name } ?: table.columns.firstOrNull { it.name.equals(name, ignoreCase = true) }

        private fun Holder.update(name: String, change: (Column) -> Column) {
            val column = column(name) ?: throw IllegalArgumentException("no column $name")
            table = table.copy(columns = table.columns.map { if (it.id == column.id) change(it) else it })
        }

        /** Column names in parentheses; SQL Server writes keys with a direction (`[id] ASC`). */
        private fun columnList(tokens: List<Token>): List<String> =
            SqlTokens.splitTopLevel(tokens).map { part -> ident((if (sqlServer) part.filterNot { it.isWord("ASC") || it.isWord("DESC") } else part).single()) }

        /** Names PostgreSQL gives constraints itself stay unset, so that an export lets it choose them again. */
        private fun constraintName(name: String?, table: String, columns: List<String>?, suffix: String): String? =
            name?.takeUnless {
                (postgres && PostgresSpelling.generatedName(it, table, columns, suffix)) ||
                    (mysql && suffix == "fkey" && Regex("${Regex.escape(table)}_ibfk_\\d+").matches(it)) ||
                    (mysql && suffix == "check" && Regex("${Regex.escape(table)}_chk_\\d+").matches(it)) ||
                    // newer MariaDB: foreign keys 1, 2 …, check constraints CONSTRAINT_1 …
                    (mariadb && suffix == "fkey" && Regex("\\d+").matches(it)) ||
                    (mariadb && suffix == "check" && Regex("CONSTRAINT_\\d+").matches(it)) ||
                    // H2: CONSTRAINT_1A (folded to lower case like every name)
                    (h2 && Regex("constraint_[0-9a-f]+").matches(it)) ||
                    // Oracle: SYS_C… (folded to lower case like every name)
                    (oracle && GENERATED_ORACLE.matches(it)) ||
                    // SQL Server: PK__customer__3213E83F…
                    (sqlServer && SqlServerSpelling.generatedName(it))
            }

        // ------------------------------------------------------------ CREATE TABLE

        private fun createTable(s: Statement, c: Cursor, unlogged: Boolean) {
            c.accept("IF", "NOT", "EXISTS")
            val name = qualifiedName(c)
            // H2: CREATE CACHED TABLE t COMMENT '…' (…)
            val h2Comment = if (h2 && c.accept("COMMENT")) c.next().name else null
            when {
                // the database's own tables, e.g. sqlite_sequence in the output of `sqlite3 .schema`
                config.identifiers.internalPrefix?.let { name.second.startsWith(it, ignoreCase = true) } == true -> return
                c.at("PARTITION", "OF") -> {
                    partitions += display(name)
                    partitionTables += key(name.first, name.second)
                    return
                }
                !c.isSymbol("(") -> {
                    warn(s.line, Txt.ddlImporter.tableCreateTableNotTaken(table = display(name), keyword = c.peek()?.text?.uppercase()))
                    return
                }
                table(name)?.external != null -> {
                    warn(s.line, Txt.ddlImporter.existsModelAlreadyNotTaken(name = display(name)))
                    return
                }
                table(name) != null -> {
                    warn(s.line, Txt.ddlImporter.tableAppearsTwiceFirstDefinition(table = display(name)))
                    return
                }
            }
            if (unlogged) warn(s.line, Txt.ddlImporter.unloggedNotTakenOver(table = display(name)))
            val holder = Holder(Table(id("t"), name.second, Bounds(0, 0), schema = name.first))
            tables[key(name.first, name.second)] = holder
            if (schemaSetting != null) holder.searched = searchPath

            val open = s.tokens.indexOfFirst { it === c.peek() }
            val close = SqlTokens.closing(s.tokens, open)
            val (tableComment, items) = CreateTableText.items(s.tokens, open, close)
            if (inlineComments) holder.table = holder.table.copy(comment = tableComment)
            if (postgres) inheritedColumns(holder, Cursor(sql, s.tokens.drop(close + 1).filter { !it.isComment }), items.map { it.first.first() })
            h2Comment?.let { holder.table = holder.table.copy(comment = it) }
            val primaryKey = mutableListOf<String>()
            // SQL Server: an index may name columns that stand behind it
            val (indexes, others) = items.partition { sqlServer && it.first.first().isWord("INDEX") }
            for ((item, comment) in others) {
                val head = item.first()
                try {
                    when {
                        head.kind == Token.Kind.WORD && head.text.uppercase() in constraintStart -> tableConstraint(s, holder, Cursor(sql, item), primaryKey)
                        mysql && head.isWord("PERIOD") && item.getOrNull(1)?.isWord("FOR") == true ->
                            holder.table = holder.table.copy(rawConstraints = holder.table.rawConstraints + modelSql(SqlTokens.text(sql, item)))
                        head.isWord("LIKE") -> warn(s.line, Txt.ddlImporter.likeNotTakenOver(table = display(name)))
                        else -> column(s, holder, Cursor(sql, item), if (inlineComments) comment else "")
                    }
                } catch (e: RuntimeException) {
                    val text = SqlTokens.text(sql, item).replace(Regex("""\s+"""), " ")
                    warn(head.line, Txt.ddlImporter.notUnderstoodSkipped(table = display(name), text = text))
                }
            }
            setPrimaryKey(s, holder, primaryKey)
            indexes.forEach { (item, _) -> inlineIndex(s, holder, item) }

            c.k = s.code.indexOfFirst { it === s.tokens[close] } + 1
            options(holder, c)
        }

        /** SQL Server: `INDEX name [UNIQUE] [CLUSTERED | NONCLUSTERED] (…)` inside `CREATE TABLE`, or without the list behind [column]. */
        private fun inlineIndex(s: Statement, holder: Holder, item: List<Token>, column: Token? = null) {
            try {
                val c = Cursor(sql, item)
                require(c.accept("INDEX"))
                val name = ident(c.next())
                val unique = c.accept("UNIQUE")
                val method = if (c.accept("CLUSTERED")) "clustered" else null.also { c.accept("NONCLUSTERED") }
                // COLUMNSTORE and HASH stand before the list
                val elements = if (column != null) listOf(listOf(column)) else { require(c.isSymbol("(")); SqlTokens.splitTopLevel(c.group()) }
                addIndex(s, c, holder, name, unique, method, elements)
            } catch (e: RuntimeException) {
                warn(item.first().line, Txt.ddlImporter.notUnderstoodSkipped(table = display(holder.table.schema to holder.table.name), text = SqlTokens.text(sql, item).replace(Regex("""\s+"""), " ")))
            }
        }

        /**
         * PostgreSQL: `INHERITS (parent, …)`, which stays as a table option; the table has the parents' columns too, as in
         * the catalog. A column the table defines itself ([items]: the first token of each item) is merged with the parent's.
         */
        private fun inheritedColumns(holder: Holder, c: Cursor, items: List<Token>) {
            if (!c.accept("INHERITS")) return
            val own = items.filter { it.kind == Token.Kind.QUOTED || (it.kind == Token.Kind.WORD && it.text.uppercase() !in constraintStart) }.map { ident(it) }
            for (parent in SqlTokens.splitTopLevel(c.group())) {
                val from = table(qualifiedName(Cursor(sql, parent)))?.table ?: continue
                val columns = from.columns
                    .filter { holder.column(it.name) == null && it.name !in own }
                    .map { c ->
                        val notNull = c.notNull || c.primaryKey || c.identity != null
                        // serial: the child takes its numbers from the parent's sequence
                        val base = serialOf.entries.firstOrNull { it.value.equals(c.type.trim(), ignoreCase = true) }?.key
                        val own = c.copy(id = id("c"), primaryKey = false, unique = false, uniqueName = null, identity = null, notNull = notNull)
                        if (base == null) own else own.copy(type = base, notNull = true, default = ColumnDefault.Expression(sequenceDefault(from, c.name)))
                    }
                holder.table = holder.table.copy(columns = holder.table.columns + columns)
            }
        }

        /** `nextval('table_column_seq'::regclass)`: the default of the `serial` column [column] of [table]. */
        private fun sequenceDefault(table: Table, column: String): String {
            val name = listOfNotNull(table.schema, PostgresSpelling.serialSequence(table.name, column)).joinToString(".") { config.naming.quote(it) }
            return "nextval('${name.replace("'", "''")}'::regclass)"
        }

        private fun options(holder: Holder, c: Cursor) {
            if (c.done) return
            if (mysql) return mysqlOptions(holder, c)
            if (oracle) return oracleOptions(holder, c)
            // SQL Server: ON [PRIMARY], TEXTIMAGE_ON, WITH (DATA_COMPRESSION = …): storage, not part of the model
            if (sqlServer) { c.k = c.t.size; return }
            if (!config.features.strictTables && !config.features.withoutRowid) {
                holder.table = holder.table.copy(rawOptions = c.restText())
                return
            }
            val rest = mutableListOf<String>()
            for (part in SqlTokens.splitTopLevel(c.rest())) {
                when {
                    part.size == 1 && part[0].isWord("STRICT") -> holder.table = holder.table.copy(strict = true)
                    part.size == 2 && part[0].isWord("WITHOUT") && part[1].isWord("ROWID") -> holder.table = holder.table.copy(withoutRowid = true)
                    else -> rest += SqlTokens.text(sql, part)
                }
            }
            holder.table = holder.table.copy(rawOptions = rest.joinToString(", "))
        }

        /** Oracle: storage clauses (`SEGMENT CREATION`, `TABLESPACE`, `LOB … STORE AS` …) are not part of the model; partitioning is reported. */
        private fun oracleOptions(holder: Holder, c: Cursor) {
            if (c.rest().any { it.isWord("PARTITION") }) partitioned += display(holder.table.schema to holder.table.name)
            c.k = c.t.size
        }

        /**
         * MySQL: `COMMENT = '…'` is the table comment, `AUTO_INCREMENT = n` (the counter) goes, the rest stays as written.
         * A dump repeats the table's collation at every column; as in the catalog import a column has one only if it differs.
         */
        private fun mysqlOptions(holder: Holder, c: Cursor) {
            // utf8 is the old name of utf8mb3
            fun full(collation: String) = collation.lowercase().replace(Regex("^utf8_"), "utf8mb3_")
            val rest = c.t.drop(c.k)
            rest.indexOfFirst { it.isWord("COLLATE") }.takeIf { it >= 0 }?.let { at -> rest.drop(at + 1).firstOrNull { !it.isSymbol("=") } }?.let { collation ->
                holder.table = holder.table.copy(
                    columns = holder.table.columns.map { if (it.collation?.let(::full) == full(collation.name)) it.copy(collation = null) else it },
                )
            }
            val kept = mutableListOf<List<Token>>(mutableListOf())
            while (!c.done) {
                val option = c.peek()!!.takeIf { it.isWord("COMMENT") || it.isWord("AUTO_INCREMENT") }
                if (option != null) {
                    c.k++
                    c.acceptSymbol("=")
                    val value = c.next()
                    if (option.isWord("COMMENT")) holder.table = holder.table.copy(comment = value.name)
                    kept += mutableListOf<Token>()
                } else (kept.last() as MutableList<Token>) += c.next()
            }
            holder.table = holder.table.copy(rawOptions = kept.filter { it.isNotEmpty() }.joinToString(" ") { SqlTokens.text(sql, it) })
        }

        /** Primary key from a table constraint; its columns get the key's order in the table ([inKeyOrder]). */
        private fun setPrimaryKey(s: Statement, holder: Holder, columns: List<String>) {
            if (columns.isEmpty()) return
            val key = columns.map { requireNotNull(holder.column(it)).id }
            holder.table = holder.table.copy(columns = inKeyOrder(holder.table.name, holder.table.columns, key) { warn(s.line, it) })
        }

        private fun column(s: Statement, holder: Holder, c: Cursor, comment: String) {
            val name = ident(c.next())
            val typeStart = c.k
            var depth = 0
            // a computed column of SQL Server has no type
            while (!c.done && !(sqlServer && c.k == typeStart && c.peek()!!.isWord("AS"))) {
                val t = c.peek()!!
                if (depth == 0 && t.kind == Token.Kind.WORD && t.text.uppercase() in columnKeywords &&
                    (!t.isWord("AS") || c.peek(1)?.isSymbol("(") == true)) break
                if (t.isSymbol("(")) depth++
                if (t.isSymbol(")")) depth--
                c.k++
            }
            var column = Column(id("c"), name, type(SqlTokens.text(sql, c.t.subList(typeStart, c.k))), comment = comment)
            if (config.typeSystem.notNullByDefault(column.type)) column = column.copy(notNull = true)
            val raw = mutableListOf<String>()
            val indexes = mutableListOf<List<Token>>()
            val table = holder.table.name
            while (!c.done) {
                val from = c.k
                val constraint = if (c.accept("CONSTRAINT")) ident(c.next()) else null
                when {
                    c.accept("NOT", "NULL") -> { column = column.copy(notNull = true); skipConflict(c) }
                    c.accept("NULL") -> { column = column.copy(notNull = false); skipConflict(c) }
                    c.accept("PRIMARY", "KEY") -> {
                        if (!c.accept("ASC")) c.accept("DESC")
                        if (sqlServer) { clustering(c); skipIndexParameters(c) }
                        skipConflict(c)
                        if (c.accept("AUTOINCREMENT")) column = column.copy(identity = Identity.AUTOINCREMENT)
                        column = column.copy(primaryKey = true)
                        constraintName(constraint, table, emptyList(), "pkey")?.let { holder.table = holder.table.copy(primaryKeyName = it) }
                    }
                    c.accept("UNIQUE") -> {
                        if (mysql) c.accept("KEY")
                        if (sqlServer) { clustering(c); skipIndexParameters(c) }
                        val nullsNotDistinct = c.accept("NULLS", "NOT", "DISTINCT")
                        c.accept("NULLS", "DISTINCT")
                        skipConflict(c)
                        val (deferrable, deferred) = deferrable(c)
                        val uniqueName = constraintName(constraint, table, listOf(name), "key")
                        if (nullsNotDistinct || deferrable) {
                            holder.table = holder.table.copy(uniqueConstraints = holder.table.uniqueConstraints +
                                UniqueConstraint(id("u"), uniqueName, listOf(column.id), nullsNotDistinct, deferrable, deferred))
                        } else column = column.copy(unique = true, uniqueName = uniqueName)
                    }
                    c.accept("DEFAULT") -> {
                        if (oracle && c.accept("ON", "NULL")) warn(s.line, Txt.ddlImporter.defaultNullTakenOverPlain(table = table, name = name))
                        val start = c.k
                        c.next()
                        if (c.t[start].isSymbol("(")) c.k = SqlTokens.closing(c.t, start) + 1
                        while (!c.done && !(c.peek()!!.kind == Token.Kind.WORD && c.peek()!!.text.uppercase() in columnKeywords)) {
                            if (c.isSymbol("(")) c.k = SqlTokens.closing(c.t, c.k) + 1 else c.k++
                        }
                        val text = SqlTokens.text(sql, c.t.subList(start, c.k))
                        column = column.copy(default = when {
                            sqlServer -> SqlServerSpelling.defaultOf(text)
                            mysql -> defaultOf(MysqlSpelling.cleanExpression(text, null, database))
                            else -> defaultOf(modelSql(text))
                        })
                    }
                    c.accept("COLLATE") -> column = column.copy(collation = collation(c))
                    c.accept("REFERENCES") -> holder.fks += references(s, holder, constraint, listOf(name), c)
                    c.accept("GENERATED") -> {
                        val always = c.accept("ALWAYS")
                        if (!always) c.accept("BY", "DEFAULT")
                        if (oracle) c.accept("ON", "NULL")
                        require(c.accept("AS"))
                        if (c.accept("IDENTITY")) {
                            if (c.isSymbol("(")) c.group()
                            // Oracle: MINVALUE 1 MAXVALUE … INCREMENT BY 1 START WITH 1 CACHE 20 NOORDER …
                            if (oracle) while (!c.done && !(c.peek()!!.kind == Token.Kind.WORD && c.peek()!!.text.uppercase() in columnKeywords)) c.k++
                            column = column.copy(identity = if (always) Identity.ALWAYS else Identity.BY_DEFAULT)
                        } else if (mysql && c.accept("ROW")) {
                            // MariaDB: a table with a history
                            require(c.accept("START") || c.accept("END"))
                            raw += modelSql(SqlTokens.text(sql, c.t.subList(from, c.k)))
                        } else {
                            c.group()
                            if (!c.accept("STORED")) c.accept("VIRTUAL")
                            raw += modelSql(SqlTokens.text(sql, c.t.subList(from, c.k)))
                        }
                    }
                    sqlServer && c.accept("INDEX") -> {
                        c.next()
                        // a filter may hold NOT and NULL and lasts to the end
                        while (!c.done && !c.at("WHERE") && AFTER_COLUMN_INDEX.none { c.peek()!!.isWord(it) }) if (c.isSymbol("(")) c.group() else c.k++
                        if (c.at("WHERE")) c.k = c.t.size
                        indexes += c.t.subList(from, c.k)
                    }
                    sqlServer && c.accept("AS") -> {
                        // the expression needs no parentheses; none of these words can stand in it outside of some
                        val start = c.k

                        // PERSISTED may also be a name
                        fun ends() = COMPUTED_ENDS.any { c.peek()!!.isWord(it) } ||
                            (c.k > start && c.peek()!!.isWord("PERSISTED") && c.peek(1).let { next -> next == null || (next.isWord("NOT") && c.peek(2)?.isWord("NULL") == true) || COMPUTED_ENDS.any { next.isWord(it) } })
                        while (!c.done && !ends()) if (c.isSymbol("(")) c.k = SqlTokens.closing(c.t, c.k) + 1 else c.k++
                        raw += SqlServerSpelling.computed(SqlTokens.text(sql, c.t.subList(start, c.k)), persisted = c.accept("PERSISTED"))
                    }
                    c.isSymbol("(").not() && c.accept("AS") -> {
                        c.group()
                        if (!c.accept("STORED")) c.accept("VIRTUAL")
                        raw += SqlTokens.text(sql, c.t.subList(from, c.k))
                    }
                    sqlServer && c.accept("CHECK") -> {
                        // a check constraint like those of the table, as the catalog import reads it
                        c.accept("NOT", "FOR", "REPLICATION")
                        val expression = SqlServerSpelling.modelSql(SqlTokens.text(sql, c.group()))
                        holder.table = holder.table.copy(checkConstraints = holder.table.checkConstraints +
                            CheckConstraint(id("k"), constraint?.takeUnless { SqlServerSpelling.generatedName(it) }, expression))
                    }
                    sqlServer && c.accept("IDENTITY") -> {
                        val arguments = if (c.isSymbol("(")) SqlTokens.text(sql, c.group()).replace(Regex("\\s"), "") else "1,1"
                        c.accept("NOT", "FOR", "REPLICATION")
                        if (arguments != "1,1") identitySteps += listOfNotNull(holder.table.schema, table, name).joinToString(".")
                        column = column.copy(identity = Identity.AUTOINCREMENT)
                    }
                    sqlServer && (c.accept("ROWGUIDCOL") || c.accept("SPARSE") || c.accept("FILESTREAM")) -> Unit
                    sqlServer && c.accept("MASKED") -> if (c.accept("WITH")) c.group()
                    sqlServer && c.accept("FOREIGN", "KEY") -> {
                        require(c.accept("REFERENCES"))
                        holder.fks += references(s, holder, constraint, listOf(name), c)
                    }
                    c.accept("CHECK") -> {
                        val condition = c.group()
                        c.accept("NO", "INHERIT")
                        if (mysql) {
                            // as the database import writes it
                            val enforced = if (c.accept("NOT", "ENFORCED")) " NOT ENFORCED" else "".also { c.accept("ENFORCED") }
                            raw += "CHECK (${SqliteSpelling.stripParentheses(MysqlSpelling.cleanExpression(SqlTokens.text(sql, condition), null, database))})$enforced"
                        } else raw += SqlTokens.text(sql, c.t.subList(from, c.k))
                    }
                    h2 && c.accept("COMMENT") -> column = column.copy(comment = c.next().name)
                    oracle && c.peek()!!.kind == Token.Kind.WORD && c.peek()!!.text.uppercase() in ORACLE_STATES -> oracleState(c)
                    h2 && (c.accept("VISIBLE") || c.accept("INVISIBLE")) -> Unit
                    h2 && c.accept("SELECTIVITY") -> c.next()
                    h2 && c.accept("ON", "UPDATE") -> {
                        val start = c.k
                        while (!c.done && !(c.peek()!!.kind == Token.Kind.WORD && c.peek()!!.text.uppercase() in columnKeywords)) {
                            if (c.isSymbol("(")) c.k = SqlTokens.closing(c.t, c.k) + 1 else c.k++
                        }
                        raw += "ON UPDATE " + H2Spelling.modelSql(SqlTokens.text(sql, c.t.subList(start, c.k)))
                    }
                    mysql && (c.accept("CHARACTER", "SET") || c.accept("CHARSET")) -> c.next()
                    mysql && c.accept("AUTO_INCREMENT") -> column = column.copy(identity = Identity.AUTOINCREMENT)
                    mysql && c.accept("COMMENT") -> column = column.copy(comment = c.next().name)
                    mysql && c.accept("KEY") -> column = column.copy(primaryKey = true)
                    mysql && c.accept("VISIBLE") -> Unit
                    mysql && (c.accept("ON", "UPDATE") || c.accept("INVISIBLE") || c.accept("SRID") || c.accept("STORAGE") || c.accept("COLUMN_FORMAT")) -> {
                        val word = c.t[c.k - 1]
                        if (!word.isWord("INVISIBLE")) c.next()
                        if (word.isWord("UPDATE") && c.isSymbol("(")) c.group()
                        // ON UPDATE CURRENT_TIMESTAMP, SRID 4326 …: kept as written
                        raw += SqlTokens.text(sql, c.t.subList(from, c.k)).let { if (word.isWord("UPDATE")) it.uppercase() else it }
                    }
                    else -> throw IllegalArgumentException("column constraint")
                }
            }
            if (mariadb && column.type.equals("longtext", ignoreCase = true)) {
                // MariaDB writes json as longtext with a json_valid check (and a binary collation)
                val json = raw.firstOrNull { Regex("""(?i)CHECK \(json_valid\(`?${Regex.escape(name)}`?\)\)""").matches(it) }
                if (json != null) {
                    raw.remove(json)
                    column = column.copy(type = "json", collation = null)
                }
            }
            if (raw.isNotEmpty()) column = column.copy(rawConstraint = raw.joinToString(" "))
            if (mysql) {
                // as the database import reads it: a numeric default is a number, tinyint(1) is boolean, MariaDB's display widths go
                column = column.copy(type = MysqlSpelling.type(column.type, mariadb))
                (column.default as? ColumnDefault.Literal)?.takeIf { MysqlSpelling.numeric(column.type) && NUMBER.matches(it.value) }
                    ?.let { column = column.copy(default = ColumnDefault.Expression(it.value)) }
            }
            if (holder.column(name) != null) {
                warn(s.line, Txt.ddlImporter.columnAppearsTwice(table = table, name = name))
                return
            }
            holder.table = holder.table.copy(columns = holder.table.columns + column)
            indexes.forEach { inlineIndex(s, holder, it, c.t.first()) }
        }

        private fun type(written: String): String {
            if (h2) return H2Spelling.typeOf(written)
            if (sqlServer) return SqlServerSpelling.typeOf(written)
            if (oracle) return OracleSpelling.typeOf(written)
            if (!postgres) return written
            // pg_dump qualifies types: public.mood, pg_catalog."varchar"
            val unqualified = written.replace(Regex("""^(public|pg_catalog)\.""", RegexOption.IGNORE_CASE), "").removeSurrounding("\"")
            return PostgresSpelling.shortType(unqualified)
        }

        private fun collation(c: Cursor): String {
            var name = ident(c.next())
            while (c.acceptSymbol(".")) name = ident(c.next())
            return name
        }

        /** SQL Server: `CLUSTERED` or `NONCLUSTERED` of a key; the export chooses it again (see the catalog import). */
        private fun clustering(c: Cursor) {
            if (!c.accept("CLUSTERED")) c.accept("NONCLUSTERED")
        }

        private fun skipConflict(c: Cursor) {
            if (c.accept("ON", "CONFLICT")) c.next()
        }

        /**
         * Oracle: a constraint state (`ENABLE`, `NOVALIDATE` …) or `USING INDEX` with its storage clause or index
         * (`USING INDEX (CREATE INDEX …)`), up to the next state or `DEFERRABLE`: not part of the model.
         */
        private fun oracleState(c: Cursor) {
            if (!c.accept("USING")) { c.k++; return }
            c.accept("INDEX")
            if (c.isSymbol("(")) { c.group(); return }
            while (!c.done && !c.at("DEFERRABLE") && !c.at("NOT", "DEFERRABLE") && !c.at("INITIALLY") &&
                !(c.peek()!!.kind == Token.Kind.WORD && c.peek()!!.text.uppercase() in ORACLE_STATES)) {
                if (c.isSymbol("(")) c.group() else c.k++
            }
        }

        /** `[NOT] DEFERRABLE [INITIALLY DEFERRED|IMMEDIATE]`: deferrable, initially deferred. */
        private fun deferrable(c: Cursor): Pair<Boolean, Boolean> {
            var deferrable = false
            var deferred = false
            while (true) {
                when {
                    c.accept("NOT", "DEFERRABLE") -> Unit
                    c.accept("DEFERRABLE") -> deferrable = true
                    c.accept("INITIALLY", "DEFERRED") -> deferred = true
                    c.accept("INITIALLY", "IMMEDIATE") -> Unit
                    else -> return deferrable to deferred
                }
            }
        }

        /** `'text'`, `'text'::type` are values; anything else is an expression (outer parentheses removed). */
        private fun defaultOf(text: String): ColumnDefault? {
            if (text.equals("NULL", ignoreCase = true)) return null
            val tokens = SqlTokens.tokenize(text, mysql).filter { !it.isComment }
            val string = tokens.firstOrNull()?.takeIf { it.kind == Token.Kind.STRING && !it.text.startsWith("$") }
            if (string != null) {
                val castOnly = tokens.size >= 3 && tokens[1].isSymbol("::") && tokens.drop(2).all {
                    it.kind == Token.Kind.WORD || it.kind == Token.Kind.NUMBER || it.kind == Token.Kind.QUOTED || it.text in setOf("(", ")", ",", ".", "[", "]")
                }
                if (tokens.size == 1 || castOnly) return ColumnDefault.Literal(string.name)
            }
            return ColumnDefault.Expression(SqliteSpelling.stripParentheses(text.trim()))
        }

        /** `REFERENCES table [(columns)] [actions]` behind the cursor. */
        private fun references(s: Statement, holder: Holder, name: String?, columns: List<String>, c: Cursor): Fk {
            val parent = qualifiedName(c)
            val parentColumns = if (c.isSymbol("(")) columnList(c.group()) else emptyList()
            var onUpdate: ReferentialAction? = null
            var onDelete: ReferentialAction? = null
            while (!c.done) {
                when {
                    c.accept("ON", "UPDATE") -> onUpdate = action(c)
                    c.accept("ON", "DELETE") -> onDelete = action(c)
                    c.accept("MATCH") -> c.next()
                    c.accept("NOT", "VALID") -> Unit
                    h2 && c.accept("NOCHECK") -> Unit
                    sqlServer && c.accept("NOT", "FOR", "REPLICATION") -> Unit
                    oracle && c.peek()!!.kind == Token.Kind.WORD && c.peek()!!.text.uppercase() in ORACLE_STATES -> oracleState(c)
                    c.at("NOT", "DEFERRABLE") || c.at("DEFERRABLE") || c.at("INITIALLY") -> deferrable(c)
                    else -> break
                }
            }
            return Fk(constraintName(name, holder.table.name, columns, "fkey"), name, holder, columns, parent.first, parent.second, parentColumns, onUpdate, onDelete, s.line)
        }

        private fun action(c: Cursor): ReferentialAction? {
            val words = when {
                c.at("SET", "NULL") || c.at("SET", "DEFAULT") || c.at("NO", "ACTION") -> listOf(c.next(), c.next())
                else -> listOf(c.next())
            }
            // SET NULL (column, …): PostgreSQL 15
            if (c.isSymbol("(")) c.group()
            return ReferentialAction.parse(words.joinToString(" ") { it.text })?.takeIf { it != ReferentialAction.NO_ACTION }
        }

        private fun tableConstraint(s: Statement, holder: Holder, c: Cursor, primaryKey: MutableList<String>) {
            // MySQL: CONSTRAINT [name] …
            var name = if (c.accept("CONSTRAINT")) (if (c.peek()?.kind == Token.Kind.WORD && c.peek()!!.text.uppercase() in constraintStart) null else ident(c.next())) else null
            // H2: ADD CONSTRAINT "SHOP"."NAME" …
            while (h2 && name != null && c.acceptSymbol(".")) name = ident(c.next())
            val table = holder.table.name
            when {
                mysql && (c.at("UNIQUE") || c.at("KEY") || c.at("INDEX") || c.at("FULLTEXT") || c.at("SPATIAL")) -> mysqlKey(s, holder, c, name)
                c.accept("PRIMARY", "KEY") -> {
                    if (mysql) mysqlIndexType(c)
                    if (sqlServer) clustering(c)
                    primaryKey += columnList(c.group())
                    if (mysql) mysqlIndexOptions(c)
                    if (sqlServer) skipIndexParameters(c)
                    constraintName(name, table, emptyList(), "pkey")?.let { holder.table = holder.table.copy(primaryKeyName = it) }
                }
                c.accept("UNIQUE") -> {
                    if (sqlServer) clustering(c)
                    val nullsNotDistinct = c.accept("NULLS", "NOT", "DISTINCT")
                    c.accept("NULLS", "DISTINCT")
                    val columns = columnList(c.group())
                    skipIndexParameters(c)
                    skipConflict(c)
                    if (h2) c.accept("NOCHECK")
                    val (deferrable, deferred) = deferrable(c)
                    if (oracle) skipIndexParameters(c)
                    val ids = columns.map { holder.column(it)?.id ?: throw IllegalArgumentException("no column $it") }
                    // Oracle: a unique column as the database import reads it (DBMS_METADATA writes it as a table constraint)
                    val single = ids.singleOrNull()?.let { id -> holder.table.columns.first { it.id == id } }
                    if (oracle && single != null && !single.unique && !deferrable) {
                        holder.update(single.name) { it.copy(unique = true, uniqueName = constraintName(name, table, columns, "key")) }
                        return
                    }
                    holder.table = holder.table.copy(uniqueConstraints = holder.table.uniqueConstraints +
                        UniqueConstraint(id("u"), constraintName(name, table, columns, "key"), ids, nullsNotDistinct, deferrable, deferred))
                }
                c.accept("CHECK") -> {
                    var expression = SqlTokens.text(sql, c.group())
                    if (mysql) expression = SqliteSpelling.stripParentheses(MysqlSpelling.cleanExpression(expression, null, database))
                    if (h2) expression = H2Spelling.modelSql(expression).also { c.accept("NOCHECK") }
                    if (oracle) expression = modelSql(expression)
                    if (sqlServer) expression = SqlServerSpelling.modelSql(expression)
                    if (mysql && c.accept("NOT", "ENFORCED")) {
                        // written like MysqlImporter does
                        val named = name?.let { "CONSTRAINT ${config.naming.quote(it)} " }.orEmpty()
                        holder.table = holder.table.copy(rawConstraints = holder.table.rawConstraints + "${named}CHECK ($expression) NOT ENFORCED")
                        return
                    }
                    holder.table = holder.table.copy(checkConstraints = holder.table.checkConstraints +
                        CheckConstraint(id("k"), constraintName(name, table, null, "check"), expression))
                }
                // SQL Server: ALTER TABLE t ADD CONSTRAINT [DF_t_a] DEFAULT ((0)) FOR [a]
                sqlServer && c.accept("DEFAULT") -> {
                    val start = c.k
                    while (!c.done && !c.at("FOR")) if (c.isSymbol("(")) c.group() else c.k++
                    val default = SqlServerSpelling.defaultOf(SqlTokens.text(sql, c.t.subList(start, c.k)))
                    require(c.accept("FOR"))
                    holder.update(ident(c.next())) { it.copy(default = default) }
                }
                c.accept("FOREIGN", "KEY") -> {
                    // MySQL: FOREIGN KEY [index name] (…)
                    if (mysql && !c.isSymbol("(")) c.next()
                    val columns = columnList(c.group())
                    require(c.accept("REFERENCES"))
                    holder.fks += references(s, holder, name, columns, c)
                }
                else -> holder.table = holder.table.copy(rawConstraints = holder.table.rawConstraints + SqlTokens.text(sql, c.t))
            }
        }

        /**
         * MySQL `[UNIQUE|FULLTEXT|SPATIAL] {KEY|INDEX} [name] [USING …] (…) [options]` inside CREATE TABLE or ALTER TABLE … ADD.
         * MySQL does not tell a unique constraint from a unique index: over plain columns it is a unique constraint (or a
         * unique column), as in the database import.
         */
        private fun mysqlKey(s: Statement, holder: Holder, c: Cursor, constraint: String?) {
            val unique = c.accept("UNIQUE")
            val method = when {
                c.accept("FULLTEXT") -> "fulltext"
                c.accept("SPATIAL") -> "spatial"
                else -> null
            }
            if (!c.accept("KEY")) c.accept("INDEX")
            val written = if (!c.isSymbol("(") && !c.at("USING")) ident(c.next()) else constraint
            mysqlIndexType(c)
            val elements = SqlTokens.splitTopLevel(c.group()).map { element(holder, it) }
            val comment = mysqlIndexOptions(c)
            val table = holder.table
            val plain = elements.all { it.columnId != null && !it.descending && it.expression == null }
            if (unique && method == null && plain && comment.isEmpty()) {
                val ids = elements.map { it.columnId!! }
                val first = table.column(ids.first())!!.name
                val name = written?.takeUnless { MysqlSpelling.generatedKeyName(it, first) }
                val single = ids.singleOrNull()?.let { id -> table.columns.first { it.id == id } }
                holder.table = if (single != null && !single.unique) {
                    table.copy(columns = table.columns.map { if (it.id == single.id) it.copy(unique = true, uniqueName = name) else it })
                } else table.copy(uniqueConstraints = table.uniqueConstraints + UniqueConstraint(id("u"), name, ids))
                return
            }
            val columnNames = elements.map { e -> e.columnId?.let { id -> table.column(id)?.name } ?: "expr" }
            holder.table = table.copy(indexes = table.indexes + Index(
                id = id("i"), name = written ?: columnNames.first(), unique = unique, method = method, columns = elements, comment = comment,
            ))
        }

        /** MySQL `USING BTREE|HASH` before or after the columns of a key: BTREE is all InnoDB has. */
        private fun mysqlIndexType(c: Cursor) {
            if (c.accept("USING")) c.next()
        }

        /** MySQL index options behind the columns; returns the comment. */
        private fun mysqlIndexOptions(c: Cursor): String {
            var comment = ""
            while (!c.done) {
                when {
                    c.accept("COMMENT") -> comment = c.next().name
                    c.accept("USING") || c.accept("KEY_BLOCK_SIZE") || c.accept("WITH", "PARSER") || c.accept("ALGORITHM") || c.accept("LOCK") ||
                        c.accept("ENGINE_ATTRIBUTE") || c.accept("SECONDARY_ENGINE_ATTRIBUTE") -> { c.acceptSymbol("="); c.next() }
                    c.accept("VISIBLE") || c.accept("INVISIBLE") -> Unit
                    else -> throw IllegalArgumentException("index option")
                }
            }
            return comment
        }

        /** The index MySQL adds to a foreign key without one, named after the constraint or its first column: not part of the model. */
        private fun dropForeignKeyIndexes(holder: Holder) {
            val table = holder.table
            val fks = holder.fks.map { fk -> fk.columns.map { it.lowercase() } to fk }
            val generated = table.indexes.filter { i ->
                !i.unique && i.method == null && i.comment.isEmpty() && i.columns.all { it.columnId != null && !it.descending } &&
                    fks.any { (columns, fk) ->
                        columns == i.columns.map { table.column(it.columnId!!)!!.name.lowercase() } &&
                            (i.name == fk.writtenName || MysqlSpelling.generatedKeyName(i.name, fk.columns.first()))
                    }
            }
            if (generated.isNotEmpty()) holder.table = table.copy(indexes = table.indexes - generated.toSet())
        }

        /** `INCLUDE (…)`, `WITH (…)`, `USING INDEX TABLESPACE x` of PostgreSQL constraints: not in the model. */
        private fun skipIndexParameters(c: Cursor) {
            while (true) {
                when {
                    c.accept("INCLUDE") || c.accept("WITH") -> c.group()
                    c.accept("USING", "INDEX", "TABLESPACE") -> c.next()
                    // SQL Server: ON [PRIMARY] (filegroup) or ON ps (column) (partition scheme)
                    sqlServer && c.accept("ON") -> { c.next(); if (c.isSymbol("(")) c.group() }
                    oracle && c.peek()?.let { it.kind == Token.Kind.WORD && it.text.uppercase() in ORACLE_STATES } == true -> oracleState(c)
                    else -> return
                }
            }
        }

        // ------------------------------------------------------------ ALTER

        private fun alter(s: Statement, c: Cursor) {
            when {
                c.accept("TABLE") -> alterTable(s, c)
                postgres && c.accept("POLICY") -> alterPolicy(s, c)
                postgres && (c.at("VIEW") || c.at("MATERIALIZED", "VIEW")) && alterViewOptions(Cursor(sql, c.rest())) -> Unit
                oracle && c.accept("SESSION") -> sessionSchema(c)
                // grants on what will be created later
                postgres && c.accept("DEFAULT", "PRIVILEGES") -> {
                    val to = s.code.indexOfLast { it.isWord("TO") || it.isWord("FROM") }
                    if (to >= 0) grantees += grantees(s.code.drop(to + 1))
                    // FOR ROLE a, b: whose objects
                    if (c.accept("FOR", "ROLE") || c.accept("FOR", "USER")) grantees += grantees(c.rest().takeWhile { t -> !t.isWord("IN") && GRANTS.none { t.isWord(it) } })
                    val early = tables.values.none { it.external == null } && sequences.isEmpty() && own.titles(ScriptObjects.Kind.ROUTINE).isEmpty()
                    own.addRight(SqlTokens.text(sql, s.code), schemaSetting, null, early)
                }
                // another query, name or schema of something the diagram shows
                (c.at("VIEW") || c.at("MATERIALIZED") || c.at("INDEX")) && c.rest().any { it.isWord("AS") || it.isWord("RENAME") || it.isWord("SCHEMA") } -> other(s)
                else -> alterObject(s, c)
            }
        }

        /** Changes of what became own SQL go along, apart from the owner. */
        private fun alterObject(s: Statement, c: Cursor) {
            val redefined = sqlServer && (c.at("FUNCTION") || c.at("PROCEDURE") || c.at("PROC") || c.at("TRIGGER"))
            if (redefined) return if (c.accept("TRIGGER")) trigger(s, c, 1) else { c.k++; ownObject(s, c, ScriptObjects.Kind.ROUTINE, 1) }
            val kind = objectKind(c) ?: return
            c.accept("IF", "EXISTS")
            if (kind == ScriptObjects.Kind.SEQUENCE) {
                val sequence = qualifiedName(c)
                if (!ownedBy(sequence, c) && !c.at("OWNER")) extend(s, kind, key(sequence.first, sequence.second))
                return
            }
            val key = objectKey(kind, c) ?: return
            if (kind == ScriptObjects.Kind.ROLE) {
                if (sqlServer && (c.accept("ADD", "MEMBER") || c.accept("DROP", "MEMBER"))) {
                    grantees += grantees(c.rest())
                    if (key !in roles) {
                        // not the fixed roles
                        if (!key.startsWith("db_")) grantees += key
                        return own.addRight(SqlTokens.text(sql, s.code), null, null)
                    }
                }
                if (key !in roles) return
                val text = withoutPasswords(s.code, key, role = true)
                // nothing but the password
                if (SqlTokens.tokenize(text).size > 3) own.extend(kind, key, text, null)
                return
            }
            if (c.at("OWNER") || c.at("COMPILE") || c.at("ENABLE")) return
            extend(s, kind, key)
            if (kind != ScriptObjects.Kind.TRIGGER && c.accept("RENAME", "TO")) {
                val name = ident(c.next())
                val title = Cursor(sql, s.code, 2).let { display(qualifiedName(it).first to name) }
                own.rename(kind, key, key.substringBefore('(').substringBeforeLast('.') + "." + name + if ('(' in key) "(" + key.substringAfter('(') else "", name, title)
            }
        }

        private fun alterTable(s: Statement, c: Cursor) {
            c.accept("IF", "EXISTS")
            c.accept("ONLY")
            val name = qualifiedName(c)
            own.usedByTables(s.code)
            val holder = table(name)
            if (holder == null) {
                // pg_dump: ALTER TABLE a_sequence OWNER TO …
                if (sequences.any { it.second == key(name.first, name.second) }) return
                // a script that first removes what an earlier run created: IF … ALTER TABLE t DROP CONSTRAINT c
                if (c.at("DROP")) return
                if (key(name.first, name.second) in partitionTables && listOf("ENABLE", "DISABLE", "FORCE").any { c.at(it, "ROW") }) {
                    if (c.at("DISABLE")) secured -= display(name) else if (display(name) !in secured) secured += display(name)
                    return
                }
                warn(s.line, Txt.ddlImporter.alterTableSkippedTableNot(table = display(name)))
                return
            }
            // SQL Server: ALTER TABLE t WITH CHECK ADD CONSTRAINT …; ALTER TABLE t [NO]CHECK CONSTRAINT fk (switching it on or off)
            if (sqlServer && !c.accept("WITH", "CHECK")) c.accept("WITH", "NOCHECK")
            if (sqlServer && (c.at("CHECK", "CONSTRAINT") || c.at("NOCHECK", "CONSTRAINT"))) return
            for (part in alterParts(c.rest())) {
                val a = Cursor(sql, part)
                when {
                    // PostgreSQL takes ALTER TABLE for a view too
                    postgres && holder.table.isView && setViewOptions(name, Cursor(sql, part)) -> Unit
                    a.accept("ADD") && a.peek()?.let { it.kind == Token.Kind.WORD && (it.text.uppercase() in constraintStart || (sqlServer && it.isWord("DEFAULT"))) } == true -> {
                        val primaryKey = mutableListOf<String>()
                        tableConstraint(s, holder, Cursor(sql, a.rest()), primaryKey)
                        setPrimaryKey(s, holder, primaryKey)
                    }
                    sqlServer && a.k == 1 && a.at("INDEX") -> inlineIndex(s, holder, a.rest())
                    a.k == 1 -> {
                        a.accept("COLUMN")
                        a.accept("IF", "NOT", "EXISTS")
                        column(s, holder, Cursor(sql, a.rest()), "")
                    }
                    a.accept("ALTER") -> {
                        a.accept("COLUMN")
                        alterColumn(s, holder, ident(a.next()), a)
                    }
                    a.accept("ATTACH", "PARTITION") -> table(qualifiedName(a))?.partition = true
                    postgres && a.accept("ENABLE", "ROW", "LEVEL", "SECURITY") -> holder.rowSecurity { it.copy(enabled = true) }
                    postgres && a.accept("DISABLE", "ROW", "LEVEL", "SECURITY") -> holder.rowSecurity { it.copy(enabled = false) }
                    postgres && a.accept("FORCE", "ROW", "LEVEL", "SECURITY") -> holder.rowSecurity { it.copy(forced = true) }
                    postgres && a.accept("NO", "FORCE", "ROW", "LEVEL", "SECURITY") -> holder.rowSecurity { it.copy(forced = false) }
                    // DISABLE TRIGGER t, ENABLE ALWAYS TRIGGER t; ENABLE TRIGGER is how it is created
                    (postgres || sqlServer) && (a.accept("DISABLE", "TRIGGER") || a.accept("ENABLE", "ALWAYS", "TRIGGER") || a.accept("ENABLE", "REPLICA", "TRIGGER")) -> {
                        val trigger = qualifiedName(a).second
                        val key = if (postgres) key(name.first, name.second) + "." + trigger else key(name.first, trigger)
                        own.extend(ScriptObjects.Kind.TRIGGER, key, sql.substring(s.code.first().start, c.t[c.k].start) + SqlTokens.text(sql, part), schemaSetting)
                    }
                    // a part that changes nothing a diagram shows; SET SCHEMA does
                    !a.at("SET", "SCHEMA") && a.peek()?.let { w ->
                        listOf("OWNER", "ENABLE", "DISABLE", "REPLICA", "CLUSTER", "SET", "RESET", "FORCE", "NO", "INHERIT",
                            "ATTACH", "DETACH", "VALIDATE", "OF", "NOT").any { w.isWord(it) }
                    } == true -> Unit
                    else -> warn(s.line, Txt.ddlImporter.alterTableNotApplied(table = display(name), part = SqlTokens.text(sql, part)))
                }
            }
        }

        /**
         * The steps of an `ALTER TABLE`, each with its own `ADD`: `ADD (a int, CONSTRAINT …)` holds several (Oracle, MySQL),
         * `ADD CONSTRAINT a …, CONSTRAINT b …` too (SQL Server), and Oracle writes them one after the other without a comma.
         */
        private fun alterParts(tokens: List<Token>): List<List<Token>> = buildList {
            var add: Token? = null
            for (part in SqlTokens.splitTopLevel(tokens)) {
                val first = part.firstOrNull() ?: continue
                if (sqlServer && add != null && listOf("ADD", "ALTER", "DROP").none { first.isWord(it) }) {
                    add(listOf(add) + part)
                    continue
                }
                add = first.takeIf { it.isWord("ADD") }
                val steps = mutableListOf(mutableListOf<Token>())
                var depth = 0
                for (t in part) {
                    if (t.isSymbol("(")) depth++
                    if (t.isSymbol(")")) depth--
                    if (oracle && depth == 0 && t.isWord("ADD") && steps.last().isNotEmpty()) steps += mutableListOf<Token>()
                    steps.last() += t
                }
                for (step in steps) {
                    if (step[0].isWord("ADD") && step.getOrNull(1)?.isSymbol("(") == true) {
                        SqlTokens.splitTopLevel(step.subList(2, SqlTokens.closing(step, 1))).forEach { add(listOf(step[0]) + it) }
                    } else add(step)
                }
            }
        }

        private fun alterColumn(s: Statement, holder: Holder, column: String, a: Cursor) {
            when {
                a.accept("SET", "DEFAULT") -> holder.update(column) { it.copy(default = defaultOf(a.restText())) }
                a.accept("DROP", "DEFAULT") -> holder.update(column) { it.copy(default = null) }
                a.accept("SET", "NOT", "NULL") -> holder.update(column) { it.copy(notNull = true) }
                a.accept("DROP", "NOT", "NULL") -> holder.update(column) { it.copy(notNull = false) }
                a.accept("ADD", "GENERATED") -> {
                    val always = a.accept("ALWAYS")
                    holder.update(column) { it.copy(identity = if (always) Identity.ALWAYS else Identity.BY_DEFAULT) }
                }
                a.accept("SET", "GENERATED") -> {
                    val always = a.accept("ALWAYS")
                    holder.update(column) { it.copy(identity = if (always) Identity.ALWAYS else Identity.BY_DEFAULT) }
                }
                a.accept("DROP", "IDENTITY") -> holder.update(column) { it.copy(identity = null) }
                a.accept("SET", "DATA", "TYPE") || a.accept("TYPE") -> {
                    val type = a.rest().takeWhile { !it.isWord("USING") && !it.isWord("COLLATE") }
                    holder.update(column) { it.copy(type = type(SqlTokens.text(sql, type))) }
                }
                // ALTER COLUMN c type [COLLATE x] [NULL | NOT NULL]: what is not said is the default again
                sqlServer && !a.at("ADD") && !a.at("DROP") -> {
                    val rest = a.rest()
                    val end = rest.indexOfFirst { it.isWord("COLLATE") || it.isWord("NOT") || it.isWord("NULL") || it.isWord("WITH") }.let { if (it < 0) rest.size else it }
                    val type = type(SqlTokens.text(sql, rest.subList(0, end)))
                    val at = rest.indexOfFirst { it.isWord("NULL") }
                    val collation = rest.indexOfFirst { it.isWord("COLLATE") }.takeIf { it >= 0 }?.let { rest.getOrNull(it + 1)?.name }
                    val notNull = if (at > 0) rest[at - 1].isWord("NOT") else config.typeSystem.notNullByDefault(type)
                    holder.update(column) { it.copy(type = type, notNull = notNull, collation = collation) }
                }
                // storage, statistics, the counter of an identity, ROWGUIDCOL …: nothing a diagram shows
                sqlServer || a.at("RESET") || a.at("RESTART") || a.at("SELECTIVITY") ||
                    listOf("STATISTICS", "STORAGE", "COMPRESSION", "VISIBLE", "INVISIBLE", "INCREMENT", "CACHE").any { a.at("SET", it) } ||
                    (a.at("SET") && a.peek(1)?.isSymbol("(") == true) -> Unit
                else -> warn(s.line, Txt.ddlImporter.alterTableNotApplied(table = display(holder.table.schema to holder.table.name), part = SqlTokens.text(sql, a.t)))
            }
        }

        // ------------------------------------------------------------ Sequences (serial)

        private fun createSequence(s: Statement, c: Cursor) {
            c.accept("IF", "NOT", "EXISTS")
            val name = qualifiedName(c)
            val key = key(name.first, name.second)
            sequences += display(name) to key
            var text = objectSql(s, display(name), s.code.indexOfFirst { it.isWord("SEQUENCE") })
            while (!c.done) {
                val from = c.k
                // the table comes later than the sequence
                if (ownedBy(name, c)) text = text.replace(SqlTokens.text(sql, c.t.subList(from, c.k)), "").trim() else c.k++
            }
            // a qualified name needs no setting, and a sequence names nothing else
            val qualified = c.t.withIndex().any { (k, t) -> t.isWord("SEQUENCE") && (c.t.getOrNull(k + 2)?.isSymbol(".") == true || c.t.getOrNull(k + 5)?.isSymbol(".") == true) }
            own.add(ScriptObjects.Kind.SEQUENCE, key, name.second, display(name), text, schemaSetting.takeUnless { qualified })
        }

        private fun ownedBy(sequence: Pair<String?, String>, c: Cursor): Boolean {
            if (!c.accept("OWNED", "BY")) return false
            if (c.accept("NONE")) return true
            val parts = mutableListOf(ident(c.next()))
            while (c.acceptSymbol(".")) parts += ident(c.next())
            if (parts.size >= 2) {
                sequencesOwned[key(sequence.first, sequence.second)] =
                    key(schemaOf(parts.dropLast(2).lastOrNull()), parts[parts.size - 2]) to parts.last()
            }
            return true
        }

        /**
         * An integer column whose default comes from its own sequence is `serial`, as in the database import: a sequence that
         * belongs to it (`OWNED BY`), or one named as `serial` names it (scripts often leave the `OWNED BY` out).
         */
        private fun serials() {
            val nextval = Regex("""^nextval\(\s*'((?:[^']|'')++)'(::regclass)?\s*\)$""", RegexOption.IGNORE_CASE)
            val used = mutableSetOf<String>()
            for ((tableKey, holder) in tables) {
                for (column in holder.table.columns) {
                    val default = column.default as? ColumnDefault.Expression ?: continue
                    val match = nextval.find(default.sql.trim()) ?: continue
                    val sequence = runCatching { qualifiedName(Cursor(match.groupValues[1], SqlTokens.tokenize(match.groupValues[1].replace("''", "'")))) }.getOrNull() ?: continue
                    // an unqualified one was looked up in the schema of its time, usually the table's
                    val ownKey = key(holder.table.schema, sequence.second)
                    val sequenceKey = if ('.' !in match.groupValues[1] && sequences.any { it.second == ownKey }) ownKey else key(sequence.first, sequence.second)
                    used += sequenceKey
                    val base = column.type.trim().lowercase().let { config.types.aliases[it] ?: it }
                    val serial = serialOf[base] ?: continue
                    if (sequenceKey !in sequencesOwned && sequences.any { it.second == sequenceKey } &&
                        sequenceKey == key(holder.table.schema, PostgresSpelling.serialSequence(holder.table.name, column.name))) {
                        sequencesOwned[sequenceKey] = tableKey to column.name
                    }
                    if (sequencesOwned[sequenceKey] == tableKey to column.name) {
                        holder.update(column.name) { it.copy(type = serial, default = null) }
                    }
                }
            }
            serialSequences = sequences.map { it.second }.filter { sequencesOwned.containsKey(it) && it in used }.toSet()
        }

        /** Sequences that the type `serial` creates itself. */
        private var serialSequences = emptySet<String>()

        // ------------------------------------------------------------ CREATE INDEX

        private fun createIndex(s: Statement, c: Cursor, unique: Boolean, method: String? = null, nullsNotDistinctBefore: Boolean = false) {
            c.accept("CONCURRENTLY")
            c.accept("IF", "NOT", "EXISTS")
            val name = if (c.at("ON")) null else qualifiedName(c).second
            if (mysql) mysqlIndexType(c)
            require(c.accept("ON"))
            c.accept("ONLY")
            val tableName = qualifiedName(c)
            val holder = table(tableName)
            if (holder == null || holder.table.isView) {
                val table = display(tableName)
                warn(s.line, when {
                    holder != null && name != null -> Txt.ddlImporter.namedIndexOnViewSkipped(name = name, table = table)
                    holder != null -> Txt.ddlImporter.indexOnViewSkipped(table = table)
                    name != null -> Txt.ddlImporter.namedIndexSkippedTableNotFound(name = name, table = table)
                    else -> Txt.ddlImporter.indexSkippedTableNotFound(table = table)
                })
                return
            }
            val using = if (c.accept("USING")) c.next().text.lowercase().takeIf { it != "btree" && !(mysql && it == "hash") } else null
            // H2: CREATE INDEX i ON t COMMENT '…' (…)
            val h2Comment = if (h2 && c.accept("COMMENT")) c.next().name else null
            addIndex(s, c, holder, name, unique, method ?: using, SqlTokens.splitTopLevel(c.group()), nullsNotDistinctBefore, h2Comment)
        }

        /** An index over [elementTokens]; what follows them stands at [c]. */
        private fun addIndex(
            s: Statement, c: Cursor, holder: Holder, name: String?, unique: Boolean, method: String?, elementTokens: List<List<Token>>,
            nullsNotDistinctBefore: Boolean = false, h2Comment: String? = null,
        ) {
            val elements = elementTokens.map { element(holder, it) }
            var include = emptyList<String>()
            var nullsNotDistinct = nullsNotDistinctBefore
            var where: String? = null
            var options = ""
            var comment = h2Comment ?: if (inlineComments || oracle) leadingComment(s) else ""
            if (mysql) comment = mysqlIndexOptions(c)
            // Oracle: storage clauses, ONLINE, LOCAL partitions …: not part of the model
            if (oracle) c.k = c.t.size
            while (!c.done) {
                when {
                    sqlServer && c.accept("WHERE") -> {
                        val start = c.k
                        while (!c.done && !c.at("WITH") && !c.at("ON")) if (c.isSymbol("(")) c.group() else c.k++
                        where = SqlServerSpelling.modelSql(SqlTokens.text(sql, c.t.subList(start, c.k)))
                    }
                    sqlServer && c.accept("WITH") -> options = SqlServerSpelling.indexOptions(SqlTokens.splitTopLevel(c.group()).map { SqlTokens.text(sql, it) })
                    sqlServer && c.accept("ON") -> { c.next(); if (c.isSymbol("(")) c.group() }
                    c.accept("INCLUDE") -> include = columnList(c.group()).map { holder.column(it)?.id ?: throw IllegalArgumentException("no column $it") }
                    c.accept("NULLS", "NOT", "DISTINCT") -> nullsNotDistinct = true
                    c.accept("NULLS", "DISTINCT") -> Unit
                    c.accept("WITH") -> options = indexOptions(SqlTokens.splitTopLevel(c.group()).map { SqlTokens.text(sql, it) })
                    c.accept("TABLESPACE") -> c.next()
                    c.accept("WHERE") -> { where = SqliteSpelling.stripParentheses(c.restText()); c.k = c.t.size }
                    else -> throw IllegalArgumentException("index")
                }
            }
            val columnNames = elements.map { e -> e.columnId?.let { id -> holder.table.column(id)?.name } ?: "expr" }
            val index = Index(
                id = id("i"),
                name = name ?: (listOf(holder.table.name) + columnNames + "idx").joinToString("_"),
                unique = unique, method = method, columns = elements, includeColumnIds = include, where = where,
                nullsNotDistinct = nullsNotDistinct, comment = comment, options = options,
            )
            holder.table = holder.table.copy(indexes = holder.table.indexes + index)
            // SQLite: the collation is part of the expression, and its indexes have no NULLS FIRST/LAST
            val lost = if (sqlite) emptyList() else elementTokens.zip(elements).filter { (tokens, e) ->
                val column = e.columnId?.let { holder.table.column(it) }
                losesOrdering(tokens, column?.let { it.collation ?: "default" }, nullsHigh = postgres)
            }
            if (lost.isNotEmpty()) {
                warn(s.line, Txt.common.indexOrderingNotTakenOver(
                    index = index.name, table = display(holder.table.schema to holder.table.name), columns = lost.joinToString(", ") { SqlTokens.text(sql, it.first) },
                ))
            }
        }

        /** A column, possibly with operator class and direction, or an expression. */
        private fun element(holder: Holder, tokens: List<Token>): IndexColumn {
            val c = Cursor(sql, tokens)
            var columnId: String? = null
            var expression: String? = null
            // Oracle and SQLite take expressions without parentheses around them: CASE … END, a || b
            if (oracle || (sqlite && tokens.none { it.isWord("COLLATE") })) {
                val direction = tokens.last().takeIf { it.isWord("DESC") || it.isWord("ASC") }
                val code = if (direction != null) tokens.dropLast(1) else tokens
                val group = code.indexOfFirst { it.isSymbol("(") }
                // a function call or one pair of parentheses around everything: read below
                val whole = group in 0..1 && SqlTokens.closing(code, group) == code.lastIndex
                if (code.size > 1 && !whole) return IndexColumn(null, direction?.isWord("DESC") == true, modelSql(SqlTokens.text(sql, code)))
            }
            when {
                c.isSymbol("(") -> expression = SqlTokens.text(sql, c.group()).let { if (mysql) MysqlSpelling.cleanExpression(it, null, database) else modelSql(it) }
                // MySQL: name(10) is a prefix of the column; the model has none. MariaDB chooses one itself for TEXT and BLOB.
                mysql && c.peek(1)?.isSymbol("(") == true && holder.column(ident(c.peek()!!)) != null -> {
                    val name = ident(c.next())
                    c.group()
                    val column = holder.column(name)!!
                    columnId = column.id
                    if (!(mariadb && config.typeSystem.notInKeys(column.type))) warn(c.t.first().line, Txt.ddlImporter.prefixLengthNotTakenOver(tableName = holder.table.name, name = name))
                }
                c.peek(1)?.isSymbol("(") == true || c.peek(1)?.isSymbol(".") == true -> {
                    // function call: lower(name), public.f(x)
                    while (!c.isSymbol("(")) c.k++
                    c.group()
                    val text = SqlTokens.text(sql, tokens.subList(0, c.k))
                    // Oracle: SYS_EXTRACT_UTC("CREATED") is how Oracle indexes a column with time zone
                    val column = if (oracle) OracleSpelling.indexedColumn(text)?.let { holder.column(upperNames!!.modelName(it)) } else null
                    if (column != null) columnId = column.id else expression = modelSql(text)
                }
                // Oracle: a constant, so that rows with NULL in every other column are in the index
                oracle && c.peek()?.let { it.kind == Token.Kind.NUMBER || it.kind == Token.Kind.STRING } == true -> expression = c.next().text
                else -> {
                    val name = ident(c.next())
                    columnId = holder.column(name)?.id ?: throw IllegalArgumentException("no column $name")
                }
            }
            var operatorClass: String? = null
            var descending = false
            while (!c.done) {
                when {
                    c.accept("COLLATE") -> {
                        collation(c)
                        // SQLite: name COLLATE NOCASE is an expression, as the database import reads it
                        if (sqlite) {
                            expression = SqlTokens.text(sql, tokens.subList(0, c.k))
                            columnId = null
                        }
                    }
                    c.accept("ASC") -> Unit
                    c.accept("DESC") -> descending = true
                    c.accept("NULLS", "FIRST") || c.accept("NULLS", "LAST") -> Unit
                    else -> {
                        val start = c.k
                        c.next()
                        while (c.acceptSymbol(".")) c.next()
                        if (c.isSymbol("(")) c.group()
                        // pg_dump qualifies operator classes of extensions: public.vector_l2_ops
                        operatorClass = SqlTokens.text(sql, tokens.subList(start, c.k)).replace(QUALIFIED_IN_DUMP, "")
                    }
                }
            }
            return IndexColumn(columnId, descending, expression, operatorClass)
        }

        /** Comments on the lines directly before a statement. */
        private fun leadingComment(s: Statement): String = commentsBefore(s).joinToString("\n") { it.commentText }

        private fun commentsBefore(s: Statement): List<Token> {
            val leading = s.tokens.takeWhile { it.isComment }
            var line = s.line
            val result = mutableListOf<Token>()
            for (t in leading.asReversed()) {
                val end = t.line + t.text.count { it == '\n' }
                if (end != line - 1 && end != line) break
                result += t
                line = t.line
            }
            return result.asReversed()
        }

        /**
         * Oracle: the index of a primary key or unique constraint (named like it, or `SYS_C…` over its columns), which
         * `DBMS_METADATA` and SQL Developer write as an index of its own: not part of the model.
         */
        private fun dropKeyIndexes(holder: Holder) {
            val t = holder.table
            val keys = buildList {
                if (t.primaryKey.isNotEmpty()) add(t.primaryKeyName to t.primaryKey.map { it.id })
                t.columns.filter { it.unique }.forEach { add(it.uniqueName to listOf(it.id)) }
                t.uniqueConstraints.forEach { add(it.name to it.columnIds) }
            }
            val generated = t.indexes.filter { i ->
                val columns = i.columns.map { it.columnId }
                keys.any { (name, ids) -> i.name == name || (GENERATED_ORACLE.matches(i.name) && columns == ids) }
            }
            if (generated.isNotEmpty()) holder.table = t.copy(indexes = t.indexes - generated.toSet())
        }

        /** H2's `SCRIPT` writes the storage of a materialized view as a table of its own (`MV$1`): it is not part of the model. */
        private fun dropMaterializedStorage() {
            val views = tables.values.filter { it.table.view?.materialized == true }.map { it.table.schema to it.table.name }
            tables.values.removeAll { h ->
                h.external == null && !h.table.isView && views.any { (schema, name) -> sameSchema(schema, h.table.schema) && Regex(Regex.escape(name) + "\\$\\d+").matches(h.table.name) }
            }
        }

        // ------------------------------------------------------------ CREATE VIEW

        private fun createView(s: Statement, c: Cursor, materialized: Boolean) {
            c.accept("IF", "NOT", "EXISTS")
            val name = qualifiedName(c)
            if (table(name)?.external != null) {
                warn(s.line, Txt.ddlImporter.existsModelAlreadyNotTaken(name = display(name)))
                return
            }
            if (table(name) != null) {
                warn(s.line, Txt.ddlImporter.appearsTwiceFirstDefinitionUsed(name = display(name)))
                return
            }
            // H2: CREATE FORCE VIEW v COMMENT '…' (columns) AS …: the columns are those of the query
            val h2Comment = if (h2 && c.accept("COMMENT")) c.next().name else null
            if (h2 && c.isSymbol("(")) c.group()
            if (oracle) {
                // DBMS_METADATA writes the columns of the query after the name, then options up to AS
                if (c.isSymbol("(")) c.group()
                while (!c.done && !c.at("AS")) if (c.isSymbol("(")) c.group() else c.k++
            }
            if (c.isSymbol("(")) {
                c.group()
                warn(s.line, Txt.ddlImporter.viewColumnListAfterName(view = display(name)))
            }
            // SQL Server: WITH SCHEMABINDING, VIEW_METADATA …
            if (sqlServer && c.accept("WITH")) while (!c.done && !c.at("AS")) c.k++
            var invoker = false
            if (c.accept("WITH")) c.group().let { if (postgres) invoker = viewOptions(name, it) == true }
            require(c.accept("AS"))
            var query = c.rest()
            if (materialized) {
                val n = query.size
                query = when {
                    n >= 3 && query[n - 3].isWord("WITH") && query[n - 2].isWord("NO") && query[n - 1].isWord("DATA") -> query.dropLast(3)
                    n >= 2 && query[n - 2].isWord("WITH") && query[n - 1].isWord("DATA") -> query.dropLast(2)
                    else -> query
                }
            }
            val view = Table(
                id("t"), name.second, Bounds(0, 0), schema = name.first,
                comment = h2Comment ?: if (inlineComments) leadingComment(s) else "",
                view = ViewDefinition(SqlTokens.text(sql, query).let { if (mysql) MysqlSpelling.cleanExpression(it, null, database) else modelSql(it) }, materialized, invoker),
            )
            tables[key(name.first, name.second)] = Holder(view)
        }

        // ------------------------------------------------------------ COMMENT ON

        private fun comment(s: Statement, c: Cursor) {
            if (postgres && c.accept("POLICY")) {
                val (name, holder) = policyOn(s, c) ?: return
                require(c.accept("IS"))
                val text = c.next().let { if (it.kind == Token.Kind.STRING) it.name else "" }
                holder.table.rowSecurity.policies.firstOrNull { it.name == name }?.let { p -> changePolicy(holder, p.id) { it.copy(comment = text) } }
                return
            }
            val kind = when {
                c.accept("TABLE") || c.accept("VIEW") || c.accept("MATERIALIZED", "VIEW") || c.accept("FOREIGN", "TABLE") -> "table"
                c.accept("COLUMN") -> "column"
                c.accept("INDEX") -> "index"
                else -> {
                    if (c.at("CONSTRAINT")) constraintComments++
                    val own = objectKind(c) ?: return
                    objectKey(own, c)?.let { extend(s, own, it) }
                    return
                }
            }
            val parts = mutableListOf(ident(c.next()))
            while (c.acceptSymbol(".")) parts += ident(c.next())
            require(c.accept("IS"))
            val value = c.next().let { if (it.isWord("NULL")) "" else { require(it.kind == Token.Kind.STRING); it.name } }
            when (kind) {
                "table" -> {
                    val name = schemaOf(parts.dropLast(1).lastOrNull()) to parts.last()
                    val holder = table(name) ?: return warn(s.line, Txt.ddlImporter.commentTableNotFound(table = display(name)))
                    holder.table = holder.table.copy(comment = value)
                }
                "column" -> {
                    val name = schemaOf(parts.dropLast(2).lastOrNull()) to parts[parts.size - 2]
                    val holder = table(name) ?: return warn(s.line, Txt.ddlImporter.commentTableNotFound(table = display(name)))
                    val column = parts.last()
                    if (holder.column(column) == null) {
                        if (!holder.table.isView) return warn(s.line, Txt.ddlImporter.commentColumnNotFound(table = display(name), column = column))
                        // view columns are documentation: the comment brings the column along
                        holder.table = holder.table.copy(columns = holder.table.columns + Column(id("c"), column, ""))
                    }
                    holder.update(column) { it.copy(comment = value) }
                }
                else -> {
                    val schema = schemaOf(parts.dropLast(1).lastOrNull())
                    val holder = tables.values.firstOrNull { h -> sameSchema(h.table.schema, schema) && h.table.indexes.any { it.name == parts.last() } }
                        ?: return warn(s.line, Txt.ddlImporter.commentIndexNotFound(index = parts.last()))
                    holder.table = holder.table.copy(indexes = holder.table.indexes.map { if (it.name == parts.last()) it.copy(comment = value) else it })
                }
            }
        }

        // ------------------------------------------------------------ SQL Server

        /**
         * `EXEC sp_addextendedproperty` (also `sys.sp_addextendedproperty`) with the property `MS_Description` is a comment of a table, view, column
         * or index (named or positional arguments); `sp_executesql` runs dynamic SQL (the drop section of the export).
         */
        private fun execute(s: Statement, c: Cursor) {
            if (c.isSymbol("(")) return other(s)
            val procedure = qualifiedName(c).second.lowercase()
            if (procedure == "sp_executesql") return
            if (procedure != "sp_addextendedproperty") return other(s)
            val order = listOf("name", "value", "level0type", "level0name", "level1type", "level1name", "level2type", "level2name")
            val arguments = mutableMapOf<String, String?>()
            SqlTokens.splitTopLevel(c.rest()).forEachIndexed { i, part ->
                val named = part.size >= 3 && part[0].isSymbol("@") && part[2].isSymbol("=")
                val value = if (named) part.drop(3) else part
                val key = if (named) part[1].text.lowercase() else order.getOrNull(i) ?: return@forEachIndexed
                // a variable (@schema = SCHEMA_NAME()) stands for the default schema
                arguments[key] = value.singleOrNull()?.takeIf { it.kind == Token.Kind.STRING }?.name
            }
            if (arguments["name"] != "MS_Description") return
            if (arguments["level2type"].equals("CONSTRAINT", ignoreCase = true)) constraintComments++
            // a comment of what became own SQL; with a variable it does not stand on its own
            val kind = when ((arguments["level1type"] ?: arguments["level0type"])?.uppercase()) {
                "TYPE" -> ScriptObjects.Kind.TYPE
                "FUNCTION", "PROCEDURE" -> ScriptObjects.Kind.ROUTINE
                "SEQUENCE" -> ScriptObjects.Kind.SEQUENCE
                "TABLE", "VIEW" -> null
                else -> return
            }
            if (kind != null) {
                val name = arguments["level1name"] ?: return
                if (arguments.values.none { it == null }) extend(s, kind, key(schemaOf(arguments["level0name"]), name))
                return
            }
            val text = arguments["value"].orEmpty()
            val name = schemaOf(arguments["level0name"]) to (arguments["level1name"] ?: return)
            val holder = table(name) ?: return warn(s.line, Txt.ddlImporter.commentTableNotFound(table = display(name)))
            val target = arguments["level2name"]
            when (arguments["level2type"]?.uppercase()) {
                null -> holder.table = holder.table.copy(comment = text)
                "COLUMN" -> {
                    val column = target ?: return
                    if (holder.column(column) == null) {
                        if (!holder.table.isView) return warn(s.line, Txt.ddlImporter.commentColumnNotFound(table = display(name), column = column))
                        holder.table = holder.table.copy(columns = holder.table.columns + Column(id("c"), column, ""))
                    }
                    holder.update(column) { it.copy(comment = text) }
                }
                "INDEX" -> {
                    val index = holder.table.indexes.firstOrNull { it.name.equals(target, ignoreCase = true) }
                        ?: return warn(s.line, Txt.ddlImporter.commentIndexNotFound(index = target.orEmpty()))
                    holder.table = holder.table.copy(indexes = holder.table.indexes.map { if (it.id == index.id) it.copy(comment = text) else it })
                }
                else -> Unit
            }
        }

        /**
         * SQL Server admits one NULL in a unique constraint or unique index: over columns that may be NULL it is
         * NULLS NOT DISTINCT, as the catalog import reads it; a unique constraint over one column that is NOT NULL is a
         * unique column.
         */
        private fun sqlServerUniques(holder: Holder) {
            val t = holder.table
            val byId = t.columns.associateBy { it.id }
            fun nullable(id: String) = byId[id]?.let { !it.notNull && !it.primaryKey } == true
            val becomeConstraints = t.columns.filter { it.unique && nullable(it.id) }
            val becomeColumns = t.uniqueConstraints.filter { u -> u.columnIds.size == 1 && !nullable(u.columnIds[0]) && byId[u.columnIds[0]]?.unique == false && !u.deferrable }
                .distinctBy { it.columnIds[0] }
            val columns = t.columns.map { c ->
                val single = becomeColumns.firstOrNull { it.columnIds[0] == c.id }
                when {
                    c in becomeConstraints -> c.copy(unique = false, uniqueName = null)
                    single != null -> c.copy(unique = true, uniqueName = single.name)
                    else -> c
                }
            }
            val uniques = (t.uniqueConstraints - becomeColumns.toSet()).map { it.copy(nullsNotDistinct = it.columnIds.any(::nullable)) } +
                becomeConstraints.map { UniqueConstraint(id("u"), it.uniqueName, listOf(it.id), nullsNotDistinct = true) }
            val indexes = t.indexes.map { i ->
                i.copy(nullsNotDistinct = i.unique && i.where == null && i.columns.any { it.columnId?.let(::nullable) == true })
            }
            holder.table = t.copy(columns = columns, uniqueConstraints = uniques, indexes = indexes)
        }

        // ------------------------------------------------------------ Foreign keys

        private fun foreignKeys(child: Holder): List<Relationship> = child.fks.mapNotNull { fk ->
            val parent = table(fk.parentSchema to fk.parentName)?.takeIf { !it.table.isView }
            val from = child.table.name
            if (parent == null) {
                warn(fk.line, Txt.ddlImporter.foreignKeyTableNotFound(from = from, to = display(fk.parentSchema to fk.parentName)))
                return@mapNotNull null
            }
            val parentColumns = fk.parentColumns.ifEmpty { parent.table.primaryKey.map { it.name } }
            val pairs = fk.columns.zip(parentColumns).map { (c, p) -> child.column(c) to parent.column(p) }
            if (fk.columns.size != parentColumns.size || pairs.any { it.first == null || it.second == null }) {
                warn(fk.line, Txt.ddlImporter.foreignKeyColumnsDoNotMatch(from = from, tableName = parent.table.name))
                return@mapNotNull null
            }
            val childColumns = pairs.map { it.first!! }
            Relationship(
                id = id("r"),
                name = fk.name,
                parentTableId = parent.table.id,
                childTableId = child.table.id,
                columns = pairs.map { ColumnPair(it.first!!.id, it.second!!.id) },
                onUpdate = fk.onUpdate,
                onDelete = fk.onDelete,
                parentCardinality = if (childColumns.all { it.notNull || it.primaryKey }) Cardinality.ONE else Cardinality.ZERO_OR_ONE,
                childCardinality = if (childColumns.map { it.id }.toSet() in uniqueSets(child.table)) Cardinality.ZERO_OR_ONE else Cardinality.ZERO_OR_MANY,
            )
        }

        private fun uniqueSets(t: Table): Set<Set<String>> = buildSet {
            if (t.primaryKey.isNotEmpty()) add(t.primaryKey.map { it.id }.toSet())
            t.columns.filter { it.unique }.forEach { add(setOf(it.id)) }
            t.uniqueConstraints.forEach { add(it.columnIds.toSet()) }
            t.indexes.filter { i -> i.unique && i.where == null && i.columns.all { it.columnId != null } }.forEach { i -> add(i.columns.map { it.columnId!! }.toSet()) }
        }

        // ------------------------------------------------------------ Report

        private fun report() {
            fun report(found: List<String>, what: String) {
                if (found.isNotEmpty()) warn(null, Txt.common.notTakenOver(count = found.size, what = what, names = found.joinToString(", ")))
            }
            report(partitions, Txt.ddlImporter.partitionOnlyPartitionedTable)
            report(partitioned, Txt.common.partitioningOnlyTable)
            report(virtualTables, Txt.ddlImporter.virtualTable)
            report(synonyms, Txt.common.synonym)
            report(others, Txt.ddlImporter.otherStatement)
            if (secured.isNotEmpty()) warn(null, Txt.common.rowLevelSecurityNotTakenOver(count = secured.size, names = secured.joinToString(", ")))
            report(policies, Txt.common.rowLevelSecurityPolicy)
            listOf(
                ScriptObjects.Kind.ROLE to Txt.ddlImporter.role, ScriptObjects.Kind.SCHEMA to Txt.ddlImporter.schema, ScriptObjects.Kind.TYPE to Txt.ddlImporter.ownType,
                ScriptObjects.Kind.SEQUENCE to Txt.common.standaloneSequence, ScriptObjects.Kind.ROUTINE to Txt.common.functionProcedure, ScriptObjects.Kind.TRIGGER to Txt.common.trigger,
            ).forEach { (kind, what) ->
                val names = own.titles(kind)
                if (names.isNotEmpty()) warn(null, Txt.ddlImporter.takenAsOwnSql(count = names.size, what = what, names = names.joinToString(", ")))
            }
            if (passwords.isNotEmpty()) warn(null, Txt.ddlImporter.passwordNotTakenOver(names = passwords.joinToString(", ")))
            if (own.rightsCount > 0) warn(null, Txt.ddlImporter.grantsTakenAsOwnSql(count = own.rightsCount))
            val missing = grantees.filter { it.substringBefore('@').lowercase() !in roles }
            if (own.rightsCount > 0 && missing.isNotEmpty()) warn(null, Txt.ddlImporter.rolesMustExist(names = missing.joinToString(", ")))
            val policyRoles = tables.values.filter { it.external == null }.flatMap { h -> h.table.rowSecurity.policies.flatMap { it.roles } }.distinct()
            val missingPolicyRoles = policyRoles.filter { it !in EVERYWHERE && !it.startsWith("pg_") && it.lowercase() !in roles } - (if (own.rightsCount > 0) missing.toSet() else emptySet())
            if (missingPolicyRoles.isNotEmpty()) warn(null, Txt.common.policyRolesMustExist(names = missingPolicyRoles.joinToString(", ")))
            if (constraintComments > 0) warn(null, Txt.ddlImporter.constraintCommentsNotTakenOver(count = constraintComments))
            if (data + copies > 0) warn(null, Txt.ddlImporter.dataNotTakenOverStatement(count = data + copies))
        }
    }
}
