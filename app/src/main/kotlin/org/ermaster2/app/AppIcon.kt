package org.ermaster2.app

import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image

/**
 * Window icon (taskbar, title bar). Source: `app/icons/ermaster2.svg`; the PNG/ICO files there are used
 * for the installer packages.
 */
internal object AppIcon {
    val painter: BitmapPainter? by lazy {
        AppIcon::class.java.getResourceAsStream("/ermaster2.png")?.use { stream ->
            BitmapPainter(Image.makeFromEncoded(stream.readBytes()).toComposeImageBitmap())
        }
    }
}
