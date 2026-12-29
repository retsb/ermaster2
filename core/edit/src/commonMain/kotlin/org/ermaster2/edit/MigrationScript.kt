package org.ermaster2.edit

import org.ermaster2.dialect.SqlSection
import org.ermaster2.dialect.SqlText
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.Database

/** The text of a migration script: sections with a heading, and what is only a comment in it. The same for every database. */
class MigrationScript {
    private val out = StringBuilder()

    /** What the user has to do, for a section of its own. */
    val byHand = mutableListOf<String>()
    val isEmpty: Boolean get() = out.isEmpty()
    val length: Int get() = out.length

    /** Statements under a heading, with a [note] if there are any. */
    fun section(title: String, note: String? = null, body: MutableList<String>.() -> Unit) {
        val statements = buildList(body).filter { it.isNotBlank() }
        if (statements.isEmpty()) return
        out.append("/* ").append(title).append(" */\n\n")
        note?.let { out.append(comment(it)).append('\n') }
        statements.forEach { out.append(it).append('\n') }
        out.append('\n')
    }

    fun append(text: String) {
        out.append(text)
    }

    override fun toString(): String = out.toString()

    companion object {
        /** [text] as a comment: a hint, or a statement to be activated by hand. */
        fun comment(text: String): String = text.lines().joinToString("\n") { "-- $it" }

        fun oneLine(text: String): String = text.trim().replace(Regex("""\s+"""), " ")

        /** Names in the same [scope] exclude each other. */
        data class Rename<T, W>(val scope: String, val from: T, val to: T, val what: W)

        /** The renames in an order in which every name is free when it is needed; names that change places go through a temporary one. [clash]: whether two names exclude each other. */
        fun <T, W> inOrder(renames: List<Rename<T, W>>, temporary: (T, Int) -> T, clash: (T, T) -> Boolean = { a, b -> a == b }, write: (Rename<T, W>) -> Unit) {
            val left = renames.filterTo(mutableListOf()) { it.from != it.to }
            var n = 0
            while (left.isNotEmpty()) {
                val free = left.indexOfFirst { r -> left.none { it !== r && it.scope == r.scope && clash(it.from, r.to) } }
                if (free >= 0) write(left.removeAt(free))
                else left[0] = left[0].let { r -> temporary(r.from, ++n).let { t -> write(r.copy(to = t)); r.copy(from = t) } }
            }
        }
    }
}

/** Reads the names in SQL fragments of a model (checks, expressions, queries) as far as a migration needs them; no parser. */
class SqlWords(private val database: Database) {
    private val quote = if (database == Database.MYSQL || database == Database.MARIADB) "`" else "\""
    private val brackets = database == Database.SQLSERVER

    /** A name in quotes; SQL Server also takes brackets. */
    private val quoted = """$quote(?:[^$quote]|$quote$quote)++$quote""" + if (brackets) """|\[(?:[^\]]|\]\])++\]""" else ""
    private val word = Regex("""$quoted|[\p{L}_][\p{L}\p{N}_$]*""")
    private val check = Regex("""(?:\bCONSTRAINT\s+($quoted|[^\s$quote(]+)\s+)?\bCHECK\s*\(""", RegexOption.IGNORE_CASE)

    /** [sql] with blanks for its comments and strings. */
    fun code(sql: String): String = SqlText.scan(sql, database, strings = true, script = false).text

    /** [sql] with blanks for its comments, for a statement on one line. */
    fun withoutComments(sql: String): String = SqlText.scan(sql, database, strings = false, script = false).text

    /** As [code], and with underscores for quoted names: what looks like a keyword is one. */
    fun keywords(sql: String): String {
        val out = StringBuilder()
        SqlText.scan(sql, database, strings = true, script = false) { kind, from, to ->
            if (kind == SqlSection.Kind.NAME) out.append(" ".repeat(from - out.length)).append("_".repeat(to - from))
        }
        val names = out.toString()
        return code(sql).mapIndexed { i, c -> if (names.getOrNull(i) == '_') '_' else c }.joinToString("")
    }

    /** The name as the database knows it; PostgreSQL folds plain ones to lower case. */
    fun unquote(name: String): String = when {
        name.startsWith(quote) -> name.substring(1, name.length - 1).replace(quote + quote, quote)
        brackets && name.startsWith("[") -> name.substring(1, name.length - 1).replace("]]", "]")
        database == Database.POSTGRESQL -> name.lowercase()
        else -> name
    }

    /** Every word outside of strings and comments, with the end of its place. */
    fun words(sql: String): Sequence<Pair<String, Int>> = word.findAll(code(sql)).map { unquote(it.value) to it.range.last + 1 }

    /** [sql] with other names for some words outside of strings and comments; the keys of [names] in lower case, the values as they stand in SQL. */
    fun rename(sql: String, names: Map<String, String>): String =
        if (names.isEmpty()) sql else word.findAll(code(sql)).toList().asReversed().fold(sql) { text, m -> names[unquote(m.value).lowercase()]?.let { text.replaceRange(m.range, it) } ?: text }

    /** Whether [sql] names one of [names] (lower case) as a word: rather once too often than an object that is in the way. */
    fun mentions(sql: String?, names: Set<String>): Boolean = sql != null && names.isNotEmpty() && words(sql).any { it.first.lowercase() in names }

    /** Every `CHECK` in the free-text constraint of a column, and where it stands. */
    fun checks(c: Column): List<Pair<CheckConstraint, IntRange>> {
        val sql = c.rawConstraint
        val code = code(sql)
        val found = mutableListOf<Pair<CheckConstraint, IntRange>>()
        var from = 0
        while (true) {
            val m = check.find(code, from) ?: return found
            var depth = 1
            var end = m.range.last + 1
            while (end < code.length && depth > 0) when (code[end++]) { '(' -> depth++; ')' -> depth-- }
            found += CheckConstraint("column ${c.id} ${found.size}", m.groupValues[1].ifEmpty { null }?.let(::unquote), sql.substring(m.range.last + 1, maxOf(m.range.last + 1, end - 1))) to (m.range.first until end)
            from = end
        }
    }

    /** The free-text constraint of a column without its `CHECK`s. */
    fun withoutChecks(c: Column): String = checks(c).fold(c.rawConstraint) { sql, (_, range) -> sql.replaceRange(range, " ".repeat(range.last - range.first + 1)) }.trim()
}
