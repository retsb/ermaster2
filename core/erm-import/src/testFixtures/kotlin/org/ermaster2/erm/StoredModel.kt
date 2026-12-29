package org.ermaster2.erm

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.Naming
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.Table
import kotlin.test.assertEquals

/**
 * What a database keeps of a model, one line per element, independent of ids, order and spelling: the comparison of
 * the database tests (#112). A dialect's test compares the model with what the database reads back, and the import of
 * the export with the import of the database's own dump, by [assertKeeps]. The lines are the same for every database;
 * the parameters say what the database spells its own way and what it does not keep (`null` or `false`: not compared).
 *
 * Lines: `extension` (listed in the model or used by its tables), `table`/`view`, `column`, `primary key` (its order, from two columns), `unique`, `check` (or `checks` with a count), `index`, `fk`.
 */
class StoredModel(
    /** The database's name in failure messages. */
    private val database: String,
    private val tableName: (Table) -> String = { listOfNotNull(it.schema, it.name).joinToString(".") },
    /** The column type as the database reads it back, e.g. through the importer's `typeOf`. */
    private val type: (Column) -> String = { it.type },
    private val notNull: (Column) -> Boolean = { it.notNull || it.primaryKey },
    /** An SQL expression in the database's spelling reduced to a comparable form (defaults, raw constraints, indexes). */
    private val sql: (String) -> String = { it.lowercase().replace(Regex("""[\s"]"""), "") },
    /** The expression of a CHECK constraint. */
    private val check: (String) -> String = { sql(it).removeSurrounding("(", ")") },
    private val comment: (String) -> String = { it },
    private val default: ((ColumnDefault) -> String)? = { d ->
        when (d) {
            is ColumnDefault.Literal -> "'${d.value}'"
            is ColumnDefault.Expression -> sql(d.sql)
        }
    },
    private val identity: Boolean = true,
    private val collation: Boolean = false,
    /** A column's free-text constraint other than a CHECK (which becomes a table check), as compared. */
    private val rawConstraint: ((String) -> String)? = { sql(it) },
    private val primaryKeyName: Boolean = true,
    /** How a CHECK on a column comes back: as a check of the table (most databases), not at all, or counted. */
    private val columnChecks: ColumnChecks = ColumnChecks.AS_TABLE_CHECKS,
    /**
     * Unique constraints with their name (`null`: unnamed, as sets of columns, without the one on exactly the primary
     * key); the function gets the name and the columns and may change the name.
     */
    private val uniqueName: ((String?, List<String>) -> String?)? = { name, _ -> name },
    private val uniqueNullsNotDistinct: Boolean = true,
    private val uniqueDeferrable: Boolean = false,
    /** Further unique constraints a table has, e.g. from free-text constraints. */
    private val moreUniques: (Table) -> List<List<String>> = { emptyList() },
    /** Indexes the database keeps as unique constraints (and reads back as such). */
    private val indexAsUnique: (Index) -> Boolean = { false },
    /** An index's method as compared (the database's default for none); `null`: not compared. */
    private val indexMethod: ((String?) -> String?)? = { it },
    private val indexNullsNotDistinct: Boolean = true,
    /** An index column given by an expression, as compared. */
    private val indexExpression: (String) -> String = { sql(it) },
    private val operatorClass: Boolean = false,
    private val include: Boolean = false,
    private val where: ((String) -> String)? = null,
    private val indexOptions: ((String) -> String)? = null,
    private val indexComment: Boolean = true,
    /** The referential action as compared; `NO ACTION` is the same as none everywhere. */
    private val action: (ReferentialAction?) -> ReferentialAction? = { it?.takeIf { a -> a != ReferentialAction.NO_ACTION } },
    private val relationshipName: Boolean = true,
    /** Views the database keeps (the export skips some, e.g. views without a query). */
    private val keepsView: (Table) -> Boolean = { true },
    private val materialized: Boolean = false,
    private val viewComment: Boolean = true,
    private val viewQuery: Boolean = false,
    private val viewColumns: ViewColumns = ViewColumns.NONE,
) {
    enum class ColumnChecks { AS_TABLE_CHECKS, NOT_KEPT, COUNTED }

    enum class ViewColumns { NONE, COMMENTS, ALL }

    /** The lines of [diagram], sorted. */
    fun lines(diagram: Diagram): List<String> {
        val d = diagram.withStoredSchemas()
        val tables = d.tables.associateBy { it.id }
        val columnNames = d.tables.flatMap { t -> t.columns.map { it.id to it.name } }.toMap()
        return (
            DialectConfig.of(d.database).extensionsUsed(d).map { "extension ${it.name}" } +
                d.tables.flatMap { t -> if (t.isView) view(t) else table(t, columnNames) } +
                d.relationships.map { r ->
                    listOfNotNull(
                        "fk",
                        if (relationshipName) "${r.name}" else null,
                        "${tables.getValue(r.childTableId).name} -> ${tables.getValue(r.parentTableId).name}",
                        r.columns.map { columnNames.getValue(it.childColumnId) + "=" + columnNames.getValue(it.parentColumnId) }.toString(),
                        "${action(r.onUpdate)} ${action(r.onDelete)}",
                    ).joinToString(" ")
                }
            ).sorted()
    }

    /** [actual] keeps what [expected] says; a failure lists only the lines that differ. */
    fun assertKeeps(expected: Diagram, actual: Diagram) {
        val e = lines(expected)
        val a = lines(actual)
        assertEquals(e - a.toSet() to a - e.toSet(), emptyList<String>() to emptyList<String>(), "lines only in the model, lines only in $database")
        assertEquals(e, a)
    }

    private fun view(t: Table): List<String> {
        if (!keepsView(t)) return emptyList()
        val name = tableName(t)
        val header = listOfNotNull(
            "view $name",
            if (materialized) "materialized=${t.view!!.materialized}" else null,
            if (t.view!!.securityInvoker) "security_invoker" else null,
            if (viewComment) "-- ${comment(t.comment)}" else null,
        ).joinToString(" ")
        return listOf(header) +
            (if (viewQuery) listOf("query $name ${t.view!!.sql.isNotBlank()}") else emptyList()) +
            when (viewColumns) {
                ViewColumns.NONE -> emptyList()
                ViewColumns.COMMENTS -> t.columns.filter { it.comment.isNotBlank() }.map { "view column $name.${it.name} -- ${comment(it.comment)}" }
                ViewColumns.ALL -> t.columns.map { column(name, it) }
            }
    }

    private fun table(t: Table, columnNames: Map<String, String>): List<String> {
        val name = tableName(t)
        val columnCheckExpressions = t.columns.mapNotNull { columnCheck(it.rawConstraint) }
        val uniques = (
            t.columns.filter { it.unique }.map { Unique(it.uniqueName, listOf(it.name)) } +
                t.uniqueConstraints.map { Unique(it.name, it.columnIds.map(columnNames::getValue), it.nullsNotDistinct, it.deferrable, it.initiallyDeferred) } +
                moreUniques(t).map { Unique(null, it) } +
                t.indexes.filter(indexAsUnique).map { i -> Unique(i.name, i.columns.map { columnNames.getValue(it.columnId!!) }) }
            ).filter { it.columns.isNotEmpty() }
        return listOf(
            listOfNotNull("table $name", if (primaryKeyName) "pk=${t.primaryKeyName}" else null, "-- ${comment(t.comment)}").joinToString(" "),
        ) +
            t.columns.map { column(name, it) } +
            // one column says so itself
            listOfNotNull(t.primaryKey.takeIf { it.size > 1 }?.let { pk -> "primary key $name ${pk.map { it.name }}" }) +
            when (val naming = uniqueName) {
                // unnamed: sets of columns; UNIQUE on exactly the primary key is redundant and not written
                null -> uniques.map { it.columns.toSet() }.filter { it != t.primaryKey.map { c -> c.name }.toSet() }.map { "unique $name ${it.sorted()}" }
                else -> uniques.map { u ->
                    listOfNotNull(
                        "unique $name ${naming(u.name, u.columns)} ${u.columns}",
                        if (uniqueNullsNotDistinct) "nnd=${u.nullsNotDistinct}" else null,
                        if (uniqueDeferrable) "deferrable=${u.deferrable} deferred=${u.initiallyDeferred}" else null,
                    ).joinToString(" ")
                }
            } +
            when (columnChecks) {
                ColumnChecks.AS_TABLE_CHECKS ->
                    t.checkConstraints.map { "check $name ${it.name} ${check(it.expression)}" } + columnCheckExpressions.map { "check $name null ${check(it)}" }
                ColumnChecks.NOT_KEPT -> t.checkConstraints.filter { it.expression.isNotBlank() }.map { "check $name ${it.name} ${check(it.expression)}" }
                // the catalog does not tell checks of a column from those of the table
                ColumnChecks.COUNTED -> listOf("checks $name ${t.checkConstraints.count { it.expression.isNotBlank() } + columnCheckExpressions.size}")
            } +
            // the export skips an index without columns (the model check warns)
            t.indexes.filter { it.columns.isNotEmpty() && !indexAsUnique(it) }.map { i -> index(name, i, columnNames) } +
            rowSecurity(name, t.rowSecurity)
    }

    private fun column(table: String, c: Column) = listOfNotNull(
        "column $table.${c.name} ${type(c)} nn=${notNull(c)} pk=${c.primaryKey}",
        if (identity) "${c.identity}" else null,
        default?.let { f -> "default=${c.default?.let(f).orEmpty()}" },
        if (collation) "collate=${c.collation}" else null,
        rawConstraint?.let { f -> "raw=${c.rawConstraint.takeIf { columnCheck(it) == null }?.let(f).orEmpty()}" },
        "-- ${comment(c.comment)}",
    ).joinToString(" ")

    private fun index(table: String, i: Index, columnNames: Map<String, String>) = listOfNotNull(
        "index $table.${i.name} unique=${i.unique}",
        indexMethod?.let { f -> "method=${f(i.method)}" },
        if (indexNullsNotDistinct) "nnd=${i.nullsNotDistinct}" else null,
        i.columns.map { c ->
            (c.columnId?.let(columnNames::getValue) ?: indexExpression(c.expression.orEmpty())) + (if (c.descending) " DESC" else "") +
                (if (operatorClass) c.operatorClass?.let { " $it" }.orEmpty() else "")
        }.toString(),
        if (include) "include=${i.includeColumnIds.map(columnNames::getValue)}" else null,
        where?.let { f -> "where=${i.where?.let(f)}" },
        indexOptions?.let { f -> "with=${f(i.options)}" },
        if (indexComment) "-- ${comment(i.comment)}" else null,
    ).joinToString(" ")

    /** The database writes the conditions in its own words: only whether there is one. */
    private fun rowSecurity(table: String, r: RowSecurity): List<String> =
        (if (r.enabled || r.forced) listOf("row security $table enabled=${r.enabled} forced=${r.forced}") else emptyList()) +
            r.policies.map { p ->
                "policy $table.${p.name} ${p.command} to=${p.roles.sorted()} restrictive=${p.restrictive} using=${p.using.isNotBlank()} check=${p.check.isNotBlank()} -- ${comment(p.comment)}"
            }

    private data class Unique(
        val name: String?,
        val columns: List<String>,
        val nullsNotDistinct: Boolean = false,
        val deferrable: Boolean = false,
        val initiallyDeferred: Boolean = false,
    )

    private fun columnCheck(raw: String) = Regex("""(?is)^\s*CHECK\s*\((.*)\)\s*$""").find(raw)?.groupValues?.get(1)
}

/**
 * The model with the schema every table lands in, however the model says it: its own, the diagram's default one, or the
 * usual schema of the database for a script run in a new connection (Oracle has none of a fixed name).
 */
fun Diagram.withStoredSchemas(): Diagram {
    val usual = DialectConfig.of(database).identifiers.defaultSchema
    return copy(tables = tables.map { it.copy(schema = schemaOf(it) ?: usual) }, defaultSchema = null)
}

/**
 * The model with the names as H2 and Oracle give them back: they store `MEMBER` and `member` without quotes as the same
 * name, and the export writes `MEMBER` in quotes, which is again the same; the import reads all of them as `member`
 * (the rule of `UpperCaseNames` in `core/db-import`). Names in mixed case and reserved words stay.
 */
fun Diagram.withFoldedNames(): Diagram {
    val config = DialectConfig.of(database)
    val naming = Naming(config)
    fun fold(name: String) = if (name == name.uppercase() && naming.isPlain(name.lowercase()) && name !in config.identifiers.reserved) name.lowercase() else name
    return copy(
        tables = tables.map { t ->
            t.copy(
                name = fold(t.name), schema = t.schema?.let(::fold), primaryKeyName = t.primaryKeyName?.let(::fold),
                columns = t.columns.map { it.copy(name = fold(it.name), uniqueName = it.uniqueName?.let(::fold)) },
                uniqueConstraints = t.uniqueConstraints.map { it.copy(name = it.name?.let(::fold)) },
                checkConstraints = t.checkConstraints.map { it.copy(name = it.name?.let(::fold)) },
                indexes = t.indexes.map { it.copy(name = fold(it.name)) },
            )
        },
        relationships = relationships.map { it.copy(name = it.name?.let(::fold)) },
    )
}
