package org.ermaster2.edit

/**
 * Finds the names in a piece of SQL (a check, an index expression …) and lets [rewrite] replace them, so that SQL
 * written for one database names columns the way another database's export writes them. String literals, comments,
 * numbers and function names (a word before `(`) stay as they are.
 */
internal object SqlNames {

    /**
     * [sql] with every name replaced by what [name] returns for it (`null` = keep the text as it is): quoted names
     * (in [quote]) with `quoted = true` and without the quotes, plain words with `quoted = false`.
     * [backslashEscapes]: a backslash escapes the next character in string literals (MySQL).
     */
    fun rewrite(sql: String, quote: Char, backslashEscapes: Boolean, name: (text: String, quoted: Boolean) -> String?): String {
        val out = StringBuilder()
        var i = 0
        while (i < sql.length) {
            val c = sql[i]
            val end = when {
                c == '\'' -> literalEnd(sql, i, backslashEscapes)
                sql.startsWith("--", i) -> sql.indexOf('\n', i).let { if (it < 0) sql.length else it }
                sql.startsWith("/*", i) -> sql.indexOf("*/", i + 2).let { if (it < 0) sql.length else it + 2 }
                c.isDigit() -> wordEnd(sql, i)
                c == quote -> {
                    val (text, after) = quoted(sql, i, quote)
                    out.append(name(text, true) ?: sql.substring(i, after))
                    i = after
                    continue
                }
                c.isLetter() || c == '_' -> {
                    val after = wordEnd(sql, i)
                    val call = sql.substring(after).trimStart().startsWith("(")
                    val cast = sql.substring(0, i).trimEnd().endsWith("::")
                    val word = sql.substring(i, after)
                    out.append(if (call || cast) word else name(word, false) ?: word)
                    i = after
                    continue
                }
                else -> i + 1
            }
            out.append(sql, i, end)
            i = end
        }
        return out.toString()
    }

    private fun wordEnd(sql: String, start: Int): Int {
        var j = start
        while (j < sql.length && (sql[j].isLetterOrDigit() || sql[j] == '_' || sql[j] == '$')) j++
        return j
    }

    /** End (exclusive) of the string literal starting at [start]; `''` is a quote inside. */
    private fun literalEnd(sql: String, start: Int, backslashEscapes: Boolean): Int {
        var j = start + 1
        while (j < sql.length) {
            when {
                backslashEscapes && sql[j] == '\\' -> j += 2
                sql[j] == '\'' && sql.getOrNull(j + 1) == '\'' -> j += 2
                sql[j] == '\'' -> return j + 1
                else -> j++
            }
        }
        return sql.length
    }

    /** The quoted name starting at [start] (doubled quotes inside undone) and the index after it. */
    private fun quoted(sql: String, start: Int, quote: Char): Pair<String, Int> {
        val text = StringBuilder()
        var j = start + 1
        while (j < sql.length) {
            if (sql[j] == quote) {
                if (sql.getOrNull(j + 1) == quote) {
                    text.append(quote)
                    j += 2
                    continue
                }
                return text.toString() to j + 1
            }
            text.append(sql[j++])
        }
        return text.toString() to sql.length
    }
}
