package org.ermaster2.dialect

import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.Txt

/**
 * Typing errors in the model's own SQL where only few words are possible ([DialectConfig.Statements]): the first word of a statement,
 * what `CREATE`, `ALTER` and `DROP` are about, what stands behind `CREATE TYPE … AS`; and quotes and parentheses that are not closed.
 * All else, and the bodies of functions, only the database can check.
 */
internal object OwnSqlSyntax {

    fun check(d: Diagram): List<Pair<SqlBlock, String>> {
        val rules = DialectConfig.of(d.database).statements
        return d.sqlBlocks.flatMap { b -> messages(b, d, rules).distinct().map { b to it } }
    }

    private fun messages(b: SqlBlock, d: Diagram, rules: DialectConfig.Statements): List<String> {
        val scan = SqlText.scan(b.sql, d.database, strings = true)
        // behind an open quote nothing can be told
        scan.unclosed?.let { return listOf(Txt.modelCheck.ownSqlUnclosed(name = b.name, what = it)) }
        // elsewhere they are the index of an array
        val brackets = d.database == Database.SQLSERVER || d.database == Database.SQLITE
        val readable = SqlText.withoutComments(b.sql, d.database)
        return SqlText.statements(scan.text, d.database).flatMap { s ->
            listOfNotNull(head(b.name, readable.substring(s.start, s.end), rules), parentheses(b.name, scan.text.substring(s.start, s.end), brackets))
        }
    }

    private fun head(block: String, statement: String, rules: DialectConfig.Statements): String? {
        val first = WORD.matchAt(statement, 0)?.value ?: return null
        val verb = first.uppercase()
        // a procedure called without EXEC (SQL Server: sp_rename …) or a label
        if ('_' in first || statement.startsWith(":", first.length) || statement.startsWith(".", first.length)) return null
        if (verb !in rules.first) return Txt.modelCheck.ownSqlUnknownStatement(name = block, word = first)
        if (verb !in OBJECT_VERBS) return null
        val rest = statement.substring(first.length).replace(SETTING, " ")
        val word = WORD.findAll(rest.takeWhile { it != '(' && it != ';' }).map { it.value }.firstOrNull { it.uppercase() in rules.objects || it.uppercase() !in rules.modifiers } ?: return null
        if (word.uppercase() !in rules.objects) return Txt.modelCheck.ownSqlUnknownWord(name = block, word = word, after = verb)
        if (verb != "CREATE" || rules.typeAs.isEmpty()) return null
        val kind = TYPE_AS.find(statement)?.groupValues?.get(1) ?: return null
        return if (kind.uppercase() in rules.typeAs) null else Txt.modelCheck.ownSqlTypeAs(name = block, word = kind, expected = rules.typeAs.joinToString(", "))
    }

    private fun parentheses(block: String, statement: String, brackets: Boolean): String? {
        var depth = 0
        for (c in statement.replace(if (brackets) QUOTED_BRACKETS else QUOTED, "")) {
            if (c == '(') depth++
            if (c == ')' && --depth < 0) break
        }
        return if (depth == 0) null else if (depth > 0) Txt.modelCheck.ownSqlUnclosed(name = block, what = "(") else Txt.modelCheck.ownSqlUnopened(name = block, what = ")")
    }

    private val OBJECT_VERBS = setOf("CREATE", "ALTER", "DROP")
    private val WORD = Regex("""[\p{L}_][\p{L}\p{N}_$#]*""")
    private val QUOTED = Regex(""""[^"]*"|`[^`]*`""")
    private val QUOTED_BRACKETS = Regex(""""[^"]*"|`[^`]*`|\[[^\]]*\]""")

    /** `DEFINER = 'root'@'localhost'`, `ALGORITHM = MERGE` (MySQL). */
    private const val ACCOUNT = """(?:'[^']*'|"[^"]*"|`[^`]*`|[\w%.]+(?:\(\))?)"""
    private val SETTING = Regex("""\b(?:DEFINER|ALGORITHM)\s*=\s*$ACCOUNT(?:\s*@\s*$ACCOUNT)?""", RegexOption.IGNORE_CASE)
    private const val PART = """(?:"[^"]+"|\[[^\]]+\]|[^\s.("\[;]+)"""

    /** Not `TYPE BODY`, whose members follow. */
    private val TYPE_AS = Regex(
        """^CREATE\s+(?:OR\s+REPLACE\s+)?(?:(?:NON)?EDITIONABLE\s+)?TYPE\s+(?!BODY\s)(?:IF\s+NOT\s+EXISTS\s+)?$PART(?:\s*\.\s*$PART)*+\s+(?:[^(;]*?\s)??(?:AS|IS)\b\s*(\w+|\()""",
        RegexOption.IGNORE_CASE,
    )
}
