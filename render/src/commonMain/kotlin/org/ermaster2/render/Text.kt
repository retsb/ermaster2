package org.ermaster2.render

import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Font
import org.jetbrains.skia.Paint

/*
 * Measuring and drawing single lines of text. On the desktop with Skia's simple text functions; in the browser these
 * are not usable in the Wasm build of Skiko, so shaped text lines are used there.
 */

/** Advance width of [text] in [font]. */
internal expect fun Font.textWidth(text: String): Float

/** Draws [text] with its baseline at ([x], [y]). */
internal expect fun Canvas.text(text: String, x: Float, y: Float, font: Font, paint: Paint)
