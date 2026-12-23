package org.ermaster2.render

import org.ermaster2.model.Diagram
import org.jetbrains.skia.OutputWStream
import org.jetbrains.skia.Rect
import org.jetbrains.skia.svg.SVGCanvas
import java.io.ByteArrayOutputStream

private val TEXT_FONT = Regex("""(<text [^>]*font-family="[^"]*)"""")

/** SVG export (desktop only: Skia writes the SVG through a Java output stream). */
fun ImageExport.svg(diagram: Diagram, renderer: DiagramRenderer = DiagramRenderer()): ByteArray {
    val layout = renderer.layout(diagram)
    val area = area(layout)
    val out = ByteArrayOutputStream()
    val stream = OutputWStream(out)
    val canvas = SVGCanvas.make(Rect.makeWH(area.width, area.height), stream, convertTextToPaths = false, prettyXML = true)
    draw(layout, area, canvas, renderer)
    canvas.close() // finishes writing the SVG
    stream.close()
    // Skia names only the font it drew with; a viewer without it would take its default font, often one with serifs
    return out.toString(Charsets.UTF_8).replace(TEXT_FONT, "$1, sans-serif\"").toByteArray()
}
