package org.ermaster2.app

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/** Simple syntax highlighting for the DDL preview: comments, strings, keywords. */
object SqlHighlighter {

    /** Block and line comments, strings with '' as escape, quoted identifiers, words. */
    private val TOKEN = Regex("""/\*.*?\*/|--[^\n]*|'(?:[^']|'')*'|"(?:[^"]|"")*"|[A-Za-z_][A-Za-z0-9_$]*""", RegexOption.DOT_MATCHES_ALL)

    /** [keywords]: upper-case words of the database (configuration file, "keywords"); [colors] of the current theme. */
    fun highlight(sql: String, keywords: Set<String>, colors: ExtraColors = LightExtraColors): AnnotatedString = buildAnnotatedString {
        val keyword = SpanStyle(color = colors.sqlKeyword, fontWeight = FontWeight.SemiBold)
        val string = SpanStyle(color = colors.sqlString)
        val comment = SpanStyle(color = colors.sqlComment, fontStyle = FontStyle.Italic)
        val identifier = SpanStyle(color = colors.sqlIdentifier)
        var last = 0
        for (m in TOKEN.findAll(sql)) {
            append(sql, last, m.range.first)
            val text = m.value
            val style = when {
                text.startsWith("/*") || text.startsWith("--") -> comment
                text.startsWith("'") -> string
                text.startsWith("\"") -> identifier
                text.uppercase() in keywords && text == text.uppercase() -> keyword
                else -> null
            }
            if (style == null) append(text) else withStyle(style) { append(text) }
            last = m.range.last + 1
        }
        append(sql, last, sql.length)
    }
}
