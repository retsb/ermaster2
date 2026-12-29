package org.ermaster2.dialect

import net.sf.jsqlparser.JSQLParserException
import net.sf.jsqlparser.expression.Alias
import net.sf.jsqlparser.expression.CastExpression
import net.sf.jsqlparser.expression.DoubleValue
import net.sf.jsqlparser.expression.Expression
import net.sf.jsqlparser.expression.Function
import net.sf.jsqlparser.expression.LongValue
import net.sf.jsqlparser.expression.StringValue
import net.sf.jsqlparser.parser.CCJSqlParserUtil
import net.sf.jsqlparser.statement.create.table.ColDataType
import net.sf.jsqlparser.statement.select.AllColumns
import net.sf.jsqlparser.statement.select.AllTableColumns
import net.sf.jsqlparser.statement.select.FromItem
import net.sf.jsqlparser.statement.select.ParenthesedFromItem
import net.sf.jsqlparser.statement.select.ParenthesedSelect
import net.sf.jsqlparser.statement.select.PlainSelect
import net.sf.jsqlparser.statement.select.Select
import net.sf.jsqlparser.statement.select.SetOperationList
import net.sf.jsqlparser.statement.select.TableFunction
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.SqlBlock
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
 * come from the tables and views of the diagram the query reads from (FROM, JOIN, subqueries, WITH) and, in PostgreSQL,
 * from the functions the model's own SQL creates ([OwnSqlFunctions]).
 * Names follow the rules of the model's database: PostgreSQL uses alias, column name, function name, otherwise
 * `?column?`, and folds unquoted names to lower case; SQLite, MySQL and H2 use alias, column name, otherwise the
 * expression text (SQLite and MySQL compare names case-insensitively). Computed expressions get a type only in obvious
 * cases: in PostgreSQL casts, `count`, literals, `coalesce` …; in SQLite only casts (other expressions have no declared
 * type there); in MySQL `count`; in H2, Oracle and SQL Server casts and `count` (Oracle: `number`, SQL Server: `int`).
 */
object ViewColumns {

    fun analyze(d: Diagram, view: Table): ViewAnalysis = analyze(Model(d), view.view?.sql.orEmpty(), setOf(view.id))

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
        val model = Model(d)
        val tables = d.tables.map { t ->
            if (!t.isView || t.view!!.sql.isBlank()) return@map t
            val analysis = analyze(model, t.view!!.sql, setOf(t.id)) as? ViewAnalysis.Columns ?: return@map t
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

    /** The diagram with its tables by name: a search through all of them for each table of each view would be slow in a large model. */
    private class Model(val d: Diagram) {
        private val byName by lazy { d.tables.groupBy { key(it.name) } }

        fun named(name: String): List<Table> = byName[key(name)].orEmpty()

        /** Letter by letter as `equals(ignoreCase = true)` compares; `lowercase()` of the whole name differs for `İl` or a final sigma. */
        private fun key(name: String) = String(CharArray(name.length) { name[it].uppercaseChar().lowercaseChar() })
    }

    private fun analyze(model: Model, sql: String, visiting: Set<String>): ViewAnalysis {
        val d = model.d
        if (sql.isBlank()) return ViewAnalysis.Failed(Txt.viewColumns.noQuery)
        val select = parse(sql) ?: return ViewAnalysis.Failed(Txt.viewColumns.queryCannotAnalyzedSyntax)
        val hints = mutableListOf<String>()
        return try {
            val columns = Analyzer(model, visiting, hints).select(select, emptyMap())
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

    /** [function]: the name of the function the source is, if it is one. */
    private class Source(val alias: String, val columns: List<DerivedColumn>?, val function: String? = null)

    private class Analyzer(val model: Model, val visiting: Set<String>, val hints: MutableList<String>) {
        private val d = model.d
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
                        source.columns ?: throw Unresolvable(source.function?.let { Txt.viewColumns.functionColumnsUnknown(star = "$name.*", function = it) } ?: Txt.viewColumns.tableNotDiagramColumnsUnknown(name = name))
                    }
                    is AllColumns -> sources.flatMap { s ->
                        s.columns ?: throw Unresolvable(s.function?.let { Txt.viewColumns.functionColumnsUnknown(star = "*", function = it) } ?: Txt.viewColumns.starTableNotDiagramColumnsUnknown(alias = s.alias))
                    }
                    else -> listOf(DerivedColumn(item.alias?.name?.let(::identifier) ?: defaultName(e), type(e, sources)))
                }
            }
        }

        private fun sources(item: FromItem, ctes: Map<String, List<DerivedColumn>>): List<Source> = when (item) {
            is SqlTable -> {
                // SQL Server: `orders o (NOLOCK)` is a hint, not an alias of a column
                val name = identifier(item.name)
                val alias = item.alias?.name?.let(::identifier) ?: name
                listOf(Source(alias, renamed(if (item.schemaName == null) ctes[name] ?: table(item) else table(item), item.alias.takeIf { d.database != Database.SQLSERVER })))
            }
            is ParenthesedSelect -> listOf(Source(item.alias?.name?.let(::identifier).orEmpty(), renamed(select(item.select, ctes), item.alias)))
            is TableFunction -> listOf(function(item))
            is ParenthesedFromItem -> sources(item.fromItem, ctes) + item.joins.orEmpty().flatMap { j -> (j.fromItem ?: j.rightItem)?.let { sources(it, ctes) }.orEmpty() }
            else -> listOf(Source(item.alias?.name?.let(::identifier).orEmpty(), null))
        }

        /** `x AS t(a, b)` renames the first columns. */
        private fun renamed(columns: List<DerivedColumn>?, alias: Alias?): List<DerivedColumn>? {
            val names = alias?.aliasColumns.orEmpty().map { identifier(it.name) }
            return columns?.mapIndexed { i, c -> if (i < names.size) c.copy(name = names[i]) else c }
        }

        /** `f(1) t`, `LATERAL f(x.id) t`, `ROWS FROM (f(1), g(2)) t`, `TABLE(f(1)) t`; with the columns named and typed in the query: `f(1) AS t(a integer)`. */
        private fun function(item: TableFunction): Source {
            val calls = (if (item.isRowsFrom) item.rowsFromFunctions.toList() else listOf(item.function))
                .map { f -> if (f.name.equals("TABLE", ignoreCase = true)) f.parameters?.singleOrNull() as? Function ?: f else f }
            val names = calls.map { f -> f.multipartName.map(::identifier) }
            val alias = item.alias?.name?.ifBlank { null }?.let(::identifier)
            val written = item.alias?.aliasColumns.orEmpty()
            // a single value is named like its source
            val found = names.map { returned(it, (if (names.size == 1) alias else null) ?: it.last()) }
            val columns = if (written.isNotEmpty() && written.all { it.colDataType != null }) {
                written.map { DerivedColumn(identifier(it.name), written(it.colDataType).replace(" (", "(")) }
            } else {
                val ordinality = if (item.withClause.orEmpty().contains("ORDINALITY", ignoreCase = true)) listOf(DerivedColumn("ordinality", "bigint")) else emptyList()
                renamed(if (null in found) null else found.filterNotNull().flatten() + ordinality, item.alias)
            }
            val unknown = names[maxOf(found.indexOf(null), 0)]
            return Source(alias ?: names.first().last(), columns, unknown.joinToString("."))
        }

        private val functions by lazy { functionsOf(d) }

        private fun result(function: List<String>): OwnSqlFunctions.Result? =
            // PostgreSQL prefers its own function if the parameters fit both
            if (function.size == 1 && function.single() in BUILT_IN) null else functions.result(function.dropLast(1).lastOrNull(), function.last())

        /** A type written in the query: lower case, except for names in quotes. */
        private fun written(type: ColDataType) = type.toString().let { if ('"' in it) it else it.lowercase() }

        /** Columns of what a function of the model returns; one that returns a single value has one column, [single]. */
        private fun returned(function: List<String>, single: String): List<DerivedColumn>? =
            when (val r = result(function)) {
                is OwnSqlFunctions.Result.Fields -> r.fields.map { DerivedColumn(it.name, it.type) }
                is OwnSqlFunctions.Result.Value -> listOf(DerivedColumn(single, r.type))
                is OwnSqlFunctions.Result.Named -> if (r.ownFirst) own(r, single) ?: relation(r.schema, r.name) else relation(r.schema, r.name) ?: own(r, single)
                OwnSqlFunctions.Result.Unknown, null -> null
            }

        private fun own(r: OwnSqlFunctions.Result.Named, single: String): List<DerivedColumn>? = when (val own = r.own) {
            is OwnSqlFunctions.Result.Fields -> own.fields.map { DerivedColumn(it.name, it.type) }
            is OwnSqlFunctions.Result.Value -> listOf(DerivedColumn(single, own.type))
            else -> null
        }

        /** The type of a function called for a value, if the model's own SQL creates it. */
        private fun value(function: List<String>): String? {
            val r = result(function)
            return ((r as? OwnSqlFunctions.Result.Named)?.takeIf { it.ownFirst || relation(it.schema, it.name) == null }?.own ?: r).let { it as? OwnSqlFunctions.Result.Value }?.type
        }

        private fun table(t: SqlTable): List<DerivedColumn>? {
            val name = identifier(t.name)
            val schema = t.schemaName?.let(::identifier)
            return relation(schema, name).also { if (it == null) hints += Txt.viewColumns.tableNotDiagramTypesUnknown(table = listOfNotNull(schema, name).joinToString(".")) }
        }

        /** Columns of a table or view of the diagram; a view is analyzed itself (guarded against cycles). */
        private fun relation(schema: String?, name: String): List<DerivedColumn>? {
            val match = config.inSchema(d, model.named(name).filter { same(it.name, name) }, schema).firstOrNull() ?: return null
            if (match.isView && match.id !in visiting) {
                (analyze(model, match.view!!.sql, visiting + match.id) as? ViewAnalysis.Columns)?.let { return it.columns }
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
            is CastExpression -> written(e.colDataType)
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
                else -> value(e.multipartName.map(::identifier))
            }
            else -> null
        }

        private fun column(c: SqlColumn, sources: List<Source>): String? {
            val name = identifier(c.columnName)
            val qualifier = c.table?.name?.let(::identifier)
            val candidates = if (qualifier != null) sources.filter { same(it.alias, qualifier) } else sources
            val found = candidates.firstNotNullOfOrNull { s -> s.columns?.firstOrNull { same(it.name, name) } }
            // only where a type is missing: many queries join generate_series and the like
            if (found == null) candidates.filter { it.columns == null }.mapNotNull { it.function }.forEach { hints += Txt.viewColumns.functionResultUnknown(function = it) }
            return found?.type
        }
    }

    /** Functions of PostgreSQL a model may have overloads of; their type depends on the parameters. */
    private val BUILT_IN = (
        "abs avg sum round ceil ceiling floor trunc mod power sqrt sign random length char_length left right split_part position strpos format to_char to_date to_number " +
            "to_timestamp date_trunc date_part extract age array_agg array_length array_append cardinality unnest generate_series json_agg jsonb_agg json_build_object " +
            "jsonb_build_object to_json to_jsonb row_number rank dense_rank lag lead first_value last_value bool_and bool_or every stddev variance md5 regexp_replace"
        ).split(' ').toSet()

    private val VARCHAR = setOf("varchar", "character varying")

    private val MODIFIER = Regex("""\s*\([^)]*\)""")

    private val BASE_TYPES = mapOf(
        "smallserial" to "smallint", "serial2" to "smallint",
        "serial" to "integer", "serial4" to "integer",
        "bigserial" to "bigint", "serial8" to "bigint",
    )

    private fun baseType(type: String) = BASE_TYPES[type.trim().lowercase()] ?: type

    // refresh runs after every edit, and the own SQL seldom changes
    @Volatile
    private var lastFunctions: Triple<Database, List<SqlBlock>, OwnSqlFunctions>? = null

    private fun functionsOf(d: Diagram): OwnSqlFunctions {
        lastFunctions?.let { (database, blocks, functions) -> if (database == d.database && blocks == d.sqlBlocks) return functions }
        return OwnSqlFunctions.of(d).also { lastFunctions = Triple(d.database, d.sqlBlocks, it) }
    }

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
