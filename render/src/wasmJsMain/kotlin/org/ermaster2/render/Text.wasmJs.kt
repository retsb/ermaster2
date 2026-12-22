package org.ermaster2.render

import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Font
import org.jetbrains.skia.Paint
import org.jetbrains.skia.TextLine
import org.jetbrains.skia.Typeface

internal actual fun bundledTypeface(bold: Boolean): Typeface? = null

internal actual fun Font.textWidth(text: String): Float = TextLine.make(text, this).width

internal actual fun Canvas.text(text: String, x: Float, y: Float, font: Font, paint: Paint) {
    drawTextLine(TextLine.make(text, font), x, y, paint)
}
