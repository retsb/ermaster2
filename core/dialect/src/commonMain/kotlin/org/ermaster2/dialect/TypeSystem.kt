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

    /** Built-in types and those of the known extensions. */
    private val builtIn = (rules.builtIn + config.extensions.flatMap { it.types }).map { it.lowercase() }.toSet()
    private val argumentRanges = rules.argumentRanges.entries.associate { it.key.lowercase() to it.value }
    private val aliases = rules.aliases.entries.associate { it.key.lowercase() to it.value.lowercase() }
    private val autoIncrement = rules.autoIncrement.entries.associate { it.key.lowercase() to it.value.lowercase() }
    private val identityTypes = rules.identityTypes.map { it.lowercase() }.toSet()
    private val compatibleGroups = rules.compatible.map { g -> g.map { it.lowercase() }.toSet() }
    private val strictTypes = rules.strictTypes.map { it.lowercase() }.toSet()
    private val patterns = rules.patterns.mapValues { Regex(it.value) }
    private val suffixes = rules.suffixes.map { r -> Suffix(Regex("(?:${r.pattern})$"), r.types.map { it.lowercase() }.toSet(), r.significant) }
    private val lengthRequired = rules.lengthRequired.map { it.lowercase() }.toSet()
    private val stringArguments = rules.stringArguments.map { it.lowercase() }.toSet()
    private val freeArguments = rules.freeArguments.map { it.lowercase() }.toSet()
    private val lengthUnits = rules.lengthUnits.entries.associate { (type, units) -> type.lowercase() to units.map { it.lowercase() }.toSet() }
    private val noArguments = rules.noArguments.map { it.lowercase() }.toSet()
    private val notInKeys = rules.notInKeys.map { it.lowercase() }.toSet()
    private val notNullByDefault = rules.notNullByDefault.map { it.lowercase() }.toSet()
    private val notInChecks = rules.notInChecks.map { it.lowercase() }.toSet()
    private val wordArguments = rules.wordArguments.entries.associate { (type, words) -> type.lowercase() to words.map { it.lowercase() }.toSet() }
    private val defaultArguments = rules.defaultArguments.entries.associate { it.key.lowercase() to it.value.replace(" ", "") }

    private class Suffix(val regex: Regex, val types: Set<String>, val significant: Boolean)

    /** A type split into base name, modifier arguments and suffix words (`int(10) unsigned` → `int`, `[10]`, ` unsigned`). */
    private class Parts(val base: String, val argumentText: String?, val suffix: Suffix?, val suffixText: String, val modifiers: Int = 1) {
        val args: List<String>? get() = argumentText?.split(",")?.map { it.trim() }
    }

    /** `null` = more than one modifier. */
    private fun parts(type: String): Parts? {
        var t = type.trim().lowercase().replace(WHITESPACE, " ")
        if (rules.arrays) t = t.replace(ARRAY_SUFFIX, "").trim()
        val modifiers = MODIFIER.findAll(t).toList()
        var base = t.replace(MODIFIER, " ").replace(WHITESPACE, " ").trim()
        // several modifiers only in types with extra words, e.g. interval day(3) to second(2) (Oracle)
        if (modifiers.size > 1 && patterns.values.none { it.matches(aliases[base] ?: base) }) return null
        val args = modifiers.takeIf { it.isNotEmpty() }?.joinToString(",") { it.groupValues[1] }
        for (s in suffixes) {
            val m = s.regex.find(base) ?: continue
            if (m.value.isBlank()) continue
            base = base.substring(0, m.range.first).trim()
            return Parts(base, args, s, m.value.trim(), modifiers.size)
        }
        return Parts(base, args, null, "", modifiers.size)
    }

    /**
     * Suggestions for [input]: matches at the start first, then matches inside the name, each sorted by name; types used in
     * [diagram] (with their modifiers such as `varchar(128)`) and built-in ones. The input itself is not suggested.
     * Without input: all types, sorted by name.
     */
    fun suggest(input: String, diagram: Diagram): List<String> {
        val (prefix, inner) = matches(input, diagram)
        return (prefix + inner).sortedWith(compareBy({ it !in prefix }, { it.lowercase() }))
    }

    /** The one of [suggest] that is probably meant: at the start before inside the name, then the most used in [diagram], then the most common. */
    fun likeliest(input: String, diagram: Diagram): String? = matches(input, diagram).let { (prefix, inner) -> (prefix + inner).firstOrNull() }

    /** Types that start with [input] and those that only contain it, the likeliest first. */
    private fun matches(input: String, diagram: Diagram): Pair<List<String>, List<String>> {
        val q = input.trim().lowercase()
        val used = diagram.tables.flatMap { it.columns }.map { it.type.trim() }.filter { it.isNotEmpty() && it != "?" }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        val all = (used + rules.builtIn + config.extensions.flatMap { it.types }).distinctBy { it.lowercase() }.filter { it.lowercase() != q }
        return all.filter { q in it.lowercase() }.partition { it.lowercase().startsWith(q) }
    }

    fun classify(type: String): TypeCheck {
        val t = type.trim()
        if (t.isEmpty() || t == "?") return TypeCheck.Missing
        val parts = parts(t) ?: return TypeCheck.Invalid
        val (base, args) = parts.base to parts.args
        if ('(' in base || ')' in base || '[' in base || ']' in base || base.isEmpty()) return TypeCheck.Invalid
        val canonical = aliases[base] ?: base
        val pattern = patterns.entries.firstOrNull { it.value.matches(canonical) }?.key
        if (canonical in builtIn || pattern != null) {
            val known = pattern ?: canonical
            if (parts.suffix != null && known !in parts.suffix.types) return TypeCheck.Invalid
            if (known in stringArguments) {
                // enum('a', 'b'): string values
                if (parts.argumentText == null || !STRING_ARGUMENTS.matches(parts.argumentText.trim())) return TypeCheck.Invalid
                return TypeCheck.Known(known)
            }
            if (known in freeArguments) return TypeCheck.Known(known)
            // a word instead of the length, e.g. varchar(max) (SQL Server)
            if (args?.size == 1 && args[0] in wordArguments[known].orEmpty()) return TypeCheck.Known(known)
            // a length with its unit, e.g. varchar2(10 char) (Oracle)
            val units = lengthUnits[known]
            val args = if (units != null && args?.size == 1) listOf(args[0].substringBefore(' ').takeIf { args[0].substringAfter(' ', "byte") in units } ?: args[0]) else args
            // built-in types take numbers only, e.g. varchar(128), numeric(10, 2), timestamp(3)
            if (args != null && (known in noArguments || args.any { !it.matches(NUMBER) })) return TypeCheck.Invalid
            // one number in a range, e.g. vector(3)
            argumentRanges[known]?.let { (min, max) ->
                if (args != null && (args.size != 1 || args[0].toLongOrNull()?.let { it in min..max } != true)) return TypeCheck.Invalid
            }
            return TypeCheck.Known(known)
        }
        if (parts.suffix != null) return TypeCheck.Invalid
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
        // arguments inside an alias, as PostgreSQL writes them: timestamp(3) with time zone is timestamptz(3)
        Regex("""^([a-z_ ]+?) ?(\([0-9, ]+\)) ?([a-z_ ]+)$""").find(t)?.let { m ->
            aliases["${m.groupValues[1]} ${m.groupValues[3]}"]?.let { return it + m.groupValues[2].replace(" ", "") }
        }
        return (aliases[base] ?: base) + rest
    }

    /** Types of an FK column and its parent column that the database can compare (same base, auto types count as their base). */
    fun compatible(child: String, parent: String): Boolean {
        if (rules.affinity.isNotEmpty()) return affinity(child) == affinity(parent)
        fun base(type: String) = (classify(type) as? TypeCheck.Known)?.base?.let { autoIncrement[it] ?: it }
        val a = base(child) ?: return true
        val b = base(parent) ?: return true
        return (a == b || compatibleGroups.any { a in it && b in it }) && significantSuffix(child) == significantSuffix(parent)
    }

    /** Type affinity by the rules of the configuration (SQLite); `null` without rules. */
    fun affinity(type: String): String? {
        if (rules.affinity.isEmpty()) return null
        val t = type.trim().lowercase()
        // a rule with empty text matches a missing type
        return rules.affinity.firstOrNull { if (it.contains.isEmpty()) t.isEmpty() else it.contains.lowercase() in t }?.affinity ?: rules.defaultAffinity
    }

    /** A built-in type of [DialectConfig.TypeRules.lengthRequired] written without length, e.g. `varchar`. */
    fun missingLength(type: String): Boolean {
        val known = (classify(type) as? TypeCheck.Known)?.base ?: return false
        return known in lengthRequired && parts(type)?.args == null
    }

    /** The single numeric modifier of a type, e.g. 3 for `vector(3)` or `bit(3)`; `null` without one. */
    fun dimensions(type: String): Int? = parts(type)?.args?.singleOrNull()?.toIntOrNull()

    /** The oldest version of the database with the type of [type] ([DialectConfig.TypeRules.minimumVersions]); `null` = every version. */
    fun minimumVersion(type: String): String? = (classify(type) as? TypeCheck.Known)?.base?.let { base -> rules.minimumVersions.entries.firstOrNull { it.key.lowercase() == base }?.value }

    /** A column of the type is NOT NULL unless the script says `NULL` ([DialectConfig.TypeRules.notNullByDefault]). */
    fun notNullByDefault(type: String): Boolean = (classify(type) as? TypeCheck.Known)?.base in notNullByDefault

    /** The type cannot be part of keys, unique constraints, plain indexes and foreign keys ([DialectConfig.TypeRules.notInKeys]). */
    fun notInKeys(type: String): Boolean {
        val base = (classify(type) as? TypeCheck.Known)?.base ?: return false
        return base in notInKeys || spelled(type, base) in notInKeys
    }

    /** The values a type such as `enum('a', 'b')` lists, unquoted; `null` for a type without them. */
    fun values(type: String): List<String>? {
        val base = (classify(type) as? TypeCheck.Known)?.base ?: return null
        if (base !in stringArguments) return null
        val inner = type.substringAfter('(', "").substringBeforeLast(')', "")
        return QUOTED.findAll(inner).map { it.groupValues[1].replace("''", "'") }.toList().ifEmpty { null }
    }

    /** The values of [type] become a check constraint when it is saved for another database (`enum`, not `set`). */
    fun valuesAsCheck(type: String): List<String>? {
        val base = (classify(type) as? TypeCheck.Known)?.base ?: return null
        return values(type)?.takeIf { rules.portable?.from?.get(base)?.values == "longest" }
    }

    /**
     * The type that replaces [type] in a primary or unique key ([DialectConfig.TypeRules.notInUniqueKeys]), with the
     * arguments of [type]: `timestamp(6) with local time zone` for `timestamp(6) with time zone` (Oracle); `null` if
     * [type] may be in one.
     */
    fun inUniqueKey(type: String): String? {
        val base = (classify(type) as? TypeCheck.Known)?.base ?: return null
        val replacement = rules.notInUniqueKeys.entries.firstOrNull { it.key.lowercase() == base }?.value ?: return null
        val args = parts(type)?.argumentText
        return if (args == null) replacement else withArguments(replacement, "($args)")
    }

    /** [base] with the word argument of [type], e.g. `varchar(max)`; `null` without one. */
    private fun spelled(type: String, base: String): String? =
        parts(type)?.args?.singleOrNull()?.takeIf { it in wordArguments[base].orEmpty() }?.let { "$base($it)" }

    /**
     * The database takes [child] for a foreign key column of a [parent] column only when both are the same type
     * ([DialectConfig.Features.foreignKeyTypesIdentical], SQL Server): the same built-in type (aliases count as their
     * type) with the same arguments, where a missing argument counts as its default ([DialectConfig.TypeRules.defaultArguments]).
     * Unknown types are not compared.
     */
    fun identical(child: String, parent: String): Boolean {
        fun canonical(type: String): String? {
            val base = (classify(type) as? TypeCheck.Known)?.base ?: return null
            val args = parts(type)?.args?.joinToString(",") ?: defaultArguments[base]
            return if (args == null) base else "$base($args)"
        }
        val a = canonical(child) ?: return true
        val b = canonical(parent) ?: return true
        return a == b
    }

    /** A check constraint cannot compare the type ([DialectConfig.TypeRules.notInChecks]). */
    fun notInChecks(type: String): Boolean = (classify(type) as? TypeCheck.Known)?.base in notInChecks

    /** Suffix words that foreign key columns must share with their parent column, e.g. `unsigned`; empty = none. */
    private fun significantSuffix(type: String): String = parts(type)?.takeIf { it.suffix?.significant == true }?.suffixText.orEmpty()

    /**
     * The type in neutral terms: its kind by [DialectConfig.PortableRules.from], its modifier and whether it is an array;
     * `null` for types without a kind (own types, extension types, [DialectConfig.PortableRules.withoutEquivalent]).
     * With [widen], integers with a suffix of [DialectConfig.PortableRules.widerWith] (`unsigned`) take the next wider
     * kind; without, they keep their size and lose the upper half of their range.
     */
    fun portable(type: String, widen: Boolean = true): PortableType? {
        val base = (classify(type) as? TypeCheck.Known)?.base ?: return null
        val portable = rules.portable ?: return null
        // a type with a word argument may have a kind of its own: varchar(max) is text (SQL Server)
        val spelled = spelled(type, base)
        val source = spelled?.let { portable.from[it] } ?: portable.from[base] ?: return null
        val kind = source.kind
        val parts = parts(type)?.takeIf { spelled == null }
        val array = rules.arrays && isArray(type)
        // integer display widths such as int(11) and float precisions such as double(10, 2) mean nothing elsewhere
        val wide = hasWideningSuffix(type)
        val wider = wide && widen
        val loss = source.loss ?: TypeLoss.RANGE.takeIf { wide && !widen }
        // a length without its unit (varchar2(10 char) → 10); the fields of an interval (day(3) to second(2)) mean nothing elsewhere
        val written = if (parts == null || parts.modifiers > 1) null
        else parts.args?.map { a -> if (lengthUnits[base]?.contains(a.substringAfter(' ', "")) == true) a.substringBefore(' ') else a }
        val args = when {
            source.values != null -> values(type)?.let { v ->
                val length = if (source.values == "all") v.sumOf { it.length } + v.size - 1 else v.maxOf { it.length }
                listOf(maxOf(length, 1).toString())
            }
            // the subtype and SRID of a geometry (geometry(point, 4326)) and the element format of a vector (vector(3, float32)) stay behind
            kind == PortableKind.GEOMETRY -> null
            kind == PortableKind.VECTOR -> written?.firstOrNull()?.takeIf { a -> a.all { it.isDigit() } }?.let { listOf(it) }
            else -> written ?: source.arguments
        }
        return when (kind) {
            PortableKind.INT16 -> PortableType(if (wider) PortableKind.INT32 else kind, null, array, loss)
            PortableKind.INT32 -> PortableType(if (wider) PortableKind.INT64 else kind, null, array, loss)
            PortableKind.INT64 -> if (wider) PortableType(PortableKind.DECIMAL, listOf("20"), array, loss) else PortableType(kind, null, array, loss)
            PortableKind.FLOAT32, PortableKind.FLOAT64 -> PortableType(kind, null, array, loss)
            PortableKind.DECIMAL -> PortableType(integerKind(args) ?: kind, args.takeIf { integerKind(it) == null }, array, loss)
            else -> PortableType(kind, args, array, loss)
        }
    }

    /**
     * With [DialectConfig.PortableRules.decimalIntegers], the smallest integer kind that holds every value of a decimal
     * with these arguments: scale 0 and up to 4, 9 or 18 digits (Oracle `number(10)` → int64); otherwise `null`.
     */
    private fun integerKind(args: List<String>?): PortableKind? {
        if (rules.portable?.decimalIntegers != true || args == null || args.size > 2 || args.getOrNull(1)?.let { it == "0" } == false) return null
        val digits = args[0].toIntOrNull() ?: return null
        return when {
            digits <= 4 -> PortableKind.INT16
            digits <= 9 -> PortableKind.INT32
            digits <= 18 -> PortableKind.INT64
            else -> null
        }
    }

    /** The type has a suffix word of [DialectConfig.PortableRules.widerWith], e.g. `int unsigned`. */
    fun hasWideningSuffix(type: String): Boolean {
        val words = rules.portable?.widerWith.orEmpty()
        if (words.isEmpty()) return false
        val known = (classify(type) as? TypeCheck.Known)?.base ?: return false
        val kind = rules.portable?.from?.get(known)?.kind
        return kind in INTEGER_KINDS && parts(type)?.suffixText?.split(' ')?.any { it in words } == true
    }

    /** The choices for [kind] (the configured target first, then its alternatives); empty without a target. */
    fun choices(kind: PortableKind): List<DialectConfig.PortableTarget> = rules.portable?.to?.get(kind)?.choices.orEmpty()

    /**
     * The type of this database for [type]; `null` if the configuration has none for its kind. An array becomes an
     * array of the element type where the database has arrays, otherwise the type for [PortableKind.ARRAY]. [choice]
     * picks one of [choices] (0 = the configured target); out of range means 0.
     */
    fun fromPortable(type: PortableType, choice: Int = 0): TargetType? {
        val kind = if (type.array && !rules.arrays) PortableKind.ARRAY else type.kind
        val all = choices(kind)
        val target = all.getOrNull(choice) ?: all.firstOrNull() ?: return null
        if (kind == PortableKind.ARRAY) return TargetType(target.type, target.loss ?: type.loss)
        val without = target.arguments && type.arguments == null && target.withoutArguments != null
        val spelled = when {
            !target.arguments -> target.type
            type.arguments != null -> withArguments(target.type, "(" + arguments(target.type, type.arguments).joinToString(",") + ")")
            else -> target.withoutArguments ?: target.type
        }
        val loss = target.loss ?: target.withoutArgumentsLoss?.takeIf { without } ?: type.loss
        return TargetType(if (type.array) spelled + rules.arraySuffix else spelled, loss)
    }

    /**
     * [args] for the type [base] of this database: a length beyond the type's range becomes its word argument where it
     * has one (`varchar(10000)` → `varchar(max)` in SQL Server); otherwise unchanged.
     */
    private fun arguments(base: String, args: List<String>): List<String> {
        val key = base.lowercase()
        val word = wordArguments[key]?.firstOrNull() ?: return args
        val max = argumentRanges[key]?.get(1) ?: return args
        return if (args.size == 1 && (args[0].toLongOrNull() ?: return args) > max) listOf(word) else args
    }

    /**
     * The standard expression (`currentTimestamp` …) [sql] spells by [DialectConfig.PortableRules.expressions], case
     * and blanks ignored; `null` if it is none.
     */
    fun standardExpression(sql: String): String? {
        val key = sql.lowercase().replace(WHITESPACE, "").replace(PRECISION, "")
        return rules.portable?.expressions?.entries?.firstOrNull { e -> e.value.any { it.lowercase().replace(WHITESPACE, "") == key } }?.key
    }

    /** How this database writes the standard expression [name]; `null` if it has none. */
    fun expression(name: String): String? = rules.portable?.expressions?.get(name)?.firstOrNull()

    /**
     * [expression] for a column of [type]: with the type's fractional seconds where the database asks for them
     * ([DialectConfig.PortableRules.precisionExpressions]), e.g. `CURRENT_TIMESTAMP(6)` for `datetime(6)`.
     */
    fun expression(name: String, type: String): String? {
        val spelled = expression(name) ?: return null
        if (name !in rules.portable?.precisionExpressions.orEmpty()) return spelled
        val precision = PRECISION_OF.find(type.trim())?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 } ?: return spelled
        return "$spelled($precision)"
    }

    /** [type] with its [arguments]: after the name, but before ` with time zone` (`timestamp(3) with time zone`). */
    private fun withArguments(type: String, arguments: String): String {
        val with = type.indexOf(" with ")
        return if (with < 0) type + arguments else type.substring(0, with) + arguments + type.substring(with)
    }

    /** The type is allowed in a STRICT table (base name without modifiers, any case). */
    fun allowedInStrictTable(type: String): Boolean = type.trim().lowercase() in strictTypes

    private companion object {
        val QUOTED = Regex("""'((?:[^']|'')*+)'""")
        val INTEGER_KINDS = setOf(PortableKind.INT16, PortableKind.INT32, PortableKind.INT64)
        val WHITESPACE = Regex("""\s+""")

        /** A precision after an expression, as in `current_timestamp(6)`. */
        val PRECISION = Regex("""\(\d+\)$""")

        /** The single modifier of a type, as in `datetime(6)`. */
        val PRECISION_OF = Regex("""\(\s*(\d+)\s*\)$""")
        val NUMBER = Regex("-?\\d+")
        private const val STRING = """'([^'\\]|''|\\.)*+'"""
        val STRING_ARGUMENTS = Regex("""$STRING(\s*,\s*$STRING)*+""")
        val MODIFIER_ARGUMENT = Regex("""-?\d+|[a-z_][a-z0-9_]*""")
        val ARRAY_SUFFIX = Regex("""(\s*\[\s*\d*\s*])++$|\s+array(\s*\[\s*\d*\s*])?$""")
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
        if (isPlain(name)) name else rules.quote + name.replace(rules.quote, rules.quote + rules.quote) + rules.quote

    /**
     * [name] needs no quotes: it matches [DialectConfig.Identifiers.plain] and is no reserved word. Letters beyond ASCII
     * (Japanese, umlauts …) count like plain letters, since every supported database takes them unquoted; where the
     * database stores unquoted names in upper case, only those that come back unchanged when lowered again (`ä`,
     * `顧`, but not `Ä` or `ß`). Other characters beyond ASCII (`・`, full-width digits) are quoted.
     */
    fun isPlain(name: String): Boolean =
        name.map { if (it.code < 0x80 || !plainLetter(it)) it else 'a' }.joinToString("").matches(plain) &&
            name.uppercase() !in rules.reserved

    private fun plainLetter(c: Char): Boolean =
        c.isLetter() && (rules.unquotedCase != "upper" || c.toString().uppercase().lowercase() == c.toString())

    /** `schema.name` with both parts quoted as needed; without schema just the name. */
    fun qualify(schema: String?, name: String): String = if (schema.isNullOrBlank()) quote(name) else quote(schema) + "." + quote(name)

    private val backslashEscapes = config.strings.backslashEscapes
    private val nationalPrefix = config.strings.nationalPrefix

    /**
     * SQL string literal; quotes doubled, and backslashes where they start escape sequences (MySQL). With characters
     * beyond ASCII it gets the national prefix where the database needs one to keep them (SQL Server `N'…'`).
     */
    fun literal(text: String): String =
        (nationalPrefix?.takeIf { text.any { it.code >= 0x80 } } ?: "") +
            "'" + (if (backslashEscapes) text.replace("\\", "\\\\") else text).replace("'", "''") + "'"
}

/** Lower case for ASCII letters only, as PostgreSQL folds unquoted names in UTF-8 databases. */
fun String.lowercaseAscii(): String = CharArray(length) { this[it].let { c -> if (c in 'A'..'Z') c + 32 else c } }.concatToString()
