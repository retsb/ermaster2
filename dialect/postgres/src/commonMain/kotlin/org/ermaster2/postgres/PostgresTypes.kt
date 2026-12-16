package org.ermaster2.postgres

import org.ermaster2.model.Diagram

/** Type suggestions for column input: types already used in the diagram, then PostgreSQL's built-in types. */
object PostgresTypes {

    /** Built-in types in the spelling the DDL generator writes, roughly ordered by how common they are. */
    val BUILT_IN: List<String> = listOf(
        "bigint", "integer", "smallint", "text", "varchar", "boolean", "numeric", "date", "timestamp", "timestamptz",
        "uuid", "jsonb", "json", "bytea", "double precision", "real", "char", "time", "timetz", "interval",
        "bigserial", "serial", "smallserial", "money", "inet", "cidr", "macaddr", "macaddr8", "xml",
        "tsvector", "tsquery", "bit", "varbit", "point", "line", "lseg", "box", "path", "polygon", "circle",
        "int4range", "int8range", "numrange", "daterange", "tsrange", "tstzrange",
        "int4multirange", "int8multirange", "nummultirange", "datemultirange", "tsmultirange", "tstzmultirange",
        "oid", "regclass", "pg_lsn", "pg_snapshot", "jsonpath",
    )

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
        val all = (used + BUILT_IN).distinctBy { it.lowercase() }.filter { it.lowercase() != q }
        val prefix = all.filter { it.lowercase().startsWith(q) }
        val inner = all.filter { q in it.lowercase() && it !in prefix }
        return (prefix + inner).take(limit)
    }
}
