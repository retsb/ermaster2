package org.ermaster2.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/** Einfache Syntaxhervorhebung für die DDL-Vorschau: Kommentare, Zeichenketten, Schlüsselwörter. */
object SqlHighlighter {

    private val KEYWORD = SpanStyle(color = Color(0xFF1A4FA0), fontWeight = FontWeight.SemiBold)
    private val STRING = SpanStyle(color = Color(0xFF2E7D32))
    private val COMMENT = SpanStyle(color = Color(0xFF8A8A8A), fontStyle = FontStyle.Italic)
    private val IDENTIFIER = SpanStyle(color = Color(0xFF6A1B9A))

    /** Block- und Zeilenkommentare, Zeichenketten mit '' als Escape, gequotete Bezeichner, Wörter. */
    private val TOKEN = Regex("""/\*.*?\*/|--[^\n]*|'(?:[^']|'')*'|"(?:[^"]|"")*"|[A-Za-z_][A-Za-z0-9_$]*""", RegexOption.DOT_MATCHES_ALL)

    private val KEYWORDS = """
        ACTION ADD ALTER ALWAYS AS ASC BY CASCADE CHECK COLLATE COLUMN COMMENT CONSTRAINT CREATE DEFAULT DEFERRABLE
        DEFERRED DELETE DESC DISTINCT DROP EXISTS FOREIGN GENERATED IDENTITY IF IMMEDIATE INCLUDE INDEX INITIALLY
        IS KEY NO NOT NULL NULLS ON PRIMARY REFERENCES RESTRICT SCHEMA SET TABLE UNIQUE UPDATE USING WHERE WITH
    """.trim().split(Regex("""\s+""")).toSet()

    fun highlight(sql: String): AnnotatedString = buildAnnotatedString {
        var last = 0
        for (m in TOKEN.findAll(sql)) {
            append(sql, last, m.range.first)
            val text = m.value
            val style = when {
                text.startsWith("/*") || text.startsWith("--") -> COMMENT
                text.startsWith("'") -> STRING
                text.startsWith("\"") -> IDENTIFIER
                text.uppercase() in KEYWORDS && text == text.uppercase() -> KEYWORD
                else -> null
            }
            if (style == null) append(text) else withStyle(style) { append(text) }
            last = m.range.last + 1
        }
        append(sql, last, sql.length)
    }
}
