package org.ermaster2.render

import org.ermaster2.model.Cardinality
import org.ermaster2.model.Diagram
import org.ermaster2.model.Rgb
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.PathEffect
import org.jetbrains.skia.Point
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import kotlin.math.hypot

/**
 * Draws a diagram onto a Skia canvas. Used by the editor (screen) and
 * by the exports (PNG/SVG/PDF) alike: one renderer for everything.
 *
 * Relationship notation: IE (crow's foot) at the child table.
 */
class DiagramRenderer(
    val style: DiagramStyle = DiagramStyle(),
    /** Colors to draw with; layout and hit tests do not depend on them (the editor's dark scheme). */
    val colors: DiagramStyle.Colors = style.colors,
) {

    fun layout(diagram: Diagram): DiagramLayout = DiagramLayout.compute(diagram, style)

    fun render(diagram: Diagram, canvas: Canvas) = render(layout(diagram), canvas)

    /**
     * Draws the layout. [selection] contains IDs of selected tables, notes and relationships;
     * for selected relationships the involved columns are highlighted (as in ERMaster).
     */
    fun render(
        layout: DiagramLayout, canvas: Canvas, selection: Set<String> = emptySet(), handleSize: Float = 0f,
        /** Elements marked as new or changed (e.g. after an external change of the file): drawn with a green halo. */
        highlight: Set<String> = emptySet(),
        /** Hits of the search: drawn with an amber halo. */
        searchHits: Set<String> = emptySet(),
        /** Reference element for aligning a multiple selection: gets a second selection frame. */
        reference: String? = null,
        /** Part of the diagram the window shows: tables and lines outside are skipped, which matters in large models; `null` = everything. */
        visible: Rect? = null,
    ) {
        val selectedLines = layout.relationships.filter { it.relationship.id in selection }
        val referenced = selectedLines.flatMap { l -> l.relationship.columns.map { l.relationship.parentTableId to it.parentColumnId } }.toSet()
        val referencing = selectedLines.flatMap { l -> l.relationship.columns.map { l.relationship.childTableId to it.childColumnId } }.toSet()

        layout.categories.forEach { drawCategory(it, canvas, it.category.id in selection) }
        if (highlight.isNotEmpty()) drawHighlights(layout, canvas, highlight, colors.changeHighlight)
        if (searchHits.isNotEmpty()) drawHighlights(layout, canvas, searchHits, colors.searchHighlight)
        layout.notes.forEach { drawNote(it, canvas, it.note.id in selection) }
        layout.noteConnections.forEach { drawNoteConnection(it, canvas, it.connection.id in selection) }
        layout.relationships.forEach {
            if (visible == null || visible.touches(it.area(), 25f)) drawRelationship(it, canvas, it.relationship.id in selection)
        }
        layout.tables.values.forEach { box ->
            if (visible != null && !visible.touches(box.rect, 10f)) return@forEach
            drawTable(box, canvas, box.table.id in selection) { column ->
                when {
                    (box.table.id to column) in referenced -> colors.referencedHighlight
                    (box.table.id to column) in referencing -> colors.referencingHighlight
                    else -> null
                }
            }
        }
        if (reference != null && reference in selection) layout.nodeRect(reference)?.let { r ->
            val o = 7f
            canvas.drawRRect(RRect.makeLTRB(r.left - o, r.top - o, r.right + o, r.bottom + o, style.cornerRadius + o), stroke(colors.selection, 1.5f))
        }
        if (handleSize > 0f) layout.handles(selection).forEach { drawHandle(canvas, it, handleSize) }
    }

    private fun RelationshipLine.area(): Rect =
        if (points.isEmpty()) Rect.makeWH(0f, 0f)
        else Rect.makeLTRB(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })

    /** Whether [r] lies at least partly in this area; [margin]: what is drawn beyond it (selection frame, symbols at a line's ends). */
    private fun Rect.touches(r: Rect, margin: Float): Boolean =
        r.right + margin >= left && r.left - margin <= right && r.bottom + margin >= top && r.top - margin <= bottom

    /** Handles: square for size and bendpoints, small circle for "new bendpoint". */
    private fun drawHandle(canvas: Canvas, spot: HandleSpot, size: Float) {
        val half = size / 2
        if (spot.handle is Handle.NewBendpoint) {
            canvas.drawCircle(spot.x, spot.y, half * 0.8f, fill(colors.background))
            canvas.drawCircle(spot.x, spot.y, half * 0.8f, stroke(colors.selection, size / 6))
        } else {
            val r = Rect.makeLTRB(spot.x - half, spot.y - half, spot.x + half, spot.y + half)
            canvas.drawRect(r, fill(colors.background))
            canvas.drawRect(r, stroke(colors.selection, size / 5))
        }
    }

    private fun drawHighlights(layout: DiagramLayout, canvas: Canvas, ids: Set<String>, haloColor: Int) {
        val halo = Paint().apply { color = haloColor; isAntiAlias = true }
        val o = 7f
        layout.tables.values.filter { it.table.id in ids }.forEach { b ->
            val r = b.rect
            canvas.drawRRect(RRect.makeLTRB(r.left - o, r.top - o, r.right + o, r.bottom + o, style.cornerRadius + o), halo)
        }
        layout.notes.filter { it.note.id in ids }.forEach { b ->
            val r = b.rect
            canvas.drawRRect(RRect.makeLTRB(r.left - o, r.top - o, r.right + o, r.bottom + o, o), halo)
        }
        val wide = stroke(haloColor, 9f)
        layout.relationships.filter { it.relationship.id in ids && it.points.size >= 2 }.forEach { l ->
            canvas.drawPath(PathBuilder().moveTo(l.points.first()).apply { l.points.drop(1).forEach { lineTo(it) } }.detach(), wide)
        }
        layout.noteConnections.filter { it.connection.id in ids }.forEach { l ->
            canvas.drawLine(l.from.x.toFloat(), l.from.y.toFloat(), l.to.x.toFloat(), l.to.y.toFloat(), wide)
        }
    }

    private fun drawSelection(canvas: Canvas, r: Rect, radius: Float) {
        val o = 3f
        canvas.drawRRect(RRect.makeLTRB(r.left - o, r.top - o, r.right + o, r.bottom + o, radius + o), stroke(colors.selection, 2.5f))
    }

    /** Bounding rectangle of all elements, for export and "show all". */
    fun contentBounds(diagram: Diagram): Rect? = layout(diagram).bounds

    // ------------------------------------------------------------ Tables

    private fun drawTable(box: TableBox, canvas: Canvas, selected: Boolean, rowHighlight: (String) -> Int?) {
        val r = box.rect
        val headerColor = box.table.color?.toSkia() ?: if (box.table.isView) colors.defaultViewHeader else colors.defaultHeader
        val shape = RRect.makeLTRB(r.left, r.top, r.right, r.bottom, style.cornerRadius)

        canvas.drawRRect(shape, fill(colors.tableFill))
        canvas.save()
        canvas.clipRRect(shape, true)
        canvas.drawRect(box.header, fill(headerColor))
        canvas.drawLine(r.left, box.header.bottom, r.right, box.header.bottom, stroke(colors.tableBorder, 1f))

        drawText(canvas, box.table.name, r.left + style.padding, box.header, style.headerFont, contrastText(headerColor))
        if (box.table.isView) {
            val w = style.font.textWidth(DiagramLayout.VIEW_MARKER)
            drawText(canvas, DiagramLayout.VIEW_MARKER, r.right - style.padding - w, box.header, style.font, Color.withA(contrastText(headerColor), 0xC0))
        }
        for (row in box.rows) {
            rowHighlight(row.column.id)?.let { canvas.drawRect(row.rect, fill(it)) }
            val color = when (row.role) {
                ColumnRole.PRIMARY_KEY, ColumnRole.PRIMARY_AND_FOREIGN_KEY -> colors.primaryKeyText
                ColumnRole.FOREIGN_KEY -> colors.foreignKeyText
                ColumnRole.NORMAL -> colors.text
            }
            when (row.role) {
                ColumnRole.PRIMARY_KEY, ColumnRole.PRIMARY_AND_FOREIGN_KEY -> drawKey(canvas, row.rect, colors.primaryKeyIcon)
                ColumnRole.FOREIGN_KEY -> drawKey(canvas, row.rect, colors.foreignKeyIcon)
                ColumnRole.NORMAL -> Unit
            }
            drawText(canvas, row.text, row.rect.left + style.rowIndent, row.rect, style.font, color)
        }
        canvas.restore()
        canvas.drawRRect(shape, stroke(colors.tableBorder, 1.2f))
        if (selected) drawSelection(canvas, r, style.cornerRadius)
    }

    /** Small key symbol: ring with bit. */
    private fun drawKey(canvas: Canvas, row: Rect, color: Int) {
        val cx = row.left + 11f
        val cy = (row.top + row.bottom) / 2
        val paint = stroke(color, 2f)
        canvas.drawCircle(cx - 2f, cy, 3.2f, paint)
        canvas.drawLine(cx + 1.2f, cy, cx + 9f, cy, paint)
        canvas.drawLine(cx + 6f, cy, cx + 6f, cy + 3f, paint)
        canvas.drawLine(cx + 8.5f, cy, cx + 8.5f, cy + 3f, paint)
    }

    // ------------------------------------------------------------ Categories

    private fun drawCategory(box: CategoryBox, canvas: Canvas, selected: Boolean) {
        val base = box.category.color?.toSkia() ?: colors.defaultCategory
        val r = box.rect
        canvas.drawRect(r, fill(Color.withA(base, colors.categoryAlpha)))
        // the title strip is the grip that moves the category: a stronger bar with grip dots next to the name
        val strip = box.title
        canvas.drawRect(strip, fill(Color.withA(base, colors.categoryStripAlpha)))
        canvas.drawRect(r, stroke(Color.withA(base, 0xC0), 1f))
        val title = box.category.name
        val width = style.font.textWidth(title)
        val titleRow = Rect.makeXYWH(r.left, r.top + 2f, r.width, style.headerHeight)
        val textColor = if (colors.isDark) lighter(base) else darker(base)
        val textLeft = r.left + (r.width - width) / 2
        drawText(canvas, title, textLeft, titleRow, style.font, textColor)
        if (r.width > width + 4 * GRIP_SPACE) {
            val cy = strip.top + strip.height / 2
            drawGrip(canvas, textLeft - GRIP_SPACE, cy, textColor)
            drawGrip(canvas, textLeft + width + GRIP_SPACE - 2 * GRIP_DOT, cy, textColor)
        }
        if (selected) drawSelection(canvas, r, 0f)
    }

    /** Two columns of three dots, the usual sign for "can be dragged"; [x] is the left edge, [cy] the middle. */
    private fun drawGrip(canvas: Canvas, x: Float, cy: Float, color: Int) {
        val paint = fill(Color.withA(color, 0xB0))
        for (col in 0..1) {
            for (row in -1..1) {
                canvas.drawCircle(x + col * 2 * GRIP_DOT + GRIP_DOT / 2, cy + row * 2 * GRIP_DOT, GRIP_DOT / 2, paint)
            }
        }
    }

    private fun darker(color: Int) =
        Color.makeRGB(Color.getR(color) * 5 / 10, Color.getG(color) * 5 / 10, Color.getB(color) * 5 / 10)

    private fun lighter(color: Int) =
        Color.makeRGB(255 - (255 - Color.getR(color)) * 4 / 10, 255 - (255 - Color.getG(color)) * 4 / 10, 255 - (255 - Color.getB(color)) * 4 / 10)

    // ------------------------------------------------------------ Notes

    private fun drawNote(box: NoteBox, canvas: Canvas, selected: Boolean) {
        val r = box.rect
        val f = style.noteFold
        val outline = PathBuilder()
            .moveTo(r.left, r.top).lineTo(r.right - f, r.top).lineTo(r.right, r.top + f)
            .lineTo(r.right, r.bottom).lineTo(r.left, r.bottom).closePath()
            .detach()
        val fillColor = box.note.color?.toSkia() ?: colors.defaultNote
        canvas.drawPath(outline, fill(fillColor))
        canvas.drawPath(outline, stroke(colors.tableBorder, 1f))
        canvas.drawLine(r.right - f, r.top, r.right - f, r.top + f, stroke(colors.tableBorder, 1f))
        canvas.drawLine(r.right - f, r.top + f, r.right, r.top + f, stroke(colors.tableBorder, 1f))

        canvas.save()
        canvas.clipRect(r)
        val textColor = contrastText(fillColor)
        box.lines.forEachIndexed { i, line ->
            val lineRect = Rect.makeXYWH(r.left, r.top + style.padding + i * style.noteLineHeight, r.width, style.noteLineHeight)
            drawText(canvas, line, r.left + style.padding, lineRect, style.font, textColor)
        }
        canvas.restore()
        if (selected) drawSelection(canvas, r, 0f)
    }

    private fun drawNoteConnection(line: NoteConnectionLine, canvas: Canvas, selected: Boolean) {
        val paint = if (selected) stroke(colors.selection, 2.2f) else stroke(colors.line, 1f)
        paint.pathEffect = PathEffect.makeDash(floatArrayOf(5f, 4f), 0f)
        canvas.drawLine(line.from.x, line.from.y, line.to.x, line.to.y, paint)
    }

    // ------------------------------------------------------------ Relationships

    private fun drawRelationship(line: RelationshipLine, canvas: Canvas, selected: Boolean) {
        val pts = line.points
        if (pts.size < 2) return
        val paint = if (selected) stroke(colors.selection, 2.2f) else stroke(colors.line, 1.2f)
        val path = PathBuilder().moveTo(pts.first()).apply { pts.drop(1).forEach { lineTo(it) } }.detach()
        canvas.drawPath(path, paint)
        // direction away from the table border, along the line
        drawEnd(canvas, pts[0], pts[1], line.parentCardinality, paint)
        drawEnd(canvas, pts[pts.size - 1], pts[pts.size - 2], line.childCardinality, paint)
    }

    /**
     * IE notation at line end [at] (on the table border); [toward] gives the direction along the line.
     * Inside (at the table border) the maximum (bar or crow's foot), further out the minimum (bar or circle).
     */
    private fun drawEnd(canvas: Canvas, at: Point, toward: Point, cardinality: Cardinality, paint: Paint) {
        val len = hypot(toward.x - at.x, toward.y - at.y)
        if (len == 0f) return
        val ux = (toward.x - at.x) / len
        val uy = (toward.y - at.y) / len
        val px = -uy
        val py = ux
        fun p(along: Float, across: Float) = Point(at.x + ux * along + px * across, at.y + uy * along + py * across)
        fun bar(along: Float) { val a = p(along, -7f); val b = p(along, 7f); canvas.drawLine(a.x, a.y, b.x, b.y, paint) }
        fun circle(along: Float) {
            val c = p(along, 0f)
            canvas.drawCircle(c.x, c.y, 4.5f, fill(colors.background))
            canvas.drawCircle(c.x, c.y, 4.5f, paint)
        }
        fun crowFoot() {
            val tip = p(12f, 0f)
            listOf(p(0f, -7f), p(0f, 0f), p(0f, 7f)).forEach { canvas.drawLine(tip.x, tip.y, it.x, it.y, paint) }
        }
        when (cardinality) {
            Cardinality.ONE -> { bar(6f); bar(11f) }
            Cardinality.ZERO_OR_ONE -> { bar(6f); circle(16f) }
            Cardinality.ONE_OR_MANY -> { crowFoot(); bar(16f) }
            Cardinality.ZERO_OR_MANY -> { crowFoot(); circle(18f) }
        }
    }

    // ------------------------------------------------------------ Helpers

    /** Text vertically centered in [box], starting at x. */
    private fun drawText(canvas: Canvas, text: String, x: Float, box: Rect, font: TextFont, color: Int) {
        val m = font.metrics
        val baseline = box.top + (box.height - (m.descent - m.ascent)) / 2 - m.ascent
        canvas.text(text, x, baseline, font, fill(color))
    }

    /** Dark or white text, whichever is more readable on [background]. */
    private fun contrastText(background: Int): Int =
        if (DiagramStyle.Colors.luminance(background) > 150) colors.darkText else Color.WHITE

    private fun Rgb.toSkia() = Color.makeRGB(r, g, b)

    private fun fill(color: Int) = Paint().apply { this.color = color; isAntiAlias = true }
    private fun stroke(color: Int, width: Float) =
        Paint().apply { this.color = color; mode = PaintMode.STROKE; strokeWidth = width; isAntiAlias = true }
}

// grip dots on the title strip of a category: dot size and distance from the name
private const val GRIP_DOT = 2.2f
private const val GRIP_SPACE = 12f

/** Part of the diagram a window of [width] × [height] pixels shows with this offset and zoom. */
fun visibleArea(offsetX: Float, offsetY: Float, zoom: Float, width: Float, height: Float): Rect =
    Rect.makeXYWH(-offsetX / zoom, -offsetY / zoom, width / zoom, height / zoom)
