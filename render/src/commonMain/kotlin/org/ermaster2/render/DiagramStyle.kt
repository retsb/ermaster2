package org.ermaster2.render

import org.jetbrains.skia.Color
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Typeface

/**
 * Look of the diagram: fonts, metrics and colors.
 * The metrics are chosen so that tables come out about as large as in ERMaster and
 * existing layouts from .erm files stay free of overlaps.
 */
class DiagramStyle(
    fontFamily: String = "sans-serif",
    /** Typefaces to use instead of looking up [fontFamily] (the browser has no system fonts). */
    typeface: Typeface? = null,
    boldTypeface: Typeface? = null,
    fontSize: Float = 13f,
    val headerHeight: Float = 26f,
    val rowHeight: Float = 22f,
    val bottomPadding: Float = 8f,
    val padding: Float = 8f,
    /** Space to the left of the column text (for the key symbol). */
    val rowIndent: Float = 28f,
    val minTableWidth: Float = 120f,
    val cornerRadius: Float = 6f,
    val minNoteWidth: Float = 80f,
    val maxNoteWidth: Float = 320f,
    val noteLineHeight: Float = 18f,
    val noteFold: Float = 12f,
    val selfLoopDistance: Float = 24f,
    /** Distance of a computed category area from its elements. */
    val categoryMargin: Float = 16f,
    val colors: Colors = Colors(),
) {
    val font: Font = Font(typeface ?: FontMgr.default.matchFamilyStyle(fontFamily, FontStyle.NORMAL), fontSize)
    val headerFont: Font = Font(boldTypeface ?: FontMgr.default.matchFamilyStyle(fontFamily, FontStyle.BOLD), fontSize)

    data class Colors(
        val background: Int = Color.WHITE,
        /** Header if the table has no color of its own. */
        val defaultHeader: Int = Color.makeRGB(0x5B, 0x6E, 0xC4),
        /** Header of a view without a color of its own. */
        val defaultViewHeader: Int = Color.makeRGB(0x2F, 0x8C, 0x86),
        val tableFill: Int = Color.WHITE,
        val tableBorder: Int = Color.makeRGB(0x55, 0x5E, 0x70),
        val text: Int = Color.makeRGB(0x22, 0x22, 0x22),
        val primaryKeyText: Int = Color.makeRGB(0xC6, 0x28, 0x28),
        val foreignKeyText: Int = Color.makeRGB(0x2E, 0x7D, 0x32),
        val primaryKeyIcon: Int = Color.makeRGB(0xE0, 0xA8, 0x00),
        val foreignKeyIcon: Int = Color.makeRGB(0x8A, 0x8A, 0x8A),
        val line: Int = Color.makeRGB(0x30, 0x30, 0x30),
        val defaultNote: Int = Color.makeRGB(0xFF, 0xF4, 0xB8),
        val selection: Int = Color.makeRGB(0x1E, 0x88, 0xE5),
        /** Halo around new or changed elements (external change of the file). */
        val changeHighlight: Int = Color.makeARGB(0x70, 0x43, 0xC0, 0x5A),
        /** Halo around the hits of the search. */
        val searchHighlight: Int = Color.makeARGB(0x90, 0xFF, 0xB3, 0x00),
        /** Highlight of the referenced columns of a selected relationship. */
        val referencedHighlight: Int = Color.makeRGB(0xFF, 0xD6, 0xD6),
        /** Highlight of the FK columns of a selected relationship. */
        val referencingHighlight: Int = Color.makeRGB(0xD4, 0xF5, 0xD4),
        val defaultCategory: Int = Color.makeRGB(0xB0, 0xB8, 0xD0),
        /** Opacity of the category areas (0–255). */
        val categoryAlpha: Int = 0x70,
    )
}
