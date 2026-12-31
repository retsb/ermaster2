package org.ermaster2.dbimport

/** A token of SQL text, with its position in the text and its line (comments are tokens too). */
internal data class Token(
    val kind: Kind, val text: String, val start: Int, val end: Int, val line: Int,
    /** A string in which a backslash starts an escape sequence (MySQL). */
    val escapes: Boolean = false,
) {
    enum class Kind { WORD, QUOTED, STRING, NUMBER, SYMBOL, COMMENT }

    val isComment get() = kind == Kind.COMMENT

    /** Keyword test: unquoted word, case ignored. */
    fun isWord(word: String) = kind == Kind.WORD && text.equals(word, ignoreCase = true)

    fun isSymbol(symbol: String) = kind == Kind.SYMBOL && text == symbol

    /** Name of an identifier: unquoted word or quoted with `"…"`, `U&"…"`, `` `…` `` or `[…]`. */
    val name: String
        get() = when (kind) {
            Kind.QUOTED -> when (text[0]) {
                // SQL standard Unicode escapes, as H2 writes names beyond ASCII: U&"\9867\5ba2"
                'U', 'u' -> unicodeUnescape(text.substring(3, text.length - 1).replace("\"\"", "\""))
                '[' -> text.substring(1, text.length - 1).replace("]]", "]")
                else -> text.substring(1, text.length - 1).replace("${text[0]}${text[0]}", "${text[0]}")
            }
            Kind.STRING -> when {
                text.startsWith("U&'", ignoreCase = true) -> unicodeUnescape(text.substring(3, text.length - 1).replace("''", "'"))
                // PostgreSQL dollar quoting: $$…$$ or $tag$…$tag$
                text.startsWith("$") -> text.indexOf('$', 1).let { tag -> text.substring(tag + 1, text.length - tag - 1) }
                // national string N'…'
                text[0] == 'Q' || text[0] == 'q' -> text.substring(3, maxOf(3, text.length - 2))
                text.startsWith("nq'", ignoreCase = true) -> text.substring(4, maxOf(4, text.length - 2))
                text[0] == 'N' || text[0] == 'n' -> text.substring(2, text.length - 1).replace("''", "'")
                // PostgreSQL escape string E'…'
                text[0] == 'E' || text[0] == 'e' -> unescape(text.substring(2, text.length - 1))
                escapes -> unescape(text.substring(1, text.length - 1))
                else -> text.substring(1, text.length - 1).replace("''", "'")
            }
            else -> text
        }

    /** `\XXXX` and `\+XXXXXX` as code points, `\\` as a backslash (SQL standard, without UESCAPE). */
    private fun unicodeUnescape(s: String): String = buildString {
        var k = 0
        while (k < s.length) {
            val c = s[k]
            when {
                c != '\\' || k + 1 >= s.length -> { append(c); k++ }
                s[k + 1] == '\\' -> { append('\\'); k += 2 }
                s[k + 1] == '+' && k + 8 <= s.length -> { append(codePoint(s.substring(k + 2, k + 8).toInt(16))); k += 8 }
                k + 5 <= s.length -> { append(s.substring(k + 1, k + 5).toInt(16).toChar()); k += 5 }
                else -> { append(c); k++ }
            }
        }
    }

    private fun unescape(s: String): String = buildString {
        var k = 0
        while (k < s.length) {
            val c = s[k]
            if (c == '\\' && k + 1 < s.length) {
                append(when (val n = s[k + 1]) { 'n' -> '\n'; 't' -> '\t'; 'r' -> '\r'; 'b' -> '\b'; 'f' -> '\u000C'; else -> n })
                k += 2
            } else if (c == '\'' && k + 1 < s.length && s[k + 1] == '\'') {
                append('\''); k += 2
            } else { append(c); k++ }
        }
    }

    /** Text of a comment without `--` or `/* */`. */
    val commentText: String
        get() = if (text.startsWith("--")) text.removePrefix("--").trim() else text.removePrefix("/*").removeSuffix("*/").trim()
}

/**
 * Splits SQL text into tokens (SQLite and PostgreSQL syntax for names, strings, numbers and comments). With [mysql]:
 * backslash escapes in strings and `#` comments.
 */
internal object SqlTokens {

    private val DOLLAR = Regex("""\$([A-Za-z_][A-Za-z0-9_]*)?\$""")

    private val Q_QUOTE = Regex("""[nN]?[qQ]'\S""")

    fun tokenize(sql: String, mysql: Boolean = false): List<Token> {
        val tokens = mutableListOf<Token>()
        var i = 0
        var line = 1
        fun add(kind: Token.Kind, end: Int, escapes: Boolean = false) {
            tokens += Token(kind, sql.substring(i, end), i, end, line, escapes)
            line += sql.substring(i, end).count { it == '\n' }
            i = end
        }

        /** End of a quoted text starting at [from] with [close]; doubled [close] characters do not end it. */
        fun quoted(from: Int, close: Char, doubling: Boolean = true): Int {
            var j = from + 1
            while (j < sql.length) {
                if (sql[j] == close) {
                    if (doubling && j + 1 < sql.length && sql[j + 1] == close) j += 2 else return j + 1
                } else j++
            }
            return sql.length
        }
        while (i < sql.length) {
            val c = sql[i]
            when {
                c == '\n' -> { line++; i++ }
                c.isWhitespace() -> i++
                // MySQL: 5--1 is a calculation
                sql.startsWith("--", i) && !(mysql && i + 2 < sql.length && !sql[i + 2].isWhitespace()) -> add(Token.Kind.COMMENT, sql.indexOf('\n', i).let { if (it < 0) sql.length else it })
                sql.startsWith("/*", i) -> add(Token.Kind.COMMENT, sql.indexOf("*/", i + 2).let { if (it < 0) sql.length else it + 2 })
                mysql && c == '#' -> add(Token.Kind.COMMENT, sql.indexOf('\n', i).let { if (it < 0) sql.length else it })
                mysql && c == '\'' -> {
                    var j = i + 1
                    while (j < sql.length) {
                        when {
                            sql[j] == '\\' -> j += 2
                            sql[j] == '\'' && j + 1 < sql.length && sql[j + 1] == '\'' -> j += 2
                            sql[j] == '\'' -> { j++; break }
                            else -> j++
                        }
                    }
                    add(Token.Kind.STRING, minOf(j, sql.length), escapes = true)
                }
                c == '\'' -> add(Token.Kind.STRING, quoted(i, '\''))
                // national strings N'…' (SQL Server writes text beyond ASCII so; standard SQL)
                !mysql && (c == 'N' || c == 'n') && i + 1 < sql.length && sql[i + 1] == '\'' -> add(Token.Kind.STRING, quoted(i + 1, '\''))
                !mysql && (c == 'E' || c == 'e') && i + 1 < sql.length && sql[i + 1] == '\'' -> {
                    var j = i + 2
                    while (j < sql.length) {
                        when {
                            sql[j] == '\\' -> j += 2
                            sql[j] == '\'' && j + 1 < sql.length && sql[j + 1] == '\'' -> j += 2
                            sql[j] == '\'' -> { j++; break }
                            else -> j++
                        }
                    }
                    add(Token.Kind.STRING, minOf(j, sql.length))
                }
                // q'[it's]' and nq'[it's]' (Oracle)
                !mysql && Q_QUOTE.matchesAt(sql, i) -> {
                    val open = sql.indexOf('\'', i) + 1
                    val close = when (sql[open]) { '[' -> ']'; '(' -> ')'; '{' -> '}'; '<' -> '>'; else -> sql[open] }
                    add(Token.Kind.STRING, sql.indexOf("$close'", open + 1).let { if (it < 0) sql.length else it + 2 })
                }
                c == '$' && DOLLAR.matchesAt(sql, i) -> {
                    val tag = DOLLAR.matchAt(sql, i)!!.value
                    add(Token.Kind.STRING, sql.indexOf(tag, i + tag.length).let { if (it < 0) sql.length else it + tag.length })
                }
                c == '"' -> add(Token.Kind.QUOTED, quoted(i, '"'))
                // U&"…" and U&'…': SQL standard Unicode escapes (H2's SCRIPT writes names and comments beyond ASCII so)
                !mysql && (c == 'U' || c == 'u') && sql.startsWith("&\"", i + 1) -> add(Token.Kind.QUOTED, quoted(i + 2, '"'))
                !mysql && (c == 'U' || c == 'u') && sql.startsWith("&'", i + 1) -> add(Token.Kind.STRING, quoted(i + 2, '\''))
                c == '`' -> add(Token.Kind.QUOTED, quoted(i, '`'))
                // SQL Server: [name], a ] inside doubled
                c == '[' -> add(Token.Kind.QUOTED, quoted(i, ']'))
                c.isDigit() || (c == '.' && i + 1 < sql.length && sql[i + 1].isDigit()) -> {
                    var j = i + 1
                    while (j < sql.length && (sql[j].isLetterOrDigit() || sql[j] == '.' ||
                            ((sql[j] == '+' || sql[j] == '-') && sql[j - 1].lowercaseChar() == 'e'))) {
                        j++
                    }
                    add(Token.Kind.NUMBER, j)
                }
                c.isLetter() || c == '_' -> {
                    var j = i + 1
                    while (j < sql.length && (sql[j].isLetterOrDigit() || sql[j] == '_' || sql[j] == '$')) j++
                    add(Token.Kind.WORD, j)
                }
                else -> add(Token.Kind.SYMBOL, i + if (sql.startsWith("::", i) || sql.startsWith("||", i) ||
                    sql.startsWith("<>", i) || sql.startsWith("<=", i) || sql.startsWith(">=", i) || sql.startsWith("!=", i)) 2 else 1)
            }
        }
        return tokens
    }

    /** Index of the `)` matching the `(` at [open] in [tokens]; the last index if it is missing. */
    fun closing(tokens: List<Token>, open: Int): Int {
        var depth = 0
        for (k in open until tokens.size) {
            if (tokens[k].isSymbol("(")) depth++
            if (tokens[k].isSymbol(")") && --depth == 0) return k
        }
        return tokens.lastIndex
    }

    /** Splits [tokens] at commas outside parentheses; comments stay with the part they are in. */
    fun splitTopLevel(tokens: List<Token>): List<List<Token>> {
        val parts = mutableListOf<MutableList<Token>>(mutableListOf())
        var depth = 0
        for (t in tokens) {
            when {
                t.isSymbol("(") -> depth++
                t.isSymbol(")") -> depth--
            }
            if (depth == 0 && t.isSymbol(",")) parts += mutableListOf<Token>() else parts.last() += t
        }
        return parts
    }

    /** Original text from the first to the last of [tokens] (comments left out at both ends). */
    fun text(sql: String, tokens: List<Token>): String {
        val code = tokens.filter { !it.isComment }
        if (code.isEmpty()) return ""
        return sql.substring(code.first().start, code.last().end)
    }
}

/** The character of a code point, as two for those beyond 16 bits; as Java's `appendCodePoint` it refuses what is none. */
internal fun codePoint(code: Int): String {
    require(code in 0..0x10FFFF) { "no character: $code" }
    if (code < 0x10000) return code.toChar().toString()
    val rest = code - 0x10000
    return charArrayOf((0xD800 + (rest shr 10)).toChar(), (0xDC00 + (rest and 0x3FF)).toChar()).concatToString()
}
