package org.ermaster2.render

import org.ermaster2.model.Diagram
import org.jetbrains.skia.OutputWStream
import org.jetbrains.skia.Rect
import org.jetbrains.skia.svg.SVGCanvas
import java.io.ByteArrayOutputStream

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
    return out.toByteArray()
}
