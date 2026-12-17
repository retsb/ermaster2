package org.ermaster2.dbimport

/** What a column definition says beyond what SQLite reports through pragmas. */
internal data class ColumnText(
    /** Type as written (pragmas report it in upper case). */
    val type: String? = null,
    val comment: String = "",
    val autoincrement: Boolean = false,
    val collation: String? = null,
    val primaryKeyName: String? = null,
    val uniqueName: String? = null,
    val foreignKeyName: String? = null,
    /** CHECK and GENERATED clauses, as written. */
    val raw: List<String> = emptyList(),
)

/**
 * The parts of a `CREATE TABLE` text that pragmas do not report: comments, constraint names, CHECK constraints.
 *
 * Comments: a comment behind an item on the same line belongs to that item (ERMaster2 writes `name TEXT, -- comment`);
 * a comment on its own line belongs to the item below it, or to the table if it comes before the first item.
 * Constraint names are keyed by their columns in lower case.
 */
internal data class CreateTableText(
    val comment: String = "",
    val columns: List<ColumnText> = emptyList(),
    val primaryKeyName: String? = null,
    val uniqueNames: Map<List<String>, String> = emptyMap(),
    val foreignKeyNames: Map<List<String>, String> = emptyMap(),
    /** Table CHECK constraints: name (or `null`) and expression. */
    val checks: List<Pair<String?, String>> = emptyList(),
    /** Table constraints not read into the model, as written. */
    val raw: List<String> = emptyList(),
) {
    companion object {
        private val TABLE_CONSTRAINT = setOf("CONSTRAINT", "PRIMARY", "UNIQUE", "CHECK", "FOREIGN")
        private val COLUMN_CONSTRAINT = setOf("CONSTRAINT", "PRIMARY", "NOT", "NULL", "UNIQUE", "CHECK", "DEFAULT", "COLLATE", "REFERENCES", "GENERATED", "AS")

        fun parse(sql: String): CreateTableText {
            val tokens = SqlTokens.tokenize(sql)
            val open = tokens.indexOfFirst { it.isSymbol("(") }
            if (open < 0) return CreateTableText()
            val close = SqlTokens.closing(tokens, open)

            val (tableComment, items) = items(tokens, open, close)

            val columns = mutableListOf<ColumnText>()
            var result = CreateTableText(comment = tableComment)
            items.forEach { (item, comment) ->
                if (item.first().kind == Token.Kind.WORD && item.first().text.uppercase() in TABLE_CONSTRAINT) {
                    result = tableConstraint(sql, item, result)
                } else columns += column(sql, item, comment)
            }
            return result.copy(columns = columns)
        }

        /**
         * The items between the parentheses at [open] and [close] (code tokens, split at top-level commas) with their
         * comments, by the rules above, and the comment before the first item. Empty items are left out.
         */
        fun items(tokens: List<Token>, open: Int, close: Int): Pair<String, List<Pair<List<Token>, String>>> {
            val items = mutableListOf(mutableListOf<Token>())
            val comments = mutableListOf(mutableListOf<String>())
            val tableComment = mutableListOf<String>()
            var pending = mutableListOf<String>()
            var depth = 0
            var previous: Token? = null
            for (t in tokens.subList(open + 1, close)) {
                if (t.isComment) {
                    if (depth > 0) continue
                    val prev = previous
                    when {
                        prev != null && prev.line == t.line -> {
                            // behind an item: a comma already started the next one
                            val owner = if (prev.isSymbol(",")) items.size - 2 else items.size - 1
                            comments[owner] += t.commentText
                        }
                        else -> pending += t.commentText
                    }
                    continue
                }
                if (pending.isNotEmpty()) {
                    if (items.size == 1 && items[0].isEmpty()) tableComment += pending else comments.last() += pending
                    pending = mutableListOf()
                }
                when {
                    t.isSymbol("(") -> depth++
                    t.isSymbol(")") -> depth--
                }
                if (depth == 0 && t.isSymbol(",")) {
                    items += mutableListOf<Token>()
                    comments += mutableListOf<String>()
                } else items.last() += t
                previous = t
            }
            return tableComment.joinToString("\n") to items.indices.filter { items[it].isNotEmpty() }.map { items[it] to comments[it].joinToString("\n") }
        }

        private fun columnNames(tokens: List<Token>, open: Int): List<String> {
            if (tokens.getOrNull(open)?.isSymbol("(") != true) return emptyList()
            return SqlTokens.splitTopLevel(tokens.subList(open + 1, SqlTokens.closing(tokens, open)))
                .mapNotNull { part -> part.firstOrNull()?.name?.lowercase() }
        }

        private fun tableConstraint(sql: String, item: List<Token>, r: CreateTableText): CreateTableText {
            var k = 0
            var name: String? = null
            if (item[0].isWord("CONSTRAINT")) { name = item.getOrNull(1)?.name; k = 2 }
            val head = item.getOrNull(k) ?: return r
            return when {
                head.isWord("PRIMARY") -> r.copy(primaryKeyName = name)
                head.isWord("UNIQUE") -> name?.let { r.copy(uniqueNames = r.uniqueNames + (columnNames(item, k + 1) to it)) } ?: r
                head.isWord("FOREIGN") -> name?.let { r.copy(foreignKeyNames = r.foreignKeyNames + (columnNames(item, k + 2) to it)) } ?: r
                head.isWord("CHECK") && item.getOrNull(k + 1)?.isSymbol("(") == true -> {
                    val close = SqlTokens.closing(item, k + 1)
                    val expression = SqlTokens.text(sql, item.subList(k + 2, close))
                    if (close == item.lastIndex) r.copy(checks = r.checks + (name to expression)) else r.copy(raw = r.raw + SqlTokens.text(sql, item))
                }
                else -> r.copy(raw = r.raw + SqlTokens.text(sql, item))
            }
        }

        private fun column(sql: String, item: List<Token>, comment: String): ColumnText {
            var c = ColumnText(comment = comment)
            var k = 1
            var depth = 0
            // the type: everything up to the first constraint keyword
            while (k < item.size) {
                val t = item[k]
                if (depth == 0 && t.kind == Token.Kind.WORD && t.text.uppercase() in COLUMN_CONSTRAINT) break
                if (t.isSymbol("(")) depth++
                if (t.isSymbol(")")) depth--
                k++
            }
            c = c.copy(type = SqlTokens.text(sql, item.subList(1, k)))
            var name: String? = null
            fun skipConflict() {
                if (item.getOrNull(k)?.isWord("ON") == true && item.getOrNull(k + 1)?.isWord("CONFLICT") == true) k += 3
            }
            while (k < item.size) {
                val t = item[k]
                when {
                    t.isWord("CONSTRAINT") -> { name = item.getOrNull(k + 1)?.name; k += 2; continue }
                    t.isWord("PRIMARY") -> {
                        k += 2
                        if (item.getOrNull(k)?.let { it.isWord("ASC") || it.isWord("DESC") } == true) k++
                        skipConflict()
                        if (item.getOrNull(k)?.isWord("AUTOINCREMENT") == true) { c = c.copy(autoincrement = true); k++ }
                        c = c.copy(primaryKeyName = name)
                    }
                    t.isWord("NOT") -> { k += 2; skipConflict() }
                    t.isWord("NULL") -> { k++; skipConflict() }
                    t.isWord("UNIQUE") -> { k++; skipConflict(); c = c.copy(uniqueName = name) }
                    t.isWord("CHECK") -> {
                        val close = if (item.getOrNull(k + 1)?.isSymbol("(") == true) SqlTokens.closing(item, k + 1) else k
                        val text = SqlTokens.text(sql, item.subList(k, close + 1))
                        c = c.copy(raw = c.raw + ((name?.let { "CONSTRAINT ${quote(it)} " } ?: "") + text))
                        k = close + 1
                    }
                    t.isWord("DEFAULT") -> {
                        k++
                        when {
                            item.getOrNull(k)?.isSymbol("(") == true -> k = SqlTokens.closing(item, k) + 1
                            item.getOrNull(k)?.let { it.isSymbol("+") || it.isSymbol("-") } == true -> k += 2
                            else -> k++
                        }
                    }
                    t.isWord("COLLATE") -> { c = c.copy(collation = item.getOrNull(k + 1)?.name); k += 2 }
                    t.isWord("REFERENCES") -> {
                        c = c.copy(foreignKeyName = name)
                        k += 2
                        if (item.getOrNull(k)?.isSymbol("(") == true) k = SqlTokens.closing(item, k) + 1
                        k = skipForeignKeyClauses(item, k)
                    }
                    t.isWord("GENERATED") || t.isWord("AS") -> {
                        val from = k
                        while (k < item.size && !item[k].isSymbol("(")) k++
                        k = SqlTokens.closing(item, k) + 1
                        if (item.getOrNull(k)?.let { it.isWord("STORED") || it.isWord("VIRTUAL") } == true) k++
                        c = c.copy(raw = c.raw + ((name?.let { "CONSTRAINT ${quote(it)} " } ?: "") + SqlTokens.text(sql, item.subList(from, k))))
                    }
                    else -> k++
                }
                name = null
            }
            return c
        }

        /** `ON DELETE …`, `ON UPDATE …`, `MATCH …`, `[NOT] DEFERRABLE [INITIALLY …]`. */
        private fun skipForeignKeyClauses(item: List<Token>, from: Int): Int {
            var k = from
            while (k < item.size) {
                val t = item[k]
                k = when {
                    t.isWord("ON") -> {
                        val action = item.getOrNull(k + 2)
                        k + 2 + if (action != null && (action.isWord("SET") || action.isWord("NO"))) 2 else 1
                    }
                    t.isWord("MATCH") -> k + 2
                    t.isWord("NOT") && item.getOrNull(k + 1)?.isWord("DEFERRABLE") == true -> k + 2
                    t.isWord("DEFERRABLE") -> k + 1
                    t.isWord("INITIALLY") -> k + 2
                    else -> return k
                }
            }
            return k
        }

        private fun quote(name: String) =
            if (Regex("[A-Za-z_][A-Za-z0-9_]*").matches(name)) name else "\"" + name.replace("\"", "\"\"") + "\""
    }
}
