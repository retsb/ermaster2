package org.ermaster2.dialect

import org.ermaster2.model.Database
import org.ermaster2.model.Diagram

/**
 * What the functions return that the model's own SQL creates (PostgreSQL), read from `RETURNS`; for the columns of a view
 * that reads from one. In the other databases the columns stand in the body of the function, if there are such functions at all.
 */
internal class OwnSqlFunctions private constructor(private val routines: Map<String, List<Routine>>, private val types: Map<String, List<OwnType>>) {

    /** Column of a result; [type] as written, `null` if it is none (`t.x%TYPE`). */
    data class Field(val name: String, val type: String?)

    sealed interface Result {
        /** `RETURNS TABLE (…)`, or a type of several columns. */
        data class Fields(val fields: List<Field>) : Result

        /** One value, or one per row. */
        data class Value(val type: String) : Result

        /**
         * No built-in type: a table or view of the model by schema and name, or a type its own SQL creates ([own]: what that stands for).
         * [ownFirst]: the type has just this schema (or both have none), so no table can have the name there.
         */
        data class Named(val schema: String?, val name: String, val own: Result? = null, val ownFirst: Boolean = false) : Result

        /** `record`, output parameters … */
        data object Unknown : Result
    }

    /** [fields] of a composite type; no [composite]: an enum, a domain … */
    private data class OwnType(val schema: String?, val name: String, val composite: Boolean, val fields: List<Field>?)

    private data class Routine(val schema: String?, val name: String, val result: Result)

    /** What [name] returns; `null` if the model does not create it or several functions of this name differ in it. */
    fun result(schema: String?, name: String): Result? {
        val named = routines[name].orEmpty()
        // without a schema on one side the search path decides, which the model does not know
        val found = named.filter { it.schema == schema }.ifEmpty { named.filter { it.schema == null || schema == null } }
        val written = found.map { it.result }.distinct().singleOrNull() ?: return null
        if (written !is Result.Named) return written
        val candidates = types[written.name].orEmpty()
        val exact = candidates.filter { it.schema == written.schema }
        val type = exact.ifEmpty { candidates.filter { it.schema == null || written.schema == null } }.distinct().singleOrNull() ?: return written
        val own = if (type.composite) type.fields?.let { Result.Fields(it) } ?: Result.Unknown
        else Result.Value(listOfNotNull(written.schema, written.name).joinToString(".") { quoted(it) })
        return written.copy(own = own, ownFirst = exact.isNotEmpty())
    }

    private fun quoted(name: String) = if (PLAIN.matches(name)) name else "\"${name.replace("\"", "\"\"")}\""

    companion object {
        // possessive: while a quote is not closed yet, the rest of the script stands behind it, and the stack would not suffice
        private const val PART = """(?:"[^"]*+(?:""[^"]*+)*+"|[\p{L}_][\p{L}\p{N}_$]*)"""
        private const val NAME = """$PART(?:\s*\.\s*$PART)?"""
        private val PARTS = Regex(PART)
        private val PLAIN = Regex("[a-z_][a-z0-9_]*")
        private val FUNCTION = Regex("""\bCREATE\s+(?:OR\s+REPLACE\s+)?FUNCTION\s+($NAME)\s*\(""", RegexOption.IGNORE_CASE)
        private val TYPE = Regex("""\bCREATE\s+(?:TYPE|DOMAIN)\s+($NAME)(\s+AS\s*\()?""", RegexOption.IGNORE_CASE)
        private val RETURNS_TABLE = Regex("""\s*RETURNS\s+TABLE\s*\(""", RegexOption.IGNORE_CASE)

        /** The type is described from its start: a search for the word behind it would be slow while that is typed. */
        private val RETURNS = Regex(
            """\s*RETURNS\s+(?:SETOF\s+)?((double\s+precision|(?:national\s+)?char(?:acter)?\s+varying|bit\s+varying|national\s+char(?:acter)?|$NAME)(?:\s*\([^()]*\))?(?:\s+with(?:out)?\s+time\s+zone)?((?:\s*\[\s*+\d*+\s*+\]|\s+ARRAY\b)*+))(\s*%)?""",
            RegexOption.IGNORE_CASE,
        )
        private val OUTPUT = Regex("""(?:$PART )?(?:IN )?(?:OUT|INOUT) .*""", RegexOption.IGNORE_CASE)
        private val FIELD = Regex("""($PART) ?(.+)""")
        private val COLLATE = Regex(""" COLLATE .*""", RegexOption.IGNORE_CASE)
        private val BLANKS = Regex(""""[^"]*+"|\s++""")
        private val MODIFIER = Regex("""\s*\([^)]*\)""")
        private val PSEUDO_TYPES = setOf(
            "record", "trigger", "event_trigger", "void", "any", "anyelement", "anyarray", "anynonarray", "anyenum", "anyrange", "anymultirange",
            "anycompatible", "anycompatiblearray", "anycompatiblenonarray", "anycompatiblerange", "anycompatiblemultirange",
        )

        fun of(d: Diagram): OwnSqlFunctions {
            if (d.database != Database.POSTGRESQL) return OwnSqlFunctions(emptyMap(), emptyMap())
            val typeSystem = DialectConfig.of(d.database).typeSystem
            val code = d.sqlBlocks.map { SqlText.withoutComments(it.sql, d.database, strings = true) }
            val types = code.flatMap { c ->
                TYPE.findAll(c).map { m ->
                    val name = names(m.groupValues[1])
                    val composite = m.groupValues[2].isNotEmpty()
                    val fields = if (composite) closing(c, m.range.last)?.let { fields(c.substring(m.range.last + 1, it)) } else null
                    OwnType(name.dropLast(1).lastOrNull(), name.last(), composite, fields)
                }
            }
            val routines = code.flatMap { c ->
                FUNCTION.findAll(c).mapNotNull { m ->
                    val end = closing(c, m.range.last) ?: return@mapNotNull null
                    val name = names(m.groupValues[1])
                    Routine(name.dropLast(1).lastOrNull(), name.last(), returned(c, c.substring(m.range.last + 1, end), end + 1, typeSystem))
                }
            }
            return OwnSqlFunctions(routines.groupBy { it.name }, types.groupBy { it.name })
        }

        private fun returned(code: String, parameters: String, from: Int, types: TypeSystem): Result {
            RETURNS_TABLE.matchAt(code, from)?.let { m ->
                val end = closing(code, m.range.last) ?: return Result.Unknown
                // PostgreSQL drops the modifiers of parameters and results: varchar(20) → varchar
                return Result.Fields(fields(code.substring(m.range.last + 1, end))?.map { it.copy(type = it.type?.replace(MODIFIER, "")) } ?: return Result.Unknown)
            }
            val m = RETURNS.matchAt(code, from) ?: return Result.Unknown
            val (written, base, array, reference) = m.destructured
            // with output parameters their names would be the names of the columns
            if (reference.isNotEmpty() || split(parameters).any { OUTPUT.matches(it) }) return Result.Unknown
            val type = type(written).replace(MODIFIER, "")
            if (type in PSEUDO_TYPES) return Result.Unknown
            if (array.isNotEmpty() || types.classify(type) is TypeCheck.Known) return Result.Value(type)
            val name = names(base)
            return Result.Named(name.dropLast(1).lastOrNull(), name.last())
        }

        /** `null` if one cannot be read, e.g. while it is typed: without it the view would lose the column. */
        private fun fields(list: String): List<Field>? = split(list).map { part ->
            val m = FIELD.matchEntire(part.replace(COLLATE, "")) ?: return null
            // `ab` is no `a` of the type `b`
            if (!m.groupValues[1].endsWith('"') && part.getOrNull(m.groupValues[1].length) != ' ') return null
            Field(names(m.groupValues[1]).single(), type(m.groupValues[2]).takeIf { '%' !in it })
        }

        /** As the types of the model are written: lower case, single blanks. */
        private fun type(written: String): String = singleBlanks(written).replace(" [", "[").let { if ('"' in it) it else it.lowercaseAscii() }

        private fun singleBlanks(sql: String): String = sql.trim().replace(BLANKS) { if (it.value.startsWith('"')) it.value else " " }

        /** The parts of a name as PostgreSQL stores them. */
        private fun names(name: String): List<String> = PARTS.findAll(name).map { if (it.value.startsWith('"')) it.value.removeSurrounding("\"").replace("\"\"", "\"") else it.value.lowercaseAscii() }.toList()

        /** Where the parenthesis at [open] is closed. */
        private fun closing(code: String, open: Int): Int? {
            var depth = 0
            var quoted = false
            for (k in open until code.length) {
                when (code[k]) {
                    '"' -> quoted = !quoted
                    '(' -> if (!quoted) depth++
                    ')' -> if (!quoted && --depth == 0) return k
                }
            }
            return null
        }

        /** [list] at its commas, not at those in parentheses or quotes; the parts with single blanks. */
        private fun split(list: String): List<String> {
            val parts = mutableListOf<String>()
            var depth = 0
            var quoted = false
            var from = 0
            list.forEachIndexed { k, c ->
                when (c) {
                    '"' -> quoted = !quoted
                    '(', '[' -> if (!quoted) depth++
                    ')', ']' -> if (!quoted) depth--
                    ',' -> if (!quoted && depth == 0) { parts += list.substring(from, k); from = k + 1 }
                }
            }
            return (parts + list.substring(from)).map { singleBlanks(it) }.filter { it.isNotEmpty() }
        }
    }
}
