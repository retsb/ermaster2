package org.ermaster2.edit

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.PortableKind
import org.ermaster2.dialect.PortableType
import org.ermaster2.dialect.TargetType
import org.ermaster2.dialect.TypeLoss
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.tr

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

        fun note(kind: NoteKind, id: String?, de: String, en: String) {
            notes += Note(kind, id, tr(de, en))
        }

        fun run(): Result {
            var tables = source.tables.map { structure(it) }
            tables = names(tables)
            val structured = constraintNames(source.copy(database = target, tables = tables, relationships = relationships()))
            val typed = structured.copy(tables = structured.tables.map { types(structured, it) })
            val keyed = typed.copy(tables = typed.tables.map { keys(it) })
            losses.forEach { (translation, columns) ->
                val (raw, type, loss) = translation
                val single = columns.singleOrNull()
                if (single != null) note(NoteKind.CHANGED, single.first, "Spalte ${single.second}: $raw → $type (${loss.message})", "Column ${single.second}: $raw → $type (${loss.message})")
                else {
                    val list = columns.joinToString { it.second }
                    note(NoteKind.CHANGED, null, "${columns.size} Spalten $raw → $type (${loss.message}): $list", "${columns.size} columns $raw → $type (${loss.message}): $list")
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

        // ---------------------------------------------------------------- structure

        fun structure(t: Table): Table {
            val label = t.label()
            var r = t
            if (!t.schema.isNullOrBlank() && !features.schemas) {
                note(NoteKind.REMOVED, t.id, "$label: Schema ${t.schema} entfernt", "$label: schema ${t.schema} removed")
                r = r.copy(schema = null)
            }
            r = r.copy(columns = t.columns.map { column(t, it) })
            if (t.isView) {
                val view = t.view!!
                if (view.materialized && !features.materializedViews) {
                    note(NoteKind.CHANGED, t.id, "$label: wird eine normale View (${to.name} hat keine materialisierten Views)",
                        "$label: becomes a normal view (${to.name} has no materialized views)")
                    r = r.copy(view = view.copy(materialized = false))
                }
                if (foreignSql && view.sql.isNotBlank()) note(NoteKind.CHECK, t.id, "$label: Abfrage prüfen", "$label: check the query")
                return r
            }
            if (!t.primaryKeyName.isNullOrBlank() && !features.namedPrimaryKey) {
                note(NoteKind.REMOVED, t.id, "$label: Name des Primärschlüssels ${t.primaryKeyName} entfernt", "$label: name of the primary key ${t.primaryKeyName} removed")
                r = r.copy(primaryKeyName = null)
            }
            if (t.strict && !features.strictTables) {
                note(NoteKind.REMOVED, t.id, "$label: STRICT entfernt", "$label: STRICT removed")
                r = r.copy(strict = false)
            }
            if (t.withoutRowid && !features.withoutRowid) {
                note(NoteKind.REMOVED, t.id, "$label: WITHOUT ROWID entfernt", "$label: WITHOUT ROWID removed")
                r = r.copy(withoutRowid = false)
            }
            if (foreignSql && t.rawOptions.isNotBlank()) {
                note(NoteKind.REMOVED, t.id, "$label: Tabellenoptionen „${t.rawOptions.trim()}“ entfernt", "$label: table options “${t.rawOptions.trim()}” removed")
                r = r.copy(rawOptions = "")
            }
            // free-text unique constraints the model can hold become structured, so that the target's rules apply
            val (uniques, rawConstraints) = t.rawConstraints.partition { uniqueConstraint(t, it) != null }
            r = r.copy(rawConstraints = rawConstraints)
            val allUniques = t.uniqueConstraints + uniques.map { uniqueConstraint(t, it)!! }
            if (foreignSql) {
                rawConstraints.filter { it.isNotBlank() }.forEach {
                    note(NoteKind.CHECK, t.id, "$label: Constraint „${it.trim()}“ prüfen", "$label: check the constraint “${it.trim()}”")
                }
                t.checkConstraints.filter { it.expression.isNotBlank() }.forEach {
                    note(NoteKind.CHECK, t.id, "$label: Check-Constraint „${it.expression.trim()}“ prüfen", "$label: check the check constraint “${it.expression.trim()}”")
                }
            }
            r = r.copy(
                indexes = t.indexes.mapNotNull { index(t, it) },
                uniqueConstraints = allUniques.map { u ->
                    val what = tr("$label: Unique-Constraint ${u.name ?: ""}", "$label: unique constraint ${u.name ?: ""}").trimEnd()
                    var v = u
                    if (u.nullsNotDistinct && !features.nullsNotDistinct) {
                        note(NoteKind.REMOVED, t.id, "$what: NULLS NOT DISTINCT entfernt", "$what: NULLS NOT DISTINCT removed")
                        v = v.copy(nullsNotDistinct = false)
                    }
                    if (u.deferrable && !features.deferrableUnique) {
                        note(NoteKind.REMOVED, t.id, "$what: DEFERRABLE entfernt", "$what: DEFERRABLE removed")
                        v = v.copy(deferrable = false, initiallyDeferred = false)
                    }
                    v
                },
            )
            if (!features.sameColumnIndexes) {
                // the target refuses a unique constraint or index over the columns of another one: the weaker one goes
                val same = ModelCheck.sameColumns(r)
                same.forEach {
                    note(NoteKind.REMOVED, t.id, "${it.label} entfernt (dieselben Spalten wie ${it.other}, das lehnt ${to.name} ab)",
                        "${it.label} removed (same columns as ${it.other}, which ${to.name} refuses)")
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
            val what = tr("Spalte ${t.name}.${c.name}", "Column ${t.name}.${c.name}")
            var r = c
            if (!c.collation.isNullOrBlank() && (foreignSql || !features.collation)) {
                note(NoteKind.REMOVED, t.id, "$what: Sortierfolge ${c.collation} entfernt", "$what: collation ${c.collation} removed")
                r = r.copy(collation = null)
            }
            if (foreignSql && c.rawConstraint.isNotBlank() && !t.isView) {
                note(NoteKind.CHECK, t.id, "$what: Constraint „${c.rawConstraint.trim()}“ prüfen", "$what: check the constraint “${c.rawConstraint.trim()}”")
            }
            if (!t.isView) r = r.copy(default = c.default?.let { default(t, what, it) })
            return r
        }

        fun default(t: Table, what: String, d: ColumnDefault): ColumnDefault? {
            if (d !is ColumnDefault.Expression || !foreignSql) return d
            val sql = d.sql.trim()
            fromTypes.standardExpression(sql)?.let { name ->
                val spelled = toTypes.expression(name)
                if (spelled == null) {
                    note(NoteKind.REMOVED, t.id, "$what: Default $sql entfernt (${to.name} kennt es nicht)", "$what: default $sql removed (${to.name} has no counterpart)")
                    return null
                }
                return ColumnDefault.Expression(spelled)
            }
            if (PLAIN_DEFAULT.matches(sql)) return d
            CAST_LITERAL.matchEntire(sql)?.let { m ->
                note(NoteKind.CHANGED, t.id, "$what: Default $sql → ${m.groupValues[1]}", "$what: default $sql → ${m.groupValues[1]}")
                return ColumnDefault.Expression(m.groupValues[1])
            }
            note(NoteKind.CHECK, t.id, "$what: Default „$sql“ prüfen", "$what: check the default “$sql”")
            return d
        }

        fun index(t: Table, i: Index): Index? {
            val what = tr("${t.label()}: Index ${i.name}", "${t.label()}: index ${i.name}")
            val method = i.method?.trim()?.lowercase()?.ifEmpty { null }?.takeIf { it != from.indexMethods.default }
            if (method != null && method !in to.indexMethods.all) {
                note(NoteKind.REMOVED, t.id, "$what entfernt (${to.name} hat die Methode $method nicht)", "$what removed (${to.name} has no method $method)")
                return null
            }
            if (!i.where.isNullOrBlank() && !features.partialIndexes && i.unique) {
                note(NoteKind.REMOVED, t.id, "$what entfernt (${to.name} hat keine Unique-Indizes mit WHERE)", "$what removed (${to.name} has no unique indexes with WHERE)")
                return null
            }
            var r = i.copy(method = method)
            if (i.columns.any { !it.operatorClass.isNullOrBlank() } && (foreignSql || !features.operatorClasses)) {
                note(NoteKind.REMOVED, t.id, "$what: Operator-Klassen entfernt", "$what: operator classes removed")
                r = r.copy(columns = r.columns.map { it.copy(operatorClass = null) })
            }
            if (r.columns.any { !it.expression.isNullOrBlank() }) {
                if (!features.expressionIndexes) {
                    note(NoteKind.REMOVED, t.id, "$what: Ausdrücke entfernt", "$what: expressions removed")
                    r = r.copy(columns = r.columns.filter { it.expression.isNullOrBlank() })
                    if (r.columns.isEmpty()) {
                        note(NoteKind.REMOVED, t.id, "$what entfernt (keine Spalten übrig)", "$what removed (no columns left)")
                        return null
                    }
                } else if (foreignSql) note(NoteKind.CHECK, t.id, "$what: Ausdrücke prüfen", "$what: check the expressions")
            }
            if (i.includeColumnIds.isNotEmpty() && !features.indexInclude) {
                note(NoteKind.REMOVED, t.id, "$what: INCLUDE entfernt", "$what: INCLUDE removed")
                r = r.copy(includeColumnIds = emptyList())
            }
            if (!i.where.isNullOrBlank()) {
                if (!features.partialIndexes) {
                    note(NoteKind.CHANGED, t.id, "$what: WHERE entfernt, der Index umfasst alle Zeilen", "$what: WHERE removed, the index covers all rows")
                    r = r.copy(where = null)
                } else if (foreignSql) note(NoteKind.CHECK, t.id, "$what: Bedingung „${i.where!!.trim()}“ prüfen", "$what: check the condition “${i.where!!.trim()}”")
            }
            if (i.unique && i.nullsNotDistinct && !features.nullsNotDistinct) {
                note(NoteKind.REMOVED, t.id, "$what: NULLS NOT DISTINCT entfernt", "$what: NULLS NOT DISTINCT removed")
                r = r.copy(nullsNotDistinct = false)
            }
            if (i.options.isNotBlank() && (foreignSql || !features.indexOptions)) {
                note(NoteKind.REMOVED, t.id, "$what: Optionen „${i.options.trim()}“ entfernt", "$what: options “${i.options.trim()}” removed")
                r = r.copy(options = "")
            }
            return r
        }

        fun relationships() = source.relationships.map { r ->
            val parent = source.table(r.parentTableId)?.name
            val child = source.table(r.childTableId)?.name
            val what = tr("Beziehung $child → $parent", "Relationship $child → $parent")
            fun action(a: ReferentialAction?, on: String, allowed: List<ReferentialAction>): ReferentialAction? {
                if (a == null || a in allowed) return a
                note(NoteKind.CHANGED, r.id, "$what: $on ${a.sql} entfernt (${to.name} kennt es nicht)", "$what: $on ${a.sql} removed (${to.name} does not have it)")
                return null
            }
            r.copy(onUpdate = action(r.onUpdate, "ON UPDATE", features.onUpdateActions), onDelete = action(r.onDelete, "ON DELETE", features.referentialActions))
        }

        // ---------------------------------------------------------------- names

        /** Names the target refuses or truncates are shortened; names that clash afterwards get `_2`, `_3` … */
        fun names(tables: List<Table>): List<Table> {
            val relations = mutableMapOf<String, MutableSet<String>>()
            fun namespace(t: Table) = if (features.schemas) t.schema?.ifBlank { null } ?: to.identifiers.defaultSchema.orEmpty() else ""
            val renamedTables = tables.map { t ->
                val name = fit(t.name, relations.getOrPut(namespace(t)) { mutableSetOf() })
                if (name != t.name) note(NoteKind.CHANGED, t.id, "${t.label()}: umbenannt in $name", "${t.label()}: renamed to $name")
                t.copy(name = name)
            }
            val indexNames = mutableMapOf<String, MutableSet<String>>()
            return renamedTables.map { t ->
                val taken = mutableSetOf<String>()
                val columns = t.columns.map { c ->
                    val name = fit(c.name, taken)
                    if (name != c.name) {
                        note(NoteKind.CHANGED, t.id, "Spalte ${t.name}.${c.name}: umbenannt in $name", "Column ${t.name}.${c.name}: renamed to $name")
                        val word = Regex("""(?i)(?<![\w$])${Regex.escape(c.name)}(?![\w$])""")
                        if (sqlTexts.any { word.containsMatchIn(it) }) note(NoteKind.CHECK, t.id, "Spalte ${t.name}.${c.name}: SQL-Text mit dem alten Namen prüfen",
                            "Column ${t.name}.${c.name}: check SQL text that uses the old name")
                    }
                    c.copy(name = name)
                }
                val space = when {
                    features.indexNamesPerTable -> mutableSetOf("primary")
                    features.indexNamesApartFromTables -> indexNames.getOrPut(namespace(t)) { mutableSetOf() }
                    else -> indexNames.getOrPut(namespace(t)) { relations[namespace(t)]!!.toMutableSet() }
                }
                val indexes = t.indexes.map { i ->
                    val name = fit(i.name, space)
                    if (name != i.name) note(NoteKind.CHANGED, t.id, "${t.label()}: Index ${i.name} umbenannt in $name", "${t.label()}: index ${i.name} renamed to $name")
                    i.copy(name = name)
                }
                t.copy(columns = columns, indexes = indexes)
            }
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
                    note(NoteKind.CHANGED, n.id, "${n.label}: umbenannt in $candidate", "${n.label}: renamed to $candidate")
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
            val inKeys = if (t.isView) emptySet() else ModelCheck.keyColumns(d, t, to.indexMethods.default, features.longTypeIndexes).map { it.id }.toSet()
            return t.copy(columns = t.columns.map { c ->
                // a boolean default written as a string ('FALSE') is the keyword everywhere; MySQL refuses the string
                val boolean = fromTypes.portable(c.type)?.takeIf { !it.array }?.kind == PortableKind.BOOLEAN
                val default = (c.default as? ColumnDefault.Literal)?.value?.trim()?.lowercase()?.takeIf { boolean }?.let {
                    when (it) {
                        "true", "t", "yes", "y", "on", "1" -> ColumnDefault.Expression("TRUE")
                        "false", "f", "no", "n", "off", "0" -> ColumnDefault.Expression("FALSE")
                        else -> null
                    }
                } ?: c.default
                val type = type(t, c, c.id in inKeys)
                // MySQL wants the column's fractional seconds in CURRENT_TIMESTAMP(6)
                val sized = (default as? ColumnDefault.Expression)?.takeIf { foreignSql }?.let { d ->
                    toTypes.standardExpression(d.sql)?.let { name -> toTypes.expression(name, type) }?.let { ColumnDefault.Expression(it) }
                } ?: default
                c.copy(type = type, default = sized)
            })
        }

        fun type(t: Table, c: Column, inKey: Boolean): String {
            val what = tr("Spalte ${t.name}.${c.name}", "Column ${t.name}.${c.name}")
            val raw = c.type.trim()
            if (raw.isEmpty() || raw == "?") return c.type
            // within a family (MySQL, MariaDB) a type the target knows stays as it is
            if (!foreignSql && toTypes.classify(raw) is TypeCheck.Known) return c.type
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
                if (!t.isView) note(NoteKind.CHECK, t.id, "$what: Typ $raw hat keine Entsprechung in ${to.name}, unverändert übernommen",
                    "$what: type $raw has no counterpart in ${to.name}, kept as it is")
                return c.type
            }
            val kind = if (portable.array && !to.types.arrays) PortableKind.ARRAY else portable.kind
            val choices = toTypes.choices(kind)
            val spelled = choices.indices.map { toTypes.fromPortable(portable, it)!! }
            // a column in a key takes a key type anyway where the target refuses a choice there: the rule does not apply to it
            val choiceApplies = !inKey || spelled.none { toTypes.notInKeys(it.type) }
            if (!t.isView && choiceApplies && spelled.map { it.type }.distinct().size > 1) {
                val options = choices.zip(spelled).map { (target, result) -> option(result, target.size) }
                ruleColumns.getOrPut(kind.id) { mutableListOf() } += RuleUse(sourceLabel(raw), options)
            }
            val result = spelled[choiceOf(kind.id, choices.size)]
            if (inKey && toTypes.notInKeys(result.type)) {
                val binary = portable.kind in setOf(PortableKind.BINARY, PortableKind.VARBINARY, PortableKind.BLOB)
                val keyKind = if (binary) PortableKind.VARBINARY else PortableKind.VARCHAR
                val keyType = toTypes.choices(keyKind).indices.mapNotNull { toTypes.fromPortable(PortableType(keyKind), it) }.firstOrNull { !toTypes.notInKeys(it.type) }
                if (keyType != null) {
                    note(NoteKind.CHANGED, t.id, "$what: ${keyType.type} statt ${result.type}, weil die Spalte in einem Schlüssel oder Index steht",
                        "$what: ${keyType.type} instead of ${result.type}, because the column is part of a key or index")
                    return keyType.type
                }
            }
            if (result.loss != null && !t.isView) losses.getOrPut(Triple(raw, result.type, result.loss!!)) { mutableListOf() } += t.id to "${t.name}.${c.name}"
            return result.type
        }

        fun option(result: TargetType?, size: String?): Option =
            Option(result?.type ?: "?", listOfNotNull(size?.let { tr("bis $it", "up to $it") }, result?.loss?.message).joinToString(", ").ifEmpty { null })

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
                val what = tr("Spalte ${t.name}.${c.name}", "Column ${t.name}.${c.name}")
                val allowed = kind != null && toTypes.identityAllowed(c.type) &&
                    (!features.keyGenerationOnPrimaryKeyOnly || (c.primaryKey && t.primaryKey.size == 1 && !t.withoutRowid)) &&
                    (!features.keyGenerationStartsKey || (!generated && ModelCheck.startsKey(t, c.id))) &&
                    (!features.singleKeyGeneration || c.id == single)
                if (!allowed) {
                    note(NoteKind.REMOVED, t.id, "$what: Schlüsselerzeugung entfernt (in ${to.name} hier nicht möglich)",
                        "$what: key generation removed (not possible here in ${to.name})")
                    return@map c.copy(identity = null)
                }
                generated = true
                if ((features.keyGenerationStartsKey || features.singleKeyGeneration) && c.default != null) {
                    note(NoteKind.REMOVED, t.id, "$what: Default entfernt (${ModelCheck.keyLabel(kind!!, to)} schließt ihn aus)",
                        "$what: default removed (${ModelCheck.keyLabel(kind, to)} excludes it)")
                    return@map c.copy(identity = kind, default = null)
                }
                c.copy(identity = kind)
            }
            return t.copy(columns = columns)
        }

        fun Table.label() = (if (isView) "View " else tr("Tabelle ", "Table ")) + name
    }

    /** Defaults every database reads the same way: numbers, strings, TRUE, FALSE, NULL. */
    private val PLAIN_DEFAULT = Regex("""(?i)[+-]?\d+(\.\d+)?|'([^']|'')*'|true|false|null""")

    private val RAW_UNIQUE = Regex(
        """(?is)(?:CONSTRAINT\s+("[^"]+"|`[^`]+`|[\w$]+)\s+)?UNIQUE\s*(NULLS\s+NOT\s+DISTINCT)?\s*\(([^()]+)\)\s*(DEFERRABLE(?:\s+INITIALLY\s+(DEFERRED|IMMEDIATE))?)?""",
    )

    /** A PostgreSQL cast of a string, e.g. `'{}'::jsonb`: the string alone. */
    private val CAST_LITERAL = Regex("""(?i)('(?:[^']|'')*')::[a-z_][a-z0-9_ ]*(\[])?""")
}
