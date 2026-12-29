package org.ermaster2.app

import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.SqlSection
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.model.Database

/** Simple syntax highlighting for the DDL preview and the fields with SQL: comments, strings, names in quotes, keywords, numbers, functions. */
object SqlHighlighter {

    /** Numbers and words; variables (`@table`) and temporary tables (`#order`) as a whole: these are no keywords. */
    private val WORD = Regex("""[\p{L}_@#][\p{L}\p{N}_@#$]*+|0[xX][0-9a-fA-F]++|\d++(?:\.\d++)?+(?:[eE][+-]?\d++)?+""")

    /** Behind these the name before a parenthesis is that of a table or of a list of columns: `INSERT INTO t(a)`, `f() AS t(a)`; or a part of a type: `interval day(3) to second(2)`. */
    private val BEFORE_COLUMNS = setOf("TABLE", "INTO", "REFERENCES", "AS", "WITH", "RECURSIVE", "EXISTS", "VIEW", "TYPE", "INDEX", "INTERVAL", "TO")

    /** Keywords: [anyCase] also in lower case, [upperCase] only in upper case, because they are usual names as well (`key`, `comment`). */
    class Words(val upperCase: Set<String>, val anyCase: Set<String> = emptySet()) {
        internal fun isKeyword(word: String): Boolean {
            val upper = word.uppercase()
            return upper in anyCase || (word == upper && upper in upperCase)
        }
    }

    /** Standard SQL that nobody takes for a name; the reserved words of the database come on top. */
    private val CLEAR = words(
        """
        SELECT FROM WHERE JOIN INNER LEFT RIGHT FULL OUTER CROSS ON AS AND OR NOT NULL IS IN LIKE BETWEEN EXISTS CASE WHEN THEN ELSE END
        GROUP ORDER BY ASC DESC HAVING UNION ALL DISTINCT INTERSECT EXCEPT OVER PARTITION WITH RECURSIVE INSERT INTO VALUES UPDATE SET DELETE CREATE ALTER DROP
        GRANT REVOKE TRUE FALSE USING CAST FUNCTION PROCEDURE TRIGGER RETURNS RETURN REPLACE BEGIN DECLARE EXECUTE
        """,
    )

    /** Words of queries, routines, types and privileges, which the export does not write itself (so they are not in the configuration). */
    private val USUAL = words(
        """
        LIMIT OFFSET FETCH FIRST NEXT ONLY FILTER WINDOW LATERAL RETURNING LANGUAGE BEFORE AFTER INSTEAD OF EACH ROW ROWS
        STATEMENT FOR TYPE ENUM DOMAIN SEQUENCE VIEW MATERIALIZED START INCREMENT CACHE CYCLE ROLE USER POLICY OWNER TO PUBLIC PRIVILEGES USAGE OPTION
        STABLE IMMUTABLE VOLATILE DETERMINISTIC STRICT SECURITY DEFINER INVOKER SETOF IF ELSIF ELSEIF LOOP WHILE EXIT RAISE EXCEPTION PERFORM OUT INOUT
        NEW OLD PACKAGE BODY EXEC CALL DO GO MERGE MATCHED INTERVAL AT TIME ZONE CURRENT_DATE CURRENT_TIME CURRENT_TIMESTAMP CURRENT_USER
        """,
    )

    /** Never functions, also where they have no color, as in the preview of the export; types not every configuration lists by this name. */
    private val NO_FUNCTION = CLEAR + USUAL - setOf("LEFT", "RIGHT", "REPLACE", "IF") + words("KEY PRIMARY FOREIGN UNIQUE CHECK INCLUDE CHAR NCHAR VARCHAR NVARCHAR VARYING NUMERIC DECIMAL")

    private fun words(text: String) = text.trim().split(Regex("\\s+")).toSet()

    /** Keywords for a field in which the user writes SQL for the database of [config]. */
    fun fieldWords(config: DialectConfig) = Words(upperCase = config.keywords + USUAL, anyCase = CLEAR + config.identifiers.reserved)

    /** The whole [sql] of a script for [database], in the [colors] of the current theme. */
    fun highlight(sql: String, database: Database, colors: ExtraColors = LightExtraColors): AnnotatedString = buildAnnotatedString {
        append(sql)
        style(sql, database, Words(DialectConfig.of(database).keywords), colors, script = true) { style, start, end -> addStyle(style, start, end) }
    }

    /** Calls [add] for every section of [sql] that has a color; [script]: statements, among which commands of the clients may stand. */
    internal fun style(sql: String, database: Database, words: Words, colors: ExtraColors, script: Boolean, add: (SpanStyle, Int, Int) -> Unit) {
        val keyword = SpanStyle(color = colors.sqlKeyword, fontWeight = FontWeight.SemiBold)
        val string = SpanStyle(color = colors.sqlString)
        val comment = SpanStyle(color = colors.sqlComment, fontStyle = FontStyle.Italic)
        val identifier = SpanStyle(color = colors.sqlIdentifier)
        val number = SpanStyle(color = colors.sqlNumber)
        val function = SpanStyle(color = colors.sqlFunction)
        val typeSystem = DialectConfig.of(database).typeSystem
        // varchar(20) is no function, nor is enum('a'), which is no valid type without its values; the same few types occur again and again
        val types = HashMap<String, Boolean>()
        fun isType(word: String) = types.getOrPut(word.lowercase()) { typeSystem.classify(word).let { it is TypeCheck.Known || it == TypeCheck.Invalid } }

        fun code(part: String, offset: Int) {
            var before = ""
            var index = false

            fun plain(from: Int, to: Int) {
                var end = from
                // only up to the next section: with few words in the text each search would run through the rest of it
                for (m in WORD.findAll(part.substring(from, to))) {
                    val start = from + m.range.first
                    val next = start + m.value.length
                    // behind a dot stands a name: t.user
                    val qualified = part.getOrNull(start - 1) == '.'
                    for (k in end until start) {
                        if (!qualified && !part[k].isWhitespace()) before = ""
                        if (part[k] == ';') index = false
                    }
                    val word = m.value.uppercase()
                    // CREATE INDEX i ON t(a), but JOIN t ON lower(a) = b
                    val columns = before in BEFORE_COLUMNS || (index && before == "ON")
                    val style = when {
                        m.value[0].isDigit() -> number
                        !qualified && words.isKeyword(m.value) -> keyword
                        part.getOrNull(next) == '(' && !columns && (qualified || (word !in NO_FUNCTION && !isType(m.value))) -> function
                        else -> null
                    }
                    if (style != null) add(style, offset + start, offset + next)
                    // in app.f the word before is the one before app
                    if (part.getOrNull(next) != '.') before = word
                    if (word == "INDEX") index = true
                    end = next
                }
            }
            var last = 0
            for (s in SqlSection.of(part, database, script)) {
                plain(last, s.start)
                last = s.end
                // "app".t stands behind the same word as t
                if (s.kind != SqlSection.Kind.NAME) before = ""
                when (s.kind) {
                    SqlSection.Kind.COMMENT -> add(comment, offset + s.start, offset + s.end)
                    SqlSection.Kind.STRING -> add(string, offset + s.start, offset + s.end)
                    SqlSection.Kind.NAME -> add(identifier, offset + s.start, offset + s.end)
                    // the text between the tags is colored like other SQL
                    SqlSection.Kind.BODY -> {
                        val tag = part.substring(s.start, part.indexOf('$', s.start + 1) + 1)
                        val closed = s.end - s.start >= 2 * tag.length && part.startsWith(tag, s.end - tag.length)
                        val end = if (closed) s.end - tag.length else s.end
                        add(string, offset + s.start, offset + s.start + tag.length)
                        code(part.substring(s.start + tag.length, end), offset + s.start + tag.length)
                        if (closed) add(string, offset + end, offset + s.end)
                    }
                }
            }
            plain(last, part.length)
        }
        code(sql, 0)
    }
}

/** Longer texts stay plain while they are edited: the coloring runs with every key. */
internal const val MAX_COLORED_SQL = 50_000

/** Colors the SQL of a field ([CompactField]); the text itself, the cursor and undo are not touched. [script]: statements, not a single expression or query. */
@Composable
internal fun sqlColors(editor: EditorState, script: Boolean = false): OutputTransformation {
    val database = editor.diagram.database
    val colors = extraColors
    return remember(database, colors, script) {
        val words = SqlHighlighter.fieldWords(DialectConfig.of(database))
        OutputTransformation { if (length <= MAX_COLORED_SQL) SqlHighlighter.style(asCharSequence().toString(), database, words, colors, script) { style, start, end -> addStyle(style, start, end) } }
    }
}
