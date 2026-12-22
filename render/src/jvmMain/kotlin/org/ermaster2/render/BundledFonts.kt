package org.ermaster2.render

import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.Typeface

/**
 * Noto Sans from the jar, for the diagram and the desktop app's user interface. A family name such as `sans-serif`
 * would depend on the system: Windows knows none of that name, and Skia then draws with an empty font without metrics.
 */
object BundledFonts {
    val regular: ByteArray by lazy { read("NotoSans-Regular.ttf") }
    val bold: ByteArray by lazy { read("NotoSans-Bold.ttf") }

    internal val regularTypeface: Typeface by lazy { typeface(regular) }
    internal val boldTypeface: Typeface by lazy { typeface(bold) }

    private fun read(name: String): ByteArray =
        checkNotNull(BundledFonts::class.java.getResourceAsStream("fonts/$name")) { "Font $name is missing in the jar" }.use { it.readBytes() }

    private fun typeface(bytes: ByteArray): Typeface = checkNotNull(FontMgr.default.makeFromData(Data.makeFromBytes(bytes))) { "Font cannot be read" }
}

internal actual fun bundledTypeface(bold: Boolean): Typeface? = if (bold) BundledFonts.boldTypeface else BundledFonts.regularTypeface
