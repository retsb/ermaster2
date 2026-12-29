package org.ermaster2.dialect

import org.ermaster2.model.Database

/** Reads a script as far as the check and the export of own SQL need it: comments, strings, statements; no parser. */
object SqlText {

    /** [text]: the script with blanks for what was asked; [unclosed]: the quote or comment that is opened but never closed. */
    class Scan(val text: String, val unclosed: String?)

    fun withoutComments(sql: String, database: Database, strings: Boolean = false): String = scan(sql, database, strings).text

    /**
     * [sql] with blanks for its comments, of the same length and with the same lines. What only looks like one in a string, a quoted name
     * or a function body between dollar signs stays, and so do the executable comments of MySQL. With [strings] these strings and
     * bodies become blanks too. [section] is told every comment, string, quoted name and body: its kind, start and end.
     * [script] is off for a single expression or query: at its start no commands of the clients stand (`REM`, `\echo`, `.read`).
     */
    fun scan(sql: String, database: Database, strings: Boolean, script: Boolean = true, section: (SqlSection.Kind, Int, Int) -> Unit = { _, _, _ -> }): Scan {
        val mysql = database.isMysql
        val dollars = database == Database.POSTGRESQL || database == Database.H2
        val brackets = database == Database.SQLSERVER || database == Database.SQLITE
        val nested = database == Database.POSTGRESQL || database == Database.SQLSERVER || database == Database.H2
        val out = StringBuilder(sql)
        var unclosed: String? = null
        fun blank(from: Int, to: Int) {
            for (n in from until minOf(to, sql.length)) if (sql[n] != '\n') out[n] = ' '
        }

        /** Behind the next [close] from [from] on; the end of the script if [open] is never closed. */
        fun endOf(close: String, from: Int, open: String): Int {
            val at = sql.indexOf(close, from)
            if (at < 0) unclosed = unclosed ?: open
            return if (at < 0) sql.length else at + close.length
        }

        fun lineEnd(from: Int) = sql.indexOf('\n', from).let { if (it < 0) sql.length else it }

        fun endOfQuoted(from: Int, quote: Char, escapes: Boolean): Int {
            var end = from + 1
            // a doubled quote stands for itself
            while (end < sql.length && (sql[end] != quote || sql.getOrNull(end + 1) == quote)) end += if (sql[end] == quote || (escapes && sql[end] == '\\')) 2 else 1
            if (end >= sql.length) unclosed = unclosed ?: quote.toString()
            return minOf(end + 1, sql.length)
        }

        /** `[a]]b]`: SQL Server doubles the bracket, SQLite has no way to write it. */
        fun endOfBrackets(from: Int): Int {
            var end = endOf("]", from, "[")
            while (database == Database.SQLSERVER && sql.getOrNull(end) == ']') end = endOf("]", end + 1, "[")
            return end
        }

        fun endOfComment(from: Int): Int {
            if (!nested) return endOf("*/", from + 2, "/*")
            var depth = 1
            var k = from + 2
            while (depth > 0) {
                val close = sql.indexOf("*/", k)
                if (close < 0) return endOf("*/", k, "/*")
                val open = sql.indexOf("/*", k)
                if (open in 0 until close) { depth++; k = open + 2 } else { depth--; k = close + 2 }
            }
            return k
        }

        // once there is no `\.` any more, there is none further on either: not searched again for every `\copy`
        var rowsEnd = true

        /** Behind the line with `\.` that ends the rows from [from] on. */
        fun endOfRows(from: Int): Int? = (if (rowsEnd) COPY_END.find(sql, from) else null)?.range?.last?.plus(1).also { rowsEnd = it != null }

        // nothing but blanks and comments since the last statement; there the clients take their own commands
        var atStart = true
        var clientLine = false
        var statement = 0
        var k = 0
        while (k < sql.length) {
            val c = sql[k]
            if (c == '\n' && clientLine && sql.substring(maxOf(0, k - 2), k).trimEnd('\r').lastOrNull() != '-') { clientLine = false; atStart = true }
            if (c == ';') {
                atStart = true
                val copies = database == Database.POSTGRESQL && COPY_DATA.containsMatchIn(out.substring(statement, k).trimStart())
                statement = k + 1
                if (copies) {
                    // the rows up to a line with `\.`
                    val rows = sql.indexOf('\n', k).let { if (it < 0) sql.length else it }
                    val end = endOfRows(rows) ?: sql.length
                    blank(rows, end)
                    section(SqlSection.Kind.STRING, rows, end)
                    k = end
                    continue
                }
            }
            // `\connect x`, `\echo it's done`, `SELECT … \gexec` (psql): up to the end of the line, and it ends the statement
            if (script && c == '\\' && database == Database.POSTGRESQL && k + 1 < sql.length && (sql[k + 1].isLetter() || sql[k + 1] == '!')) {
                val line = lineEnd(k)
                val end = if (COPY_CLIENT.containsMatchIn(sql.substring(k, line))) endOfRows(line) ?: line else line
                blank(k, end)
                section(SqlSection.Kind.COMMENT, k, end)
                out[k] = ';'
                atStart = true
                statement = end
                k = end
                continue
            }
            // `.read file` (sqlite3)
            if (script && c == '.' && database == Database.SQLITE && atStart) {
                val end = lineEnd(k)
                blank(k, end)
                section(SqlSection.Kind.COMMENT, k, end)
                k = end
                continue
            }
            if (script && database == Database.ORACLE && atStart && !c.isWhitespace()) {
                if (SQLPLUS_TEXT.matchesAt(sql, k)) {
                    val end = lineEnd(k)
                    blank(k, end)
                    section(SqlSection.Kind.COMMENT, k, end)
                    k = end
                    continue
                }
                clientLine = SQLPLUS_LINE.matchesAt(sql, k)
            }
            val inWord = k > 0 && isWordPart(sql[k - 1])
            // nq'…' (Oracle)
            val national = k > 0 && sql[k - 1] in "nN" && (k == 1 || !isWordPart(sql[k - 2]))
            // JavaScript functions of MySQL 9; elsewhere there `$$` is the usual delimiter
            val javaScript = c == '$' && database == Database.MYSQL && SCRIPT_BODY.containsMatchIn(out.substring(maxOf(0, k - 20), k))
            val dollar = if (c == '$' && (dollars || javaScript) && !inWord) DOLLAR_QUOTE.matchAt(sql, k)?.value else null
            val prefix = if ((!inWord || national) && !mysql && k + 1 < sql.length && sql[k + 1] == '\'') c.lowercaseChar() else ' '
            val comment = sql.startsWith("--", k) || sql.startsWith("/*", k)
            if (!c.isWhitespace() && c != ';' && !comment) atStart = c == '/' && database == Database.ORACLE && SLASH_AT.matchesAt(sql, k)
            k = when {
                dollar != null -> endOf(dollar, k + dollar.length, dollar).also { if (strings) blank(k, it); section(if (javaScript) SqlSection.Kind.STRING else SqlSection.Kind.BODY, k, it) }
                // E'it\'s' (PostgreSQL)
                prefix == 'e' && database == Database.POSTGRESQL -> endOfQuoted(k + 1, '\'', escapes = true).also { if (strings) blank(k, it); section(SqlSection.Kind.STRING, k, it) }
                // q'[it's]' (Oracle)
                prefix == 'q' && database == Database.ORACLE && k + 2 < sql.length -> {
                    val open = sql[k + 2]
                    endOf("${CLOSING[open] ?: open}'", k + 3, "q'$open").also { if (strings) blank(k, it); section(SqlSection.Kind.STRING, k, it) }
                }
                c == '\'' || c == '"' || c == '`' -> {
                    val string = c == '\'' || (mysql && c == '"')
                    endOfQuoted(k, c, escapes = mysql && c != '`').also { if (strings && string) blank(k, it); section(if (string) SqlSection.Kind.STRING else SqlSection.Kind.NAME, k, it) }
                }
                c == '[' && brackets -> endOfBrackets(k).also { section(SqlSection.Kind.NAME, k, it) }
                (sql.startsWith("--", k) && !(mysql && k + 2 < sql.length && !sql[k + 2].isWhitespace())) || (mysql && c == '#') || (database == Database.H2 && sql.startsWith("//", k)) -> {
                    val end = lineEnd(k)
                    blank(k, end)
                    section(SqlSection.Kind.COMMENT, k, end)
                    end
                }
                sql.startsWith("/*", k) && !(mysql && (sql.startsWith("/*!", k) || sql.startsWith("/*M!", k))) -> endOfComment(k).also { blank(k, it); section(SqlSection.Kind.COMMENT, k, it) }
                else -> k + 1
            }
        }
        return Scan(out.toString(), unclosed)
    }

    enum class Kind {
        PLAIN,

        /** Oracle: PL/SQL and the like, which SQL*Plus reads up to a line with `/`. */
        ROUTINE,

        /** A command of SQL*Plus, one line without `;`. */
        CLIENT,
    }

    /** From [start] to [end] without its `;` (or other delimiter) and the blanks around it; [next] behind the delimiter, which is there if [closed]. */
    class Statement(val start: Int, val end: Int, val next: Int, val closed: Boolean, val kind: Kind)

    /** The statements of [code], which has blanks for comments and strings. A routine is one statement with all in it. */
    fun statements(code: String, database: Database): List<Statement> {
        val found = mutableListOf<Statement>()
        fun add(from: Int, to: Int, next: Int, closed: Boolean, kind: Kind = Kind.PLAIN) {
            var start = from
            var end = to
            while (start < end && code[start].isWhitespace()) start++
            while (end > start && code[end - 1].isWhitespace()) end--
            if (start < end) found += Statement(start, end, next, closed, kind)
        }

        /** The statements from [from] to [to], where a separator ends the last one ([closed]); one that [whole] matches reaches to the end. */
        fun split(from: Int, to: Int, next: Int, closed: Boolean, whole: Regex? = null) {
            var start = from
            while (start < to) {
                while (start < to && code[start].isWhitespace()) start++
                val client = database == Database.ORACLE && SQLPLUS_LINE.matchesAt(code, start)
                val routine = whole != null && (whole.matchesAt(code, start) || (database == Database.ORACLE && WITH_FUNCTION.matchesAt(code, start)))
                val end = when {
                    client -> endOfClientLine(code, start, to)
                    routine -> to
                    else -> endOfStatement(code, start, to, database)
                }
                if (end < to) add(start, end, end + 1, closed = true, if (client) Kind.CLIENT else Kind.PLAIN)
                else add(start, end, next, closed, if (client) Kind.CLIENT else if (routine) Kind.ROUTINE else Kind.PLAIN)
                start = end + 1
            }
        }

        fun chunks(separator: Regex, whole: Regex) {
            var from = 0
            separator.findAll(code).forEach { split(from, it.range.first, it.range.last + 1, closed = true, whole); from = it.range.last + 1 }
            split(from, code.length, code.length, closed = false, whole)
        }

        when {
            database == Database.ORACLE -> chunks(SLASH_LINE, ORACLE_WHOLE)
            database == Database.SQLSERVER -> chunks(GO_LINE, SQLSERVER_WHOLE)
            database.isMysql -> {
                var from = 0
                var delimiter = ";"
                fun part(to: Int) {
                    if (delimiter == ";") return split(from, to, to, closed = false)
                    while (from < to) {
                        val end = code.indexOf(delimiter, from).let { if (it < 0 || it > to) to else it }
                        val next = minOf(end + delimiter.length, code.length)
                        add(from, end, next, closed = end < to)
                        from = next
                        if (end == to) break
                    }
                }
                DELIMITER_LINE.findAll(code).forEach {
                    part(it.range.first)
                    delimiter = it.groupValues[1]
                    from = it.range.last + 1
                }
                part(code.length)
            }
            else -> split(0, code.length, code.length, closed = false)
        }
        return found
    }

    /** A `-` at the end of the line continues a command of SQL*Plus. */
    private fun endOfClientLine(code: String, start: Int, to: Int): Int {
        var from = start
        while (true) {
            val end = code.indexOf('\n', from)
            if (end < 0 || end >= to) return to
            if (!code.substring(from, end).trimEnd().endsWith('-')) return end
            from = end + 1
        }
    }

    /** The words and signs of [code] from [start] on, read only as far as they are asked for. */
    private class Tokens(private val code: String, private val start: Int, private val to: Int, private val token: Regex) {
        private val found = mutableListOf<MatchResult>()

        private fun at(k: Int): MatchResult? {
            while (found.size <= k) found += token.find(code, found.lastOrNull()?.range?.last?.plus(1) ?: start)?.takeIf { it.range.first < to } ?: return null
            return found.getOrNull(k)
        }

        fun word(k: Int): String? = at(k)?.value?.uppercase()
        fun position(k: Int): Int = at(k)?.range?.first ?: to

        // for the words from [thenFrom] up to the next `;`: see [leadsToThen]
        private var thenFrom = 0
        private var then = BooleanArray(0)

        /** Whether a `THEN` follows from the word [k] on, with no end of an expression before it; found once for all words up to the next `;`. */
        fun leadsToThen(k: Int): Boolean {
            if (k !in thenFrom until thenFrom + then.size) {
                var end = k
                while (word(end).let { it != null && it != ";" }) end++
                val leads = BooleanArray(end - k + 1)
                val closing = ArrayDeque<Int>()
                for (n in end - 1 downTo k) {
                    leads[n - k] = when (word(n)) {
                        "THEN" -> true
                        "ELSE", "END", "WHEN", "," -> false
                        ")" -> { closing.addLast(n); false }
                        "(" -> closing.removeLastOrNull()?.let { leads[it + 1 - k] } ?: false
                        else -> leads[n + 1 - k]
                    }
                }
                thenFrom = k
                then = leads
            }
            return then[k - thenFrom]
        }
    }

    /** The `;` that ends the statement at [start], not one within a body between `BEGIN` and `END`. */
    private fun endOfStatement(code: String, start: Int, to: Int, database: Database): Int {
        val mysql = database.isMysql
        val rule = database == Database.POSTGRESQL && RULE.matchesAt(code, start)
        val body = when {
            mysql -> MYSQL_BODY.matchesAt(code, start)
            database == Database.SQLITE -> SQLITE_BODY.matchesAt(code, start)
            database == Database.POSTGRESQL -> rule || POSTGRESQL_BODY.matchesAt(code, start)
            else -> false
        }
        if (!body) return code.indexOf(';', start).let { if (it < 0 || it > to) to else it }
        val tokens = Tokens(code, start, to, if (database == Database.SQLITE) TOKEN_BRACKETS else TOKEN)
        // a package has an END, but no BEGIN
        var depth = if (mysql && PACKAGE.matchesAt(code, start)) 1 else 0
        // the depth at each open parenthesis: in there only CASE has an END, everything else is a name
        val parentheses = ArrayDeque<Int>()
        var k = 0
        while (true) {
            val word = tokens.word(k) ?: return to
            val next = tokens.word(k + 1)
            when (word) {
                ";" -> if (depth <= 0) return tokens.position(k)
                // CREATE RULE … DO (INSERT …; INSERT …)
                "(" -> if (rule) depth++ else parentheses.addLast(depth)
                ")" -> if (rule) depth-- else parentheses.removeLastOrNull()
                // a trigger of SQLite has only one block; there `begin` may be a column
                "BEGIN" -> if (parentheses.isEmpty() && (database != Database.POSTGRESQL || next == "ATOMIC") && (database != Database.SQLITE || depth == 0)) depth++
                "CASE" -> if (!rule && (depth > 0 || mysql)) depth++
                "LOOP", "WHILE" -> if (mysql) depth++
                "REPEAT" -> if (mysql && next != "(") depth++
                // FOR i IN … DO (MariaDB)
                "FOR" -> if (database == Database.MARIADB && tokens.word(k + 2) == "IN") depth++
                "IF" -> if (mysql && (k == 0 || tokens.word(k - 1) != "WHEN") && opensIf(tokens, k)) depth++
                "END" -> if (!rule && parentheses.lastOrNull().let { it == null || it < depth }) {
                    depth--
                    if (mysql && next in BLOCK_WORDS) k++
                }
            }
            k++
        }
    }

    /** `IF … THEN`, not the function `IF(a, b, c)` or `IF EXISTS`. */
    private fun opensIf(tokens: Tokens, at: Int): Boolean {
        val next = tokens.word(at + 1)
        if (next == "NOT" && tokens.word(at + 2) == "EXISTS" && tokens.word(at + 3) != "(") return false
        if (next == "EXISTS" && tokens.word(at + 2) != "(") return false
        if (next == "(" && at > 0 && tokens.word(at - 1) !in BEFORE_IF) return false
        return tokens.leadsToThen(at + 1)
    }

    private fun isWordPart(c: Char) = c.isLetterOrDigit() || c == '_' || c == '$'

    private val Database.isMysql get() = this == Database.MYSQL || this == Database.MARIADB

    private val DOLLAR_QUOTE = Regex("""\$(?:[\p{L}_][\p{L}\p{N}_]*)?\$""")
    private val CLOSING = mapOf('[' to ']', '(' to ')', '{' to '}', '<' to '>')

    /** Lines of SQL*Plus with free text. */
    private val SQLPLUS_TEXT = Regex("""(?:REM|REMARK|PROMPT|HOST)(?:[ \t]+(?!:=)|(?=\r?\n|$))""", RegexOption.IGNORE_CASE)

    /** Other commands of SQL*Plus, which end with the line; `SET ROLE` and the like are SQL. */
    private val SQLPLUS_LINE = Regex(
        """(?:SET[ \t]+(?!ROLE\b|TRANSACTION\b|CONSTRAINTS?\b)\w|(?:WHENEVER|SHOW?|EXEC(?:UTE)?|SPO(?:OL)?|DEF(?:INE)?|UNDEF(?:INE)?|CONN(?:ECT)?|DISC(?:ONNECT)?|VAR(?:IABLE)?|PRINT|COL(?:UMN)?|BRE(?:AK)?|BTITLE|TTITLE|CL(?:EAR)?|ACC(?:EPT)?|PAUSE|EXIT|QUIT|START|DESC(?:RIBE)?|TIMING|STORE|ARCHIVE)\b|@)""",
        RegexOption.IGNORE_CASE,
    )
    private val SLASH_AT = Regex("""/[ \t\r]*(?=\n|$)""")
    private val COPY_DATA = Regex("""^COPY\b[\s\S]*\bFROM\s+STDIN\b""", RegexOption.IGNORE_CASE)
    private val COPY_CLIENT = Regex("""^\\copy\b.*\bfrom\s+stdin\b""", RegexOption.IGNORE_CASE)
    private val SCRIPT_BODY = Regex("""\bAS\s*$""", RegexOption.IGNORE_CASE)

    /** A function within a query: SQL*Plus reads such a statement up to `/`, too. */
    private val WITH_FUNCTION = Regex("""\w[^;]{0,4000}?\bWITH\s+(?:FUNCTION|PROCEDURE)\b""", RegexOption.IGNORE_CASE)
    private val PACKAGE = Regex("""CREATE\s+(?:OR\s+REPLACE\s+)?(?:DEFINER\s*=[^;]{0,200}?\s)?PACKAGE\b""", RegexOption.IGNORE_CASE)

    /** What stands before a statement `IF (…) THEN`; behind anything else it is the function. */
    private val BEFORE_IF = setOf(";", "THEN", "ELSE", "DO", "BEGIN", "LOOP", "REPEAT", "ROW", ")", "DETERMINISTIC", "DATA", "SQL")
    private val COPY_END = Regex("""\n\\\.[ \t\r]*(?=\n|$)""")
    val SLASH_LINE = Regex("""^[ \t]*/[ \t\r]*$""", RegexOption.MULTILINE)
    private val GO_LINE = Regex("""^[ \t]*GO(?:[ \t]+\d+)?[ \t;\r]*$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    /** `DELIMITER $$`, a command of the client of MySQL and MariaDB. */
    val DELIMITER_LINE = Regex("""^[ \t]*DELIMITER[ \t]+(\S+).*$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val ORACLE_WHOLE = Regex(
        """(?:DECLARE\b|BEGIN\b|<<|(?:WITH\s+(?:FUNCTION|PROCEDURE)|CREATE\s+(?:OR\s+REPLACE\s+)?(?:AND\s+\w+\s+)?(?:(?:NO)?FORCE\s+)?(?:(?:NON)?EDITIONABLE\s+)?(?:FUNCTION|PROCEDURE|PACKAGE|TRIGGER|TYPE|JAVA|LIBRARY|MLE\s+MODULE))\b)""",
        RegexOption.IGNORE_CASE,
    )
    private val SQLSERVER_WHOLE = Regex("""(?:CREATE|ALTER)\s+(?:OR\s+ALTER\s+)?(?:FUNCTION|PROC|PROCEDURE|TRIGGER)\b""", RegexOption.IGNORE_CASE)

    /**
     * `DEFINER = user@host` up to the word that says what is created; an account in quotes is blanked. Every run of blanks can be read in one
     * way only: with several, a thousand of them took seconds (#216).
     */
    private const val DEFINER = """DEFINER\s*+=(?:\s++|[@%.()]|`[^`]*+`|(?!(?<![@.])(?:AGGREGATE|FUNCTION|PROCEDURE|TRIGGER|EVENT|PACKAGE|VIEW|SQL\s++SECURITY)\b(?!\s*+[@.]))\w++)*+"""
    private val MYSQL_BODY = Regex(
        """(?:CREATE|ALTER)\s+(?:OR\s+REPLACE\s+)?(?:$DEFINER)?(?:AGGREGATE\s+)?(?:FUNCTION|PROCEDURE|TRIGGER|EVENT|PACKAGE)\b|BEGIN\s+NOT\s+ATOMIC\b|(?:DECLARE|IF|CASE|LOOP|WHILE|REPEAT|FOR)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val SQLITE_BODY = Regex("""CREATE\s+(?:TEMP\s+|TEMPORARY\s+)?TRIGGER\b""", RegexOption.IGNORE_CASE)
    private val POSTGRESQL_BODY = Regex("""CREATE\s+(?:OR\s+REPLACE\s+)?(?:FUNCTION|PROCEDURE)\b""", RegexOption.IGNORE_CASE)
    private val RULE = Regex("""CREATE\s+(?:OR\s+REPLACE\s+)?RULE\b""", RegexOption.IGNORE_CASE)
    private val BLOCK_WORDS = setOf("IF", "CASE", "LOOP", "WHILE", "REPEAT", "FOR")

    /** A name behind a dot is never a keyword (`NEW.end`), so the dot belongs to it. */
    private const val WORDS = """"[^"]*"|`[^`]*`|\.\s*[\p{L}_][\p{L}\p{N}_@$#]*|[\p{L}_@$#][\p{L}\p{N}_@$#]*|[;(),]"""
    private val TOKEN = Regex(WORDS)
    private val TOKEN_BRACKETS = Regex("""\[[^\]]*+(?:\]|$)|$WORDS""")
}
