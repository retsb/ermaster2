package org.ermaster2.render

import org.ermaster2.model.tr
import org.ermaster2.model.Diagram
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.OutputWStream
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.jetbrains.skia.svg.SVGCanvas
import java.io.ByteArrayOutputStream
import kotlin.math.ceil

/** Headless image export: the same drawing commands as in the editor, just on a different surface. */
object ImageExport {

    private const val MARGIN = 20f

    fun png(diagram: Diagram, scale: Float = 1f, renderer: DiagramRenderer = DiagramRenderer()): ByteArray {
        val layout = renderer.layout(diagram)
        val area = area(layout)
        val surface = Surface.makeRasterN32Premul(
            ceil(area.width * scale).toInt().coerceAtLeast(1),
            ceil(area.height * scale).toInt().coerceAtLeast(1),
        )
        surface.canvas.clear(Color.WHITE)
        surface.canvas.scale(scale, scale)
        draw(layout, area, surface.canvas, renderer)
        val data = surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)
            ?: error(tr("PNG-Kodierung fehlgeschlagen", "PNG encoding failed"))
        return data.bytes
    }

    fun svg(diagram: Diagram, renderer: DiagramRenderer = DiagramRenderer()): ByteArray {
        val layout = renderer.layout(diagram)
        val area = area(layout)
        val out = ByteArrayOutputStream()
        val stream = OutputWStream(out)
        val canvas = SVGCanvas.make(Rect.makeWH(area.width, area.height), stream, convertTextToPaths = false, prettyXML = true)
        draw(layout, area, canvas, renderer)
        canvas.close() // finishes writing the SVG
        stream.close()
        return out.toByteArray()
    }

    private fun area(layout: DiagramLayout): Rect {
        val content = layout.bounds ?: Rect.makeWH(1f, 1f)
        return Rect.makeLTRB(content.left - MARGIN, content.top - MARGIN, content.right + MARGIN, content.bottom + MARGIN)
    }

    private fun draw(layout: DiagramLayout, area: Rect, canvas: Canvas, renderer: DiagramRenderer) {
        canvas.translate(-area.left, -area.top)
        renderer.render(layout, canvas)
    }
}
