package org.ermaster2.render

import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMetrics
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Typeface
import kotlin.concurrent.Volatile

/*
 * Measuring and drawing single lines of text. On the desktop with Skia's simple text functions; in the browser these
 * are not usable in the Wasm build of Skiko, so shaped text lines are used there.
 */

/** Advance width of [text] in [font] (one typeface, no fallback). */
internal expect fun Font.textWidth(text: String): Float

/** The font shipped with the app (Noto Sans); `null` in the browser, where the web viewer loads it itself. */
internal expect fun bundledTypeface(bold: Boolean): Typeface?

/** Draws [text] with its baseline at ([x], [y]) (one typeface, no fallback). */
internal expect fun Canvas.text(text: String, x: Float, y: Float, font: Font, paint: Paint)

/**
 * A font that draws the characters its typeface lacks (Japanese in a Latin font, emoji …) with a fallback typeface:
 * first one of [fallbacks] (the browser has no system fonts), then, with [systemFallback], whatever font of the
 * system has the character. The text is split into runs of one typeface each; measuring and drawing go run by run,
 * so the editor, the PNG and the SVG export agree. Skia's text shaping would fall back by itself, but it is far too
 * slow for drawing a diagram on every frame.
 *
 * Safe for use from several threads: the caches only grow, and a lost update only repeats a lookup.
 */
class TextFont(
    /** The font for every character its typeface has. */
    val font: Font,
    private val fallbacks: List<Typeface> = emptyList(),
    private val systemFallback: Boolean = true,
    /** Language hints (BCP 47) for the system lookup, e.g. "ja" for Japanese rather than Chinese glyph forms. */
    private val languages: List<String> = emptyList(),
) {
    val metrics: FontMetrics get() = font.metrics

    private val typeface: Typeface? = font.typeface

    // whether the main typeface has a character of the Basic Multilingual Plane: 0 not known yet, 1 yes, 2 no
    private val coverage = ByteArray(0x10000)

    // fallback typefaces found so far with their fonts, tried first for the next missing character
    @Volatile
    private var found: List<Pair<Typeface, Font>> = emptyList()

    // characters no font has: they are drawn with the main font (as a box) without asking again
    @Volatile
    private var missing: Set<Int> = emptySet()

    /** Advance width of [text], each run measured in its own font. */
    fun textWidth(text: String): Float {
        var width = 0f
        forEachRun(text) { start, end, runFont -> width += runFont.textWidth(text.substring(start, end)) }
        return width
    }

    /** Draws [text] with its baseline at ([x], [y]). */
    fun draw(canvas: Canvas, text: String, x: Float, y: Float, paint: Paint) {
        var left = x
        forEachRun(text) { start, end, runFont ->
            val run = text.substring(start, end)
            canvas.text(run, left, y, runFont, paint)
            left += runFont.textWidth(run)
        }
    }

    /** Splits [text] into runs [start, end) of one font each and calls [action] for them in order. */
    internal fun forEachRun(text: String, action: (start: Int, end: Int, font: Font) -> Unit) {
        var runStart = 0
        var runFont = font
        var i = 0
        while (i < text.length) {
            val high = text[i]
            val codePoint = if (high.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
                ((high.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00) + 0x10000
            } else {
                high.code
            }
            val size = if (codePoint >= 0x10000) 2 else 1
            if (!followsPrevious(codePoint)) {
                val next = fontFor(codePoint)
                if (next !== runFont) {
                    if (i > runStart) action(runStart, i, runFont)
                    runStart = i
                    runFont = next
                }
            }
            i += size
        }
        if (text.length > runStart) action(runStart, text.length, runFont)
    }

    private fun fontFor(codePoint: Int): Font {
        if (typeface == null || hasGlyph(codePoint)) return font
        if (codePoint in missing) return font
        found.firstOrNull { it.first.getUTF32Glyph(codePoint) != 0.toShort() }?.let { return it.second }
        val fallback = fallbacks.firstOrNull { it.getUTF32Glyph(codePoint) != 0.toShort() }
            ?: if (systemFallback) systemTypeface(codePoint) else null
        if (fallback == null) {
            missing = missing + codePoint
            return font
        }
        return fallbackFont(fallback).also { found = found + (fallback to it) }
    }

    private fun hasGlyph(codePoint: Int): Boolean {
        if (codePoint >= 0x10000) return typeface!!.getUTF32Glyph(codePoint) != 0.toShort()
        val known = coverage[codePoint]
        if (known != 0.toByte()) return known == 1.toByte()
        val present = typeface!!.getUTF32Glyph(codePoint) != 0.toShort()
        coverage[codePoint] = if (present) 1 else 2
        return present
    }

    private fun systemTypeface(codePoint: Int): Typeface? =
        FontMgr.default.matchFamilyStyleCharacter(typeface!!.familyName, typeface.fontStyle, languages.toTypedArray(), codePoint)
            ?.takeIf { it.getUTF32Glyph(codePoint) != 0.toShort() }

    /** The fallback in the size of the main font; bold by Skia's emboldening where the main font is bold and it is not. */
    private fun fallbackFont(fallback: Typeface): Font {
        val embolden = typeface!!.isBold && !fallback.isBold
        return Font(fallback, font.size).apply { isEmboldened = embolden }
    }

    private companion object {
        /**
         * Characters that belong to the character before them and must stay in its run: controls, joiners, variation
         * selectors and combining marks (accents, and the kana voicing marks ゙ ゚ of decomposed text, e.g. file names
         * from macOS).
         */
        fun followsPrevious(codePoint: Int): Boolean =
            codePoint < 0x20 || codePoint in 0x0300..0x036F || codePoint in 0x1AB0..0x1AFF || codePoint in 0x1DC0..0x1DFF ||
                codePoint in 0x200B..0x200D || codePoint in 0x20D0..0x20FF || codePoint in 0x3099..0x309A ||
                codePoint in 0xFE00..0xFE0F || codePoint in 0xFE20..0xFE2F || codePoint in 0xE0100..0xE01EF
    }
}

/** Draws [text] with its baseline at ([x], [y]) in [font], with fallback for missing characters. */
internal fun Canvas.text(text: String, x: Float, y: Float, font: TextFont, paint: Paint) = font.draw(this, text, x, y, paint)
