package org.ermaster2.render

import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Note
import org.ermaster2.model.Table
import org.jetbrains.skia.Data
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Typeface
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Fallback for characters the main typeface lacks. The fonts come from the web viewer's resources (Noto Sans and the
 * Noto Sans JP subset), so that the results do not depend on the fonts installed on the machine.
 */
class TextFontTest {

    private val outDir: Path = Files.createDirectories(Path.of("build/test-output"))

    private fun typeface(file: String): Typeface =
        FontMgr.default.makeFromData(Data.makeFromBytes(Files.readAllBytes(Path.of("../web/src/wasmJsMain/composeResources/files", file))))!!

    private val latin = typeface("NotoSans-Regular.ttf")
    private val latinBold = typeface("NotoSans-Bold.ttf")
    private val japanese = typeface("NotoSansJP-Regular.ttf")

    private fun runs(font: TextFont, text: String): List<Pair<String, Font>> =
        buildList { font.forEachRun(text) { start, end, f -> add(text.substring(start, end) to f) } }

    private val style = DiagramStyle(typeface = latin, boldTypeface = latinBold, fallbackTypefaces = listOf(japanese), systemFallback = false)

    @Test
    fun `Latin text is one run in the main font`() {
        val font = style.font
        val runs = runs(font, "customer_id bigint (NN)")
        assertEquals(1, runs.size)
        assertSame(font.font, runs.single().second)
        assertEquals(font.font.measureTextWidth("customer_id bigint (NN)"), font.textWidth("customer_id bigint (NN)"))
    }

    @Test
    fun `characters missing in the main typeface are taken from the fallback`() {
        val font = style.font
        val runs = runs(font, "顧客テーブル customer")
        assertEquals(listOf("顧客テーブル", " customer"), runs.map { it.first })
        assertEquals("Noto Sans JP", runs[0].second.typeface!!.familyName)
        assertSame(font.font, runs[1].second)
        // Japanese characters are full width: one em (the font size) each, not the width of a missing-glyph box
        assertEquals(6 * 13f, font.textWidth("顧客テーブル"), 0.5f)
        assertEquals(font.textWidth("顧客テーブル") + font.textWidth(" customer"), font.textWidth("顧客テーブル customer"))
    }

    @Test
    fun `a regular fallback is emboldened in the bold header font`() {
        val run = runs(style.headerFont, "顧客").single().second
        assertEquals("Noto Sans JP", run.typeface!!.familyName)
        assertTrue(run.isEmboldened)
        assertFalse(runs(style.font, "顧客").single().second.isEmboldened)
    }

    @Test
    fun `without any fallback the characters stay in the main font`() {
        val font = TextFont(Font(latin, 13f), systemFallback = false)
        assertEquals(1, runs(font, "顧客 customer").size)
    }

    @Test
    fun `surrogate pairs and variation selectors stay in one run`() {
        // U+20BB7 (a kanji outside the BMP, not in the subset) followed by a variation selector
        val font = TextFont(Font(latin, 13f), systemFallback = false)
        assertEquals(listOf("a\uD842\uDFB7\uFE00b"), runs(font, "a\uD842\uDFB7\uFE00b").map { it.first })
    }

    @Test
    fun `the system fonts are searched when no fallback is given`() {
        val system = FontMgr.default.matchFamilyStyleCharacter(null, FontStyle.NORMAL, arrayOf("ja"), '顧'.code)
        assumeTrue(system != null, "no font with Japanese characters on this machine")
        val font = TextFont(Font(latin, 13f), languages = listOf("ja"))
        val runs = runs(font, "顧客 customer")
        assertEquals(listOf("顧客", " customer"), runs.map { it.first })
        assertTrue(runs[0].second.typeface!!.getUTF32Glyph('顧'.code) != 0.toShort())
    }

    @Test
    fun `tables are wide enough for Japanese names`() {
        val table = Table("t", "顧客マスタ", Bounds(0, 0), columns = listOf(Column("c", "顧客番号", "bigint")))
        val box = DiagramLayout.compute(Diagram(listOf(table)), style).tables.getValue("t")
        assertTrue(box.rect.width >= style.headerFont.textWidth("顧客マスタ") + 2 * style.padding)
        assertTrue(box.rect.width >= style.font.textWidth(box.rows[0].text) + style.rowIndent)
    }

    @Test
    fun `Japanese notes without spaces are wrapped between characters`() {
        val text = "このテーブルは顧客の基本情報を保持します。住所と連絡先は別のテーブルで管理し、履歴は残しません。"
        val note = Note("n", text, Bounds(0, 0, width = 160))
        val box = DiagramLayout.compute(Diagram(notes = listOf(note)), style).notes.single()
        assertTrue(box.lines.size > 2, "lines: ${box.lines}")
        assertEquals(text, box.lines.joinToString(""))
        val maxWidth = 160 - 2 * style.padding - style.noteFold / 2
        box.lines.forEach { assertTrue(style.font.textWidth(it) <= maxWidth, "too wide: $it") }
        // kinsoku: no line starts with closing punctuation
        box.lines.drop(1).forEach { assertFalse(it.first() in "、。", "line starts with punctuation: $it") }
    }

    @Test
    fun `combining marks stay with their base character`() {
        // decomposed kana (が = か + U+3099) and an accent: the mark must not start a run of its own
        val font = TextFont(Font(latin, 13f), listOf(japanese), systemFallback = false)
        assertEquals(listOf("e\u0301 ", "か\u3099"), runs(font, "e\u0301 か\u3099").map { it.first })
    }

    @Test
    fun `no line of a Japanese note ends with an opening bracket`() {
        val text = "顧客の区分は「法人」「個人」「団体」のいずれかで、詳細は（別表）を参照してください。"
        for (width in 100..220 step 7) {
            val box = DiagramLayout.compute(Diagram(notes = listOf(Note("n", text, Bounds(0, 0, width = width)))), style).notes.single()
            assertEquals(text, box.lines.joinToString(""))
            box.lines.dropLast(1).forEach { assertFalse(it.last() in "「（", "width $width, line ends with a bracket: $it") }
            box.lines.drop(1).forEach { assertFalse(it.first() in "」）、。", "width $width, line starts with punctuation: $it") }
        }
    }

    @Test
    fun `long words in Latin notes are wrapped as well`() {
        val note = Note("n", "see https://example.com/a/very/long/path/that/does/not/fit/on/one/line", Bounds(0, 0, width = 120))
        val box = DiagramLayout.compute(Diagram(notes = listOf(note)), style).notes.single()
        val maxWidth = 120 - 2 * style.padding - style.noteFold / 2
        assertTrue(box.lines.size > 2, "lines: ${box.lines}")
        box.lines.forEach { assertTrue(style.font.textWidth(it) <= maxWidth, "too wide: $it") }
    }

    @Test
    fun `PNG and SVG export draw Japanese names and notes`() {
        val diagram = Diagram(
            tables = listOf(
                Table(
                    "t", "顧客マスタ", Bounds(20, 20),
                    columns = listOf(
                        Column("c1", "顧客番号", "bigint", notNull = true, primaryKey = true),
                        Column("c2", "氏名", "varchar(100)", notNull = true),
                        Column("c3", "メールアドレス", "varchar(255)"),
                    ),
                ),
            ),
            notes = listOf(Note("n", "顧客の基本情報。住所は別テーブルで管理します。", Bounds(260, 20, width = 160))),
        )
        val renderer = DiagramRenderer(style)
        val png = ImageExport.png(diagram, scale = 2f, renderer = renderer)
        Files.write(outDir.resolve("japanese.png"), png)
        val svg = ImageExport.svg(diagram, renderer).decodeToString()
        Files.writeString(outDir.resolve("japanese.svg"), svg)
        assertContains(svg, "顧客マスタ")
        assertContains(svg, "Noto Sans JP")
    }
}
