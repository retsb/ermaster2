package org.ermaster2.dialect

import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Table
import org.ermaster2.model.tr

/**
 * Checks the input of a diagram against its database ([DialectConfig] of [Diagram.database]); with errors, saving and
 * exporting ask for confirmation.
 * [Severity.ERROR]: the generated SQL would fail (missing or malformed type, blank or duplicate name …).
 * [Severity.WARNING]: the SQL runs, but probably not as intended (unknown type, name that needs quotes,
 * elements that the export skips …).
 */
object ModelCheck {

    enum class Severity { ERROR, WARNING }

    /** Input field of a column that a finding refers to. */
    enum class Field { NAME, TYPE }

    /**
     * A finding. [elementId] is the table/view or relationship; [columnId] and [field] are set for findings in a column.
     */
    data class Issue(val severity: Severity, val elementId: String, val message: String, val columnId: String? = null, val field: Field? = null) {
        val isError: Boolean get() = severity == Severity.ERROR
    }

    fun check(d: Diagram): List<Issue> {
        val config = DialectConfig.of(d.database)
        val types = config.typeSystem
        val maxBytes = config.identifiers.maxBytes
        val maxChars = config.identifiers.maxChars
        fun keyLabel(kind: Identity) = keyLabel(kind, config)
        val defaultSchema = config.identifiers.defaultSchema.orEmpty()
        val issues = mutableListOf<Issue>()
        fun error(id: String, message: String, column: String? = null, field: Field? = null) { issues += Issue(Severity.ERROR, id, message, column, field) }
        fun warning(id: String, message: String, column: String? = null, field: Field? = null) { issues += Issue(Severity.WARNING, id, message, column, field) }

        /** Checks a name; [what] is e.g. "Tabelle customer" or "Spalte customer.id". */
        fun name(id: String, name: String, what: String, column: String? = null) {
            val field = column?.let { Field.NAME }
            fun error(id: String, message: String, column: String?) = error(id, message, column, field)
            fun warning(id: String, message: String, column: String?) = warning(id, message, column, field)
            when {
                name.isBlank() -> error(id, tr("$what: Name fehlt", "$what: name missing"), column)
                name != name.trim() -> error(id, tr("$what: Leerzeichen am Anfang oder Ende des Namens", "$what: space at the start or end of the name"), column)
                name.any { it.isISOControl() } -> error(id, tr("$what: Steuerzeichen im Namen", "$what: control character in the name"), column)
                maxChars != null && name.count { !it.isLowSurrogate() } > maxChars ->
                    error(id, tr("$what: Name länger als $maxChars Zeichen, ${config.name} lehnt ihn ab", "$what: name longer than $maxChars characters, ${config.name} refuses it"), column)
                maxBytes != null && name.encodeToByteArray().size > maxBytes ->
                    if (config.identifiers.maxBytesRefused) error(id, tr("$what: Name länger als $maxBytes Byte, ${config.name} lehnt ihn ab", "$what: name longer than $maxBytes bytes, ${config.name} refuses it"), column)
                    else warning(id, tr("$what: Name länger als $maxBytes Byte, ${config.name} kürzt ihn", "$what: name longer than $maxBytes bytes, ${config.name} truncates it"), column)
                config.naming.quote(name) != name ->
                    warning(id, tr("$what: Name muss in SQL in Anführungszeichen stehen (Großbuchstaben, Sonderzeichen oder reserviertes Wort)",
                        "$what: name needs quotes in SQL (upper case, special characters or reserved word)"), column)
            }
        }

        fun Table.label() = (if (isView) "View " else tr("Tabelle ", "Table ")) + name.ifBlank { "?" }
        val features = config.features
        /** Something the model holds but the database cannot do; the export leaves it out. */
        fun unsupported(id: String, what: String, feature: String, column: String? = null) =
            warning(id, tr("$what: $feature gibt es in ${config.name} nicht, wird beim Export ignoriert", "$what: ${config.name} has no $feature, ignored on export"), column)
        fun key(name: String) = if (config.identifiers.caseInsensitive) name.lowercase() else name
        fun Table.namespace() = if (features.schemas) schema?.ifBlank { null } ?: defaultSchema else ""

        // tables and views share the namespace of their schema; indexes too
        val relations = d.tables.groupBy { it.namespace() to key(it.name) }
        relations.values.filter { it.size > 1 && it.first().name.isNotBlank() }.forEach { same ->
            same.forEach { t -> error(t.id, tr("${t.label()}: Name kommt ${same.size}-mal vor", "${t.label()}: name occurs ${same.size} times")) }
        }
        val indexNames = d.tables.flatMap { t -> t.indexes.map { t.namespace() to key(it.name) } }
        val takenNames = if (features.indexNamesApartFromTables) indexNames else indexNames + relations.keys

        for (t in d.tables) {
            name(t.id, t.name, t.label())
            t.schema?.takeIf { it.isNotBlank() }?.let {
                if (features.schemas) name(t.id, it, tr("Schema von ${t.label()}", "Schema of ${t.label()}")) else unsupported(t.id, t.label(), tr("Schemas", "schemas"))
            }
            t.columns.groupBy { key(it.name) }.filter { it.value.size > 1 && it.key.isNotBlank() }.forEach { (_, same) ->
                same.forEach { c -> error(t.id, tr("Spalte ${t.name}.${c.name} kommt ${same.size}-mal vor", "Column ${t.name}.${c.name} occurs ${same.size} times"), c.id, Field.NAME) }
            }
            for (c in t.columns) {
                val what = tr("Spalte ${t.name}.${c.name.ifBlank { "?" }}", "Column ${t.name}.${c.name.ifBlank { "?" }}")
                name(t.id, c.name, what, c.id)
                if (t.isView) continue // view columns are documentation only, not part of the DDL
                // SQLite takes `[…]` as a quoted name: `bigint[]` passes there by chance, `varchar(32)[]` fails
                if (!config.types.arrays && types.isArray(c.type)) {
                    error(t.id, tr("$what: Array-Typen gibt es in ${config.name} nicht", "$what: ${config.name} has no array types"), c.id, Field.TYPE)
                }
                else when (types.classify(c.type)) {
                    TypeCheck.Missing -> error(t.id, tr("$what: Typ fehlt", "$what: type missing"), c.id, Field.TYPE)
                    TypeCheck.Invalid -> error(t.id, tr("$what: ungültiger Typ „${c.type}“", "$what: invalid type “${c.type}”"), c.id, Field.TYPE)
                    TypeCheck.Unknown -> when {
                        config.types.onlyBuiltIn -> error(t.id, tr("$what: unbekannter Typ „${c.type.trim()}“ (${config.name} hat keine eigenen Typen)",
                            "$what: unknown type “${c.type.trim()}” (${config.name} has no own types)"), c.id, Field.TYPE)
                        !config.types.freeNames -> warning(t.id, tr("$what: unbekannter Typ „${c.type.trim()}“ (eigener Typ oder Erweiterung?)",
                            "$what: unknown type “${c.type.trim()}” (own type or extension?)"), c.id, Field.TYPE)
                    }
                    is TypeCheck.Known -> when {
                        c.identity != null && c.identity in config.keyGeneration && !types.identityAllowed(c.type) ->
                            error(t.id, tr("$what: ${keyLabel(c.identity!!)} nur bei ${identityTypes(config, "oder")}", "$what: ${keyLabel(c.identity!!)} only with ${identityTypes(config, "or")}"), c.id, Field.TYPE)
                        types.missingLength(c.type) -> error(t.id, tr("$what: ${c.type.trim()} braucht eine Länge, z. B. ${c.type.trim()}(255)",
                            "$what: ${c.type.trim()} needs a length, e.g. ${c.type.trim()}(255)"), c.id, Field.TYPE)
                    }
                }
                c.identity?.let { kind ->
                    when {
                        kind !in config.keyGeneration -> unsupported(t.id, what, keyLabel(kind), c.id)
                        features.keyGenerationOnPrimaryKeyOnly && !(c.primaryKey && t.primaryKey.size == 1) -> error(t.id,
                            tr("$what: ${keyLabel(kind)} nur beim einzigen Primärschlüssel", "$what: ${keyLabel(kind)} only on the single primary key"), c.id)
                        features.withoutRowid && t.withoutRowid -> error(t.id,
                            tr("$what: ${keyLabel(kind)} nicht in WITHOUT-ROWID-Tabellen", "$what: ${keyLabel(kind)} not in WITHOUT ROWID tables"), c.id)
                        features.keyGenerationStartsKey && t.columns.count { it.identity in config.keyGeneration } > 1 -> error(t.id,
                            tr("$what: ${keyLabel(kind)} nur bei einer Spalte je Tabelle", "$what: ${keyLabel(kind)} only on one column per table"), c.id)
                        features.keyGenerationStartsKey && !startsKey(t, c.id) -> error(t.id,
                            tr("$what: ${keyLabel(kind)} nur bei der ersten Spalte des Primärschlüssels, eines Unique-Constraints oder eines Index",
                                "$what: ${keyLabel(kind)} only on the first column of the primary key, a unique constraint or an index"), c.id)
                        (features.keyGenerationStartsKey || features.singleKeyGeneration) && c.default != null -> error(t.id,
                            tr("$what: ${keyLabel(kind)} und Default schließen sich aus", "$what: ${keyLabel(kind)} and a default exclude each other"), c.id)
                        features.singleKeyGeneration && t.columns.count { it.identity in config.keyGeneration } > 1 -> error(t.id,
                            tr("$what: ${keyLabel(kind)} nur bei einer Spalte je Tabelle", "$what: ${keyLabel(kind)} only on one column per table"), c.id)
                    }
                }
                if (!c.collation.isNullOrBlank() && !features.collation) unsupported(t.id, what, "COLLATE", c.id)
                if (features.emptyStringIsNull && c.default == ColumnDefault.Literal("")) {
                    if (c.notNull) error(t.id, tr("$what: Default '' ist in ${config.name} NULL und verletzt NOT NULL", "$what: default '' is NULL in ${config.name} and violates NOT NULL"), c.id)
                    else warning(t.id, tr("$what: Default '' ist in ${config.name} NULL", "$what: default '' is NULL in ${config.name}"), c.id)
                }
                if (t.strict && features.strictTables && types.classify(c.type) != TypeCheck.Missing && !types.allowedInStrictTable(c.type)) {
                    error(t.id, tr("$what: in STRICT-Tabellen nur ${config.types.strictTypes.joinToString()}", "$what: STRICT tables allow only ${config.types.strictTypes.joinToString()}"), c.id, Field.TYPE)
                }
            }
            if (t.isView && t.view!!.materialized && !features.materializedViews) {
                warning(t.id, tr("${t.label()}: materialisierte Views gibt es in ${config.name} nicht, wird als normale View exportiert",
                    "${t.label()}: ${config.name} has no materialized views, exported as a normal view"))
            }
            if (!t.isView) {
                if (!t.primaryKeyName.isNullOrBlank() && !features.namedPrimaryKey) {
                    unsupported(t.id, t.label(), tr("einen Namen für den Primärschlüssel (${t.primaryKeyName})", "name for the primary key (${t.primaryKeyName})"))
                }
                keyColumns(d, t, config.indexMethods.default, features.longTypeIndexes).filter { types.notInKeys(it.type) }.forEach { c ->
                    val type = c.type.trim()
                    if (features.longTypeIndexes) error(t.id, tr("Spalte ${t.name}.${c.name}: Typ $type geht in ${config.name} nicht in Primär- und Fremdschlüssel (varchar verwenden)",
                        "Column ${t.name}.${c.name}: type $type cannot be part of primary and foreign keys in ${config.name} (use varchar)"), c.id, Field.TYPE)
                    else error(t.id, tr("Spalte ${t.name}.${c.name}: Typ $type geht in ${config.name} nicht in Schlüssel, Unique-Constraints, Indizes und Fremdschlüssel (varchar verwenden oder einen Index über einen Ausdruck)",
                        "Column ${t.name}.${c.name}: type $type cannot be part of keys, unique constraints, indexes and foreign keys in ${config.name} (use varchar or an index on an expression)"), c.id, Field.TYPE)
                }
                if (t.strict && !features.strictTables) unsupported(t.id, t.label(), "STRICT")
                if (t.withoutRowid && !features.withoutRowid) unsupported(t.id, t.label(), "WITHOUT ROWID")
                if (t.withoutRowid && features.withoutRowid && t.primaryKey.isEmpty()) {
                    error(t.id, tr("${t.label()}: WITHOUT ROWID braucht einen Primärschlüssel", "${t.label()}: WITHOUT ROWID needs a primary key"))
                }
            }
            if (t.isView) {
                if (t.view!!.sql.isBlank()) warning(t.id, tr("${t.label()}: keine Abfrage, wird beim Export übersprungen", "${t.label()}: no query, skipped on export"))
                continue
            }
            for (i in t.indexes) {
                val what = "Index ${i.name.ifBlank { "?" }} (${t.name})"
                name(t.id, i.name, what)
                if (features.indexNamesPerTable) {
                    val same = t.indexes.count { key(it.name) == key(i.name) } + t.uniqueConstraints.count { u -> u.name?.let { key(it) } == key(i.name) }
                    if (i.name.isNotBlank() && (same > 1 || key(i.name) == "primary")) {
                        error(t.id, tr("$what: Name schon vergeben (Indizes und Unique-Constraints einer Tabelle teilen sich die Namen)",
                            "$what: name already taken (indexes and unique constraints of a table share the names)"))
                    }
                } else if (i.name.isNotBlank() && takenNames.count { it == ((t.schema?.ifBlank { null } ?: defaultSchema) to i.name) } > 1) {
                    if (features.indexNamesApartFromTables) error(t.id, tr("$what: Name schon vergeben (die Indizes eines Schemas teilen sich die Namen)",
                        "$what: name already taken (the indexes of a schema share the names)"))
                    else error(t.id, tr("$what: Name schon vergeben (Indizes, Tabellen und Views teilen sich die Namen eines Schemas)",
                        "$what: name already taken (indexes, tables and views share the names of a schema)"))
                }
                val empty = i.columns.none { ic -> !ic.expression.isNullOrBlank() || ic.columnId?.let { t.column(it) } != null }
                if (empty) warning(t.id, tr("$what: keine Spalten, wird beim Export übersprungen", "$what: no columns, skipped on export"))
                val method = i.method?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != config.indexMethods.default }
                if (method != null && method !in config.indexMethods.all) unsupported(t.id, what, tr("die Methode $method", "the method $method"))
                if (i.columns.any { !it.operatorClass.isNullOrBlank() } && !features.operatorClasses) unsupported(t.id, what, tr("Operator-Klassen", "operator classes"))
                if (i.columns.any { !it.expression.isNullOrBlank() } && !features.expressionIndexes) unsupported(t.id, what, tr("Ausdrücke im Index", "expressions in an index"))
                if (i.includeColumnIds.isNotEmpty() && !features.indexInclude) unsupported(t.id, what, "INCLUDE")
                if (!i.where.isNullOrBlank() && !features.partialIndexes) unsupported(t.id, what, "WHERE")
                if (i.unique && i.nullsNotDistinct && !features.nullsNotDistinct) unsupported(t.id, what, "NULLS NOT DISTINCT")
                if (i.options.isNotBlank() && !features.indexOptions) unsupported(t.id, what, tr("Index-Optionen (WITH)", "index options (WITH)"))
                if (method == null || method in config.indexMethods.all) config.indexMethods.rulesOf(method)?.let { rules ->
                    methodRules(t, i, method ?: config.indexMethods.default.orEmpty(), rules, what, types, features.indexOptions).forEach { error(t.id, it) }
                }
            }
            if (!features.sameColumnIndexes) sameColumns(t).forEach { same ->
                error(t.id, tr("${same.label}: dieselben Spalten wie ${same.other}; ${config.name} lehnt das ab",
                    "${same.label}: same columns as ${same.other}; ${config.name} refuses that"))
            }
            t.uniqueConstraints.forEach { u ->
                val what = tr("Unique-Constraint ${u.name ?: ""} in ${t.name}", "Unique constraint ${u.name ?: ""} in ${t.name}").replace("  ", " ")
                if (u.nullsNotDistinct && !features.nullsNotDistinct) unsupported(t.id, what, "NULLS NOT DISTINCT")
                if (u.deferrable && !features.deferrableUnique) unsupported(t.id, what, "DEFERRABLE")
            }
            t.uniqueConstraints.filter { u -> u.columnIds.none { t.column(it) != null } }.forEach {
                warning(t.id, tr("Unique-Constraint in ${t.name} ohne Spalten, wird beim Export übersprungen", "Unique constraint in ${t.name} without columns, skipped on export"))
            }
            t.checkConstraints.filter { it.expression.isBlank() }.forEach {
                warning(t.id, tr("Check-Constraint in ${t.name} ohne Bedingung, wird beim Export übersprungen", "Check constraint in ${t.name} without condition, skipped on export"))
            }
        }

        constraintNames(d, config, ::error, ::warning)

        for (r in d.relationships) {
            val parent = d.table(r.parentTableId) ?: continue
            val child = d.table(r.childTableId) ?: continue
            val what = tr("Beziehung ${child.name} → ${parent.name}", "Relationship ${child.name} → ${parent.name}")
            if (r.columns.isEmpty()) {
                warning(r.id, tr("$what: keine Spalten, wird beim Export übersprungen", "$what: no columns, skipped on export"))
                continue
            }
            listOfNotNull(r.onDelete?.let { "ON DELETE ${it.sql}" to (it in features.referentialActions) }, r.onUpdate?.let { "ON UPDATE ${it.sql}" to (it in features.onUpdateActions) })
                .filter { !it.second }.forEach { unsupported(r.id, what, it.first) }
            if (features.checksExcludeForeignKeyActions) {
                // the foreign key changes these columns itself; MySQL and MariaDB refuse CHECK constraints on them
                val changing = listOfNotNull(
                    "ON UPDATE ${r.onUpdate?.sql}".takeIf { r.onUpdate == ReferentialAction.CASCADE || r.onUpdate == ReferentialAction.SET_NULL },
                    "ON DELETE ${r.onDelete?.sql}".takeIf { r.onDelete == ReferentialAction.SET_NULL },
                )
                val checks = child.checkConstraints.map { it.expression } + (child.rawConstraints + child.columns.map { it.rawConstraint }).filter { CHECK.containsMatchIn(it) }
                if (changing.isNotEmpty()) r.columns.mapNotNull { child.column(it.childColumnId) }.filter { c -> checks.any { mentions(it, c.name) } }.forEach { c ->
                    error(r.id, tr("$what: ${child.name}.${c.name} kommt in einem Check-Constraint vor; das erlaubt ${config.name} bei ${changing.joinToString(" und ")} nicht",
                        "$what: ${child.name}.${c.name} appears in a check constraint; ${config.name} does not allow that with ${changing.joinToString(" and ")}"))
                }
            }
            for (p in r.columns) {
                val c = child.column(p.childColumnId) ?: continue
                val pc = parent.column(p.parentColumnId) ?: continue
                if (!types.compatible(c.type, pc.type)) {
                    val de = "$what: ${child.name}.${c.name} (${c.type}) passt nicht zu ${parent.name}.${pc.name} (${pc.type})"
                    val en = "$what: ${child.name}.${c.name} (${c.type}) does not match ${parent.name}.${pc.name} (${pc.type})"
                    if (features.foreignKeyTypesMatch) error(r.id, tr("$de; ${config.name} lehnt den Fremdschlüssel ab", "$en; ${config.name} refuses the foreign key"))
                    else warning(r.id, tr(de, en))
                }
            }
        }
        return issues
    }

    private val CHECK = Regex("""(?i)\bCHECK\b""")

    /** Kinds of named elements that may have to differ in name. */
    enum class NameKind { TABLE, PRIMARY_KEY, UNIQUE, INDEX, CHECK, FOREIGN_KEY }

    /**
     * A named constraint or index: [table] is the table it belongs to (the child of a foreign key), [id] the element a
     * finding goes to, [elementId] the element that has the name (column for a column's unique, table for its primary key).
     */
    data class Named(val kind: NameKind, val name: String, val table: Table, val id: String, val label: String, val elementId: String)

    /** The tables and views, named constraints and indexes of [d]. */
    fun named(d: Diagram, config: DialectConfig): List<Named> = buildList {
        d.tables.filter { it.name.isNotBlank() }.forEach { add(Named(NameKind.TABLE, it.name, it, it.id, (if (it.isView) "View " else tr("Tabelle ", "Table ")) + it.name, it.id)) }
        for (t in d.tables.filter { !it.isView }) {
            if (config.features.namedPrimaryKey) t.primaryKeyName?.takeIf { it.isNotBlank() }?.let {
                add(Named(NameKind.PRIMARY_KEY, it, t, t.id, tr("Primärschlüssel $it (${t.name})", "Primary key $it (${t.name})"), t.id))
            }
            t.columns.forEach { c -> c.uniqueName?.takeIf { c.unique && it.isNotBlank() }?.let {
                add(Named(NameKind.UNIQUE, it, t, t.id, tr("Unique-Constraint $it (${t.name})", "Unique constraint $it (${t.name})"), c.id))
            } }
            t.uniqueConstraints.forEach { u -> u.name?.takeIf { it.isNotBlank() }?.let {
                add(Named(NameKind.UNIQUE, it, t, t.id, tr("Unique-Constraint $it (${t.name})", "Unique constraint $it (${t.name})"), u.id))
            } }
            t.indexes.filter { it.name.isNotBlank() }.forEach { add(Named(NameKind.INDEX, it.name, t, t.id, "Index ${it.name} (${t.name})", it.id)) }
            t.checkConstraints.forEach { k -> k.name?.takeIf { it.isNotBlank() }?.let {
                add(Named(NameKind.CHECK, it, t, t.id, tr("Check-Constraint $it (${t.name})", "Check constraint $it (${t.name})"), k.id))
            } }
        }
        for (r in d.relationships) {
            val child = d.table(r.childTableId) ?: continue
            r.name?.takeIf { it.isNotBlank() }?.let {
                add(Named(NameKind.FOREIGN_KEY, it, child, r.id, tr("Fremdschlüssel $it (${child.name})", "Foreign key $it (${child.name})"), r.id))
            }
        }
    }

    /**
     * Sets of names the database keeps apart ([DialectConfig.IdentifierRules]): a name must occur once in each set it
     * is in. Indexes are checked with the tables (per table or per schema).
     */
    fun nameSets(d: Diagram, config: DialectConfig): Map<Named, List<String>> = named(d, config).associateWith { nameKeys(it, config) }

    /** The sets [n] is in, as keys `<set>:<scope>:<name>`; two elements with a common key clash. */
    fun nameKeys(n: Named, config: DialectConfig): List<String> {
        val ids = config.identifiers
        val features = config.features
        val key = if (ids.caseInsensitive) n.name.lowercase() else n.name
        val namespace = if (features.schemas) n.table.schema?.ifBlank { null } ?: ids.defaultSchema.orEmpty() else ""
        val constraint = n.kind !in setOf(NameKind.TABLE, NameKind.INDEX)
        return buildList {
            if (n.kind == NameKind.FOREIGN_KEY && ids.foreignKeyNamesPerDatabase) add("fk:$namespace:$key")
            if (n.kind == NameKind.CHECK && ids.checkNamesPerDatabase) add("check:$namespace:$key")
            if (ids.constraintNamesPerTable && constraint) add("table:${n.table.id}:$key")
            if (ids.constraintNamesPerSchema && constraint) add("schema:$namespace:$key")
            if (ids.checkNamesApartFromConstraints) {
                if (n.kind == NameKind.CHECK || n.kind == NameKind.FOREIGN_KEY) add("checkfk:${n.table.id}:$key")
                if (n.kind == NameKind.CHECK || n.kind == NameKind.UNIQUE) add("checkunique:${n.table.id}:$key")
            }
            if (ids.keyNamesPerSchema && n.kind != NameKind.CHECK && n.kind != NameKind.FOREIGN_KEY) add("relation:$namespace:$key")
            if (ids.keyNamesAreIndexNames && n.kind in setOf(NameKind.PRIMARY_KEY, NameKind.UNIQUE, NameKind.INDEX)) add("keyindex:$namespace:$key")
            // the database names the index it creates for a foreign key after it
            if (features.foreignKeyIndexes && features.indexNamesPerTable && n.kind in setOf(NameKind.FOREIGN_KEY, NameKind.INDEX, NameKind.UNIQUE)) {
                add("index:${n.table.id}:$key")
            }
        }
    }

    /** Lengths of constraint names and the name sets of [nameSets]. */
    private fun constraintNames(d: Diagram, config: DialectConfig, error: (String, String, String?, Field?) -> Unit, warning: (String, String, String?, Field?) -> Unit) {
        val maxChars = config.identifiers.maxChars
        val maxBytes = config.identifiers.maxBytes
        val sets = nameSets(d, config)
        for (n in sets.keys.filter { it.kind != NameKind.INDEX && it.kind != NameKind.TABLE }) {
            when {
                maxChars != null && n.name.count { !it.isLowSurrogate() } > maxChars ->
                    error(n.id, tr("${n.label}: Name länger als $maxChars Zeichen, ${config.name} lehnt ihn ab", "${n.label}: name longer than $maxChars characters, ${config.name} refuses it"), null, null)
                maxBytes != null && n.name.encodeToByteArray().size > maxBytes ->
                    if (config.identifiers.maxBytesRefused) error(n.id, tr("${n.label}: Name länger als $maxBytes Byte, ${config.name} lehnt ihn ab", "${n.label}: name longer than $maxBytes bytes, ${config.name} refuses it"), null, null)
                    else warning(n.id, tr("${n.label}: Name länger als $maxBytes Byte, ${config.name} kürzt ihn", "${n.label}: name longer than $maxBytes bytes, ${config.name} truncates it"), null, null)
            }
        }
        val bySet = sets.entries.flatMap { (n, keys) -> keys.map { it to n } }.groupBy({ it.first }, { it.second })
        val reported = mutableSetOf<Triple<String, String, String>>()
        for ((set, members) in bySet) {
            if (members.size < 2) continue
            val kind = set.substringBefore(':')
            // tables, views and indexes among themselves are checked with the tables and indexes already
            val checkedElsewhere = if (kind == "index") setOf(NameKind.INDEX, NameKind.UNIQUE) else setOf(NameKind.INDEX, NameKind.TABLE)
            if (members.all { it.kind in checkedElsewhere }) continue
            for (n in members) {
                val others = members.filter { it !== n }.joinToString { it.label }
                val (de, en) = when (kind) {
                    "fk" -> "in ${config.name} gelten die Namen von Fremdschlüsseln in der ganzen Datenbank" to "in ${config.name} foreign key names apply to the whole database"
                    "check" -> "in ${config.name} gelten die Namen von Check-Constraints in der ganzen Datenbank" to "in ${config.name} check constraint names apply to the whole database"
                    "table" -> "in ${config.name} teilen sich die Constraints einer Tabelle die Namen" to "in ${config.name} the constraints of a table share their names"
                    "schema" -> "in ${config.name} teilen sich alle Constraints eines Schemas die Namen" to "in ${config.name} all constraints of a schema share their names"
                    "checkfk", "checkunique" -> "in ${config.name} unterscheidet sich der Name eines Check-Constraints von den anderen Constraints der Tabelle" to
                        "in ${config.name} a check constraint's name differs from the table's other constraints"
                    "relation" -> "in ${config.name} sind Primärschlüssel und Unique-Constraints Indizes und teilen sich die Namen eines Schemas mit Tabellen, Views und Indizes" to
                        "in ${config.name} primary keys and unique constraints are indexes and share the names of a schema with tables, views and indexes"
                    "keyindex" -> "in ${config.name} heißt der Index eines Primärschlüssels oder Unique-Constraints wie dieser und teilt sich die Namen eines Schemas mit den Indizes" to
                        "in ${config.name} the index of a primary key or unique constraint has its name and shares the names of a schema with the indexes"
                    else -> {
                        if (n.kind == NameKind.FOREIGN_KEY && reported.add(Triple(n.table.id, n.elementId, kind))) warning(n.id, tr("${n.label}: heißt wie $others; ${config.name} legt für einen Fremdschlüssel ohne passenden Index einen Index mit seinem Namen an",
                            "${n.label}: same name as $others; ${config.name} creates an index named after a foreign key that has no fitting index"), null, null)
                        continue
                    }
                }
                // tables and indexes clash with keys, but their own findings come from the table and index checks
                if (n.kind == NameKind.TABLE || n.kind == NameKind.INDEX) continue
                if (reported.add(Triple(n.table.id, n.elementId, de))) error(n.id, tr("${n.label}: Name schon vergeben ($others); $de", "${n.label}: name already taken ($others); $en"), null, null)
            }
        }
    }

    /** What [i] asks of its method [method] beyond [rules]: one message per problem. */
    private fun methodRules(t: Table, i: Index, method: String, rules: DialectConfig.MethodRules, what: String, types: TypeSystem, options: Boolean): List<String> = buildList {
        fun add(de: String, en: String) = add(tr("$what: $de", "$what: $en"))
        val elements = i.columns.filter { ic -> !ic.expression.isNullOrBlank() || ic.columnId?.let { t.column(it) } != null }
        if (i.unique && !rules.unique) add("Methode $method kann keine Unique-Indizes", "method $method cannot build unique indexes")
        if (elements.size > 1 && !rules.multiColumn) add("Methode $method kann nur ein Element indizieren", "method $method can index only one element")
        if (i.includeColumnIds.isNotEmpty() && !rules.include) add("Methode $method kann kein INCLUDE", "method $method cannot INCLUDE columns")
        if (elements.any { it.descending } && !rules.order) add("Methode $method kennt kein DESC", "method $method has no DESC")
        if (options) rules.options?.let { known ->
            for (option in i.options.split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
                val name = option.substringBefore('=').trim().lowercase()
                val value = option.substringAfter('=', "").trim().removeSurrounding("'")
                when {
                    '=' !in option || name.isEmpty() || value.isEmpty() ->
                        add("Option „$option“ nicht in der Form name = Wert", "option “$option” is not of the form name = value")
                    name !in known -> add("Methode $method kennt die Option $name nicht (${known.keys.joinToString()})",
                        "method $method has no option $name (${known.keys.joinToString()})")
                    else -> known[name]?.let { (min, max) ->
                        if (value.toLongOrNull()?.let { it in min..max } != true) add("Option $name: Wert von $min bis $max", "option $name: value from $min to $max")
                    }
                }
            }
        }
        val typeRules = rules.types ?: return@buildList
        val allClasses = typeRules.values.flatMap { it.operatorClasses }.toSet()
        for (ic in elements) {
            val opclass = ic.operatorClass?.trim()?.ifEmpty { null }
            val column = ic.columnId?.let { t.column(it) }
            if (column == null || !ic.expression.isNullOrBlank()) {
                // the type of an expression is unknown: only the operator class can be checked
                when {
                    opclass == null && allClasses.isNotEmpty() && typeRules.values.none { it.defaultOperatorClass != null } ->
                        add("Methode $method braucht eine Operator-Klasse (${allClasses.joinToString()})", "method $method needs an operator class (${allClasses.joinToString()})")
                    opclass != null && opclass.lowercase() !in allClasses ->
                        add("Operator-Klasse $opclass gibt es für $method nicht (${allClasses.joinToString()})", "method $method has no operator class $opclass (${allClasses.joinToString()})")
                }
                continue
            }
            val base = (types.classify(column.type) as? TypeCheck.Known)?.base
            val rule = base?.let { typeRules[it] }
            if (rule == null || types.isArray(column.type)) {
                add("Spalte ${column.name} (${column.type.trim()}): Methode $method indiziert nur ${typeRules.keys.joinToString()}",
                    "column ${column.name} (${column.type.trim()}): method $method indexes only ${typeRules.keys.joinToString()}")
                continue
            }
            val dimensions = types.dimensions(column.type)
            if (rule.needsDimensions && dimensions == null) add("Spalte ${column.name}: $base braucht für $method eine Dimension, z. B. $base(1536)",
                "column ${column.name}: $base needs a dimension for $method, e.g. $base(1536)")
            if (rule.maxDimensions != null && dimensions != null && dimensions > rule.maxDimensions) add(
                "Spalte ${column.name}: $method indiziert $base nur bis ${rule.maxDimensions} Dimensionen",
                "column ${column.name}: $method indexes $base only up to ${rule.maxDimensions} dimensions")
            when {
                opclass == null && rule.defaultOperatorClass == null && rule.operatorClasses.isNotEmpty() -> add("Spalte ${column.name}: Methode $method braucht eine Operator-Klasse (${rule.operatorClasses.joinToString()})",
                    "column ${column.name}: method $method needs an operator class (${rule.operatorClasses.joinToString()})")
                opclass != null && opclass.lowercase() !in rule.operatorClasses -> add("Spalte ${column.name}: Operator-Klasse $opclass passt nicht zu $base und $method (${rule.operatorClasses.joinToString()})",
                    "column ${column.name}: operator class $opclass does not fit $base and $method (${rule.operatorClasses.joinToString()})")
            }
        }
    }

    /** [sql] names the column [name] (plain or quoted, case ignored); words inside strings count too. */
    private fun mentions(sql: String, name: String): Boolean =
        Regex("""(?i)(?<![A-Za-z0-9_$])[`"\[]?${Regex.escape(name)}[`"\]]?(?![A-Za-z0-9_$])""").containsMatchIn(sql)

    /**
     * A unique constraint or index of a table whose columns (in order, with their direction) an element before it
     * already has: [kind] is [NameKind.UNIQUE] (a unique column, then [elementId] is the column, or a unique constraint)
     * or [NameKind.INDEX]; [label] names it, [other] the element with the same columns.
     */
    data class SameColumns(val kind: NameKind, val elementId: String, val label: String, val other: String)

    /**
     * Unique constraints and indexes of [t] with the columns of the primary key, a unique constraint or another index
     * (Oracle refuses them). Keys come first, then unique indexes, then the others, so that the weaker one of two is
     * reported. Expressions count with their text; bitmap and B-tree indexes are compared alike.
     */
    fun sameColumns(t: Table): List<SameColumns> {
        fun columns(ids: List<String>) = ids.mapNotNull { t.column(it)?.name?.let { n -> "c:$n:false" } }
        val seen = mutableListOf<Pair<List<String>, String>>()
        return buildList {
            fun visit(elements: List<String>, kind: NameKind, id: String, label: String) {
                if (elements.isEmpty()) return
                seen.firstOrNull { it.first == elements }?.let { add(SameColumns(kind, id, label, it.second)) } ?: seen.add(elements to label)
            }
            if (t.primaryKey.isNotEmpty()) seen += columns(t.primaryKey.map { it.id }) to tr("der Primärschlüssel", "the primary key")
            t.columns.filter { it.unique }.forEach {
                visit(columns(listOf(it.id)), NameKind.UNIQUE, it.id, tr("Unique-Constraint von ${t.name}.${it.name}", "Unique constraint of ${t.name}.${it.name}"))
            }
            t.uniqueConstraints.forEach { u ->
                visit(columns(u.columnIds), NameKind.UNIQUE, u.id, tr("Unique-Constraint ${u.name.orEmpty()} (${t.name})", "Unique constraint ${u.name.orEmpty()} (${t.name})").replace("  ", " "))
            }
            for (i in t.indexes.sortedByDescending { it.unique }) {
                val elements = i.columns.mapNotNull { ic ->
                    if (!ic.expression.isNullOrBlank()) "e:${ic.expression!!.trim().lowercase()}:${ic.descending}"
                    else ic.columnId?.let { t.column(it) }?.let { "c:${it.name}:${ic.descending}" }
                }
                visit(elements, NameKind.INDEX, i.id, "Index ${i.name} (${t.name})")
            }
        }
    }

    /** Name of a kind of generated key in messages: "Identity" or the database's word for AUTOINCREMENT. */
    fun keyLabel(kind: Identity, config: DialectConfig): String = if (kind == Identity.AUTOINCREMENT) config.autoIncrementKeyword else "Identity"

    /** The column is the first one of the primary key (in table order), a unique constraint or an index of [t]. */
    fun startsKey(t: Table, columnId: String): Boolean =
        t.primaryKey.firstOrNull()?.id == columnId ||
            t.columns.any { it.id == columnId && it.unique } ||
            t.uniqueConstraints.any { it.columnIds.firstOrNull() == columnId } ||
            t.indexes.any { it.columns.firstOrNull()?.columnId == columnId }

    /**
     * Columns of [t] in a key: primary key, unique columns and constraints, plain indexes (not full-text or spatial ones,
     * not expressions) and both sides of foreign keys; with [primaryAndForeignOnly] the primary key and foreign keys only.
     */
    fun keyColumns(d: Diagram, t: Table, plainMethod: String?, primaryAndForeignOnly: Boolean = false): List<Column> {
        val ids = buildSet {
            t.columns.filter { it.primaryKey || (it.unique && !primaryAndForeignOnly) }.forEach { add(it.id) }
            if (!primaryAndForeignOnly) {
                t.uniqueConstraints.forEach { addAll(it.columnIds) }
                t.indexes.filter { it.method.isNullOrBlank() || it.method.equals(plainMethod, ignoreCase = true) }.forEach { i -> i.columns.mapNotNullTo(this) { it.columnId } }
            }
            d.relationships.forEach { r ->
                if (r.childTableId == t.id) r.columns.forEach { add(it.childColumnId) }
                if (r.parentTableId == t.id) r.columns.forEach { add(it.parentColumnId) }
            }
        }
        return t.columns.filter { it.id in ids }
    }

    /** Base types that allow identity, e.g. "smallint, integer oder bigint" with [and] = "oder". */
    fun identityTypes(config: DialectConfig, and: String): String {
        val all = config.types.identityTypes
        return if (all.size < 2) all.joinToString() else all.dropLast(1).joinToString(", ") + " $and " + all.last()
    }
}
