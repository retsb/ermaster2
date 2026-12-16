package org.ermaster2.render

import org.ermaster2.model.Bounds
import org.ermaster2.model.Diagram
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect

/**
 * Zeichnet ein Diagramm auf einen Skia-Canvas. Wird vom Editor (Bildschirm) und
 * von den Exporten (PNG/SVG/PDF) gleichermaßen genutzt: ein Renderer für alles.
 *
 * Stand Projektgerüst: Tabellen als Kasten mit Kopfzeile, Notizen als Zettel.
 */
class DiagramRenderer(private val theme: Theme = Theme()) {

    data class Theme(
        val tableFill: Int = Color.WHITE,
        val tableHeader: Int = Color.makeRGB(0x5B, 0x6E, 0xC4),
        val tableHeaderText: Int = Color.WHITE,
        val border: Int = Color.makeRGB(0x3A, 0x47, 0x80),
        val noteFill: Int = Color.makeRGB(0xFF, 0xF4, 0xB8),
        val text: Int = Color.makeRGB(0x22, 0x22, 0x22),
    )

    private val typeface = FontMgr.default.matchFamilyStyle("sans-serif", FontStyle.NORMAL)
    private val font = Font(typeface, 13f)
    private val headerHeight = 24f

    fun render(diagram: Diagram, canvas: Canvas) {
        for (note in diagram.notes) {
            val r = note.bounds.toRect(DEFAULT_NOTE_WIDTH, DEFAULT_NOTE_HEIGHT)
            canvas.drawRect(r, fill(theme.noteFill))
            canvas.drawRect(r, stroke(theme.border))
            canvas.drawString(note.text.lineSequence().firstOrNull().orEmpty(), r.left + 6, r.top + 18, font, fill(theme.text))
        }
        for (table in diagram.tables) {
            val r = table.bounds.toRect(DEFAULT_TABLE_WIDTH, DEFAULT_TABLE_HEIGHT)
            val shape = RRect.makeLTRB(r.left, r.top, r.right, r.bottom, 6f)
            canvas.drawRRect(shape, fill(theme.tableFill))
            canvas.save()
            canvas.clipRRect(shape, true)
            canvas.drawRect(Rect.makeLTRB(r.left, r.top, r.right, r.top + headerHeight), fill(theme.tableHeader))
            canvas.restore()
            canvas.drawRRect(shape, stroke(theme.border))
            canvas.drawString(table.name, r.left + 8, r.top + 17, font, fill(theme.tableHeaderText))
        }
    }

    /** Umschließendes Rechteck aller Elemente, für Export und "Alles anzeigen". */
    fun contentBounds(diagram: Diagram): Rect? {
        val rects = diagram.tables.map { it.bounds.toRect(DEFAULT_TABLE_WIDTH, DEFAULT_TABLE_HEIGHT) } +
            diagram.notes.map { it.bounds.toRect(DEFAULT_NOTE_WIDTH, DEFAULT_NOTE_HEIGHT) }
        if (rects.isEmpty()) return null
        return Rect.makeLTRB(rects.minOf { it.left }, rects.minOf { it.top }, rects.maxOf { it.right }, rects.maxOf { it.bottom })
    }

    private fun Bounds.toRect(defaultWidth: Int, defaultHeight: Int) =
        Rect.makeXYWH(x.toFloat(), y.toFloat(), (width ?: defaultWidth).toFloat(), (height ?: defaultHeight).toFloat())

    private fun fill(color: Int) = Paint().apply { this.color = color; isAntiAlias = true }
    private fun stroke(color: Int) = Paint().apply { this.color = color; mode = PaintMode.STROKE; strokeWidth = 1.2f; isAntiAlias = true }

    companion object {
        // Bis Spalten gerendert werden, haben automatisch bemessene Elemente eine feste Größe.
        const val DEFAULT_TABLE_WIDTH = 220
        const val DEFAULT_TABLE_HEIGHT = 80
        const val DEFAULT_NOTE_WIDTH = 160
        const val DEFAULT_NOTE_HEIGHT = 60
    }
}
