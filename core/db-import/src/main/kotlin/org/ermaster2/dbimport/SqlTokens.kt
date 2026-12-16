package org.ermaster2.dbimport

/** A token of SQL text, with its position in the text and its line (comments are tokens too). */
internal data class Token(val kind: Kind, val text: String, val start: Int, val end: Int, val line: Int) {
    enum class Kind { WORD, QUOTED, STRING, NUMBER, SYMBOL, COMMENT }

    val isComment get() = kind == Kind.COMMENT

    /** Keyword test: unquoted word, case ignored. */
    fun isWord(word: String) = kind == Kind.WORD && text.equals(word, ignoreCase = true)

    fun isSymbol(symbol: String) = kind == Kind.SYMBOL && text == symbol

    /** Name of an identifier: unquoted word or quoted with `"…"`, `` `…` `` or `[…]`. */
    val name: String
        get() = when (kind) {
            Kind.QUOTED -> when (text[0]) {
                '[' -> text.substring(1, text.length - 1)
                else -> text.substring(1, text.length - 1).replace("${text[0]}${text[0]}", "${text[0]}")
            }
            Kind.STRING -> text.substring(1, text.length - 1).replace("''", "'")
            else -> text
        }

    /** Text of a comment without `--` or `/* */`. */
    val commentText: String
        get() = if (text.startsWith("--")) text.removePrefix("--").trim() else text.removePrefix("/*").removeSuffix("*/").trim()
}

/** Splits SQL text into tokens (SQLite and PostgreSQL syntax for names, strings, numbers and comments). */
internal object SqlTokens {

    fun tokenize(sql: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var i = 0
        var line = 1
        fun add(kind: Token.Kind, end: Int) {
            tokens += Token(kind, sql.substring(i, end), i, end, line)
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
                sql.startsWith("--", i) -> add(Token.Kind.COMMENT, sql.indexOf('\n', i).let { if (it < 0) sql.length else it })
                sql.startsWith("/*", i) -> add(Token.Kind.COMMENT, sql.indexOf("*/", i + 2).let { if (it < 0) sql.length else it + 2 })
                c == '\'' -> add(Token.Kind.STRING, quoted(i, '\''))
                c == '"' -> add(Token.Kind.QUOTED, quoted(i, '"'))
                c == '`' -> add(Token.Kind.QUOTED, quoted(i, '`'))
                c == '[' -> add(Token.Kind.QUOTED, quoted(i, ']', doubling = false))
                c.isDigit() || c == '.' && i + 1 < sql.length && sql[i + 1].isDigit() -> {
                    var j = i + 1
                    while (j < sql.length && (sql[j].isLetterOrDigit() || sql[j] == '.' ||
                            (sql[j] == '+' || sql[j] == '-') && sql[j - 1].lowercaseChar() == 'e')) j++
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
