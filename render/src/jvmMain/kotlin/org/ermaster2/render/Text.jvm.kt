package org.ermaster2.render

import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Font
import org.jetbrains.skia.Paint

internal actual fun Font.textWidth(text: String): Float = measureTextWidth(text)

internal actual fun Canvas.text(text: String, x: Float, y: Float, font: Font, paint: Paint) {
    drawString(text, x, y, font, paint)
}
