package org.ermaster2.render

import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Font
import org.jetbrains.skia.Paint
import org.jetbrains.skia.TextLine
import org.jetbrains.skia.Typeface

internal actual fun bundledTypeface(bold: Boolean): Typeface? = null

internal actual fun Font.textWidth(text: String): Float = textLine(text, this).width

internal actual fun Canvas.text(text: String, x: Float, y: Float, font: Font, paint: Paint) {
    drawTextLine(textLine(text, font), x, y, paint)
}

private data class LineKey(val text: String, val font: Font)

/** Shaping a line is slow, and a diagram needs the same ones for every layout and every frame. Enough for about 1000 tables; a larger model only gets slower. */
private val lines = RecentCache<LineKey, TextLine>(10_000) { it.close() }

private fun textLine(text: String, font: Font): TextLine = lines.get(LineKey(text, font)) { TextLine.make(text, font) }
