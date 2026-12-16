package org.ermaster2.dialect

import org.ermaster2.model.Diagram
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
                maxBytes != null && name.encodeToByteArray().size > maxBytes ->
                    warning(id, tr("$what: Name länger als $maxBytes Byte, ${config.name} kürzt ihn", "$what: name longer than $maxBytes bytes, ${config.name} truncates it"), column)
                config.naming.quote(name) != name ->
                    warning(id, tr("$what: Name muss in SQL in Anführungszeichen stehen (Großbuchstaben, Sonderzeichen oder reserviertes Wort)",
                        "$what: name needs quotes in SQL (upper case, special characters or reserved word)"), column)
            }
        }

        fun Table.label() = (if (isView) "View " else tr("Tabelle ", "Table ")) + name.ifBlank { "?" }

        // tables and views share the namespace of their schema; indexes too
        val relations = d.tables.groupBy { (it.schema?.ifBlank { null } ?: defaultSchema) to it.name }
        relations.values.filter { it.size > 1 && it.first().name.isNotBlank() }.forEach { same ->
            same.forEach { t -> error(t.id, tr("${t.label()}: Name kommt ${same.size}-mal vor", "${t.label()}: name occurs ${same.size} times")) }
        }
        val indexNames = d.tables.flatMap { t -> t.indexes.map { (t.schema?.ifBlank { null } ?: defaultSchema) to it.name } }
        val takenNames = indexNames + relations.keys

        for (t in d.tables) {
            name(t.id, t.name, t.label())
            t.schema?.takeIf { it.isNotBlank() }?.let { name(t.id, it, tr("Schema von ${t.label()}", "Schema of ${t.label()}")) }
            t.columns.groupBy { it.name }.filter { it.value.size > 1 && it.key.isNotBlank() }.forEach { (n, same) ->
                same.forEach { c -> error(t.id, tr("Spalte ${t.name}.$n kommt ${same.size}-mal vor", "Column ${t.name}.$n occurs ${same.size} times"), c.id, Field.NAME) }
            }
            for (c in t.columns) {
                val what = tr("Spalte ${t.name}.${c.name.ifBlank { "?" }}", "Column ${t.name}.${c.name.ifBlank { "?" }}")
                name(t.id, c.name, what, c.id)
                if (t.isView) continue // view columns are documentation only, not part of the DDL
                when (types.classify(c.type)) {
                    TypeCheck.Missing -> error(t.id, tr("$what: Typ fehlt", "$what: type missing"), c.id, Field.TYPE)
                    TypeCheck.Invalid -> error(t.id, tr("$what: ungültiger Typ „${c.type}“", "$what: invalid type “${c.type}”"), c.id, Field.TYPE)
                    TypeCheck.Unknown -> if (!config.types.freeNames) warning(t.id, tr("$what: unbekannter Typ „${c.type.trim()}“ (eigener Typ oder Erweiterung?)",
                        "$what: unknown type “${c.type.trim()}” (own type or extension?)"), c.id, Field.TYPE)
                    is TypeCheck.Known -> if (c.identity != null && !types.identityAllowed(c.type)) {
                        error(t.id, tr("$what: Identity nur bei ${identityTypes(config, "oder")}", "$what: identity only with ${identityTypes(config, "or")}"), c.id, Field.TYPE)
                    }
                }
            }
            if (t.isView) {
                if (t.view!!.sql.isBlank()) warning(t.id, tr("${t.label()}: keine Abfrage, wird beim Export übersprungen", "${t.label()}: no query, skipped on export"))
                continue
            }
            for (i in t.indexes) {
                val what = "Index ${i.name.ifBlank { "?" }} (${t.name})"
                name(t.id, i.name, what)
                if (i.name.isNotBlank() && takenNames.count { it == ((t.schema?.ifBlank { null } ?: defaultSchema) to i.name) } > 1) {
                    error(t.id, tr("$what: Name schon vergeben (Indizes, Tabellen und Views teilen sich die Namen eines Schemas)",
                        "$what: name already taken (indexes, tables and views share the names of a schema)"))
                }
                val empty = i.columns.none { ic -> !ic.expression.isNullOrBlank() || ic.columnId?.let { t.column(it) } != null }
                if (empty) warning(t.id, tr("$what: keine Spalten, wird beim Export übersprungen", "$what: no columns, skipped on export"))
            }
            t.uniqueConstraints.filter { u -> u.columnIds.none { t.column(it) != null } }.forEach {
                warning(t.id, tr("Unique-Constraint in ${t.name} ohne Spalten, wird beim Export übersprungen", "Unique constraint in ${t.name} without columns, skipped on export"))
            }
            t.checkConstraints.filter { it.expression.isBlank() }.forEach {
                warning(t.id, tr("Check-Constraint in ${t.name} ohne Bedingung, wird beim Export übersprungen", "Check constraint in ${t.name} without condition, skipped on export"))
            }
        }

        for (r in d.relationships) {
            val parent = d.table(r.parentTableId) ?: continue
            val child = d.table(r.childTableId) ?: continue
            val what = tr("Beziehung ${child.name} → ${parent.name}", "Relationship ${child.name} → ${parent.name}")
            if (r.columns.isEmpty()) {
                warning(r.id, tr("$what: keine Spalten, wird beim Export übersprungen", "$what: no columns, skipped on export"))
                continue
            }
            for (p in r.columns) {
                val c = child.column(p.childColumnId) ?: continue
                val pc = parent.column(p.parentColumnId) ?: continue
                if (!types.compatible(c.type, pc.type)) {
                    warning(r.id, tr("$what: ${child.name}.${c.name} (${c.type}) passt nicht zu ${parent.name}.${pc.name} (${pc.type})",
                        "$what: ${child.name}.${c.name} (${c.type}) does not match ${parent.name}.${pc.name} (${pc.type})"))
                }
            }
        }
        return issues
    }

    /** Base types that allow identity, e.g. "smallint, integer oder bigint" with [and] = "oder". */
    fun identityTypes(config: DialectConfig, and: String): String {
        val all = config.types.identityTypes
        return if (all.size < 2) all.joinToString() else all.dropLast(1).joinToString(", ") + " $and " + all.last()
    }
}
