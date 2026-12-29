package org.ermaster2.edit

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.PortableKind
import org.ermaster2.dialect.PortableType
import org.ermaster2.dialect.TargetType
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.dialect.TypeLoss
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import org.ermaster2.model.UniqueConstraint

/**
 * Saves a model for another database: column types through the neutral kinds of the configurations
 * ([DialectConfig.PortableRules]), key generation, names and everything else by the target's configuration. What the
 * target cannot express is removed, SQL text is kept; the [Result] says what changed, what is gone and what to check.
 * The source diagram is not changed; ids stay, so the result is meant for a new file.
 */
object DatabaseConversion {

    enum class NoteKind { CHANGED, REMOVED, CHECK }

    /** One entry of the report; [elementId] is the table, view or relationship, `null` for the whole model. */
    data class Note(val kind: NoteKind, val elementId: String?, val message: String)

    /**
     * A translation with more than one sensible result, chosen once for all [columns] it applies to. [key] names it in
     * the choices of [convert]; [options] are the possible types (the default first), [chosen] the one used.
     */
    data class Rule(val key: String, val label: String, val options: List<Option>, val chosen: Int, val columns: Int)

    /** A possible type of a [Rule], e.g. `mediumtext` with the note "up to 16 MB". */
    data class Option(val type: String, val note: String?)

    /** The converted model, the report, the rules with choices and the model check of the result. */
    data class Result(val diagram: Diagram, val notes: List<Note>, val rules: List<Rule>, val issues: List<ModelCheck.Issue>)

    /** Key of the rule for `unsigned` integers: 0 = the next wider kind, 1 = the same size. */
    const val UNSIGNED = "unsigned"

    /** Length of a text or binary column in a key where the target has no type without a length for keys (as MySQL's `varchar(255)`). */
    private const val KEY_LENGTH = "255"

    /**
     * [source] for [target]. [choices]: rule key ([Rule.key]) → index of the option; missing keys take the default,
     * which loses no data where the target allows it.
     */
    fun convert(source: Diagram, target: Database, choices: Map<String, Int> = emptyMap()): Result {
        require(source.database != target) { "The model is already for ${target.id}" }
        return Conversion(source, target, choices).run()
    }

    private class Conversion(val source: Diagram, val target: Database, val choices: Map<String, Int>) {
        val from = DialectConfig.of(source.database)
        val to = DialectConfig.of(target)
        val fromTypes = from.typeSystem
        val toTypes = to.typeSystem
        val features = to.features

        /** SQL text of the source is written for another family and should be looked at. */
        val foreignSql = (from.family ?: from.id) != (to.family ?: to.id)
        val notes = mutableListOf<Note>()
        val sqlRewrite = SqlRewrite(from, to)
        val sourceTables = source.tables.associateBy { it.id }

        /** Columns that keys are made of or refer to, and generated ones: an unsigned type there stays an integer. */
        val keyColumns: Set<String> = buildSet {
            source.tables.forEach { t ->
                addAll(t.primaryKey.map { it.id })
                t.columns.filter { it.identity != null }.forEach { add(it.id) }
            }
            source.relationships.forEach { r -> r.columns.forEach { add(it.childColumnId); add(it.parentColumnId) } }
        }

        /** SQL text of the source (views, checks, constraints, defaults, indexes): renamed columns may occur in it. */
        val sqlTexts: List<String> by lazy {
            source.tables.flatMap { t ->
                listOfNotNull(t.view?.sql) + t.checkConstraints.map { it.expression } + t.rawConstraints +
                    t.columns.map { it.rawConstraint } + t.columns.mapNotNull { (it.default as? ColumnDefault.Expression)?.sql } +
                    t.indexes.flatMap { i -> i.columns.mapNotNull { it.expression } + listOfNotNull(i.where) }
            }.filter { it.isNotBlank() }
        }
        val ruleColumns = linkedMapOf<String, MutableList<RuleUse>>()

        class RuleUse(val sourceType: String, val options: List<Option>)

        /** Type translations that lose something → the columns (table id, `table.column`): one line in the report each. */
        val losses = linkedMapOf<Triple<String, String, TypeLoss>, MutableList<Pair<String, String>>>()

        fun note(kind: NoteKind, id: String?, text: String) {
            notes += Note(kind, id, text)
        }

        fun run(): Result {
            defaultSchemaNote()
            if (!to.hasExtensions && source.extensions.isNotEmpty()) note(NoteKind.REMOVED, null, Txt.databaseConversion.extensionsRemoved(names = source.extensions.joinToString(", ")))
            if (foreignSql) source.sqlBlocks.filter { it.sql.isNotBlank() }.forEach { note(NoteKind.CHECK, it.id, Txt.databaseConversion.checkOwnSql(name = it.name)) }
            var tables = source.tables.map { structure(it) }
            tables = names(tables)
            tables = tables.map { columnNamesInSql(sourceTables.getValue(it.id), it) }
            val structured = constraintNames(
                source.copy(
                    database = target, tables = tables, relationships = relationships(), defaultSchema = defaultSchema,
                    exportOptions = to.export.offered(source.exportOptions), extensions = source.extensions.takeIf { to.hasExtensions }.orEmpty(),
                ),
            )
            val typed = structured.copy(tables = structured.tables.map { dateLiterals(booleanValues(valueChecks(sqlSpelling(types(structured, it))))) })
            val keyed = sqlServerRules(typed.copy(tables = typed.tables.map { keys(it) }))
            losses.forEach { (translation, columns) ->
                val (raw, type, loss) = translation
                val single = columns.singleOrNull()
                if (single != null) note(NoteKind.CHANGED, single.first, Txt.databaseConversion.column(column = single.second, raw = raw, type = type, message = loss.message))
                else {
                    val list = columns.joinToString { it.second }
                    note(NoteKind.CHANGED, null, Txt.databaseConversion.columns(columnsCount = columns.size, raw = raw, type = type, message = loss.message, list = list))
                }
            }
            val rules = ruleColumns.map { (key, uses) ->
                val first = uses.first()
                // the unsigned rule covers several types: an option names what each of them becomes
                val options = if (key != UNSIGNED) first.options else first.options.indices.map { i ->
                    Option(uses.map { it.options[i].type }.distinct().joinToString(", "), uses.mapNotNull { it.options[i].note }.distinct().joinToString(", ").ifEmpty { null })
                }
                Rule(key, uses.map { it.sourceType }.distinct().joinToString(), options, choiceOf(key, options.size), uses.size)
            }
            return Result(keyed, notes.toList(), rules, ModelCheck.check(keyed))
        }

        fun choiceOf(key: String, size: Int): Int = choices[key]?.takeIf { it in 0 until size } ?: 0

        // ---------------------------------------------------------------- schemas

        /** The schema every database has is called differently (`public`, `dbo`); `null` = the target has none of a fixed name. */
        fun targetSchema(schema: String): String? = if (schema == from.identifiers.defaultSchema) to.identifiers.defaultSchema else schema

        /** The diagram's default schema in the target. */
        val defaultSchema: String? = source.defaultSchema?.ifBlank { null }?.takeIf { features.schemas }?.let(::targetSchema)

        fun defaultSchemaNote() {
            val schema = source.defaultSchema?.ifBlank { null } ?: return
            when {
                !features.schemas -> note(NoteKind.REMOVED, null, Txt.databaseConversion.defaultSchemaRemoved(schema = schema))
                schema != defaultSchema -> note(NoteKind.CHANGED, null, Txt.databaseConversion.defaultSchemaBecomes(schema = schema, target = defaultSchema ?: Txt.databaseConversion.currentSchema))
            }
        }

        // ---------------------------------------------------------------- structure

        fun structure(t: Table): Table {
            val label = t.label()
            var r = t
            if (!t.schema.isNullOrBlank() && !features.schemas) {
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.schemaRemoved(label = label, schema = t.schema))
                r = r.copy(schema = null)
            } else if (!t.schema.isNullOrBlank()) {
                // the target's current schema stands for the usual one where it has none of a fixed name (Oracle)
                val schema = targetSchema(t.schema!!) ?: t.schema.takeIf { defaultSchema != null }
                if (schema != t.schema) note(NoteKind.CHANGED, t.id, Txt.databaseConversion.schemaBecomes(label = label, schema = t.schema, target = schema ?: Txt.databaseConversion.currentSchema))
                r = r.copy(schema = schema)
            }
            r = r.copy(columns = t.columns.map { column(t, it) })
            if (t.isView) {
                val view = t.view!!
                if (view.materialized && !features.materializedViews) {
                    note(NoteKind.CHANGED, t.id, Txt.databaseConversion.becomesNormalViewHasNo(label = label, database = to.name))
                    r = r.copy(view = view.copy(materialized = false))
                }
                if (view.securityInvoker && !features.securityInvokerViews) {
                    note(NoteKind.REMOVED, t.id, Txt.databaseConversion.securityInvokerRemoved(label = label))
                    r = r.copy(view = r.view!!.copy(securityInvoker = false))
                }
                if (foreignSql && view.sql.isNotBlank()) note(NoteKind.CHECK, t.id, Txt.databaseConversion.checkQuery(label = label))
                return r
            }
            if (!t.primaryKeyName.isNullOrBlank() && !features.namedPrimaryKey) {
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.namePrimaryKeyRemoved(label = label, primaryKeyName = t.primaryKeyName))
                r = r.copy(primaryKeyName = null)
            }
            if (t.strict && !features.strictTables) {
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.strictRemoved(label = label))
                r = r.copy(strict = false)
            }
            if (t.withoutRowid && !features.withoutRowid) {
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.withoutRowidRemoved(label = label))
                r = r.copy(withoutRowid = false)
            }
            if (t.rowSecurity != RowSecurity() && !features.rowSecurity) {
                val policies = t.rowSecurity.policies.joinToString(", ") { it.name }
                note(NoteKind.REMOVED, t.id, if (policies.isEmpty()) Txt.databaseConversion.rowSecurityRemoved(label = label) else Txt.databaseConversion.policiesRemoved(label = label, names = policies))
                r = r.copy(rowSecurity = RowSecurity())
            }
            if (foreignSql && t.rawOptions.isNotBlank()) {
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.tableOptionsRemoved(label = label, text = t.rawOptions.trim()))
                r = r.copy(rawOptions = "")
            } else if (t.rawOptions.isNotBlank()) {
                // options only the source knows of its family (MariaDB's system versioning for MySQL)
                val own = from.ownTableOptions.flatMap { Regex(it, RegexOption.IGNORE_CASE).findAll(t.rawOptions).map { m -> m.value }.toList() }
                if (own.isNotEmpty()) {
                    note(NoteKind.REMOVED, t.id, Txt.databaseConversion.tableOptionsRemoved(label = label, text = own.joinToString(" ")))
                    r = r.copy(rawOptions = own.fold(t.rawOptions) { o, text -> o.replace(text, "") }.replace(Regex("""\s{2,}"""), " ").trim())
                }
            }
            // free-text unique constraints the model can hold become structured, so that the target's rules apply
            val (uniques, rawConstraints) = t.rawConstraints.partition { uniqueConstraint(t, it) != null }
            r = r.copy(rawConstraints = rawConstraints)
            val allUniques = t.uniqueConstraints + uniques.map { uniqueConstraint(t, it)!! }
            if (foreignSql) {
                rawConstraints.filter { it.isNotBlank() }.forEach {
                    note(NoteKind.CHECK, t.id, Txt.databaseConversion.checkConstraint(label = label, text = it.trim()))
                }
                t.checkConstraints.filter { it.expression.isNotBlank() }.forEach {
                    note(NoteKind.CHECK, t.id, Txt.databaseConversion.checkCheckConstraint(label = label, text = it.expression.trim()))
                }
            }
            r = r.copy(
                indexes = t.indexes.mapNotNull { index(t, it) },
                uniqueConstraints = allUniques.map { u ->
                    val what = Txt.databaseConversion.uniqueConstraint(label = label, name = u.name ?: "").trimEnd()
                    var v = u
                    if (u.nullsNotDistinct && !features.nullsNotDistinct) {
                        note(NoteKind.REMOVED, t.id, Txt.databaseConversion.nullsNotDistinctRemoved(what = what))
                        v = v.copy(nullsNotDistinct = false)
                    }
                    if (u.deferrable && !features.deferrableUnique) {
                        note(NoteKind.REMOVED, t.id, Txt.databaseConversion.deferrableRemoved(what = what))
                        v = v.copy(deferrable = false, initiallyDeferred = false)
                    }
                    v
                },
            )
            if (features.uniqueConstraintIsColumn) {
                // the target cannot tell a unique constraint over one column from a unique column: it becomes one
                val single = r.uniqueConstraints.filter { u ->
                    u.columnIds.size == 1 && !u.deferrable && !u.nullsNotDistinct && r.columns.none { it.id == u.columnIds[0] && it.unique }
                }.associateBy { it.columnIds[0] }
                r = r.copy(
                    columns = r.columns.map { c -> single[c.id]?.let { c.copy(unique = true, uniqueName = it.name) } ?: c },
                    uniqueConstraints = r.uniqueConstraints - single.values.toSet(),
                )
            }
            if (!features.sameColumnIndexes) {
                // the target refuses a unique constraint or index over the columns of another one: the weaker one goes
                val same = ModelCheck.sameColumns(r)
                same.forEach {
                    note(NoteKind.REMOVED, t.id, Txt.databaseConversion.removedSameColumnsWhichRefuses(label = it.label, other = it.other, database = to.name))
                }
                val ids = same.map { it.elementId }.toSet()
                r = r.copy(
                    columns = r.columns.map { if (it.id in ids) it.copy(unique = false, uniqueName = null) else it },
                    uniqueConstraints = r.uniqueConstraints.filter { it.id !in ids },
                    indexes = r.indexes.filter { it.id !in ids },
                )
            }
            return r
        }

        /** `[CONSTRAINT name] UNIQUE [NULLS NOT DISTINCT] (a, b) [DEFERRABLE [INITIALLY …]]` over columns of [t]; `null` for anything else. */
        fun uniqueConstraint(t: Table, sql: String): UniqueConstraint? {
            val m = RAW_UNIQUE.matchEntire(sql.trim()) ?: return null
            fun unquote(name: String) = name.trim().removeSurrounding("\"").removeSurrounding("`")
            val columns = m.groupValues[3].split(",").map { n -> t.columns.firstOrNull { it.name.equals(unquote(n), ignoreCase = true) } ?: return null }
            return UniqueConstraint(
                DiagramEdits.newId("u"), m.groupValues[1].ifEmpty { null }?.let(::unquote), columns.map { it.id },
                nullsNotDistinct = m.groupValues[2].isNotEmpty(), deferrable = m.groupValues[4].isNotEmpty(),
                initiallyDeferred = m.groupValues[5].equals("DEFERRED", ignoreCase = true),
            )
        }

        fun column(t: Table, c: Column): Column {
            val what = Txt.common.columnNamed(table = t.name, column = c.name)
            var r = c
            if (!c.collation.isNullOrBlank() && (foreignSql || !features.collation)) {
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.collationRemoved(what = what, collation = c.collation))
                r = r.copy(collation = null)
            }
            if (foreignSql && c.rawConstraint.isNotBlank() && !t.isView) {
                note(NoteKind.CHECK, t.id, Txt.databaseConversion.checkConstraint(label = what, text = c.rawConstraint.trim()))
            }
            if (!t.isView) r = r.copy(default = c.default?.let { default(t, what, it) })
            return r
        }

        fun default(t: Table, what: String, d: ColumnDefault): ColumnDefault? {
            if (d !is ColumnDefault.Expression || !foreignSql) return d
            val sql = d.sql.trim()
            if (sqlRewrite.dropped(sql)) {
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.defaultRemovedHasNoCounterpart(what = what, sql = sql, database = to.name))
                return null
            }
            fromTypes.standardExpression(sql)?.let { name ->
                val spelled = toTypes.expression(name)
                if (spelled == null) {
                    note(NoteKind.REMOVED, t.id, Txt.databaseConversion.defaultRemovedHasNoCounterpart(what = what, sql = sql, database = to.name))
                    return null
                }
                return ColumnDefault.Expression(spelled)
            }
            if (PLAIN_DEFAULT.matches(sql)) return d
            CAST_LITERAL.matchEntire(sql)?.let { m ->
                note(NoteKind.CHANGED, t.id, Txt.databaseConversion.default(what = what, sql = sql, replacement = m.groupValues[1]))
                return ColumnDefault.Expression(m.groupValues[1])
            }
            note(NoteKind.CHECK, t.id, Txt.databaseConversion.checkDefault(what = what, sql = sql))
            return d
        }

        fun index(t: Table, i: Index): Index? {
            val what = Txt.databaseConversion.index(label = t.label(), index = i.name)
            val method = i.method?.trim()?.lowercase()?.ifEmpty { null }?.takeIf { it != from.indexMethods.default }
            if (method != null && method !in to.indexMethods.all) {
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.removedHasNoMethod(what = what, database = to.name, method = method))
                return null
            }
            if (!i.where.isNullOrBlank() && !features.partialIndexes && i.unique) {
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.removedHasNoUniqueIndexes(what = what, database = to.name))
                return null
            }
            var r = i.copy(method = method)
            val rules = to.indexMethods.rulesOf(method)
            if (i.unique && rules != null && !rules.unique) {
                // a unique HASH index (H2) is a unique B-tree one in PostgreSQL, whose hash indexes cannot be unique
                val default = to.indexMethods.default ?: ""
                note(NoteKind.CHANGED, t.id, Txt.databaseConversion.methodBecomesDefault(what = what, method = method ?: "", default = default, database = to.name))
                r = r.copy(method = null)
            }
            val nullable = i.columns.mapNotNull { ic -> ic.columnId?.let { t.column(it) } }.filter { !it.notNull && !it.primaryKey }
            if (to.indexMethods.rulesOf(r.method)?.notNull == true && nullable.isNotEmpty()) {
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.removedNeedsNotNull(what = what, method = r.method ?: "", columns = nullable.joinToString { it.name }, database = to.name))
                return null
            }
            if (i.columns.any { !it.operatorClass.isNullOrBlank() } && (foreignSql || !features.operatorClasses)) {
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.operatorClassesRemoved(what = what))
                r = r.copy(columns = r.columns.map { it.copy(operatorClass = null) })
            }
            if (r.columns.any { !it.expression.isNullOrBlank() }) {
                if (!features.expressionIndexes) {
                    note(NoteKind.REMOVED, t.id, Txt.databaseConversion.expressionsRemoved(what = what))
                    r = r.copy(columns = r.columns.filter { it.expression.isNullOrBlank() })
                    if (r.columns.isEmpty()) {
                        note(NoteKind.REMOVED, t.id, Txt.databaseConversion.removedNoColumnsLeft(what = what))
                        return null
                    }
                } else if (foreignSql) note(NoteKind.CHECK, t.id, Txt.databaseConversion.checkExpressions(what = what))
            }
            if (i.includeColumnIds.isNotEmpty() && !features.indexInclude) {
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.includeRemoved(what = what))
                r = r.copy(includeColumnIds = emptyList())
            }
            if (!i.where.isNullOrBlank()) {
                if (!features.partialIndexes) {
                    note(NoteKind.CHANGED, t.id, Txt.databaseConversion.whereRemovedIndexCoversAll(what = what))
                    r = r.copy(where = null)
                } else if (foreignSql) note(NoteKind.CHECK, t.id, Txt.databaseConversion.checkCondition(what = what, text = i.where!!.trim()))
            }
            if (i.unique && i.nullsNotDistinct && !features.nullsNotDistinct) {
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.nullsNotDistinctRemoved(what = what))
                r = r.copy(nullsNotDistinct = false)
            }
            if (i.options.isNotBlank() && (foreignSql || !features.indexOptions)) {
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.optionsRemoved(what = what, text = i.options.trim()))
                r = r.copy(options = "")
            }
            return r
        }

        fun relationships() = source.relationships.map { r ->
            val parent = source.table(r.parentTableId)?.name
            val child = source.table(r.childTableId)?.name
            val what = Txt.databaseConversion.relationship(child = child, parent = parent)
            fun action(a: ReferentialAction?, on: String, allowed: List<ReferentialAction>): ReferentialAction? {
                if (a == null || a in allowed) return a
                note(NoteKind.CHANGED, r.id, Txt.databaseConversion.removedDoesNotHave(what = what, on = on, sql = a.sql, database = to.name))
                return null
            }
            r.copy(onUpdate = action(r.onUpdate, "ON UPDATE", features.onUpdateActions), onDelete = action(r.onDelete, "ON DELETE", features.referentialActions))
        }

        // ---------------------------------------------------------------- names

        /** Names the target refuses or truncates are shortened; names that clash afterwards get `_2`, `_3` … */
        fun names(tables: List<Table>): List<Table> {
            val relations = mutableMapOf<String, MutableSet<String>>()
            fun namespace(t: Table) = if (features.schemas) t.schema?.ifBlank { null } ?: defaultSchema.orEmpty() else ""
            val renamedTables = tables.map { t ->
                val name = fit(t.name, relations.getOrPut(namespace(t)) { mutableSetOf() })
                if (name != t.name) note(NoteKind.CHANGED, t.id, Txt.databaseConversion.renamed(label = t.label(), name = name))
                t.copy(name = name)
            }
            val indexNames = mutableMapOf<String, MutableSet<String>>()
            return renamedTables.map { t ->
                val taken = mutableSetOf<String>()
                val columns = t.columns.map { c ->
                    val name = fit(c.name, taken)
                    if (name != c.name) {
                        note(NoteKind.CHANGED, t.id, Txt.databaseConversion.columnRenamed(table = t.name, column = c.name, name = name))
                        val word = Regex("""(?i)(?<![\w$])${Regex.escape(c.name)}(?![\w$])""")
                        if (sqlTexts.any { word.containsMatchIn(it) }) note(NoteKind.CHECK, t.id, Txt.databaseConversion.columnCheckSqlTextUses(table = t.name, column = c.name))
                    }
                    c.copy(name = name)
                }
                val space = when {
                    features.indexNamesPerTable -> if (features.namedPrimaryKey) mutableSetOf() else mutableSetOf("primary")
                    features.indexNamesApartFromTables -> indexNames.getOrPut(namespace(t)) { mutableSetOf() }
                    else -> indexNames.getOrPut(namespace(t)) { relations[namespace(t)]!!.toMutableSet() }
                }
                val indexes = t.indexes.map { i ->
                    val name = fit(i.name, space)
                    if (name != i.name) note(NoteKind.CHANGED, t.id, Txt.databaseConversion.indexRenamed(label = t.label(), index = i.name, name = name))
                    i.copy(name = name)
                }
                t.copy(columns = columns, indexes = indexes)
            }
        }

        /**
         * The SQL of a table's checks, free-text constraints and index expressions names its columns the way the
         * target's export writes them: quoted where the target needs quotes (`"year"` becomes `year` for Oracle, whose
         * export writes the column unquoted), plain where it does not, and by their new names where they were renamed.
         */
        fun columnNamesInSql(source: Table, t: Table): Table {
            val names = t.columns.associate { it.id to it.name }
            fun spell(text: String, quoted: Boolean): String? {
                val column = source.columns.firstOrNull { c ->
                    when {
                        quoted && from.identifiers.caseInsensitive -> c.name.equals(text, ignoreCase = true)
                        quoted -> c.name == text
                        from.identifiers.unquotedCase == "lower" -> c.name == text.lowercase()
                        from.identifiers.unquotedCase == "upper" -> c.name == text.uppercase()
                        else -> c.name.equals(text, ignoreCase = true)
                    }
                } ?: return null
                val name = names[column.id] ?: return null
                val spelled = to.naming.quote(name)
                // a plain name that stays plain keeps its spelling
                return if (!quoted && spelled == name && name == column.name) null else spelled
            }
            fun sql(text: String) = if (text.isBlank()) text
            else SqlNames.rewrite(text, from.identifiers.quote.single(), from.strings.backslashEscapes, ::spell)
            return t.copy(
                checkConstraints = t.checkConstraints.map { it.copy(expression = sql(it.expression)) },
                rawConstraints = t.rawConstraints.map(::sql),
                columns = t.columns.map { it.copy(rawConstraint = sql(it.rawConstraint)) },
                indexes = t.indexes.map { i ->
                    i.copy(columns = i.columns.map { c -> c.copy(expression = c.expression?.let(::sql)) }, where = i.where?.let(::sql))
                },
            )
        }

        /**
         * Names of constraints the target refuses or truncates are shortened; names that clash in one of the target's
         * name sets ([ModelCheck.nameKeys]: foreign keys per database in MySQL, constraints per table in PostgreSQL …)
         * get `_2`, `_3` …
         */
        fun constraintNames(d: Diagram): Diagram {
            val all = ModelCheck.named(d, to)
            val fixed = setOf(ModelCheck.NameKind.TABLE, ModelCheck.NameKind.INDEX)
            val taken = all.filter { it.kind in fixed }.flatMap { ModelCheck.nameKeys(it, to) }.toMutableSet()
            val renamed = mutableMapOf<String, String>()
            for (n in all.filter { it.kind !in fixed }) {
                var candidate = short(n.name)
                var i = 2
                while (ModelCheck.nameKeys(n.copy(name = candidate), to).any { it in taken }) candidate = short(n.name, "_${i++}")
                taken += ModelCheck.nameKeys(n.copy(name = candidate), to)
                if (candidate != n.name) {
                    renamed[n.elementId] = candidate
                    note(NoteKind.CHANGED, n.id, Txt.databaseConversion.renamed(label = n.label, name = candidate))
                }
            }
            if (renamed.isEmpty()) return d
            return d.copy(
                tables = d.tables.map { t ->
                    t.copy(
                        primaryKeyName = renamed[t.id] ?: t.primaryKeyName,
                        columns = t.columns.map { c -> renamed[c.id]?.let { c.copy(uniqueName = it) } ?: c },
                        uniqueConstraints = t.uniqueConstraints.map { u -> renamed[u.id]?.let { u.copy(name = it) } ?: u },
                        checkConstraints = t.checkConstraints.map { k -> renamed[k.id]?.let { k.copy(name = it) } ?: k },
                    )
                },
                relationships = d.relationships.map { r -> renamed[r.id]?.let { r.copy(name = it) } ?: r },
            )
        }

        fun key(name: String) = if (to.identifiers.caseInsensitive) name.lowercase() else name

        /** [name] shortened to the target's limits and made unique in [taken], which it joins. */
        fun fit(name: String, taken: MutableSet<String>): String {
            if (name.isBlank()) return name
            var candidate = short(name)
            var n = 2
            while (key(candidate) in taken) candidate = short(name, "_${n++}")
            taken += key(candidate)
            return candidate
        }

        /** [name] cut so that it fits with [suffix] into the target's length limits. */
        fun short(name: String, suffix: String = ""): String {
            var base = name
            fun fits(s: String) = (to.identifiers.maxChars?.let { s.count { c -> !c.isLowSurrogate() } <= it } ?: true) &&
                (to.identifiers.maxBytes?.let { s.encodeToByteArray().size <= it } ?: true)
            while (base.isNotEmpty() && !fits(base + suffix)) base = base.dropLast(if (base.length > 1 && base[base.length - 1].isLowSurrogate()) 2 else 1)
            return base + suffix
        }

        // ---------------------------------------------------------------- types

        fun types(d: Diagram, t: Table): Table {
            val inKeys = if (t.isView) emptySet() else ModelCheck.keyColumns(d, t, to, features.longTypeIndexes).map { it.id }.toSet()
            val inChecks = if (t.isView) emptySet() else checkedColumns(t)
            val inExpressions = if (t.isView) emptySet() else expressionColumns(t)
            val inUniqueKeys = if (t.isView) emptySet() else ModelCheck.uniqueKeyColumns(d, t).map { it.id }.toSet()
            return t.copy(columns = t.columns.map { c ->
                // a boolean default written as a string ('FALSE') or a number (1) is the keyword everywhere; MySQL
                // refuses the string, SQL Server has no keyword but 1 and 0
                val boolean = fromTypes.portable(c.type)?.takeIf { !it.array }?.kind == PortableKind.BOOLEAN
                // FALSE and TRUE as the default of an integer column (SQLite has no boolean type) are 0 and 1 elsewhere
                val integer = foreignSql && fromTypes.portable(c.type)?.takeIf { !it.array }?.kind in INTEGERS
                val text = when (val d = c.default) {
                    is ColumnDefault.Literal -> d.value
                    is ColumnDefault.Expression -> d.sql.trim().removeSurrounding("(", ")").removeSurrounding("(", ")")
                    null -> null
                }
                val (yes, no) = to.types.portable?.booleans?.takeIf { it.size == 2 } ?: listOf("TRUE", "FALSE")
                val default = text?.trim()?.lowercase()?.takeIf { boolean }?.let {
                    when (it) {
                        "true", "t", "yes", "y", "on", "1" -> ColumnDefault.Expression(yes)
                        "false", "f", "no", "n", "off", "0" -> ColumnDefault.Expression(no)
                        else -> null
                    }
                } ?: text?.trim()?.lowercase()?.takeIf { integer }?.let {
                    val number = when (it) {
                        "true" -> "1"
                        "false" -> "0"
                        else -> return@let null
                    }
                    note(NoteKind.CHANGED, t.id, Txt.databaseConversion.default(what = Txt.common.columnNamed(table = t.name, column = c.name), sql = text.trim(), replacement = number))
                    ColumnDefault.Expression(number)
                } ?: c.default
                val type = type(t, c, c.id in inKeys, c.id in inChecks, c.id in inExpressions).let { type ->
                    // Oracle refuses timestamp with time zone in a unique key: with local time zone keeps the point in time
                    val instead = toTypes.inUniqueKey(type)?.takeIf { c.id in inUniqueKeys } ?: return@let type
                    note(NoteKind.CHANGED, t.id, Txt.databaseConversion.insteadBecauseColumnPartKey(what = Txt.common.columnNamed(table = t.name, column = c.name), type = instead, type2 = type))
                    instead
                }
                val sourceType = fromTypes.portable(c.type)
                // a bit value (b'0101') of bits stored as a number becomes that number
                if (foreignSql && sourceType?.loss == TypeLoss.BITS_AS_NUMBER && default is ColumnDefault.Expression) {
                    BITS.matchEntire(default.sql.trim())?.let { m ->
                        val number = m.groupValues[1].ifEmpty { "0" }.toULong(2).toString()
                        note(NoteKind.CHANGED, t.id, Txt.databaseConversion.default(what = Txt.common.columnNamed(table = t.name, column = c.name), sql = default.sql.trim(), replacement = number))
                        return@map c.copy(type = type, default = ColumnDefault.Expression(number))
                    }
                }
                // an array value in braces ('{a,b}') becomes a JSON array where the array becomes JSON or text
                if (foreignSql && from.sql.arrayLiterals && !to.types.arrays && sourceType?.array == true && default != null) {
                    val text = when (default) {
                        is ColumnDefault.Literal -> default.value
                        is ColumnDefault.Expression -> STRING.matchEntire(default.sql.trim())?.groupValues?.get(1)?.replace("''", "'")
                    }
                    val json = text?.let { jsonArray(it, sourceType.kind in NUMBERS) }
                    val what = Txt.common.columnNamed(table = t.name, column = c.name)
                    if (json == null) {
                        val sql = (default as? ColumnDefault.Expression)?.sql ?: to.naming.literal((default as ColumnDefault.Literal).value)
                        note(NoteKind.REMOVED, t.id, Txt.databaseConversion.defaultRemovedHasNoCounterpart(what = what, sql = sql, database = to.name))
                        return@map c.copy(type = type, default = null)
                    }
                    note(NoteKind.CHANGED, t.id, Txt.databaseConversion.default(what = what, sql = to.naming.literal(text), replacement = to.naming.literal(json)))
                    return@map c.copy(type = type, default = ColumnDefault.Literal(json))
                }
                if (foreignSql && default != null && fromTypes.portable(c.type)?.kind == PortableKind.INTERVAL) {
                    return@map c.copy(type = type, default = intervalDefault(t, c, default, type))
                }
                // a random UUID for a binary column (Oracle's raw(16) with SYS_GUID()) is written as its bytes
                val binary = toTypes.portable(type)?.kind in BINARIES
                if (foreignSql && binary && (default as? ColumnDefault.Expression)?.let { toTypes.standardExpression(it.sql) } == "randomUuid") {
                    val what = Txt.common.columnNamed(table = t.name, column = c.name)
                    val sql = (default as ColumnDefault.Expression).sql
                    val bytes = toTypes.expression("randomUuidBytes")
                    if (bytes == null) {
                        note(NoteKind.REMOVED, t.id, Txt.databaseConversion.defaultRemovedHasNoCounterpart(what = what, sql = sql, database = to.name))
                        return@map c.copy(type = type, default = null)
                    }
                    if (bytes != sql) note(NoteKind.CHANGED, t.id, Txt.databaseConversion.default(what = what, sql = sql, replacement = bytes))
                    return@map c.copy(type = type, default = ColumnDefault.Expression(bytes))
                }
                // MySQL wants the column's fractional seconds in CURRENT_TIMESTAMP(6)
                val sized = (default as? ColumnDefault.Expression)?.takeIf { foreignSql }?.let { d ->
                    toTypes.standardExpression(d.sql)?.let { name -> toTypes.expression(name, type) }?.let { ColumnDefault.Expression(it) }
                } ?: default
                c.copy(type = type, default = sized)
            })
        }

        /**
         * The default [d] of the interval column [c] for its new [type]. An interval value as text (PostgreSQL
         * `'14 days'`, ISO `'P14D'`) becomes the target's literal (`INTERVAL '14 00:00:00' DAY TO SECOND`) where the
         * target has intervals, and stays text where the column becomes text; an interval literal such as
         * `INTERVAL '2' YEAR` stays where the target has intervals. Anything else is removed with a note.
         */
        fun intervalDefault(t: Table, c: Column, d: ColumnDefault, type: String): ColumnDefault? {
            val what = Txt.common.columnNamed(table = t.name, column = c.name)
            val sql = when (d) {
                is ColumnDefault.Literal -> to.naming.literal(d.value)
                is ColumnDefault.Expression -> d.sql.trim()
            }
            val text = when (d) {
                is ColumnDefault.Literal -> d.value
                is ColumnDefault.Expression -> STRING.matchEntire(d.sql.trim())?.groupValues?.get(1)?.replace("''", "'")
            }
            val interval = toTypes.portable(type)?.kind == PortableKind.INTERVAL
            if (!interval && text != null) return ColumnDefault.Literal(text)
            if (interval && text == null) return d
            val literal = text?.let { IntervalLiterals.parse(it) }?.let { IntervalLiterals.literal(it, type) }
            if (literal == null) {
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.defaultRemovedHasNoCounterpart(what = what, sql = sql, database = to.name))
                return null
            }
            note(NoteKind.CHANGED, t.id, Txt.databaseConversion.default(what = what, sql = sql, replacement = literal))
            return ColumnDefault.Expression(literal)
        }

        /** Common SQL in the checks, index expressions, conditions and defaults of [t] in the target's spelling ([SqlRewrite]). */
        fun sqlSpelling(t: Table): Table {
            if (!foreignSql || t.isView) return t
            val label = t.label()
            fun rewrite(text: String, what: String): String {
                val r = sqlRewrite.rewrite(text)
                if (r != text) note(NoteKind.CHANGED, t.id, Txt.databaseConversion.sqlRewritten(what = what, sql = text.trim(), replacement = r.trim()))
                return r
            }

            // what the target cannot write (a regular expression in SQLite or SQL Server) goes, with a note
            fun kept(text: String, what: String): Boolean {
                if (!sqlRewrite.unsupported(text)) return true
                note(NoteKind.REMOVED, t.id, Txt.databaseConversion.removedNoRegularExpressions(what = what, sql = text.trim(), database = to.name))
                return false
            }
            return t.copy(
                checkConstraints = t.checkConstraints.map { it.copy(expression = rewrite(it.expression, label)) }.filter { kept(it.expression, label) },
                rawConstraints = t.rawConstraints.map { rewrite(it, label) }.filter { kept(it, label) },
                columns = t.columns.map { c ->
                    val what = Txt.common.columnNamed(table = t.name, column = c.name)
                    val default = (c.default as? ColumnDefault.Expression)?.let { ColumnDefault.Expression(rewrite(it.sql, what)) }?.takeIf { kept(it.sql, what) }
                        ?: c.default?.takeIf { it !is ColumnDefault.Expression }
                    c.copy(rawConstraint = rewrite(c.rawConstraint, what).takeIf { kept(it, what) } ?: "", default = default)
                },
                indexes = t.indexes.mapNotNull { i ->
                    val what = Txt.databaseConversion.index(label = label, index = i.name)
                    val r = i.copy(columns = i.columns.map { ic -> ic.copy(expression = ic.expression?.let { rewrite(it, what) }) }, where = i.where?.let { rewrite(it, what) })
                    r.takeIf { (r.columns.mapNotNull { it.expression } + listOfNotNull(r.where)).all { kept(it, what) } }
                },
            )
        }

        /** An array in braces (`{a,"b c",NULL}`) as a JSON array; numbers stay numbers; `null` if [text] is none. */
        fun jsonArray(text: String, numbers: Boolean): String? {
            val t = text.trim()
            if (!t.startsWith("{") || !t.endsWith("}")) return null
            val inner = t.substring(1, t.length - 1)
            if (inner.isBlank()) return "[]"
            val items = mutableListOf<String?>()
            var i = 0
            while (i <= inner.length) {
                val item = StringBuilder()
                var quoted = false
                if (i < inner.length && inner[i] == '"') {
                    quoted = true
                    i++
                    while (i < inner.length && inner[i] != '"') {
                        if (inner[i] == '\\' && i + 1 < inner.length) i++
                        item.append(inner[i++])
                    }
                    i++
                }
                while (i < inner.length && inner[i] != ',') {
                    if (inner[i] == '{' || inner[i] == '"') return null
                    item.append(inner[i++])
                }
                i++
                val value = if (quoted) item.toString() else item.toString().trim()
                items += if (!quoted && value.equals("NULL", ignoreCase = true)) null else value
            }
            return items.joinToString(",", "[", "]") { v ->
                when {
                    v == null -> "null"
                    numbers && v.toDoubleOrNull() != null -> v
                    else -> "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
                }
            }
        }

        /** A type that lists its values (`enum('a', 'b')`) becomes varchar: a check constraint keeps the values. */
        fun valueChecks(t: Table): Table {
            if (!foreignSql || t.isView) return t
            val source = sourceTables[t.id] ?: return t
            val added = t.columns.mapNotNull { c ->
                val values = source.column(c.id)?.let { fromTypes.valuesAsCheck(it.type) } ?: return@mapNotNull null
                if (toTypes.values(c.type) != null) return@mapNotNull null
                val sql = "${to.naming.quote(c.name)} IN (${values.joinToString(", ") { to.naming.literal(it) }})"
                note(NoteKind.CHANGED, t.id, Txt.databaseConversion.checkAdded(what = Txt.common.columnNamed(table = t.name, column = c.name), sql = sql))
                CheckConstraint(DiagramEdits.newId("k"), null, sql)
            }
            return if (added.isEmpty()) t else t.copy(checkConstraints = t.checkConstraints + added)
        }

        /**
         * Boolean values in the checks and index conditions of [t] are written as the target writes them: a source
         * without a boolean type compares with 0 and 1 (SQLite, SQL Server's bit), a target with one needs TRUE and
         * FALSE (PostgreSQL refuses `boolean = integer`), and SQL Server needs 1 and 0.
         */
        fun booleanValues(t: Table): Table {
            if (!foreignSql || t.isView) return t
            val source = sourceTables[t.id] ?: return t
            val columns = t.columns.filter { c -> source.column(c.id)?.let { fromTypes.portable(it.type) }?.takeIf { !it.array }?.kind == PortableKind.BOOLEAN }
            if (columns.isEmpty()) return t
            val (yes, no) = to.types.portable?.booleans?.takeIf { it.size == 2 } ?: listOf("TRUE", "FALSE")
            fun value(v: String) = when (v.lowercase()) {
                "1", "true" -> yes
                else -> no
            }
            val names = columns.flatMap { listOf(it.name, to.naming.quote(it.name)) }.distinct().joinToString("|") { Regex.escape(it) }
            val compared = Regex("""(?i)(?<![\w$."`\]])($names)(\s*(?:=|<>|!=)\s*)(0|1|true|false)(?![\w$.])""")
            val listed = Regex("""(?i)(?<![\w$."`\]])($names)(\s+(?:NOT\s+)?IN\s*\()(\s*(?:0|1|true|false)\s*(?:,\s*(?:0|1|true|false)\s*)*+)\)""")
            fun rewrite(text: String, what: String): String {
                val r = listed.replace(compared.replace(text) { m -> m.groupValues[1] + m.groupValues[2] + value(m.groupValues[3]) }) { m ->
                    m.groupValues[1] + m.groupValues[2] + m.groupValues[3].split(",").joinToString(", ") { value(it.trim()) } + ")"
                }
                if (r != text) note(NoteKind.CHANGED, t.id, Txt.databaseConversion.sqlRewritten(what = what, sql = text.trim(), replacement = r.trim()))
                return r
            }
            val label = t.label()
            return t.copy(
                checkConstraints = t.checkConstraints.map { it.copy(expression = rewrite(it.expression, label)) },
                rawConstraints = t.rawConstraints.map { rewrite(it, label) },
                columns = t.columns.map { c -> if (c.rawConstraint.isBlank()) c else c.copy(rawConstraint = rewrite(c.rawConstraint, Txt.common.columnNamed(table = t.name, column = c.name))) },
                indexes = t.indexes.map { i -> i.where?.takeIf { it.isNotBlank() }?.let { i.copy(where = rewrite(it, Txt.databaseConversion.index(label = label, index = i.name))) } ?: i },
            )
        }

        /**
         * A date or timestamp compared with a string in the checks and index conditions of [t] gets a typed literal
         * where the target asks for one ([DialectConfig.StringRules.typedDateLiterals]): `born >= DATE '1900-01-01'`.
         */
        fun dateLiterals(t: Table): Table {
            if (!foreignSql || t.isView || !to.strings.typedDateLiterals) return t
            val kinds = setOf(PortableKind.DATE, PortableKind.TIMESTAMP, PortableKind.TIMESTAMPTZ)
            val columns = t.columns.filter { c -> toTypes.portable(c.type)?.takeIf { !it.array }?.kind in kinds }
            if (columns.isEmpty()) return t
            fun rewrite(text: String, what: String): String {
                var r = text
                for (c in columns) {
                    val names = listOf(c.name, to.naming.quote(c.name)).distinct().joinToString("|") { Regex.escape(it) }
                    val compared = Regex("""(?i)(?<![\w$."])($names)(\s*(?:=|<>|!=|<=|>=|<|>)\s*)('\d{4}-\d{2}-\d{2}(?:[ T][0-9:.]+)?')""")
                    // the literal tells which: a date alone is a DATE, with a time a TIMESTAMP
                    r = compared.replace(r) { m -> m.groupValues[1] + m.groupValues[2] + (if (m.groupValues[3].length > 12) "TIMESTAMP " else "DATE ") + m.groupValues[3] }
                }
                if (r != text) note(NoteKind.CHANGED, t.id, Txt.databaseConversion.sqlRewritten(what = what, sql = text.trim(), replacement = r.trim()))
                return r
            }
            val label = t.label()
            return t.copy(
                checkConstraints = t.checkConstraints.map { it.copy(expression = rewrite(it.expression, label)) },
                rawConstraints = t.rawConstraints.map { rewrite(it, label) },
                columns = t.columns.map { c -> if (c.rawConstraint.isBlank()) c else c.copy(rawConstraint = rewrite(c.rawConstraint, Txt.common.columnNamed(table = t.name, column = c.name))) },
                indexes = t.indexes.map { i -> i.where?.takeIf { it.isNotBlank() }?.let { i.copy(where = rewrite(it, Txt.databaseConversion.index(label = label, index = i.name))) } ?: i },
            )
        }

        fun type(t: Table, c: Column, inKey: Boolean, inCheck: Boolean = false, inExpression: Boolean = false): String {
            val what = Txt.common.columnNamed(table = t.name, column = c.name)
            val raw = c.type.trim()
            if (raw.isEmpty() || raw == "?") return c.type
            // within a family (MySQL, MariaDB) a type the target knows stays as it is, unless the target refuses it in a key
            if (!foreignSql && toTypes.classify(raw) is TypeCheck.Known && !((inKey || inExpression) && toTypes.notInKeys(raw))) return c.type
            val wide = fromTypes.hasWideningSuffix(raw)
            // an unsigned key stays an integer (bigint unsigned → bigint, not numeric), so that key generation and foreign keys keep working
            val keepsInteger = c.id in keyColumns && fromTypes.portable(raw, true)?.kind == PortableKind.DECIMAL
            val unsigned = if (wide && !keepsInteger) {
                val options = listOf(true, false).map { widen -> option(fromTypes.portable(raw, widen)?.let { toTypes.fromPortable(it) }, null) }
                if (!t.isView && options.distinct().size > 1) ruleColumns.getOrPut(UNSIGNED) { mutableListOf() } += RuleUse(raw.lowercase(), options)
                choiceOf(UNSIGNED, 2) == 0
            } else !wide
            val portable = fromTypes.portable(raw, unsigned)
            if (portable == null) {
                if (!t.isView) note(NoteKind.CHECK, t.id, Txt.databaseConversion.typeHasNoCounterpartKept(what = what, raw = raw, database = to.name))
                return c.type
            }
            val kind = if (portable.array && !to.types.arrays) PortableKind.ARRAY else portable.kind
            val choices = toTypes.choices(kind)
            val spelled = choices.indices.map { toTypes.fromPortable(portable, it)!! }
            // a column in a key takes a key type anyway where the target refuses a choice there: the rule does not apply to it
            val choiceApplies = (!inKey || spelled.none { toTypes.notInKeys(it.type) }) && (!inCheck || spelled.none { toTypes.notInChecks(it.type) })
            if (!t.isView && choiceApplies && spelled.map { it.type }.distinct().size > 1) {
                val options = choices.zip(spelled).map { (target, result) -> option(result, target.size) }
                ruleColumns.getOrPut(kind.id) { mutableListOf() } += RuleUse(sourceLabel(raw), options)
            }
            // an interval of years and months stays one where the target tells them apart (Oracle, H2)
            val yearMonth = kind == PortableKind.INTERVAL && YEAR_MONTH.containsMatchIn(raw)
            val result = spelled.firstOrNull { yearMonth && it.type.lowercase().startsWith("interval year to month") } ?: spelled[choiceOf(kind.id, choices.size)]
            val forKey = inKey && toTypes.notInKeys(result.type)
            val forExpression = !forKey && inExpression && toTypes.notInKeys(result.type)
            if (forKey || forExpression || (inCheck && toTypes.notInChecks(result.type))) {
                val binary = portable.kind in setOf(PortableKind.BINARY, PortableKind.VARBINARY, PortableKind.BLOB)
                val keyKind = if (binary) PortableKind.VARBINARY else PortableKind.VARCHAR
                // without a length the target may write a type that is not allowed in keys either (SQL Server: nvarchar(max)): then with 255
                val keyType = listOf(null, listOf(KEY_LENGTH)).firstNotNullOfOrNull { args ->
                    toTypes.choices(keyKind).indices.mapNotNull { toTypes.fromPortable(PortableType(keyKind, args), it) }.firstOrNull { !toTypes.notInKeys(it.type) && !toTypes.notInChecks(it.type) }
                }
                if (keyType != null) {
                    note(NoteKind.CHANGED, t.id,
                        when {
                            forKey -> Txt.databaseConversion.insteadBecauseColumnPartKey(what = what, type = keyType.type, type2 = result.type)
                            forExpression -> Txt.databaseConversion.insteadBecauseIndexExpressionUsesColumn(what = what, type = keyType.type, type2 = result.type)
                            else -> Txt.databaseConversion.insteadBecauseCheckUsesColumn(what = what, type = keyType.type, type2 = result.type)
                        })
                    return keyType.type
                }
            }
            if (result.loss != null && !t.isView) losses.getOrPut(Triple(raw, result.type, result.loss!!)) { mutableListOf() } += t.id to "${t.name}.${c.name}"
            return result.type
        }

        /** Columns of [t] that its checks (structured, free text, on a column) name, in the target's spelling. */
        fun checkedColumns(t: Table): Set<String> {
            val found = HashSet<String>()
            val texts = t.checkConstraints.map { it.expression } + t.rawConstraints.filter { it.contains("CHECK", ignoreCase = true) } +
                t.columns.filter { it.rawConstraint.isNotBlank() }.map { it.rawConstraint }
            for (text in texts) {
                SqlNames.rewrite(text, to.identifiers.quote.single(), to.strings.backslashEscapes) { name, quoted ->
                    t.columns.filter { if (quoted && !to.identifiers.caseInsensitive) it.name == name else it.name.equals(name, ignoreCase = true) }
                        .forEach { found += it.id }
                    null
                }
            }
            return found
        }

        /** Columns of [t] the expressions of its indexes name, in the target's spelling: an expression over a LOB fails (MySQL, Oracle). */
        fun expressionColumns(t: Table): Set<String> {
            val found = HashSet<String>()
            if (!features.expressionIndexes) return found
            for (text in t.indexes.flatMap { i -> i.columns.mapNotNull { it.expression?.takeIf { e -> e.isNotBlank() } } }) {
                SqlNames.rewrite(text, to.identifiers.quote.single(), to.strings.backslashEscapes) { name, quoted ->
                    t.columns.filter { if (quoted && !to.identifiers.caseInsensitive) it.name == name else it.name.equals(name, ignoreCase = true) }
                        .forEach { found += it.id }
                    null
                }
            }
            return found
        }

        fun option(result: TargetType?, size: String?): Option =
            Option(result?.type ?: "?", listOfNotNull(size?.let { Txt.databaseConversion.up(limit = it) }, result?.loss?.message).joinToString(", ").ifEmpty { null })

        /** Source type without its modifier, as the rule shows it: `varchar` for `varchar(20)`. */
        fun sourceLabel(type: String): String = (fromTypes.classify(type) as? TypeCheck.Known)?.base?.let { if (fromTypes.isArray(type)) "$it[]" else it } ?: type

        // ---------------------------------------------------------------- key generation

        fun keys(t: Table): Table {
            if (t.isView) return t
            var generated = false
            fun wanted(c: Column): Identity? {
                val original = sourceTables[t.id]?.column(c.id) ?: return null
                val base = (fromTypes.classify(original.type) as? TypeCheck.Known)?.base
                return original.identity ?: if (base != null && base in from.types.autoIncrement) Identity.BY_DEFAULT else null
            }
            // one generated column per table (Oracle): the primary key's if it wants one
            val single = if (!features.singleKeyGeneration) null
            else t.columns.filter { wanted(it) != null }.let { all -> all.firstOrNull { it.primaryKey } ?: all.firstOrNull() }?.id
            val columns = t.columns.map { c ->
                if (sourceTables[t.id]?.column(c.id) == null) return@map c
                val wanted = wanted(c) ?: return@map c.copy(identity = null)
                val kind = when {
                    wanted in to.keyGeneration -> wanted
                    Identity.BY_DEFAULT in to.keyGeneration -> Identity.BY_DEFAULT
                    else -> to.keyGeneration.firstOrNull()
                }
                val what = Txt.common.columnNamed(table = t.name, column = c.name)
                val allowed = kind != null && toTypes.identityAllowed(c.type) &&
                    (!features.keyGenerationOnPrimaryKeyOnly || (c.primaryKey && t.primaryKey.size == 1 && !t.withoutRowid)) &&
                    (!features.keyGenerationStartsKey || (!generated && ModelCheck.startsKey(t, c.id))) &&
                    (!features.singleKeyGeneration || c.id == single)
                if (!allowed) {
                    note(NoteKind.REMOVED, t.id, Txt.databaseConversion.keyGenerationRemovedNotPossible(what = what, database = to.name))
                    return@map c.copy(identity = null)
                }
                generated = true
                if ((features.keyGenerationStartsKey || features.singleKeyGeneration) && c.default != null) {
                    note(NoteKind.REMOVED, t.id, Txt.databaseConversion.defaultRemoved(what = what, key = ModelCheck.keyLabel(kind!!, to)))
                    return@map c.copy(identity = kind, default = null)
                }
                c.copy(identity = kind)
            }
            return t.copy(columns = columns)
        }

        fun Table.label() = if (isView) Txt.common.viewNamed(name = name) else Txt.common.tableNamed(name = name)

        // ---------------------------------------------------------------- unique NULLs, cascades, foreign key types

        /**
         * What a target such as SQL Server asks of the whole model: a unique constraint over columns that may be NULL
         * becomes a unique index without the NULL rows ([DialectConfig.Features.uniqueNullsEqual]), cascading actions
         * that make cycles or second paths become NO ACTION ([DialectConfig.Features.singleCascadePaths]), and foreign
         * key columns take the type of their parent column ([DialectConfig.Features.foreignKeyTypesIdentical]).
         */
        fun sqlServerRules(d: Diagram): Diagram {
            var r = d
            if (features.uniqueNullsEqual) r = r.copy(tables = r.tables.map { uniqueNulls(r, it) })
            if (features.setDefaultNeedsDefault) {
                val refused = ModelCheck.setDefaultsWithoutDefault(r).groupBy({ it.first.id }, { it.second to it.third })
                r = r.copy(relationships = r.relationships.map { rel ->
                    val events = refused[rel.id] ?: return@map rel
                    val what = Txt.databaseConversion.relationship(child = r.table(rel.childTableId)?.name, parent = r.table(rel.parentTableId)?.name)
                    events.forEach { (update, column) ->
                        note(NoteKind.CHANGED, rel.id, Txt.databaseConversion.setDefaultBecomesNoAction(what = what, on = if (update) "ON UPDATE" else "ON DELETE", column = column.name, database = to.name))
                    }
                    rel.copy(
                        onUpdate = if (events.any { it.first }) ReferentialAction.NO_ACTION else rel.onUpdate,
                        onDelete = if (events.any { !it.first }) ReferentialAction.NO_ACTION else rel.onDelete,
                    )
                })
            }
            if (features.singleCascadePaths) {
                val conflicts = ModelCheck.cascadeConflicts(r).groupBy({ it.first.id }, { it.second })
                r = r.copy(relationships = r.relationships.map { rel ->
                    val events = conflicts[rel.id] ?: return@map rel
                    val what = Txt.databaseConversion.relationship(child = r.table(rel.childTableId)?.name, parent = r.table(rel.parentTableId)?.name)
                    events.forEach { update ->
                        val (on, action) = if (update) "ON UPDATE" to rel.onUpdate else "ON DELETE" to rel.onDelete
                        note(NoteKind.CHANGED, rel.id, Txt.databaseConversion.cascadeBecomesNoAction(what = what, on = on, sql = action!!.sql, database = to.name))
                    }
                    rel.copy(
                        onUpdate = if (true in events) ReferentialAction.NO_ACTION else rel.onUpdate,
                        onDelete = if (false in events) ReferentialAction.NO_ACTION else rel.onDelete,
                    )
                })
            }
            if (features.foreignKeyTypesIdentical) r = foreignKeyTypes(r)
            return r
        }

        fun uniqueNulls(d: Diagram, t: Table): Table {
            if (t.isView) return t
            val referenced = d.relationships.filter { it.parentTableId == t.id }.map { r -> r.columns.map { it.parentColumnId }.toSet() }.toSet()
            fun nullable(ids: List<String>) = ids.mapNotNull { t.column(it) }.filter { !it.notNull && !it.primaryKey }
            fun condition(ids: List<String>) = nullable(ids).joinToString(" AND ") { "${to.naming.quote(it.name)} IS NOT NULL" }
            val label = t.label()
            // the names of the constraints that become indexes are free for them
            val staying = t.uniqueConstraints.filter { u -> u.nullsNotDistinct || nullable(u.columnIds).isEmpty() || u.columnIds.toSet() in referenced }
            val taken = (t.indexes.map { key(it.name) } + staying.mapNotNull { it.name?.let(::key) }).toMutableSet()
            fun indexName(name: String?, columns: List<String>): String =
                fit(name?.takeIf { it.isNotBlank() } ?: (listOf(t.name) + columns.mapNotNull { t.column(it)?.name } + "key").joinToString("_"), taken)
            val added = mutableListOf<Index>()
            // a constraint a foreign key refers to stays one and admits one NULL: NULLS NOT DISTINCT, as the database reads it
            val kept = mutableListOf<UniqueConstraint>()
            val columns = t.columns.map { c ->
                if (!c.unique || c.notNull || c.primaryKey) return@map c
                val what = Txt.databaseConversion.uniqueConstraint(label = label, name = c.uniqueName ?: c.name).trimEnd()
                if (setOf(c.id) in referenced) {
                    note(NoteKind.CHANGED, t.id, Txt.databaseConversion.uniqueKeptOneNull(what = what, database = to.name))
                    kept += UniqueConstraint(DiagramEdits.newId("u"), c.uniqueName, listOf(c.id), nullsNotDistinct = true)
                    return@map c.copy(unique = false, uniqueName = null)
                }
                note(NoteKind.CHANGED, t.id, Txt.databaseConversion.uniqueBecomesFilteredIndex(what = what, database = to.name))
                added += Index(DiagramEdits.newId("i"), indexName(c.uniqueName, listOf(c.id)), unique = true, columns = listOf(IndexColumn(c.id)), where = condition(listOf(c.id)))
                c.copy(unique = false, uniqueName = null)
            }
            val uniques = t.uniqueConstraints.filter { u ->
                if (u.nullsNotDistinct || nullable(u.columnIds).isEmpty()) return@filter true
                val what = Txt.databaseConversion.uniqueConstraint(label = label, name = u.name ?: "").trimEnd()
                if (u.columnIds.toSet() in referenced) {
                    note(NoteKind.CHANGED, t.id, Txt.databaseConversion.uniqueKeptOneNull(what = what, database = to.name))
                    kept += u.copy(nullsNotDistinct = true)
                    return@filter false
                }
                note(NoteKind.CHANGED, t.id, Txt.databaseConversion.uniqueBecomesFilteredIndex(what = what, database = to.name))
                added += Index(DiagramEdits.newId("i"), indexName(u.name, u.columnIds), unique = true, columns = u.columnIds.map { IndexColumn(it) }, where = condition(u.columnIds))
                false
            }
            val indexes = t.indexes.map { i ->
                val ids = i.columns.mapNotNull { it.columnId }
                if (!i.unique || i.nullsNotDistinct || !i.where.isNullOrBlank() || nullable(ids).isEmpty()) return@map i
                note(NoteKind.CHANGED, t.id, Txt.databaseConversion.whereNotNullAdded(what = Txt.databaseConversion.index(label = label, index = i.name), database = to.name))
                i.copy(where = condition(ids))
            }
            return t.copy(columns = columns, uniqueConstraints = uniques + kept, indexes = indexes + added)
        }

        /** Foreign key columns take the type and collation of their parent column, also along chains of keys. */
        fun foreignKeyTypes(d: Diagram): Diagram {
            var tables = d.tables.associateBy { it.id }
            repeat(d.relationships.size + 1) {
                var changed = false
                for (r in d.relationships) {
                    val parent = tables[r.parentTableId] ?: continue
                    var child = tables[r.childTableId] ?: continue
                    for (p in r.columns) {
                        val pc = parent.column(p.parentColumnId) ?: continue
                        val c = child.column(p.childColumnId) ?: continue
                        val sameCollation = c.collation.orEmpty().trim().equals(pc.collation.orEmpty().trim(), ignoreCase = true)
                        if (toTypes.identical(c.type, pc.type) && sameCollation) continue
                        note(NoteKind.CHANGED, child.id, Txt.databaseConversion.typeOfParentColumn(what = Txt.common.columnNamed(table = child.name, column = c.name), type = pc.type, parentTable = parent.name, parentColumn = pc.name, database = to.name))
                        child = child.copy(columns = child.columns.map { if (it.id == c.id) it.copy(type = pc.type, collation = pc.collation) else it })
                        tables = tables + (child.id to child)
                        changed = true
                    }
                }
                if (!changed) return d.copy(tables = d.tables.map { tables.getValue(it.id) })
            }
            return d.copy(tables = d.tables.map { tables.getValue(it.id) })
        }
    }

    /** A string literal; group 1 is its text with doubled quotes. */
    private val STRING = Regex("""'((?:[^']|'')*+)'""")

    /** An interval type of years and months only: `interval year`, `interval year to month`, `interval month`. */
    private val YEAR_MONTH = Regex("""(?i)^interval\s+(year|month)(\s*\(\s*\d+\s*\))?(\s+to\s+month)?\s*$""")

    /** A bit value, `b'0101'` (MySQL). */
    private val BITS = Regex("""(?i)\(?b'([01]*)'\)?""")

    private val NUMBERS = setOf(PortableKind.INT16, PortableKind.INT32, PortableKind.INT64, PortableKind.DECIMAL, PortableKind.FLOAT32, PortableKind.FLOAT64)

    private val BINARIES = setOf(PortableKind.BINARY, PortableKind.VARBINARY, PortableKind.BLOB)

    private val INTEGERS = setOf(PortableKind.INT16, PortableKind.INT32, PortableKind.INT64)

    /** Defaults every database reads the same way: numbers, strings, TRUE, FALSE, NULL. */
    private val PLAIN_DEFAULT = Regex("""(?i)[+-]?\d+(\.\d+)?|'([^']|'')*+'|true|false|null""")

    private val RAW_UNIQUE = Regex(
        """(?is)(?:CONSTRAINT\s+("[^"]+"|`[^`]+`|[\w$]+)\s+)?UNIQUE\s*(NULLS\s+NOT\s+DISTINCT)?\s*\(([^()]+)\)\s*(DEFERRABLE(?:\s+INITIALLY\s+(DEFERRED|IMMEDIATE))?)?""",
    )

    /** A PostgreSQL cast of a string, e.g. `'{}'::jsonb`: the string alone. */
    private val CAST_LITERAL = Regex("""(?i)('(?:[^']|'')*+')::[a-z_][a-z0-9_ ]*(\[])?""")
}
