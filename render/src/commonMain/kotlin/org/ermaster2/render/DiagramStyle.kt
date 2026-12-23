package org.ermaster2.render

import org.jetbrains.skia.Color
import org.jetbrains.skia.Font
import org.jetbrains.skia.Typeface

/**
 * Look of the diagram: fonts, metrics and colors.
 * The metrics are chosen so that tables come out about as large as in ERMaster and
 * existing layouts from .erm files stay free of overlaps.
 */
class DiagramStyle(
    /** Typefaces to use instead of the bundled ones ([bundledTypeface]); the web viewer has to load them first. */
    typeface: Typeface? = null,
    boldTypeface: Typeface? = null,
    /**
     * Typefaces for characters the main typeface lacks (e.g. Japanese), tried before the system's fonts;
     * in the bold header a regular fallback is emboldened.
     */
    fallbackTypefaces: List<Typeface> = emptyList(),
    /** Whether the system's fonts are searched for characters no other typeface has (not in the browser: it has none). */
    systemFallback: Boolean = true,
    /** Language hints (BCP 47) for picking a system font, e.g. "ja" for Japanese rather than Chinese glyph forms. */
    fallbackLanguages: List<String> = emptyList(),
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
    /** Distance between nested self relationship loops of one table; also the least distance of a loop from its table. */
    val selfLoopSpacing: Float = 16f,
    /** Distance of a computed category area from its elements. */
    val categoryMargin: Float = 16f,
    val colors: Colors = Colors(),
) {
    val font: TextFont = TextFont(
        Font(typeface ?: bundledTypeface(bold = false), fontSize),
        fallbackTypefaces, systemFallback, fallbackLanguages,
    )
    val headerFont: TextFont = TextFont(
        Font(boldTypeface ?: bundledTypeface(bold = true), fontSize),
        fallbackTypefaces, systemFallback, fallbackLanguages,
    )

    data class Colors(
        val background: Int = Color.WHITE,
        /** Header if the table has no color of its own. */
        val defaultHeader: Int = Color.makeRGB(0x5B, 0x6E, 0xC4),
        /** Header of a view without a color of its own. */
        val defaultViewHeader: Int = Color.makeRGB(0x2F, 0x8C, 0x86),
        val tableFill: Int = Color.WHITE,
        val tableBorder: Int = Color.makeRGB(0x55, 0x5E, 0x70),
        val text: Int = Color.makeRGB(0x22, 0x22, 0x22),
        /** Gold and teal: red would look like an error. */
        val primaryKeyText: Int = Color.makeRGB(0x7D, 0x5C, 0x00),
        val foreignKeyText: Int = Color.makeRGB(0x00, 0x69, 0x5C),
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
        val referencedHighlight: Int = Color.makeRGB(0xFF, 0xED, 0xB8),
        /** Highlight of the FK columns of a selected relationship. */
        val referencingHighlight: Int = Color.makeRGB(0xCD, 0xEE, 0xE8),
        val defaultCategory: Int = Color.makeRGB(0xB0, 0xB8, 0xD0),
        /** Opacity of the category areas (0–255). */
        val categoryAlpha: Int = 0x70,
        /** Opacity of the title strip of a category, drawn on top of the area (0–255). */
        val categoryStripAlpha: Int = 0xC0,
        /** Text on light backgrounds (notes, light headers) in both schemes. */
        val darkText: Int = Color.makeRGB(0x22, 0x22, 0x22),
    ) {
        /** True if the scheme draws on a dark background. */
        val isDark: Boolean get() = luminance(background) < 128

        companion object {
            /** The light scheme: exports (PNG, SVG) always use it. */
            val LIGHT = Colors()

            /** Dark scheme for the screen; colors of the model's own (tables, notes, categories) stay as they are. */
            val DARK = Colors(
                background = Color.makeRGB(0x1B, 0x1D, 0x21),
                defaultHeader = Color.makeRGB(0x4A, 0x5C, 0xB0),
                defaultViewHeader = Color.makeRGB(0x23, 0x76, 0x70),
                tableFill = Color.makeRGB(0x2A, 0x2D, 0x33),
                tableBorder = Color.makeRGB(0x80, 0x89, 0x9A),
                text = Color.makeRGB(0xE1, 0xE4, 0xE8),
                primaryKeyText = Color.makeRGB(0xE6, 0xC6, 0x5C),
                foreignKeyText = Color.makeRGB(0x7F, 0xD1, 0xC4),
                primaryKeyIcon = Color.makeRGB(0xE8, 0xB4, 0x1C),
                foreignKeyIcon = Color.makeRGB(0x9A, 0xA0, 0xA8),
                line = Color.makeRGB(0xB8, 0xBE, 0xC8),
                defaultNote = Color.makeRGB(0x5A, 0x52, 0x30),
                selection = Color.makeRGB(0x5A, 0xA9, 0xF5),
                changeHighlight = Color.makeARGB(0x90, 0x43, 0xC0, 0x5A),
                searchHighlight = Color.makeARGB(0xB0, 0xFF, 0xB3, 0x00),
                referencedHighlight = Color.makeRGB(0x4D, 0x3F, 0x17),
                referencingHighlight = Color.makeRGB(0x1D, 0x4A, 0x44),
                defaultCategory = Color.makeRGB(0x8C, 0x96, 0xB4),
                categoryAlpha = 0x48,
                categoryStripAlpha = 0x80,
            )

            /** Perceived brightness 0–255. */
            fun luminance(color: Int): Double =
                0.299 * Color.getR(color) + 0.587 * Color.getG(color) + 0.114 * Color.getB(color)
        }
    }
}
