package org.ermaster2.dialect

import org.ermaster2.model.Database

/** Part of an SQL text that is no plain code, from [start] up to but not including [end]; for coloring it. */
data class SqlSection(val kind: Kind, val start: Int, val end: Int) {
    /** [BODY]: text between dollar signs, with its tags; it usually holds SQL itself. */
    enum class Kind { COMMENT, STRING, NAME, BODY }

    companion object {
        /**
         * The sections of [sql] by the rules of [database], in their order. A body is not entered. One that is never closed
         * reaches to the end of the text, as the database reads it. In a [script], commands of the clients count as comments;
         * a single expression or query has none.
         */
        fun of(sql: String, database: Database, script: Boolean): List<SqlSection> = buildList {
            SqlText.scan(sql, database, strings = false, script) { kind, start, end -> add(SqlSection(kind, start, end)) }
        }
    }
}
