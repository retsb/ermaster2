package org.ermaster2.dialect

/**
 * The elements of `EXCLUDE USING gist (room_id WITH =, period WITH &&)`, a constraint the model keeps as text: enough to see
 * which extensions it needs, not a parser for all of its syntax.
 */
internal object ExcludeConstraint {

    /** [column]: `null` for an expression; [operatorClass] as written, `null` = the default one. */
    data class Element(val method: String, val column: String?, val operatorClass: String?, val operator: String) {
        /** Also as pg_dump writes it, `OPERATOR(pg_catalog.=)`. */
        val equality: Boolean get() = operator == "=" || operator.endsWith(".=)")
    }

    private val START = Regex("""\bEXCLUDE\s*(?:USING\s+"?(\w+)"?\s*)?\(""", RegexOption.IGNORE_CASE)
    private val WITH = Regex("""\s+WITH\s+(\S+)\s*$""", RegexOption.IGNORE_CASE)
    private val COLUMN = Regex("""^(?:"((?:[^"]|"")++)"|([\p{L}_][\p{L}\p{N}_$]*))(?=\s|$)""")
    private val NO_CLASS = Regex("""\bCOLLATE\s+(?:[\w$]+\.|"[^"]*"\.)?(?:"[^"]*"|[\w$]+)|\b(?:ASC|DESC)\b|\bNULLS\s+(?:FIRST|LAST)\b""", RegexOption.IGNORE_CASE)

    fun parse(constraint: String): List<Element> {
        val start = START.find(constraint) ?: return emptyList()
        // PostgreSQL's default method for EXCLUDE is that of an index
        val method = start.groupValues[1].lowercase().ifEmpty { "btree" }
        return elements(constraint, start.range.last + 1).mapNotNull { text ->
            val with = WITH.find(text) ?: return@mapNotNull null
            val element = text.substring(0, with.range.first).trim()
            val column = COLUMN.find(element)
            val rest = if (column != null) element.substring(column.range.last + 1) else element.substring(endOfExpression(element))
            val name = column?.let { it.groupValues[1].replace("\"\"", "\"").ifEmpty { it.groupValues[2] } }
            Element(method, name, rest.replace(NO_CLASS, " ").trim().ifEmpty { null }, with.groupValues[1])
        }
    }

    /** Behind the first group in parentheses: `(lower(t))`, `f(a, b)`. */
    private fun endOfExpression(element: String): Int {
        val open = element.indexOf('(')
        return if (open < 0) element.length else group(element, open + 1).second
    }

    private fun elements(text: String, from: Int): List<String> = group(text, from).first

    /**
     * The parts between the parenthesis that opens before [from] and its counterpart, split at the commas outside of
     * parentheses and quotes, and the place behind the counterpart.
     */
    private fun group(text: String, from: Int): Pair<List<String>, Int> {
        val result = mutableListOf<String>()
        var depth = 0
        var quote: Char? = null
        var begin = from
        for (i in from until text.length) {
            val c = text[i]
            when {
                quote != null -> if (c == quote) quote = null
                c == '"' || c == '\'' -> quote = c
                c == '(' -> depth++
                c == ')' && depth > 0 -> depth--
                c == ')' -> return (result + text.substring(begin, i).trim()) to i + 1
                c == ',' && depth == 0 -> {
                    result += text.substring(begin, i).trim()
                    begin = i + 1
                }
            }
        }
        return result to text.length
    }
}
