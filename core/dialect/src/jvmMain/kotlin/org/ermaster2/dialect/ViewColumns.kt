package org.ermaster2.dialect

import net.sf.jsqlparser.JSQLParserException
import net.sf.jsqlparser.expression.CastExpression
import net.sf.jsqlparser.expression.DoubleValue
import net.sf.jsqlparser.expression.Expression
import net.sf.jsqlparser.expression.Function
import net.sf.jsqlparser.expression.LongValue
import net.sf.jsqlparser.expression.StringValue
import net.sf.jsqlparser.parser.CCJSqlParserUtil
import net.sf.jsqlparser.statement.select.AllColumns
import net.sf.jsqlparser.statement.select.AllTableColumns
import net.sf.jsqlparser.statement.select.FromItem
import net.sf.jsqlparser.statement.select.ParenthesedFromItem
import net.sf.jsqlparser.statement.select.ParenthesedSelect
import net.sf.jsqlparser.statement.select.PlainSelect
import net.sf.jsqlparser.statement.select.Select
import net.sf.jsqlparser.statement.select.SetOperationList
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import java.util.UUID
import net.sf.jsqlparser.schema.Column as SqlColumn
import net.sf.jsqlparser.schema.Table as SqlTable

/** Column of a view as derived from its query; [type] `null` = not derivable (e.g. a computed expression). */
data class DerivedColumn(val name: String, val type: String?)

/** Result of analyzing a view's query. */
sealed interface ViewAnalysis {
    /** The columns, plus hints on things that could not be resolved completely (e.g. unknown tables). */
    data class Columns(val columns: List<DerivedColumn>, val hints: List<String> = emptyList()) : ViewAnalysis

    /** The query could not be analyzed; the stored columns stay as they are. */
    data class Failed(val message: String) : ViewAnalysis
}

/**
 * Derives the columns of a view from its query, without a database: the parser splits the SELECT list, and types
 * come from the tables and views of the diagram the query reads from (FROM, JOIN, subqueries, WITH).
 * Names follow the rules of the model's database: PostgreSQL uses alias, column name, function name, otherwise
 * `?column?`, and folds unquoted names to lower case; SQLite, MySQL and H2 use alias, column name, otherwise the
 * expression text (SQLite and MySQL compare names case-insensitively). Computed expressions get a type only in obvious
 * cases: in PostgreSQL casts, `count`, literals, `coalesce` …; in SQLite only casts (other expressions have no declared
 * type there); in MySQL `count`; in H2, Oracle and SQL Server casts and `count` (Oracle: `number`, SQL Server: `int`).
 */
object ViewColumns {

    fun analyze(d: Diagram, view: Table): ViewAnalysis = analyze(d, view.view?.sql.orEmpty(), setOf(view.id))

    /**
     * Updates the columns of every view whose query can be analyzed. Columns keep their ID and comment
     * by name, and a type entered by hand stays where the query yields none. Other views stay unchanged.
     * Columns of the same view in [before] (the state before the current editing step) are a fallback, so
     * that a comment survives when typing in the query drops a column for a moment.
     */
    fun refresh(d: Diagram, before: Diagram? = null): Diagram {
        val views = d.tables.count { it.isView }
        if (views == 0) return d
        synchronized(cache) { maxCached = maxOf(maxCached, views * 2) }
        var changed = false
        val tables = d.tables.map { t ->
            if (!t.isView || t.view!!.sql.isBlank()) return@map t
            val analysis = analyze(d, t) as? ViewAnalysis.Columns ?: return@map t
            val earlier = before?.table(t.id)?.columns.orEmpty().filter { e -> t.columns.none { it.name.equals(e.name, ignoreCase = true) } }
            val columns = merge(t.columns + earlier, analysis.columns)
            if (columns == t.columns) t else t.copy(columns = columns).also { changed = true }
        }
        return if (changed) d.copy(tables = tables) else d
    }

    internal fun merge(existing: List<Column>, derived: List<DerivedColumn>): List<Column> {
        val unused = existing.toMutableList()
        return derived.map { dc ->
            val match = unused.firstOrNull { it.name.equals(dc.name, ignoreCase = true) }?.also { unused.remove(it) }
            Column(
                id = match?.id ?: ("c" + UUID.randomUUID().toString().replace("-", "").take(12)),
                name = dc.name,
                type = dc.type ?: match?.type.orEmpty(),
                comment = match?.comment.orEmpty(),
            )
        }
    }

    // ------------------------------------------------------------ Analysis

    private fun analyze(d: Diagram, sql: String, visiting: Set<String>): ViewAnalysis {
        if (sql.isBlank()) return ViewAnalysis.Failed(Txt.viewColumns.noQuery)
        val select = parse(sql) ?: return ViewAnalysis.Failed(Txt.viewColumns.queryCannotAnalyzedSyntax)
        val hints = mutableListOf<String>()
        return try {
            val columns = Analyzer(d, visiting, hints).select(select, emptyMap())
            val duplicates = columns.groupBy { it.name.lowercase() }.filter { it.value.size > 1 }.keys
            // SQLite renames duplicates itself (x, x:1); PostgreSQL and MySQL reject the view
            if (d.database != Database.SQLITE) {
                val db = DialectConfig.of(d.database).name
                duplicates.forEach { hints += Txt.viewColumns.columnOccursMoreThanOnce(column = it, db = db) }
            }
            ViewAnalysis.Columns(columns, hints.distinct())
        } catch (e: Unresolvable) {
            ViewAnalysis.Failed(e.message!!)
        }
    }

    private class Unresolvable(message: String) : Exception(message)

    private class Source(val alias: String, val columns: List<DerivedColumn>?)

    private class Analyzer(val d: Diagram, val visiting: Set<String>, val hints: MutableList<String>) {
        private val config = DialectConfig.of(d.database)
        private val sqlite = d.database == Database.SQLITE
        private val mysql = config.family == "mysql"
        private val postgres = d.database == Database.POSTGRESQL
        private val h2 = d.database == Database.H2

        // what count() returns where the PostgreSQL rules do not hold (Oracle: number, SQL Server: int)
        private val countType = when (d.database) {
            Database.ORACLE -> "number"
            Database.SQLSERVER -> "int"
            else -> "bigint"
        }

        /**
         * Unquoted identifiers fold to lower case in PostgreSQL (ASCII letters only: `Äpfel` stays); quoted ones keep
         * their spelling. SQLite and MySQL keep both.
         */
        fun identifier(name: String): String {
            val q = name.firstOrNull()
            return if (name.length >= 2 && (q == '"' || q == '`') && name.endsWith(q)) name.substring(1, name.length - 1).replace("$q$q", "$q")
            else if (config.identifiers.unquotedCase == "lower") name.lowercaseAscii() else name
        }

        fun same(a: String, b: String) = if (config.identifiers.caseInsensitive) a.equals(b, ignoreCase = true) else a == b

        fun select(s: Select, outerCtes: Map<String, List<DerivedColumn>>): List<DerivedColumn> {
            val ctes = outerCtes.toMutableMap()
            s.withItemsList.orEmpty().forEach { w ->
                var columns = select(w.select, ctes)
                // WITH x (a, b) AS (…) renames the columns
                w.withItemList?.map { it.toString() }?.takeIf { it.isNotEmpty() }?.let { names ->
                    columns = columns.mapIndexed { i, c -> if (i < names.size) c.copy(name = identifier(names[i])) else c }
                }
                ctes[identifier(w.aliasName)] = columns
            }
            return when (s) {
                is PlainSelect -> plain(s, ctes)
                // UNION etc.: names and types come from the first branch
                is SetOperationList -> select(s.selects.first(), ctes)
                is ParenthesedSelect -> select(s.select, ctes)
                else -> throw Unresolvable(Txt.viewColumns.kindQueryNotAnalyzed)
            }
        }

        private fun plain(ps: PlainSelect, ctes: Map<String, List<DerivedColumn>>): List<DerivedColumn> {
            val sources = buildList {
                ps.fromItem?.let { addAll(sources(it, ctes)) }
                ps.joins.orEmpty().forEach { j -> (j.fromItem ?: j.rightItem)?.let { addAll(sources(it, ctes)) } }
            }
            return ps.selectItems.flatMap { item ->
                when (val e = item.expression) {
                    is AllTableColumns -> {
                        val name = identifier(e.table.name)
                        val source = sources.firstOrNull { same(it.alias, name) } ?: throw Unresolvable(Txt.viewColumns.refersNoSourceQuery(name = name))
                        source.columns ?: throw Unresolvable(Txt.viewColumns.tableNotDiagramColumnsUnknown(name = name))
                    }
                    is AllColumns -> sources.flatMap { it.columns ?: throw Unresolvable(Txt.viewColumns.starTableNotDiagramColumnsUnknown(alias = it.alias)) }
                    else -> listOf(DerivedColumn(item.alias?.name?.let(::identifier) ?: defaultName(e), type(e, sources)))
                }
            }
        }

        private fun sources(item: FromItem, ctes: Map<String, List<DerivedColumn>>): List<Source> = when (item) {
            is SqlTable -> {
                val name = identifier(item.name)
                val alias = item.alias?.name?.let(::identifier) ?: name
                listOf(Source(alias, if (item.schemaName == null) ctes[name] ?: table(item) else table(item)))
            }
            is ParenthesedSelect -> listOf(Source(item.alias?.name?.let(::identifier).orEmpty(), select(item.select, ctes)))
            is ParenthesedFromItem -> sources(item.fromItem, ctes) + item.joins.orEmpty().flatMap { j -> (j.fromItem ?: j.rightItem)?.let { sources(it, ctes) }.orEmpty() }
            else -> listOf(Source(item.alias?.name?.let(::identifier).orEmpty(), null))
        }

        /** Columns of a table or view of the diagram; a view is analyzed itself (guarded against cycles). */
        private fun table(t: SqlTable): List<DerivedColumn>? {
            val name = identifier(t.name)
            val schema = t.schemaName?.let(::identifier)
            val match = d.tables.firstOrNull { same(it.name, name) && (!config.features.schemas || schema == null || (it.schema ?: config.identifiers.defaultSchema) == schema) }
            if (match == null) {
                hints += Txt.viewColumns.tableNotDiagramTypesUnknown(table = listOfNotNull(schema, name).joinToString("."))
                return null
            }
            if (match.isView && match.id !in visiting) {
                (analyze(d, match.view!!.sql, visiting + match.id) as? ViewAnalysis.Columns)?.let { return it.columns }
            }
            return match.columns.map { DerivedColumn(it.name, if (postgres) baseType(it.type) else it.type) }
        }

        private fun defaultName(e: Expression): String = if (!postgres) {
            if (e is SqlColumn) identifier(e.columnName) else e.toString()
        } else when (e) {
            is SqlColumn -> identifier(e.columnName)
            is Function -> identifier(e.name.substringAfterLast('.'))
            is CastExpression -> (e.leftExpression as? SqlColumn)?.let { identifier(it.columnName) }
                ?: (e.leftExpression as? Function)?.let { defaultName(it) } ?: "?column?"
            else -> "?column?"
        }

        private fun type(e: Expression, sources: List<Source>): String? = if (sqlite) {
            when (e) {
                is SqlColumn -> column(e, sources)
                is CastExpression -> e.colDataType.toString()
                else -> null
            }
        } else if (mysql) {
            when (e) {
                is SqlColumn -> column(e, sources)
                is Function -> if (e.name.equals("count", ignoreCase = true)) "bigint" else null
                else -> null
            }
        } else if (!postgres) {
            // H2, Oracle, SQL Server
            when (e) {
                is SqlColumn -> column(e, sources)
                is CastExpression -> e.colDataType.toString().lowercase()
                is Function -> if (e.name.equals("count", ignoreCase = true)) countType else null
                else -> null
            }
        } else when (e) {
            is SqlColumn -> column(e, sources)
            is CastExpression -> e.colDataType.toString().lowercase()
            is StringValue -> "text"
            is LongValue -> "integer"
            is DoubleValue -> "numeric"
            is Function -> when (e.name.substringAfterLast('.').lowercase()) {
                "count" -> "bigint"
                "now", "current_timestamp" -> "timestamp with time zone"
                "lower", "upper", "trim", "concat", "concat_ws", "substring", "replace", "string_agg" -> "text"
                // the result keeps the base type, but PostgreSQL drops the modifier (varchar(20) → varchar)
                "coalesce", "nullif", "greatest", "least" ->
                    e.parameters?.firstOrNull()?.let { type(it, sources) }?.replace(MODIFIER, "")
                // there is no min/max for varchar: PostgreSQL uses the text variant
                "min", "max" -> e.parameters?.firstOrNull()?.let { type(it, sources) }?.replace(MODIFIER, "")
                    ?.let { if (it.lowercase() in VARCHAR) "text" else it }
                else -> null
            }
            else -> null
        }

        private fun column(c: SqlColumn, sources: List<Source>): String? {
            val name = identifier(c.columnName)
            val qualifier = c.table?.name?.let(::identifier)
            val candidates = if (qualifier != null) sources.filter { same(it.alias, qualifier) } else sources
            return candidates.firstNotNullOfOrNull { s -> s.columns?.firstOrNull { same(it.name, name) } }?.type
        }
    }

    private val VARCHAR = setOf("varchar", "character varying")

    private val MODIFIER = Regex("""\s*\([^)]*\)""")

    private val BASE_TYPES = mapOf(
        "smallserial" to "smallint", "serial2" to "smallint",
        "serial" to "integer", "serial4" to "integer",
        "bigserial" to "bigint", "serial8" to "bigint",
    )

    private fun baseType(type: String) = BASE_TYPES[type.trim().lowercase()] ?: type

    // ------------------------------------------------------------ Parsing (cached: refresh runs after every edit)

    // every edit analyzes all views of the model: with a smaller cache each edit would parse them all again
    private const val MIN_CACHED = 200
    private var maxCached = MIN_CACHED

    private val cache = object : LinkedHashMap<String, Select?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Select?>) = size > maxCached
    }

    private fun parse(sql: String): Select? = synchronized(cache) {
        if (cache.containsKey(sql)) return cache[sql]
        val result = try {
            CCJSqlParserUtil.parse(sql.trim().removeSuffix(";")) as? Select
        } catch (_: JSQLParserException) {
            null
        } catch (_: RuntimeException) {
            null
        }
        cache[sql] = result
        result
    }
}
