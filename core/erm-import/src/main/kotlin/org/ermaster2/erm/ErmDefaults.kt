package org.ermaster2.erm

import org.ermaster2.model.ColumnDefault

/**
 * Wandelt ERMaster-Defaults in [ColumnDefault] um.
 *
 * ERMaster speichert Defaults als Freitext und entscheidet erst beim DDL-Export, ob sie in
 * Anführungszeichen kommen (DDLCreator.doesNeedQuoteDefaultValue). Diese Heuristik wird hier
 * einmalig angewendet, damit das neue Modell eindeutig zwischen Wert und Ausdruck unterscheidet.
 */
internal object ErmDefaults {

    /** Symbolische Werte der Oberfläche (englisch, japanisch, koreanisch). */
    private val currentTimeLabels = setOf("<CURRENT TIME>", "<現在日時>", "<현재일자>")
    private val emptyStringLabels = setOf("<EMPTY STRING>", "<空文字>", "<공백>")

    fun convert(raw: String, typeId: String, sqlType: ErmSqlType?): ColumnDefault? {
        if (raw.isEmpty()) return null
        if (raw in currentTimeLabels) return ColumnDefault.Expression("CURRENT_TIMESTAMP")
        if (raw in emptyStringLabels) return ColumnDefault.Literal("")

        val quoted = when {
            // Typ unbekannt (z. B. jsonb): ERMaster kennt keinen Typ und übernimmt den Wert unverändert
            typeId.isBlank() || sqlType == null -> false
            sqlType.kind == ErmTypeKind.NUMBER -> false
            sqlType.kind == ErmTypeKind.TIMESTAMP -> raw.first().isDigit() && raw.toBigDecimalOrNull() == null
            else -> true
        }
        return if (quoted) ColumnDefault.Literal(raw) else ColumnDefault.Expression(raw)
    }
}
