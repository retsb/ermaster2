package org.ermaster2.edit

import org.ermaster2.dialect.DialectConfig

/**
 * Common SQL of checks, index expressions and defaults rewritten from the source database's spelling to the target's
 * ([DialectConfig.SqlRules]): casts to text and `= ANY (ARRAY[…])` (PostgreSQL), regular expression matches, `||`
 * where the target joins texts with a function, and the function for the length in characters. Text inside string
 * literals is left alone; what is not recognized stays as it is.
 */
internal class SqlRewrite(private val from: DialectConfig, private val to: DialectConfig) {

    /** [text] in the target's spelling; the same object when nothing changed. */
    fun rewrite(text: String): String {
        if (text.isBlank()) return text
        var r = text
        if (from.sql.castOperator) r = replaceOutsideStrings(r, TEXT_CAST) { "" }
        if (from.sql.anyArray) {
            r = replaceOutsideStrings(r, ANY_ARRAY) { m -> " IN (${m.groupValues[1].trim()})" }
            r = replaceOutsideStrings(r, ALL_ARRAY) { m -> " NOT IN (${m.groupValues[1].trim()})" }
        }
        if (regex != null && to.sql.regexMatch != from.sql.regexMatch) {
            val match = regex
            to.sql.regexMatch?.let { template ->
                r = replaceOutsideStrings(r, match) { m ->
                    val call = template.replace("{0}", m.groupValues[1].trim()).replace("{1}", m.groupValues[3])
                    if (m.groupValues[2].isEmpty()) call else "NOT ($call)"
                }
            }
        }
        to.sql.concat?.takeIf { from.sql.concat == null }?.let { function ->
            r = replaceOutsideStrings(r, CONCAT_CHAIN) { m -> "$function(" + split(m.value).joinToString(", ") + ")" }
        }
        val written = to.sql.charLength.firstOrNull()
        val known = from.sql.charLength.filter { !it.equals(written, ignoreCase = true) }
        if (written != null && known.isNotEmpty()) {
            val call = Regex("""(?i)(?<![\w$.])(${known.joinToString("|") { Regex.escape(it) }})(\s*\()""")
            r = replaceOutsideStrings(r, call) { m -> written + m.groupValues[2] }
        }
        return if (r == text) text else r
    }

    /** A regular expression match in the source's spelling, `code ~ '^[A-Z]+$'`. */
    private val regex = from.sql.regexOperator?.let { Regex("""(?<![\w$.)\]"`])($OPERAND)\s*(!)?${Regex.escape(it)}(?![*~])\s*('(?:[^']|'')*+')""") }

    /** [text] (rewritten) still matches a regular expression, which the target has no way to write: it has to go. */
    fun unsupported(text: String): Boolean = to.sql.regexMatch == null && regex != null && from.sql.regexMatch != null &&
        replaceOutsideStrings(text, regex) { "\u0000" }.contains('\u0000')

    /** The default [sql] means nothing in another database ([DialectConfig.SqlRules.droppedDefaults]). */
    fun dropped(sql: String): Boolean = from.sql.droppedDefaults.any { Regex(it, RegexOption.IGNORE_CASE).containsMatchIn(sql.trim()) }

    /** The operands of a `||` chain, without blanks around them. */
    private fun split(chain: String): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        var quoted = false
        var start = 0
        var i = 0
        while (i < chain.length) {
            val c = chain[i]
            when {
                c == '\'' -> quoted = !quoted
                quoted -> {}
                c == '(' -> depth++
                c == ')' -> depth--
                depth == 0 && chain.startsWith("||", i) -> {
                    parts += chain.substring(start, i).trim()
                    start = i + 2
                    i++
                }
            }
            i++
        }
        parts += chain.substring(start).trim()
        return parts
    }

    private companion object {
        /** A cast to a text type, `::text`, `::character varying(20)[]`. */
        val TEXT_CAST = Regex("""(?i)::\s*(?:text|character varying|varchar|bpchar|character|name)(?:\s*\(\s*\d+\s*\))?(?:\s*\[\s*])*+""")

        private const val LIST = """((?:'(?:[^']|'')*+'|[^\]'])*+)"""

        /** `= ANY (ARRAY[…])`, also with the extra parentheses PostgreSQL writes around the array. */
        val ANY_ARRAY = Regex("""(?i)\s*=\s*ANY\s*\(\s*\(?\s*ARRAY\s*\[$LIST]\s*\)?\s*\)""")
        val ALL_ARRAY = Regex("""(?i)\s*<>\s*ALL\s*\(\s*\(?\s*ARRAY\s*\[$LIST]\s*\)?\s*\)""")

        /** A name (plain or quoted), the same in one pair of parentheses, or a function call without nested parentheses. */
        private const val NAME = """(?:[\w$.]+|"[^"]+"|`[^`]+`|\[[^\]]+])"""
        private const val OPERAND = """(?:$NAME\s*\([^()]*\)|\(\s*$NAME\s*\)|$NAME)"""

        private const val ATOM = """(?:'(?:[^']|'')*+'|[\w$."`\[\]]+(?:\s*\([^()]*\))?|\([^()]*\))"""
        val CONCAT_CHAIN = Regex("""$ATOM(?:\s*\|\|\s*$ATOM)++""")
        val STRING = Regex("""'(?:[^']|'')*+'""")

        /** [regex] replaced by [replacement] where a match does not start inside a string literal. */
        fun replaceOutsideStrings(text: String, regex: Regex, replacement: (MatchResult) -> String): String {
            val strings = STRING.findAll(text).map { it.range }.toList()
            return regex.replace(text) { m ->
                if (strings.any { m.range.first > it.first && m.range.first <= it.last }) m.value else replacement(m)
            }
        }
    }
}
