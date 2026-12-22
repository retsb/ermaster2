package org.ermaster2.cli

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A column written as in SQL (`note varchar(80) not null default 'x' comment 'why'`) → the column object of the MCP tools. */
internal object ColumnText {
    const val SYNTAX = "\"name type [not null] [primary key] [unique] [default <sql>] [identity always|by_default|autoincrement] [comment '<text>']\""

    private val KEYWORDS = setOf("not", "null", "primary", "unique", "default", "identity", "comment")

    /** SQL that would otherwise end up in the type or the default, and what to use instead. */
    private val ELSEWHERE = mapOf(
        "check" to "add-check-constraint", "references" to "add-relationship", "constraint" to "add-check-constraint or add-unique-constraint",
        "collate" to "import-ddl", "generated" to "identity always or identity by_default", "auto_increment" to "identity autoincrement", "autoincrement" to "identity autoincrement",
    )

    fun parse(text: String): JsonObject {
        val words = words(text)
        fun wrong(why: String): Nothing = throw UsageException("Column \"$text\": $why; write $SYNTAX.")
        fun keyword(i: Int) = words.getOrNull(i)?.lowercase()?.takeIf { it in KEYWORDS }
        if (words.isEmpty()) wrong("the name is missing")
        val name = unquoted(words[0])
        words.drop(1).forEachIndexed { at, word ->
            // "identity autoincrement" is the way to write it here
            if (words[at].equals("identity", ignoreCase = true)) return@forEachIndexed
            if (word.startsWith("identity(", ignoreCase = true)) wrong("$word is not taken here, use identity with its kind")
            ELSEWHERE[word.substringBefore('(').lowercase()]?.let { wrong("$word is not taken here, use $it") }
        }
        var i = 1
        val typeWords = words.drop(1).takeWhile { it.lowercase() !in KEYWORDS }
        if (typeWords.isEmpty()) wrong("the type is missing")
        i += typeWords.size
        return buildJsonObject {
            put("name", name)
            put("type", typeWords.joinToString(" "))
            while (i < words.size) {
                when (keyword(i)) {
                    "not" -> {
                        if (keyword(i + 1) != "null") wrong("NOT without NULL")
                        put("not_null", true)
                        i += 2
                    }
                    "null" -> i++
                    "primary" -> {
                        if (!words.getOrNull(i + 1).equals("key", ignoreCase = true)) wrong("PRIMARY without KEY")
                        put("primary_key", true)
                        i += 2
                    }
                    "unique" -> {
                        put("unique", true)
                        i++
                    }
                    "default" -> {
                        // at least one word, so that DEFAULT NULL works
                        val value = words.drop(i + 1).let { rest -> rest.take(1) + rest.drop(1).takeWhile { it.lowercase() !in KEYWORDS } }
                        if (value.isEmpty()) wrong("DEFAULT without a value")
                        put("default", value.joinToString(" "))
                        i += 1 + value.size
                    }
                    "identity" -> {
                        put("identity", words.getOrNull(i + 1) ?: wrong("IDENTITY without its kind"))
                        i += 2
                    }
                    "comment" -> {
                        val value = words.getOrNull(i + 1)?.takeIf { it.length >= 2 && it.startsWith("'") && it.endsWith("'") }
                            ?: wrong("COMMENT needs a text in single quotes")
                        put("comment", value.substring(1, value.length - 1).replace("''", "'"))
                        i += 2
                    }
                    else -> wrong("\"${words[i]}\" is not understood")
                }
            }
        }
    }

    /** Words separated by blanks outside quotes and parentheses. */
    private fun words(text: String): List<String> {
        val result = mutableListOf<String>()
        val word = StringBuilder()
        var depth = 0
        var quote: Char? = null
        for (c in text) {
            when {
                quote != null -> if (c == quote) quote = null
                c == '\'' || c == '"' || c == '`' -> quote = c
                c == '(' || c == '[' -> depth++
                c == ')' || c == ']' -> depth--
            }
            if (c.isWhitespace() && quote == null && depth <= 0) {
                if (word.isNotEmpty()) result += word.toString()
                word.clear()
            } else {
                word.append(c)
            }
        }
        if (quote != null || depth != 0) throw UsageException("Column \"$text\": a quote or parenthesis is not closed.")
        if (word.isNotEmpty()) result += word.toString()
        return result
    }

    private fun unquoted(name: String): String {
        val first = name.first()
        val last = if (first == '[') ']' else first
        if (first !in "\"`[" || name.length < 2 || name.last() != last) return name
        return name.substring(1, name.length - 1).replace("$last$last", "$last")
    }
}
