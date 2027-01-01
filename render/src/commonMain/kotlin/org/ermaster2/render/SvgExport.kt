package org.ermaster2.render

import org.ermaster2.model.Diagram
import org.jetbrains.skia.DynamicMemoryWStream
import org.jetbrains.skia.Rect
import org.jetbrains.skia.svg.SVGCanvas

private val TEXT_FONT = Regex("""(<text [^>]*font-family="[^"]*)"""")

/** SVG export, the same in the app and in the browser. */
fun ImageExport.svg(diagram: Diagram, renderer: DiagramRenderer = DiagramRenderer()): ByteArray {
    val layout = renderer.layout(diagram)
    val area = area(layout)
    val stream = DynamicMemoryWStream()
    val canvas = SVGCanvas.make(Rect.makeWH(area.width, area.height), stream, convertTextToPaths = false, prettyXML = true)
    draw(layout, area, canvas, renderer)
    canvas.close() // finishes writing the SVG
    val bytes = ByteArray(stream.bytesWritten())
    check(stream.read(bytes, 0, bytes.size)) { "reading the SVG failed" }
    stream.close()
    // Skia names only the font it drew with; a viewer without it would take its default font, often one with serifs
    return bytes.decodeToString().replace(TEXT_FONT, "$1, sans-serif\"").encodeToByteArray()
}
