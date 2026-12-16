package org.ermaster2.postgres

import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import org.ermaster2.model.tr

/**
 * Checks the input of a diagram against PostgreSQL; with errors, saving and exporting ask for confirmation.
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

    /** PostgreSQL truncates longer identifiers (NAMEDATALEN − 1 bytes). */
    const val MAX_NAME_BYTES = 63

    fun check(d: Diagram): List<Issue> {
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
                name.encodeToByteArray().size > MAX_NAME_BYTES ->
                    warning(id, tr("$what: Name länger als $MAX_NAME_BYTES Byte, PostgreSQL kürzt ihn", "$what: name longer than $MAX_NAME_BYTES bytes, PostgreSQL truncates it"), column)
                PostgresDdlGenerator.quoteIdentifier(name) != name ->
                    warning(id, tr("$what: Name muss in SQL in Anführungszeichen stehen (Großbuchstaben, Sonderzeichen oder reserviertes Wort)",
                        "$what: name needs quotes in SQL (upper case, special characters or reserved word)"), column)
            }
        }

        fun Table.label() = (if (isView) "View " else tr("Tabelle ", "Table ")) + name.ifBlank { "?" }

        // tables and views share the namespace of their schema; indexes too
        val relations = d.tables.groupBy { (it.schema?.ifBlank { null } ?: "public") to it.name }
        relations.values.filter { it.size > 1 && it.first().name.isNotBlank() }.forEach { same ->
            same.forEach { t -> error(t.id, tr("${t.label()}: Name kommt ${same.size}-mal vor", "${t.label()}: name occurs ${same.size} times")) }
        }
        val indexNames = d.tables.flatMap { t -> t.indexes.map { (t.schema?.ifBlank { null } ?: "public") to it.name } }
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
                when (val type = classify(c.type)) {
                    TypeCheck.Missing -> error(t.id, tr("$what: Typ fehlt", "$what: type missing"), c.id, Field.TYPE)
                    TypeCheck.Invalid -> error(t.id, tr("$what: ungültiger Typ „${c.type}“", "$what: invalid type “${c.type}”"), c.id, Field.TYPE)
                    TypeCheck.Unknown -> warning(t.id, tr("$what: unbekannter Typ „${c.type.trim()}“ (eigener Typ oder Erweiterung?)",
                        "$what: unknown type “${c.type.trim()}” (own type or extension?)"), c.id, Field.TYPE)
                    is TypeCheck.Known -> if (c.identity != null && !identityAllowed(c.type)) {
                        error(t.id, tr("$what: Identity nur bei smallint, integer oder bigint", "$what: identity only with smallint, integer or bigint"), c.id, Field.TYPE)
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
                if (i.name.isNotBlank() && takenNames.count { it == ((t.schema?.ifBlank { null } ?: "public") to i.name) } > 1) {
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
                if (!compatible(c.type, pc.type)) {
                    warning(r.id, tr("$what: ${child.name}.${c.name} (${c.type}) passt nicht zu ${parent.name}.${pc.name} (${pc.type})",
                        "$what: ${child.name}.${c.name} (${c.type}) does not match ${parent.name}.${pc.name} (${pc.type})"))
                }
            }
        }
        return issues
    }

    // ------------------------------------------------------------ Types

    sealed interface TypeCheck {
        data object Missing : TypeCheck
        data object Invalid : TypeCheck
        data object Unknown : TypeCheck
        /** [base] is the canonical name without modifiers and array brackets, e.g. `varchar` for `character varying(20)[]`. */
        data class Known(val base: String) : TypeCheck
    }

    private val IDENTITY_TYPES = setOf("smallint", "integer", "bigint")

    /** PostgreSQL allows identity only on smallint, integer and bigint (any spelling); serial types count already. */
    fun identityAllowed(type: String): Boolean =
        !ARRAY_SUFFIX.containsMatchIn(type.trim().lowercase()) && (classify(type) as? TypeCheck.Known)?.base in IDENTITY_TYPES

    /** Spellings of the SQL standard and PostgreSQL's internal names, mapped to the names of [PostgresTypes.BUILT_IN]. */
    private val ALIASES = mapOf(
        "int" to "integer", "int4" to "integer", "int2" to "smallint", "int8" to "bigint", "serial4" to "serial", "serial2" to "smallserial",
        "serial8" to "bigserial", "float4" to "real", "float8" to "double precision", "float" to "double precision", "decimal" to "numeric",
        "bool" to "boolean", "character varying" to "varchar", "character" to "char", "bit varying" to "varbit",
        "timestamp without time zone" to "timestamp", "timestamp with time zone" to "timestamptz",
        "time without time zone" to "time", "time with time zone" to "timetz", "bpchar" to "char",
    )

    private val INTERVAL_FIELDS = Regex("interval( (year|month|day|hour|minute|second)( to (month|hour|minute|second))?)?")
    private val ARRAY_SUFFIX = Regex("""(\s*\[\s*\d*\s*])+$|\s+array(\s*\[\s*\d*\s*])?$""")
    private val MODIFIER = Regex("""\(([^()]*)\)""")
    private val IDENTIFIER = """("[^"]+"|[a-z_][a-z0-9_$]*)"""
    private val TYPE_NAME = Regex("""$IDENTIFIER(\.$IDENTIFIER)?""") // own types have no spaces

    fun classify(type: String): TypeCheck {
        var t = type.trim().lowercase().replace(Regex("""\s+"""), " ")
        if (t.isEmpty() || t == "?") return TypeCheck.Missing
        t = t.replace(ARRAY_SUFFIX, "").trim()
        val modifiers = MODIFIER.findAll(t).toList()
        if (modifiers.size > 1) return TypeCheck.Invalid
        val args = modifiers.firstOrNull()?.groupValues?.get(1)?.split(",")?.map { it.trim() }
        val base = t.replace(MODIFIER, " ").replace(Regex("""\s+"""), " ").trim()
        if ('(' in base || ')' in base || '[' in base || ']' in base || base.isEmpty()) return TypeCheck.Invalid
        val canonical = ALIASES[base] ?: base
        val known = canonical in PostgresTypes.BUILT_IN || INTERVAL_FIELDS.matches(canonical)
        if (known) {
            // built-in types take numbers only, e.g. varchar(128), numeric(10, 2), timestamp(3)
            if (args != null && args.any { !it.matches(Regex("-?\\d+")) }) return TypeCheck.Invalid
            return TypeCheck.Known(if (INTERVAL_FIELDS.matches(canonical)) "interval" else canonical)
        }
        if (!TYPE_NAME.matches(base)) return TypeCheck.Invalid
        // own types and extensions may take other modifiers, e.g. geometry(Point, 4326)
        if (args != null && args.any { !it.matches(Regex("""-?\d+|[a-z_][a-z0-9_]*""")) }) return TypeCheck.Invalid
        return TypeCheck.Unknown
    }

    /** Types of an FK column and its parent column that PostgreSQL can compare (same base, serial counts as its integer type). */
    private fun compatible(child: String, parent: String): Boolean {
        fun base(type: String) = (classify(type) as? TypeCheck.Known)?.base?.let { SERIAL_BASE[it] ?: it }
        val a = base(child) ?: return true
        val b = base(parent) ?: return true
        if (a == b) return true
        val integers = setOf("smallint", "integer", "bigint", "numeric")
        val texts = setOf("text", "varchar", "char")
        return a in integers && b in integers || a in texts && b in texts
    }

    private val SERIAL_BASE = mapOf("serial" to "integer", "smallserial" to "smallint", "bigserial" to "bigint")
}
