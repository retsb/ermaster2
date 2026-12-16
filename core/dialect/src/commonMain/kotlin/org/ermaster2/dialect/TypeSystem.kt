package org.ermaster2.dialect

import org.ermaster2.model.Diagram

/** Classification of a column type against the built-in types of a database. */
sealed interface TypeCheck {
    data object Missing : TypeCheck
    data object Invalid : TypeCheck
    data object Unknown : TypeCheck
    /** [base] is the canonical name without modifiers and array brackets, e.g. `varchar` for `character varying(20)[]`. */
    data class Known(val base: String) : TypeCheck
}

/** Column types of one database, driven by [DialectConfig.types]. */
class TypeSystem(private val config: DialectConfig) {
    private val rules = config.types
    private val builtIn = rules.builtIn.map { it.lowercase() }.toSet()
    private val aliases = rules.aliases.entries.associate { it.key.lowercase() to it.value.lowercase() }
    private val autoIncrement = rules.autoIncrement.entries.associate { it.key.lowercase() to it.value.lowercase() }
    private val identityTypes = rules.identityTypes.map { it.lowercase() }.toSet()
    private val compatibleGroups = rules.compatible.map { g -> g.map { it.lowercase() }.toSet() }
    private val strictTypes = rules.strictTypes.map { it.lowercase() }.toSet()
    private val patterns = rules.patterns.mapValues { Regex(it.value) }

    /**
     * Suggestions for [input]: matches at the start first, then matches inside the name; within each group types used
     * in [diagram] (most frequent first, with their modifiers such as `varchar(128)`) before built-in types.
     * The input itself is not suggested.
     */
    fun suggest(input: String, diagram: Diagram, limit: Int = 10): List<String> {
        val q = input.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val used = diagram.tables.flatMap { it.columns }.map { it.type.trim() }.filter { it.isNotEmpty() && it != "?" }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        val all = (used + rules.builtIn).distinctBy { it.lowercase() }.filter { it.lowercase() != q }
        val prefix = all.filter { it.lowercase().startsWith(q) }
        val inner = all.filter { q in it.lowercase() && it !in prefix }
        return (prefix + inner).take(limit)
    }

    fun classify(type: String): TypeCheck {
        var t = type.trim().lowercase().replace(WHITESPACE, " ")
        if (t.isEmpty() || t == "?") return TypeCheck.Missing
        if (rules.arrays) t = t.replace(ARRAY_SUFFIX, "").trim()
        val modifiers = MODIFIER.findAll(t).toList()
        if (modifiers.size > 1) return TypeCheck.Invalid
        val args = modifiers.firstOrNull()?.groupValues?.get(1)?.split(",")?.map { it.trim() }
        val base = t.replace(MODIFIER, " ").replace(WHITESPACE, " ").trim()
        if ('(' in base || ')' in base || '[' in base || ']' in base || base.isEmpty()) return TypeCheck.Invalid
        val canonical = aliases[base] ?: base
        val pattern = patterns.entries.firstOrNull { it.value.matches(canonical) }?.key
        if (canonical in builtIn || pattern != null) {
            // built-in types take numbers only, e.g. varchar(128), numeric(10, 2), timestamp(3)
            if (args != null && args.any { !it.matches(NUMBER) }) return TypeCheck.Invalid
            return TypeCheck.Known(pattern ?: canonical)
        }
        if (!TYPE_NAME.matches(base) && !rules.freeNames) return TypeCheck.Invalid
        // own types and extensions may take other modifiers, e.g. geometry(Point, 4326)
        if (args != null && args.any { !it.matches(MODIFIER_ARGUMENT) }) return TypeCheck.Invalid
        return TypeCheck.Unknown
    }

    /** `text[]`, `int ARRAY` …: an array type, whether or not the database has arrays. */
    fun isArray(type: String): Boolean = ARRAY_SUFFIX.containsMatchIn(type.trim().lowercase())

    /** Key generation (identity) is allowed for the base types of [DialectConfig.TypeRules.identityTypes], not for arrays. */
    fun identityAllowed(type: String): Boolean =
        !(rules.arrays && ARRAY_SUFFIX.containsMatchIn(type.trim().lowercase())) &&
            (classify(type) as? TypeCheck.Known)?.base in identityTypes

    /** Type of an FK column: key-generating types (serial …) become their base type, in any spelling. */
    fun foreignKeyType(type: String): String {
        val t = type.trim().lowercase()
        return autoIncrement[aliases[t] ?: t] ?: type
    }

    /** Spelling-independent form for comparing two types: lower case, built-in name for aliases, modifiers kept. */
    fun normalize(type: String): String {
        val t = type.trim().lowercase().replace(WHITESPACE, " ")
        val at = t.indexOfAny(charArrayOf('(', '['))
        val base = (if (at < 0) t else t.substring(0, at)).trim()
        val rest = if (at < 0) "" else t.substring(at).replace(" ", "")
        return (aliases[base] ?: base) + rest
    }

    /** Types of an FK column and its parent column that the database can compare (same base, auto types count as their base). */
    fun compatible(child: String, parent: String): Boolean {
        if (rules.affinity.isNotEmpty()) return affinity(child) == affinity(parent)
        fun base(type: String) = (classify(type) as? TypeCheck.Known)?.base?.let { autoIncrement[it] ?: it }
        val a = base(child) ?: return true
        val b = base(parent) ?: return true
        return a == b || compatibleGroups.any { a in it && b in it }
    }

    /** Type affinity by the rules of the configuration (SQLite); `null` without rules. */
    fun affinity(type: String): String? {
        if (rules.affinity.isEmpty()) return null
        val t = type.trim().lowercase()
        // a rule with empty text matches a missing type
        return rules.affinity.firstOrNull { if (it.contains.isEmpty()) t.isEmpty() else it.contains.lowercase() in t }?.affinity ?: rules.defaultAffinity
    }

    /** The type is allowed in a STRICT table (base name without modifiers, any case). */
    fun allowedInStrictTable(type: String): Boolean = type.trim().lowercase() in strictTypes

    private companion object {
        val WHITESPACE = Regex("""\s+""")
        val NUMBER = Regex("-?\\d+")
        val MODIFIER_ARGUMENT = Regex("""-?\d+|[a-z_][a-z0-9_]*""")
        val ARRAY_SUFFIX = Regex("""(\s*\[\s*\d*\s*])+$|\s+array(\s*\[\s*\d*\s*])?$""")
        val MODIFIER = Regex("""\(([^()]*)\)""")
        const val IDENTIFIER = """("[^"]+"|[a-z_][a-z0-9_$]*)"""
        val TYPE_NAME = Regex("""$IDENTIFIER(\.$IDENTIFIER)?""") // own types have no spaces
    }
}

/** Quoting of names and literals, driven by [DialectConfig.identifiers]. */
class Naming(config: DialectConfig) {
    private val rules = config.identifiers
    private val plain = Regex(rules.plain)

    /** Quotes [name] only when needed: for upper-case letters, special characters and reserved words. */
    fun quote(name: String): String =
        if (name.matches(plain) && name.uppercase() !in rules.reserved) name
        else rules.quote + name.replace(rules.quote, rules.quote + rules.quote) + rules.quote

    /** `schema.name` with both parts quoted as needed; without schema just the name. */
    fun qualify(schema: String?, name: String): String = if (schema.isNullOrBlank()) quote(name) else quote(schema) + "." + quote(name)

    /** SQL string literal; quotes doubled. */
    fun literal(text: String): String = "'" + text.replace("'", "''") + "'"
}
