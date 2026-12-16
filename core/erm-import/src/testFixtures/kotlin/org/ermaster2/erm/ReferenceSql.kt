package org.ermaster2.erm

/**
 * Minimaler Parser für PostgreSQL-DDL im Stil von ERMaster (ein Element pro Zeile). Nur für Tests:
 * liest die Referenz-SQLs aus testdata/ und die DDL des eigenen Generators, um beide zu vergleichen.
 */
object ReferenceSql {

    data class SqlColumn(val name: String, val type: String, val default: String?, val notNull: Boolean, val unique: Boolean)

    data class SqlTable(
        val name: String,
        val columns: List<SqlColumn>,
        val primaryKey: List<String>,
        /** UNIQUE (…) ohne Namen und CONSTRAINT-Zeilen, jeweils als Text. */
        val tableConstraints: List<String>,
        val comment: String?,
        val columnComments: Map<String, String>,
    )

    data class SqlForeignKey(
        val child: String, val childColumns: List<String>,
        val parent: String, val parentColumns: List<String>,
        val onUpdate: String?, val onDelete: String?,
    )

    data class SqlIndex(val name: String, val table: String, val unique: Boolean, val columns: List<String>, val method: String? = null)

    data class Script(
        val tables: Map<String, SqlTable>,
        val foreignKeys: List<SqlForeignKey>,
        val indexes: List<SqlIndex>,
        val tableComments: Map<String, String>,
        val columnComments: Map<Pair<String, String>, String>,
    )

    private val columnKeyword = Regex("""\s(DEFAULT|NOT NULL|UNIQUE|CONSTRAINT|CHECK|PRIMARY KEY)\b""")

    fun parse(sql: String): Script {
        val tables = linkedMapOf<String, SqlTable>()
        val foreignKeys = mutableListOf<SqlForeignKey>()
        val indexes = mutableListOf<SqlIndex>()
        val tableComments = mutableMapOf<String, String>()
        val columnComments = mutableMapOf<Pair<String, String>, String>()

        for (statement in statements(sql)) {
            val (leadingComments, body) = splitLeadingComments(statement)
            when {
                body.startsWith("CREATE TABLE") -> parseTable(body, leadingComments).let { tables[it.name] = it }
                body.startsWith("ALTER TABLE") && "FOREIGN KEY" in body -> foreignKeys += parseForeignKey(body)
                body.matches(Regex("""(?s)CREATE (UNIQUE )?INDEX.*""")) -> indexes += parseIndex(body)
                body.startsWith("COMMENT ON TABLE") -> {
                    val m = Regex("""(?s)COMMENT ON TABLE (\S+) IS '(.*)'""").matchEntire(body)!!
                    tableComments[m.groupValues[1]] = unquote(m.groupValues[2])
                }
                body.startsWith("COMMENT ON COLUMN") -> {
                    val m = Regex("""(?s)COMMENT ON COLUMN (\S+)\.(\S+) IS '(.*)'""").matchEntire(body)!!
                    columnComments[m.groupValues[1] to m.groupValues[2]] = unquote(m.groupValues[3])
                }
            }
        }
        return Script(tables, foreignKeys, indexes, tableComments, columnComments)
    }

    /** Zerlegt an `;` außerhalb von Zeichenketten; Block-Kommentare werden entfernt. */
    private fun statements(sql: String): List<String> {
        val text = sql.replace("\r\n", "\n").replace(Regex("""(?s)/\*.*?\*/"""), "")
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inString = false
        var inLineComment = false
        for ((i, ch) in text.withIndex()) {
            when {
                inLineComment -> if (ch == '\n') inLineComment = false
                !inString && ch == '-' && text.getOrNull(i + 1) == '-' -> inLineComment = true
                ch == '\'' -> inString = !inString
            }
            if (ch == ';' && !inString && !inLineComment) {
                current.toString().trim().takeIf { it.isNotEmpty() }?.let(result::add)
                current.clear()
            } else current.append(ch)
        }
        return result
    }

    private fun splitLeadingComments(statement: String): Pair<List<String>, String> {
        val lines = statement.lines()
        val comments = lines.takeWhile { it.trim().startsWith("--") || it.isBlank() }
            .filter { it.isNotBlank() }.map { it.trim().removePrefix("--").trim() }
        val first = lines.indexOfFirst { !(it.trim().startsWith("--") || it.isBlank()) }
        val body = if (first < 0) "" else lines.drop(first).joinToString("\n").trim()
        return comments to body
    }

    private fun parseTable(body: String, leadingComments: List<String>): SqlTable {
        val name = Regex("""CREATE TABLE (\S+)""").find(body)!!.groupValues[1]
        val inner = body.substring(body.indexOf('(') + 1, body.lastIndexOf(')'))
        val columns = mutableListOf<SqlColumn>()
        val primaryKey = mutableListOf<String>()
        val constraints = mutableListOf<String>()
        val comments = mutableMapOf<String, String>()
        val pendingComment = mutableListOf<String>()

        // ERMaster schreibt ein Element pro Zeile; Kommentarzeilen gehören zur folgenden Spalte
        for (line in inner.lines().map { it.trim() }.filter { it.isNotEmpty() }) {
            if (line.startsWith("--")) {
                pendingComment += line.removePrefix("--").trim()
                continue
            }
            val item = line.removeSuffix(",").trim()
            when {
                item.startsWith("PRIMARY KEY") || item.matches(Regex("""CONSTRAINT \S+ PRIMARY KEY.*""")) -> primaryKey += columnList(item)
                item.startsWith("UNIQUE") || item.startsWith("CONSTRAINT") -> constraints += item
                else -> {
                    val col = parseColumn(item)
                    columns += col
                    if (pendingComment.isNotEmpty()) comments[col.name] = pendingComment.joinToString("\n")
                }
            }
            pendingComment.clear()
        }
        return SqlTable(name, columns, primaryKey, constraints, leadingComments.joinToString("\n").ifEmpty { null }, comments)
    }

    private fun parseColumn(item: String): SqlColumn {
        val name = item.substringBefore(' ')
        val rest = item.substringAfter(' ')
        val keyword = columnKeyword.find(" $rest")
        val type = if (keyword == null) rest.trim() else " $rest".substring(0, keyword.range.first).trim()
        val tail = if (keyword == null) "" else " $rest".substring(keyword.range.first)
        val default = Regex("""DEFAULT ('(?:[^']|'')*'|\S+)""").find(tail)?.groupValues?.get(1)
        val afterDefault = if (default == null) tail else tail.replace("DEFAULT $default", "")
        return SqlColumn(name, type, default, "NOT NULL" in afterDefault, Regex("""\bUNIQUE\b""").containsMatchIn(afterDefault))
    }

    private fun parseForeignKey(body: String): SqlForeignKey {
        val flat = body.replace(Regex("""\s+"""), " ")
        val m = Regex("""ALTER TABLE (\S+) ADD (?:CONSTRAINT \S+ )?FOREIGN KEY \(([^)]*)\) REFERENCES (\S+) \(([^)]*)\)(.*)""").find(flat)!!
        val actions = m.groupValues[5]
        return SqlForeignKey(
            child = m.groupValues[1], childColumns = split(m.groupValues[2]),
            parent = m.groupValues[3], parentColumns = split(m.groupValues[4]),
            onUpdate = Regex("""ON UPDATE (SET NULL|SET DEFAULT|NO ACTION|\S+)""").find(actions)?.groupValues?.get(1),
            onDelete = Regex("""ON DELETE (SET NULL|SET DEFAULT|NO ACTION|\S+)""").find(actions)?.groupValues?.get(1),
        )
    }

    private fun parseIndex(body: String): SqlIndex {
        val flat = body.replace(Regex("""\s+"""), " ")
        val m = Regex("""CREATE (UNIQUE )?INDEX (\S+) ON (\S+)(?: USING (\w+))? \((.*)\)""").find(flat)!!
        return SqlIndex(
            m.groupValues[2], m.groupValues[3], m.groupValues[1].isNotEmpty(), split(m.groupValues[5]),
            m.groupValues[4].ifEmpty { null }?.lowercase(),
        )
    }

    private fun columnList(item: String) = split(item.substringAfter('(').substringBeforeLast(')'))

    private fun split(list: String) = list.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun unquote(s: String) = s.replace("''", "'")
}
