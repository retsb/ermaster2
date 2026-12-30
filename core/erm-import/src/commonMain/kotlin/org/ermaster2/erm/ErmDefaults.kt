package org.ermaster2.erm

import org.ermaster2.model.ColumnDefault

/**
 * Converts ERMaster defaults into [ColumnDefault].
 *
 * ERMaster stores defaults as free text and only decides during DDL export whether they get
 * quotes (DDLCreator.doesNeedQuoteDefaultValue). This heuristic is applied here
 * once so that the new model clearly distinguishes between value and expression.
 */
internal object ErmDefaults {

    /** Symbolic values of the UI (English, Japanese, Korean). */
    private val currentTimeLabels = setOf("<CURRENT TIME>", "<現在日時>", "<현재일자>")
    private val emptyStringLabels = setOf("<EMPTY STRING>", "<空文字>", "<공백>")

    /** A number starting with a digit, in the notation of `BigDecimal`. */
    private val number = Regex("""\d+(\.\d*)?([eE][+-]?\d+)?""")

    fun convert(raw: String, typeId: String, sqlType: ErmSqlType?): ColumnDefault? {
        if (raw.isEmpty()) return null
        if (raw in currentTimeLabels) return ColumnDefault.Expression("CURRENT_TIMESTAMP")
        if (raw in emptyStringLabels) return ColumnDefault.Literal("")

        val quoted = when {
            // unknown type (e.g. jsonb): ERMaster has no type and keeps the value unchanged
            typeId.isBlank() || sqlType == null -> false
            sqlType.kind == ErmTypeKind.NUMBER -> false
            sqlType.kind == ErmTypeKind.TIMESTAMP -> raw.first().isDigit() && !number.matches(raw)
            else -> true
        }
        return if (quoted) ColumnDefault.Literal(raw) else ColumnDefault.Expression(raw)
    }
}
