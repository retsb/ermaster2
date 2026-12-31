package org.ermaster2.dialect

import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.Table
import org.ermaster2.model.Txt

/**
 * Checks the input of a diagram against its database ([DialectConfig] of [Diagram.database]); with errors, saving and
 * exporting ask for confirmation.
 * [Severity.ERROR]: the generated SQL would fail (missing or malformed type, blank or duplicate name …).
 * [Severity.WARNING]: the SQL runs, but probably not as intended (unknown type, name that needs quotes,
 * elements that the export skips …).
 */
object ModelCheck {

    enum class Severity { ERROR, WARNING }

    /** Input field of a column or of the element itself that a finding refers to. */
    enum class Field { NAME, TYPE }

    /**
     * A finding. [elementId] is the table/view or relationship; [columnId] is set for findings in a column,
     * [field] when they are about its name or type, or without a column about the name of the table or view.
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
        val issues = mutableListOf<Issue>()
        fun error(id: String, message: String, column: String? = null, field: Field? = null) { issues += Issue(Severity.ERROR, id, message, column, field) }
        fun warning(id: String, message: String, column: String? = null, field: Field? = null) { issues += Issue(Severity.WARNING, id, message, column, field) }

        /** Checks a name; [what] is e.g. "Tabelle customer" or "Spalte customer.id". */
        fun name(id: String, name: String, what: String, column: String? = null, field: Field? = column?.let { Field.NAME }) {
            fun error(id: String, message: String, column: String?) = error(id, message, column, field)
            fun warning(id: String, message: String, column: String?) = warning(id, message, column, field)
            when {
                name.isBlank() -> error(id, Txt.modelCheck.nameMissing(what = what), column)
                name != name.trim() -> error(id, Txt.modelCheck.spaceStartEndName(what = what), column)
                name.any { it.isISOControl() } -> error(id, Txt.modelCheck.controlCharacterName(what = what), column)
                maxChars != null && name.count { !it.isLowSurrogate() } > maxChars ->
                    error(id, Txt.modelCheck.nameLongerThanCharactersRefuses(what = what, maxChars = maxChars, database = config.name), column)
                maxBytes != null && name.encodeToByteArray().size > maxBytes ->
                    if (config.identifiers.maxBytesRefused) error(id, Txt.modelCheck.nameLongerThanBytesRefuses(what = what, maxBytes = maxBytes, database = config.name), column)
                    else warning(id, Txt.modelCheck.nameLongerThanBytesTruncates(what = what, maxBytes = maxBytes, database = config.name), column)
                config.naming.quote(name) != name ->
                    warning(id, Txt.modelCheck.nameNeedsQuotesSqlUpper(what = what), column)
            }
        }

        fun Table.label() = name.ifBlank { "?" }.let { if (isView) Txt.common.viewNamed(name = it) else Txt.common.tableNamed(name = it) }
        val features = config.features

        /** Something the model holds but the database cannot do; the export leaves it out. */
        fun unsupported(id: String, what: String, feature: String, column: String? = null) =
            warning(id, Txt.modelCheck.hasNoIgnoredExport(what = what, feature = feature, database = config.name), column)
        fun key(name: String) = if (config.identifiers.caseInsensitive) name.lowercase() else name

        // "" without a default schema: the connection's current schema, which nobody knows here
        fun Table.namespace() = if (features.schemas) d.schemaOf(this)?.let(::key).orEmpty() else ""
        if (features.schemas) d.defaultSchema?.takeIf { it.isNotBlank() }?.let { name("", it, Txt.modelCheck.defaultSchema) }

        // tables and views share the namespace of their schema; indexes too
        val relations = d.tables.groupBy { it.namespace() to key(it.name) }
        relations.values.filter { it.size > 1 && it.first().name.isNotBlank() }.forEach { same ->
            same.forEach { t -> error(t.id, Txt.modelCheck.nameOccursTimes(label = t.label(), sameCount = same.size), field = Field.NAME) }
        }
        // the current schema may be the usual one: `customer` and `public.customer` are then the same table
        config.identifiers.defaultSchema?.let { usual ->
            relations.filterKeys { it.first.isEmpty() && it.second.isNotBlank() }.forEach { (k, same) ->
                if ((key(usual) to k.second) in relations) same.forEach { t ->
                    warning(t.id, Txt.modelCheck.maybeSameAsQualified(label = t.label(), qualified = "$usual.${t.name}"))
                }
            }
        }
        val indexNames = d.tables.flatMap { t -> t.indexes.map { t.namespace() to key(it.name) } }
        val takenNames = if (features.indexNamesApartFromTables) indexNames else indexNames + relations.keys
        val ownTypes = OwnSql.createdTypes(d)
        d.sqlBlocks.filter { it.sql.isBlank() }.forEach { warning(it.id, Txt.modelCheck.ownSqlEmptySkipped(name = it.name)) }
        OwnSqlSyntax.check(d).forEach { (b, message) -> warning(b.id, message) }
        OwnSqlReferences.check(d).forEach { (b, finding) ->
            val table = finding.table
            warning(
                b.id,
                when {
                    table == null -> Txt.modelCheck.ownSqlTableMissing(name = b.name, table = finding.name)
                    table.isView -> Txt.modelCheck.ownSqlViewLater(name = b.name, view = finding.name)
                    else -> Txt.modelCheck.ownSqlTableLater(name = b.name, table = finding.name)
                },
            )
        }
        val takenCount = takenNames.groupingBy { it }.eachCount()

        for (t in d.tables) {
            name(t.id, t.name, t.label(), field = Field.NAME)
            t.schema?.takeIf { it.isNotBlank() }?.let {
                if (features.schemas) name(t.id, it, Txt.modelCheck.schema(label = t.label())) else unsupported(t.id, t.label(), Txt.modelCheck.schemas)
            }
            t.columns.groupBy { key(it.name) }.filter { it.value.size > 1 && it.key.isNotBlank() }.forEach { (_, same) ->
                same.forEach { c -> error(t.id, Txt.modelCheck.columnOccursTimes(table = t.name, column = c.name, sameCount = same.size), c.id, Field.NAME) }
            }
            for (c in t.columns) {
                val what = Txt.modelCheck.column(table = t.name, column = c.name.ifBlank { "?" })
                name(t.id, c.name, what, c.id)
                if (t.isView) continue // view columns are documentation only, not part of the DDL
                // SQLite takes `[…]` as a quoted name: `bigint[]` passes there by chance, `varchar(32)[]` fails
                if (!config.types.arrays && types.isArray(c.type)) {
                    error(t.id, Txt.modelCheck.hasNoArrayTypes(what = what, database = config.name), c.id, Field.TYPE)
                } else when (types.classify(c.type)) {
                    TypeCheck.Missing -> if (!config.isComputed(c)) error(t.id, Txt.modelCheck.typeMissing(what = what), c.id, Field.TYPE)
                    TypeCheck.Invalid -> error(t.id, Txt.modelCheck.invalidType(what = what, type = c.type), c.id, Field.TYPE)
                    TypeCheck.Unknown -> when {
                        OwnSql.simpleName(c.type) in ownTypes -> Unit
                        config.types.onlyBuiltIn && config.types.createTypes -> error(t.id, Txt.modelCheck.unknownTypeCreateOwn(what = what, type = c.type.trim()), c.id, Field.TYPE)
                        config.types.onlyBuiltIn -> error(t.id, Txt.modelCheck.unknownTypeHasNoOwn(what = what, type = c.type.trim(), database = config.name), c.id, Field.TYPE)
                        !config.types.freeNames -> warning(t.id, Txt.modelCheck.unknownTypeOwnTypeExtension(what = what, type = c.type.trim()), c.id, Field.TYPE)
                    }
                    is TypeCheck.Known -> when {
                        c.identity != null && c.identity in config.keyGeneration && !types.identityAllowed(c.type) ->
                            error(t.id, Txt.modelCheck.identityOnlyWith(what = what, key = keyLabel(c.identity!!), types = identityTypes(config, Txt.common.or)), c.id, Field.TYPE)
                        types.missingLength(c.type) -> error(t.id, Txt.modelCheck.needsLengthEG255(what = what, type = c.type.trim()), c.id, Field.TYPE)
                        else -> types.minimumVersion(c.type)?.let { version ->
                            warning(t.id, Txt.modelCheck.typeNeedsVersion(what = what, type = c.type.trim(), database = config.name, version = version), c.id, Field.TYPE)
                        }
                    }
                }
                // a database without TRUE and FALSE (SQL Server) writes booleans as values
                config.types.portable?.booleans?.takeIf { it.size == 2 }?.let { (yes, no) ->
                    val sql = (c.default as? ColumnDefault.Expression)?.sql?.trim()?.uppercase()
                    if (sql == "TRUE" || sql == "FALSE") error(t.id, Txt.modelCheck.useInsteadOf(what = what, database = config.name, keyword = sql, replacement = if (sql == "TRUE") yes else no), c.id)
                }
                c.identity?.let { kind ->
                    when {
                        kind !in config.keyGeneration -> unsupported(t.id, what, keyLabel(kind), c.id)
                        features.keyGenerationOnPrimaryKeyOnly && !(c.primaryKey && t.primaryKey.size == 1) -> error(t.id,
                            Txt.modelCheck.onlySinglePrimaryKey(what = what, key = keyLabel(kind)), c.id)
                        features.withoutRowid && t.withoutRowid -> error(t.id,
                            Txt.modelCheck.notWithoutRowidTables(what = what, key = keyLabel(kind)), c.id)
                        features.keyGenerationStartsKey && t.columns.count { it.identity in config.keyGeneration } > 1 -> error(t.id,
                            Txt.modelCheck.onlyOneColumnPerTable(what = what, key = keyLabel(kind)), c.id)
                        features.keyGenerationStartsKey && !startsKey(t, c.id) -> error(t.id,
                            Txt.modelCheck.onlyFirstColumnPrimaryKey(what = what, key = keyLabel(kind)), c.id)
                        (features.keyGenerationStartsKey || features.singleKeyGeneration) && c.default != null -> error(t.id,
                            Txt.modelCheck.defaultExcludeEachOther(what = what, key = keyLabel(kind)), c.id)
                        features.singleKeyGeneration && t.columns.count { it.identity in config.keyGeneration } > 1 -> error(t.id,
                            Txt.modelCheck.onlyOneColumnPerTable(what = what, key = keyLabel(kind)), c.id)
                    }
                }
                if (!c.collation.isNullOrBlank() && !features.collation) unsupported(t.id, what, "COLLATE", c.id)
                if (features.emptyStringIsNull && c.default == ColumnDefault.Literal("")) {
                    if (c.notNull) error(t.id, Txt.modelCheck.defaultNullViolatesNotNull(what = what, database = config.name), c.id)
                    else warning(t.id, Txt.modelCheck.defaultNull(what = what, database = config.name), c.id)
                }
                if (t.strict && features.strictTables && types.classify(c.type) != TypeCheck.Missing && !types.allowedInStrictTable(c.type)) {
                    error(t.id, Txt.modelCheck.strictTablesAllowOnly(what = what, list = config.types.strictTypes.joinToString()), c.id, Field.TYPE)
                }
            }
            if (t.isView && t.view!!.materialized && !features.materializedViews) {
                warning(t.id, Txt.modelCheck.hasNoMaterializedViewsExported(label = t.label(), database = config.name))
            }
            if (t.view?.securityInvoker == true) {
                if (!features.securityInvokerViews) unsupported(t.id, t.label(), "security_invoker")
                else if (t.view!!.materialized) warning(t.id, Txt.modelCheck.securityInvokerMaterialized(label = t.label()))
            }
            if (!t.isView) {
                if (!t.primaryKeyName.isNullOrBlank() && !features.namedPrimaryKey) {
                    unsupported(t.id, t.label(), Txt.modelCheck.namePrimaryKey(primaryKeyName = t.primaryKeyName))
                }
                keyColumns(d, t, config, features.longTypeIndexes).filter { types.notInKeys(it.type) }.forEach { c ->
                    val type = c.type.trim()
                    if (features.longTypeIndexes) error(t.id, Txt.modelCheck.columnTypeCannotPartPrimary(table = t.name, column = c.name, type = type, database = config.name), c.id, Field.TYPE)
                    else if (!features.expressionIndexes) error(t.id, Txt.modelCheck.columnTypeCannotPartKeysUseLength(table = t.name, column = c.name, type = type, database = config.name), c.id, Field.TYPE)
                    else error(t.id, Txt.modelCheck.columnTypeCannotPartKeys(table = t.name, column = c.name, type = type, database = config.name), c.id, Field.TYPE)
                }
                uniqueKeyColumns(d, t).forEach { c ->
                    val instead = types.inUniqueKey(c.type) ?: return@forEach
                    error(t.id, Txt.modelCheck.columnTypeCannotPartUniqueKeys(table = t.name, column = c.name, type = c.type.trim(), database = config.name, instead = instead), c.id, Field.TYPE)
                }
                if (t.strict && !features.strictTables) unsupported(t.id, t.label(), "STRICT")
                if (t.withoutRowid && !features.withoutRowid) unsupported(t.id, t.label(), "WITHOUT ROWID")
                if (t.withoutRowid && features.withoutRowid && t.primaryKey.isEmpty()) {
                    error(t.id, Txt.modelCheck.withoutRowidNeedsPrimaryKey(label = t.label()))
                }
            }
            if (t.isView) {
                if (t.view!!.sql.isBlank()) warning(t.id, Txt.modelCheck.noQuerySkippedExport(label = t.label()))
                continue
            }
            for (i in t.indexes) {
                val what = Txt.common.indexOfTable(name = i.name.ifBlank { "?" }, table = t.name)
                name(t.id, i.name, what)
                if (features.indexNamesPerTable) {
                    val same = t.indexes.count { key(it.name) == key(i.name) } + t.uniqueConstraints.count { u -> u.name?.let { key(it) } == key(i.name) }
                    if (i.name.isNotBlank() && (same > 1 || (!features.namedPrimaryKey && key(i.name) == "primary"))) {
                        error(t.id, Txt.modelCheck.nameAlreadyTakenIndexesUnique(what = what))
                    }
                } else if (i.name.isNotBlank() && (takenCount[t.namespace() to key(i.name)] ?: 0) > 1) {
                    if (features.indexNamesApartFromTables) error(t.id, Txt.modelCheck.nameAlreadyTakenIndexesSchema(what = what))
                    else error(t.id, Txt.modelCheck.nameAlreadyTakenIndexesTables(what = what))
                }
                val empty = i.columns.none { ic -> !ic.expression.isNullOrBlank() || ic.columnId?.let { t.column(it) } != null }
                if (empty) warning(t.id, Txt.modelCheck.noColumnsSkippedExport(what = what))
                val method = i.method?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != config.indexMethods.default }
                if (method != null && method !in config.indexMethods.all) unsupported(t.id, what, Txt.modelCheck.method(method = method))
                if (i.columns.any { !it.operatorClass.isNullOrBlank() } && !features.operatorClasses) unsupported(t.id, what, Txt.modelCheck.operatorClasses)
                if (i.columns.any { !it.expression.isNullOrBlank() } && !features.expressionIndexes) unsupported(t.id, what, Txt.modelCheck.expressionsIndex)
                if (i.includeColumnIds.isNotEmpty() && !features.indexInclude) unsupported(t.id, what, "INCLUDE")
                if (!i.where.isNullOrBlank() && !features.partialIndexes) unsupported(t.id, what, "WHERE")
                if (i.unique && i.nullsNotDistinct && !features.nullsNotDistinct) unsupported(t.id, what, "NULLS NOT DISTINCT")
                if (i.options.isNotBlank() && !features.indexOptions) unsupported(t.id, what, Txt.modelCheck.indexOptions)
                if (method == null || method in config.indexMethods.all) config.indexMethods.rulesOf(method)?.let { rules ->
                    methodRules(t, i, method ?: config.indexMethods.default.orEmpty(), rules, what, types, features.indexOptions).forEach { error(t.id, it) }
                }
            }
            config.indexMethods.rules.forEach { (method, rules) ->
                val max = rules.perTable ?: return@forEach
                val same = t.indexes.filter { (it.method?.trim()?.lowercase()?.ifEmpty { null } ?: config.indexMethods.default) == method }
                if (same.size > max) same.forEach { i ->
                    error(t.id, Txt.modelCheck.subjectProblem(what = Txt.common.indexOfTable(name = i.name.ifBlank { "?" }, table = t.name), text = Txt.modelCheck.methodAtMostPerTable(method = method, count = max)))
                }
            }
            if (features.uniqueNullsEqual) uniqueOverNulls(t).forEach { (label, column) -> warning(t.id, Txt.modelCheck.uniqueAdmitsOneNull(what = label, database = config.name), column) }
            if (!features.sameColumnIndexes) sameColumns(t).forEach { same ->
                error(t.id, Txt.modelCheck.sameColumnsRefuses(label = same.label, other = same.other, database = config.name))
            }
            t.uniqueConstraints.forEach { u ->
                val what = Txt.modelCheck.uniqueConstraint(name = u.name ?: "", table = t.name).replace("  ", " ")
                if (u.nullsNotDistinct && !features.nullsNotDistinct) unsupported(t.id, what, "NULLS NOT DISTINCT")
                if (u.deferrable && !features.deferrableUnique) unsupported(t.id, what, "DEFERRABLE")
            }
            t.uniqueConstraints.filter { u -> u.columnIds.none { t.column(it) != null } }.forEach {
                warning(t.id, Txt.modelCheck.uniqueConstraintWithoutColumnsSkipped(table = t.name))
            }
            t.checkConstraints.filter { it.expression.isBlank() }.forEach {
                warning(t.id, Txt.modelCheck.checkConstraintWithoutConditionSkipped(table = t.name))
            }
            val security = t.rowSecurity
            if (security != RowSecurity() && !features.rowSecurity) unsupported(t.id, t.label(), Txt.common.rowSecurity)
            else {
                val policyNames = security.policies.groupingBy { key(it.name) }.eachCount()
                security.policies.forEach { p ->
                    val what = Txt.common.policyOfTable(name = p.name.ifBlank { "?" }, table = t.name)
                    name(t.id, p.name, what)
                    if (p.name.isNotBlank() && policyNames.getValue(key(p.name)) > 1) error(t.id, Txt.modelCheck.nameOccursTimes(label = what, sameCount = policyNames.getValue(key(p.name))))
                    if (p.using.isNotBlank() && !p.command.using) error(t.id, Txt.modelCheck.policyConditionRefused(what = what, condition = "USING", command = p.command.name))
                    if (p.check.isNotBlank() && !p.command.check) error(t.id, Txt.modelCheck.policyConditionRefused(what = what, condition = "WITH CHECK", command = p.command.name))
                    if (p.using.isBlank() && p.check.isBlank()) warning(t.id, Txt.modelCheck.policyWithoutCondition(what = what))
                }
                if (!security.enabled && security != RowSecurity()) warning(t.id, Txt.modelCheck.rowSecurityNotEnabled(table = t.name))
                if (security.enabled && security.policies.none { !it.restrictive && (it.using.isNotBlank() || it.check.isNotBlank()) }) {
                    warning(t.id, Txt.modelCheck.rowSecurityWithoutPolicy(table = t.name))
                }
            }
        }

        constraintNames(d, config, ::error, ::warning)

        for (r in d.relationships) {
            val parent = d.table(r.parentTableId) ?: continue
            val child = d.table(r.childTableId) ?: continue
            val what = Txt.modelCheck.relationship(childName = child.name, parentName = parent.name)
            if (r.columns.isEmpty()) {
                warning(r.id, Txt.modelCheck.noColumnsSkippedExport(what = what))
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
                    error(r.id, Txt.modelCheck.columnInCheckConstraint(what = what, table = child.name, column = c.name, database = config.name, actions = changing.joinToString(" ${Txt.common.and} ")))
                }
            }
            for (p in r.columns) {
                val c = child.column(p.childColumnId) ?: continue
                val pc = parent.column(p.parentColumnId) ?: continue
                // the type of a computed column is known to the database only
                if (listOf(c, pc).any { it.type.isBlank() && config.isComputed(it) }) continue
                if (features.foreignKeyTypesIdentical) {
                    val problem = when {
                        !types.identical(c.type, pc.type) -> Txt.modelCheck.typeMismatch(what = what, table = child.name, column = c.name, type = c.type, parentTable = parent.name, parentColumn = pc.name, parentType = pc.type)
                        !c.collation.isNullOrBlank() || !pc.collation.isNullOrBlank() -> Txt.modelCheck.collationMismatch(what = what, table = child.name, column = c.name, parentTable = parent.name, parentColumn = pc.name)
                            .takeIf { !c.collation.orEmpty().trim().equals(pc.collation.orEmpty().trim(), ignoreCase = true) }
                        else -> null
                    }
                    problem?.let { error(r.id, Txt.modelCheck.refusesForeignKey(problem = it, database = config.name)) }
                    continue
                }
                if (!types.compatible(c.type, pc.type)) {
                    val mismatch = Txt.modelCheck.typeMismatch(what = what, table = child.name, column = c.name, type = c.type, parentTable = parent.name, parentColumn = pc.name, parentType = pc.type)
                    if (features.foreignKeyTypesMatch) error(r.id, Txt.modelCheck.refusesForeignKey(problem = mismatch, database = config.name))
                    else warning(r.id, mismatch)
                }
            }
        }
        if (features.setDefaultNeedsDefault) setDefaultsWithoutDefault(d).forEach { (r, update, column) ->
            val what = Txt.modelCheck.relationship(childName = d.table(r.childTableId)!!.name, parentName = d.table(r.parentTableId)!!.name)
            error(r.id, Txt.modelCheck.setDefaultNeedsDefault(what = what, event = if (update) "UPDATE" else "DELETE", column = column.name, database = config.name))
        }
        if (features.parentInChildSchema) for (r in d.relationships) {
            val parent = d.table(r.parentTableId) ?: continue
            val child = d.table(r.childTableId) ?: continue
            val usual = config.identifiers.defaultSchema ?: continue
            if (r.columns.isEmpty() || !d.schemaOf(parent).isNullOrBlank() || d.schemaOf(child).isNullOrBlank()) continue
            warning(r.id, Txt.modelCheck.parentWithoutSchema(what = Txt.modelCheck.relationship(childName = child.name, parentName = parent.name), parent = parent.name, schema = usual, database = config.name))
        }
        if (features.singleCascadePaths) cascadeConflicts(d).forEach { (r, update) ->
            val parent = d.table(r.parentTableId)!!
            val child = d.table(r.childTableId)!!
            val what = Txt.modelCheck.relationship(childName = child.name, parentName = parent.name)
            val event = if (update) "UPDATE" else "DELETE"
            val action = (if (update) r.onUpdate else r.onDelete)!!.sql
            if (r.parentTableId == r.childTableId) error(r.id, Txt.modelCheck.cascadeOwnTable(what = what, event = event, action = action, database = config.name))
            else error(r.id, Txt.modelCheck.cascadeCycleOrSecondPath(what = what, event = event, action = action, database = config.name))
        }
        return issues
    }

    /**
     * Foreign keys with ON UPDATE (`true`) or ON DELETE (`false`) SET DEFAULT and the first NOT NULL column of theirs
     * without a default: [DialectConfig.Features.setDefaultNeedsDefault] (SQL Server) refuses them.
     */
    fun setDefaultsWithoutDefault(d: Diagram): List<Triple<Relationship, Boolean, Column>> = d.relationships.flatMap { r ->
        val child = d.table(r.childTableId) ?: return@flatMap emptyList()
        val missing = r.columns.mapNotNull { child.column(it.childColumnId) }.firstOrNull { (it.notNull || it.primaryKey) && it.default == null }
            ?: return@flatMap emptyList()
        listOfNotNull(Triple(r, true, missing).takeIf { r.onUpdate == ReferentialAction.SET_DEFAULT }, Triple(r, false, missing).takeIf { r.onDelete == ReferentialAction.SET_DEFAULT })
    }

    /** Actions that change the child row; [DialectConfig.Features.singleCascadePaths] limits them. */
    private val CHANGING = setOf(ReferentialAction.CASCADE, ReferentialAction.SET_NULL, ReferentialAction.SET_DEFAULT)

    /**
     * Foreign keys the database refuses with [DialectConfig.Features.singleCascadePaths] (SQL Server), with `true` for
     * their ON UPDATE action and `false` for ON DELETE. The keys are added in the order of the export (child table,
     * then name); one whose changing action references its own table, closes a cycle or opens a second path between
     * two tables of the keys added before is refused, as the database refuses it when it is created.
     */
    fun cascadeConflicts(d: Diagram): List<Pair<Relationship, Boolean>> {
        val tables = d.tables.filter { !it.isView }.associateBy { it.id }
        val ordered = d.relationships.filter { it.parentTableId in tables && it.childTableId in tables && it.columns.isNotEmpty() }
            .sortedWith(compareBy({ tables.getValue(it.childTableId).let { t -> d.schemaOf(t).orEmpty() + "." + t.name } }, { it.name.orEmpty() }))
        val position = d.relationships.withIndex().associate { (i, r) -> r.id to i }
        return listOf(false, true).flatMap { update ->
            val children = mutableMapOf<String, MutableSet<String>>()
            val parents = mutableMapOf<String, MutableSet<String>>()
            fun reach(from: Set<String>, edges: Map<String, Set<String>>): Set<String> {
                val seen = from.toMutableSet()
                val todo = ArrayDeque(from)
                while (todo.isNotEmpty()) edges[todo.removeFirst()]?.forEach { if (seen.add(it)) todo.add(it) }
                return seen
            }
            ordered.mapNotNull { r ->
                val action = if (update) r.onUpdate else r.onDelete
                if (action !in CHANGING) return@mapNotNull null
                val (p, c) = r.parentTableId to r.childTableId
                val below = reach(setOf(c), children)
                // whatever a table above p reaches must not lie at or below c
                val refused = p == c || p in below || reach(reach(setOf(p), parents), children).any { it in below }
                if (refused) return@mapNotNull r to update
                children.getOrPut(p) { mutableSetOf() } += c
                parents.getOrPut(c) { mutableSetOf() } += p
                null
            }
        }.sortedBy { position.getValue(it.first.id) }
    }

    /**
     * Unique columns, unique constraints and unique indexes without WHERE of [t] over a column that may be NULL and
     * without NULLS NOT DISTINCT: label and column (for a unique column) of each. The database admits one NULL there
     * ([DialectConfig.Features.uniqueNullsEqual]).
     */
    fun uniqueOverNulls(t: Table): List<Pair<String, String?>> {
        fun nullable(ids: List<String>) = ids.mapNotNull { t.column(it) }.any { !it.notNull && !it.primaryKey }
        return buildList {
            t.columns.filter { it.unique && !it.notNull && !it.primaryKey }.forEach { add(Txt.modelCheck.uniqueConstraintOfColumn(table = t.name, name = it.name) to it.id) }
            t.uniqueConstraints.filter { !it.nullsNotDistinct && nullable(it.columnIds) }.forEach {
                add(Txt.modelCheck.uniqueConstraint(name = it.name ?: "", table = t.name).replace("  ", " ") to null)
            }
            t.indexes.filter { it.unique && !it.nullsNotDistinct && it.where.isNullOrBlank() && nullable(it.columns.mapNotNull { c -> c.columnId }) }.forEach {
                add(Txt.common.indexOfTable(name = it.name, table = t.name) to null)
            }
        }
    }

    private val CHECK = Regex("""(?i)\bCHECK\b""")

    /** Kinds of named elements that may have to differ in name. */
    enum class NameKind { TABLE, PRIMARY_KEY, UNIQUE, INDEX, CHECK, FOREIGN_KEY }

    /**
     * A named constraint or index: [table] is the table it belongs to (the child of a foreign key), [id] the element a
     * finding goes to, [elementId] the element that has the name (column for a column's unique, table for its primary key).
     */
    data class Named(val kind: NameKind, val name: String, val table: Table, val id: String, val label: String, val elementId: String)

    /** The tables and views, named constraints and indexes of [diagram]; the tables carry the schema they are in. */
    fun named(diagram: Diagram, config: DialectConfig): List<Named> = buildList {
        val d = diagram.withSchemasResolved()
        d.tables.filter { it.name.isNotBlank() }.forEach { add(Named(NameKind.TABLE, it.name, it, it.id, (if (it.isView) Txt.common.viewNamed(name = it.name) else Txt.common.tableNamed(name = it.name)), it.id)) }
        for (t in d.tables.filter { !it.isView }) {
            if (config.features.namedPrimaryKey) t.primaryKeyName?.takeIf { it.isNotBlank() }?.let {
                add(Named(NameKind.PRIMARY_KEY, it, t, t.id, Txt.modelCheck.primaryKeyNamed(name = it, table = t.name), t.id))
            }
            t.columns.forEach { c ->
                c.uniqueName?.takeIf { c.unique && it.isNotBlank() }?.let {
                    add(Named(NameKind.UNIQUE, it, t, t.id, Txt.modelCheck.uniqueConstraintNamed(name = it, table = t.name), c.id))
                }
            }
            t.uniqueConstraints.forEach { u ->
                u.name?.takeIf { it.isNotBlank() }?.let {
                    add(Named(NameKind.UNIQUE, it, t, t.id, Txt.modelCheck.uniqueConstraintNamed(name = it, table = t.name), u.id))
                }
            }
            t.indexes.filter { it.name.isNotBlank() }.forEach { add(Named(NameKind.INDEX, it.name, t, t.id, Txt.common.indexOfTable(name = it.name, table = t.name), it.id)) }
            t.checkConstraints.forEach { k ->
                k.name?.takeIf { it.isNotBlank() }?.let {
                    add(Named(NameKind.CHECK, it, t, t.id, Txt.modelCheck.checkConstraint(name = it, table = t.name), k.id))
                }
            }
        }
        for (r in d.relationships) {
            val child = d.table(r.childTableId) ?: continue
            r.name?.takeIf { it.isNotBlank() }?.let {
                add(Named(NameKind.FOREIGN_KEY, it, child, r.id, Txt.modelCheck.foreignKey(name = it, childName = child.name), r.id))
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
        val namespace = if (features.schemas) n.table.schema.orEmpty() else ""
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
            if (ids.constraintNamesAmongTables && n.kind != NameKind.INDEX) add("object:$namespace:$key")
            if (ids.keyNamesAreIndexNames && n.kind in setOf(NameKind.PRIMARY_KEY, NameKind.UNIQUE, NameKind.INDEX)) {
                // per table where index names are (SQL Server), otherwise per schema (Oracle)
                if (features.indexNamesPerTable) add("keyindextable:${n.table.id}:$key") else add("keyindex:$namespace:$key")
            }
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
                    error(n.id, Txt.modelCheck.nameLongerThanCharactersRefuses(what = n.label, maxChars = maxChars, database = config.name), null, null)
                maxBytes != null && n.name.encodeToByteArray().size > maxBytes ->
                    if (config.identifiers.maxBytesRefused) error(n.id, Txt.modelCheck.nameLongerThanBytesRefuses(what = n.label, maxBytes = maxBytes, database = config.name), null, null)
                    else warning(n.id, Txt.modelCheck.nameLongerThanBytesTruncates(what = n.label, maxBytes = maxBytes, database = config.name), null, null)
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
                val why = when (kind) {
                    "fk" -> Txt.modelCheck.foreignKeyNamesWholeDatabase(database = config.name)
                    "check" -> Txt.modelCheck.checkNamesWholeDatabase(database = config.name)
                    "table" -> Txt.modelCheck.constraintsShareTableNames(database = config.name)
                    "schema" -> Txt.modelCheck.constraintsShareSchemaNames(database = config.name)
                    "checkfk", "checkunique" -> Txt.modelCheck.checkNameDiffers(database = config.name)
                    "relation" -> Txt.modelCheck.keysAreIndexes(database = config.name)
                    "keyindex" -> Txt.modelCheck.keyIndexNamedLikeKey(database = config.name)
                    "keyindextable" -> Txt.modelCheck.keyIndexNamedLikeKeyTable(database = config.name)
                    "object" -> Txt.modelCheck.constraintsShareObjectNames(database = config.name)
                    else -> {
                        if (n.kind == NameKind.FOREIGN_KEY && reported.add(Triple(n.table.id, n.elementId, kind))) warning(n.id, Txt.modelCheck.sameNameCreatesIndexNamed(label = n.label, others = others, database = config.name), null, null)
                        continue
                    }
                }
                // tables and indexes clash with keys, but their own findings come from the table and index checks
                if (n.kind == NameKind.TABLE || n.kind == NameKind.INDEX) continue
                if (reported.add(Triple(n.table.id, n.elementId, why))) error(n.id, Txt.modelCheck.nameTaken(name = n.label, others = others, why = why), null, null)
            }
        }
    }

    /** What [i] asks of its method [method] beyond [rules]: one message per problem. */
    private fun methodRules(t: Table, i: Index, method: String, rules: DialectConfig.MethodRules, what: String, types: TypeSystem, options: Boolean): List<String> = buildList {
        fun problem(text: String) = add(Txt.modelCheck.subjectProblem(what = what, text = text))
        val elements = i.columns.filter { ic -> !ic.expression.isNullOrBlank() || ic.columnId?.let { t.column(it) } != null }
        if (i.unique && !rules.unique) problem(Txt.modelCheck.methodCannotBuildUniqueIndexes(method = method))
        if (elements.size > 1 && !rules.multiColumn) problem(Txt.modelCheck.methodCanIndexOnlyOne(method = method))
        if (i.includeColumnIds.isNotEmpty() && !rules.include) problem(Txt.modelCheck.methodCannotIncludeColumns(method = method))
        if (elements.any { it.descending } && !rules.order) problem(Txt.modelCheck.methodHasNoDesc(method = method))
        if (rules.notNull) elements.mapNotNull { ic -> ic.columnId?.let { t.column(it) } }.filter { !it.notNull && !it.primaryKey }.forEach {
            problem(Txt.modelCheck.methodNeedsNotNull(method = method, column = it.name))
        }
        if (options) rules.options?.let { known ->
            for (option in i.options.split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
                val name = option.substringBefore('=').trim().lowercase()
                val value = option.substringAfter('=', "").trim().removeSurrounding("'")
                when {
                    '=' !in option || name.isEmpty() || value.isEmpty() ->
                        problem(Txt.modelCheck.optionNotFormNameValue(option = option))
                    name !in known -> problem(Txt.modelCheck.methodHasNoOption(method = method, name = name, list = known.keys.joinToString()))
                    else -> known[name]?.let { (min, max) ->
                        if (value.toLongOrNull()?.let { it in min..max } != true) problem(Txt.modelCheck.optionValue(name = name, min = min, max = max))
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
                        problem(Txt.modelCheck.methodNeedsOperatorClass(method = method, list = allClasses.joinToString()))
                    opclass != null && opclass.lowercase() !in allClasses ->
                        problem(Txt.modelCheck.methodHasNoOperatorClass(opclass = opclass, method = method, list = allClasses.joinToString()))
                }
                continue
            }
            val base = (types.classify(column.type) as? TypeCheck.Known)?.base
            val rule = base?.let { typeRules[it] }
            if (rule == null || types.isArray(column.type)) {
                problem(Txt.modelCheck.columnMethodIndexesOnly(columnName = column.name, type = column.type.trim(), method = method, list = typeRules.keys.joinToString()))
                continue
            }
            val dimensions = types.dimensions(column.type)
            if (rule.needsDimensions && dimensions == null) problem(Txt.modelCheck.columnNeedsDimensionEG(columnName = column.name, base = base, method = method))
            if (rule.maxDimensions != null && dimensions != null && dimensions > rule.maxDimensions) problem(Txt.modelCheck.columnIndexesOnlyUpDimensions(columnName = column.name, method = method, base = base, maxDimensions = rule.maxDimensions))
            when {
                opclass == null && rule.defaultOperatorClass == null && rule.operatorClasses.isNotEmpty() -> problem(Txt.modelCheck.columnMethodNeedsOperatorClass(columnName = column.name, method = method, list = rule.operatorClasses.joinToString()))
                opclass != null && opclass.lowercase() !in rule.operatorClasses -> problem(Txt.modelCheck.columnOperatorClassDoesNot(columnName = column.name, opclass = opclass, base = base, method = method, list = rule.operatorClasses.joinToString()))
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
            if (t.primaryKey.isNotEmpty()) seen += columns(t.primaryKey.map { it.id }) to Txt.modelCheck.thePrimaryKey
            t.columns.filter { it.unique }.forEach {
                visit(columns(listOf(it.id)), NameKind.UNIQUE, it.id, Txt.modelCheck.uniqueConstraintOfColumn(table = t.name, name = it.name))
            }
            t.uniqueConstraints.forEach { u ->
                visit(columns(u.columnIds), NameKind.UNIQUE, u.id, Txt.modelCheck.uniqueConstraintNamed(name = u.name.orEmpty(), table = t.name).replace("  ", " "))
            }
            for (i in t.indexes.sortedByDescending { it.unique }) {
                val elements = i.columns.mapNotNull { ic ->
                    if (!ic.expression.isNullOrBlank()) "e:${ic.expression!!.trim().lowercase()}:${ic.descending}"
                    else ic.columnId?.let { t.column(it) }?.let { "c:${it.name}:${ic.descending}" }
                }
                visit(elements, NameKind.INDEX, i.id, Txt.common.indexOfTable(name = i.name, table = t.name))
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
     * Columns of [t] in a key: primary key, unique columns and constraints, indexes with one of the [config]'s methods
     * for plain values (those that can carry a foreign key: B-tree, and hash or bitmap where they can; not full-text,
     * spatial or GIN ones, not expressions) and both sides of foreign keys; with [primaryAndForeignOnly] the primary
     * key and foreign keys only.
     */
    fun keyColumns(d: Diagram, t: Table, config: DialectConfig, primaryAndForeignOnly: Boolean = false): List<Column> {
        val plainMethods = config.indexMethods.foreignKey.keys + listOfNotNull(config.indexMethods.default)
        val ids = buildSet {
            t.columns.filter { it.primaryKey || (it.unique && !primaryAndForeignOnly) }.forEach { add(it.id) }
            if (!primaryAndForeignOnly) {
                t.uniqueConstraints.forEach { addAll(it.columnIds) }
                t.indexes.filter { i -> i.method.isNullOrBlank() || plainMethods.any { it.equals(i.method?.trim(), ignoreCase = true) } }
                    .forEach { i -> i.columns.mapNotNullTo(this) { it.columnId } }
            }
            d.relationships.forEach { r ->
                if (r.childTableId == t.id) r.columns.forEach { add(it.childColumnId) }
                if (r.parentTableId == t.id) r.columns.forEach { add(it.parentColumnId) }
            }
        }
        return t.columns.filter { it.id in ids }
    }

    /** Columns of [t] in a primary key, a unique column, constraint or index, or on either side of a foreign key. */
    fun uniqueKeyColumns(d: Diagram, t: Table): List<Column> {
        val ids = buildSet {
            t.columns.filter { it.primaryKey || it.unique }.forEach { add(it.id) }
            t.uniqueConstraints.forEach { addAll(it.columnIds) }
            t.indexes.filter { it.unique }.forEach { i -> i.columns.mapNotNullTo(this) { it.columnId } }
            d.relationships.forEach { r ->
                if (r.childTableId == t.id) r.columns.forEach { add(it.childColumnId) }
                if (r.parentTableId == t.id) r.columns.forEach { add(it.parentColumnId) }
            }
        }
        return t.columns.filter { it.id in ids }
    }

    /** Base types that allow identity, e.g. "smallint, integer or bigint" with [and] = "or". */
    fun identityTypes(config: DialectConfig, and: String): String {
        val all = config.types.identityTypes
        return if (all.size < 2) all.joinToString() else all.dropLast(1).joinToString(", ") + " $and " + all.last()
    }
}
