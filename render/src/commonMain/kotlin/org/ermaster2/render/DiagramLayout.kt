package org.ermaster2.render

import org.ermaster2.model.Anchor
import org.ermaster2.model.Cardinality
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Note
import org.ermaster2.model.NoteConnection
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.jetbrains.skia.Point
import org.jetbrains.skia.Rect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Role of a column in the rendering. */
enum class ColumnRole { PRIMARY_KEY, FOREIGN_KEY, PRIMARY_AND_FOREIGN_KEY, NORMAL }

class RowBox(val column: Column, val role: ColumnRole, val text: String, val rect: Rect)

/** [title]: the name in the header, with the schema if it differs from the diagram's default. */
class TableBox(val table: Table, val title: String, val rect: Rect, val header: Rect, val rows: List<RowBox>)

class NoteBox(val note: Note, val rect: Rect, val lines: List<String>)

/** Area of a category; [title] is the strip at the top used to select and drag it (as is the frame). */
class CategoryBox(val category: Category, val rect: Rect, val title: Rect = Rect.makeXYWH(rect.left, rect.top, rect.width, 0f))

/** Handles on selected elements. */
sealed interface Handle {
    /** Right edge of a table: change the width. */
    data class TableWidth(val tableId: String) : Handle

    /** Bottom-right corner of a note: change the size. */
    data class NoteSize(val noteId: String) : Handle

    /** Existing bendpoint [index] of a relationship. */
    data class Bendpoint(val relationshipId: String, val index: Int) : Handle

    /** Segment midpoint: dragging creates a new bendpoint at position [index] of the bendpoint list. */
    data class NewBendpoint(val relationshipId: String, val index: Int) : Handle
}

class HandleSpot(val handle: Handle, val x: Float, val y: Float)

/** Orthogonal routing: fixed anchors and bendpoints. */
data class OrthogonalRoute(val parentAnchor: Anchor, val childAnchor: Anchor, val bendpoints: List<org.ermaster2.model.Point>)

/**
 * Path of a relationship line. [points] starts on the border of the parent table and ends on the border of the child table.
 */
class RelationshipLine(val relationship: Relationship, val points: List<Point>) {
    val parentCardinality: Cardinality get() = relationship.parentCardinality
    val childCardinality: Cardinality get() = relationship.childCardinality
}

/** Straight dashed line of a note connection, from the border of the note to the border of the target. */
class NoteConnectionLine(val connection: NoteConnection, val from: Point, val to: Point)

/**
 * Computes sizes and positions of all elements. Used by rendering and export
 * and by the editor for hit tests (click on table, column, line).
 */
class DiagramLayout(
    val tables: Map<String, TableBox>,
    val notes: List<NoteBox>,
    val relationships: List<RelationshipLine>,
    val categories: List<CategoryBox> = emptyList(),
    val noteConnections: List<NoteConnectionLine> = emptyList(),
) {
    /** Bounding rectangle of all elements; `null` for an empty diagram. */
    val bounds: Rect? by lazy {
        val rects = tables.values.map { it.rect } + notes.map { it.rect } + categories.map { it.rect } +
            relationships.flatMap { l -> l.points.map { Rect.makeXYWH(it.x, it.y, 0f, 0f) } } +
            noteConnections.flatMap { l -> listOf(l.from, l.to).map { Rect.makeXYWH(it.x, it.y, 0f, 0f) } }
        if (rects.isEmpty()) null
        else Rect.makeLTRB(rects.minOf { it.left }, rects.minOf { it.top }, rects.maxOf { it.right }, rects.maxOf { it.bottom })
    }

    // ------------------------------------------------------------ Hit tests (model coordinates)

    /** Rectangle of a table or note. */
    fun nodeRect(id: String): Rect? = tables[id]?.rect ?: notes.firstOrNull { it.note.id == id }?.rect

    /**
     * Topmost element at the point: tables (drawn on top), then relationship lines, note connections, notes,
     * and finally the grips of categories: title strip and frame (the rest of a category area stays free for marquee
     * selection). [tolerance] is the snap radius for lines and category frames.
     */
    fun elementAt(x: Float, y: Float, tolerance: Float = 4f): String? {
        tables.values.reversed().firstOrNull { it.rect.contains(x, y) }?.let { return it.table.id }
        relationshipAt(x, y, tolerance)?.let { return it }
        noteConnections.lastOrNull { distanceToSegment(x, y, it.from, it.to) <= tolerance }?.let { return it.connection.id }
        notes.reversed().firstOrNull { it.rect.contains(x, y) }?.note?.id?.let { return it }
        return categoryGripAt(x, y, tolerance)
    }

    /** Category whose title strip or frame (within [tolerance]) is at the point; these parts move the category. */
    fun categoryGripAt(x: Float, y: Float, tolerance: Float = 4f): String? = categories.reversed().firstOrNull { box ->
        val r = box.rect
        val nearFrame = x >= r.left - tolerance && x <= r.right + tolerance && y >= r.top - tolerance && y <= r.bottom + tolerance &&
            (x <= r.left + tolerance || x >= r.right - tolerance || y <= r.top + tolerance || y >= r.bottom - tolerance)
        box.title.contains(x, y) || nearFrame
    }?.category?.id

    fun relationshipAt(x: Float, y: Float, tolerance: Float): String? = relationships.lastOrNull { line ->
        line.points.zipWithNext().any { (a, b) -> distanceToSegment(x, y, a, b) <= tolerance }
    }?.relationship?.id

    /** Column under the point if it lies on a column row of a table. */
    fun columnAt(tableId: String, x: Float, y: Float): Column? =
        tables[tableId]?.rows?.firstOrNull { it.rect.contains(x, y) }?.column

    /** Tables and notes lying completely inside the rectangle (marquee selection). */
    fun nodesIn(area: Rect): Set<String> =
        (tables.values.filter { area.containsRect(it.rect) }.map { it.table.id } +
            notes.filter { area.containsRect(it.rect) }.map { it.note.id }).toSet()

    /** Handles of the selected elements, in drawing order. */
    fun handles(selection: Set<String>): List<HandleSpot> = buildList {
        for (id in selection) {
            tables[id]?.rect?.let { add(HandleSpot(Handle.TableWidth(id), it.right, (it.top + it.bottom) / 2)) }
            notes.firstOrNull { it.note.id == id }?.rect?.let { add(HandleSpot(Handle.NoteSize(id), it.right, it.bottom)) }
        }
        for (line in relationships) {
            val r = line.relationship
            if (r.id !in selection) continue
            if (r.parentTableId == r.childTableId) {
                // one handle at the loop's outer corner: dragging sets the corner, a double click resets the loop
                val corner = line.points[2]
                add(HandleSpot(if (r.bendpoints.isEmpty()) Handle.NewBendpoint(r.id, 0) else Handle.Bendpoint(r.id, 0), corner.x, corner.y))
                continue
            }
            line.points.zipWithNext().forEachIndexed { i, (a, b) -> add(HandleSpot(Handle.NewBendpoint(r.id, i), (a.x + b.x) / 2, (a.y + b.y) / 2)) }
            r.bendpoints.indices.forEach { i -> add(HandleSpot(Handle.Bendpoint(r.id, i), line.points[i + 1].x, line.points[i + 1].y)) }
        }
    }

    /** Handle at the point; existing bendpoints take precedence over segment midpoints. */
    fun handleAt(x: Float, y: Float, selection: Set<String>, tolerance: Float): Handle? =
        handles(selection).filter { abs(it.x - x) <= tolerance && abs(it.y - y) <= tolerance }
            .minByOrNull { if (it.handle is Handle.NewBendpoint) 1 else 0 }?.handle

    private fun Rect.contains(x: Float, y: Float) = x >= left && x <= right && y >= top && y <= bottom
    private fun Rect.containsRect(r: Rect) = r.left >= left && r.right <= right && r.top >= top && r.bottom <= bottom

    companion object {
        internal fun distanceToSegment(x: Float, y: Float, a: Point, b: Point): Float {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0f) 0f else (((x - a.x) * dx + (y - a.y) * dy) / len2).coerceIn(0f, 1f)
            return kotlin.math.hypot(x - (a.x + t * dx), y - (a.y + t * dy))
        }

        /**
         * Orthogonal line between two tables: straight if the boxes overlap horizontally or vertically,
         * otherwise a Z with two bendpoints. Anchors are placed exactly on the line.
         */
        fun orthogonalRoute(parent: Rect, child: Rect): OrthogonalRoute {
            fun anchor(r: Rect, x: Float, y: Float) = Anchor(((x - r.left) / r.width * 100).toDouble(), ((y - r.top) / r.height * 100).toDouble())
            val xLo = max(parent.left, child.left)
            val xHi = min(parent.right, child.right)
            val yLo = max(parent.top, child.top)
            val yHi = min(parent.bottom, child.bottom)
            val pc = center(parent)
            val cc = center(child)
            if (xHi - xLo > 10 && (parent.bottom <= child.top || child.bottom <= parent.top)) {
                val x = ((xLo + xHi) / 2).roundToInt().toFloat()
                val down = parent.bottom <= child.top
                return OrthogonalRoute(
                    anchor(parent, x, if (down) parent.bottom else parent.top),
                    anchor(child, x, if (down) child.top else child.bottom), emptyList(),
                )
            }
            if (yHi - yLo > 10 && (parent.right <= child.left || child.right <= parent.left)) {
                val y = ((yLo + yHi) / 2).roundToInt().toFloat()
                val right = parent.right <= child.left
                return OrthogonalRoute(
                    anchor(parent, if (right) parent.right else parent.left, y),
                    anchor(child, if (right) child.left else child.right, y), emptyList(),
                )
            }
            val right = cc.x >= pc.x
            val px = if (right) parent.right else parent.left
            val cx = if (right) child.left else child.right
            val py = pc.y.roundToInt()
            val cy = cc.y.roundToInt()
            val midX = ((px + cx) / 2).roundToInt()
            return OrthogonalRoute(
                anchor(parent, px, py.toFloat()), anchor(child, cx, cy.toFloat()),
                listOf(org.ermaster2.model.Point(midX, py), org.ermaster2.model.Point(midX, cy)),
            )
        }

        /**
         * Squares an existing line [points] (parent border, bendpoints, child border) instead of routing it anew: every
         * segment becomes horizontal or vertical, whichever it is closer to, and neighbouring segments of the same
         * direction merge. A horizontal segment between two bendpoints keeps their mean height, a vertical one their
         * mean x; the first and last segment follow their bendpoint alone. So the bendpoints move as little as possible; the first and last segment are kept within their table so that the
         * line still leaves it at the border. Without bendpoints, or if only one segment is left: [orthogonalRoute].
         */
        fun orthogonalize(points: List<Point>, parent: Rect, child: Rect): OrthogonalRoute {
            if (points.size < 3) return orthogonalRoute(parent, child)
            fun horizontal(a: Point, b: Point) = abs(b.x - a.x) >= abs(b.y - a.y)
            val pts = points.toMutableList()
            var i = 1
            while (i < pts.size - 1) {
                if (horizontal(pts[i - 1], pts[i]) == horizontal(pts[i], pts[i + 1])) {
                    pts.removeAt(i)
                    i = max(1, i - 1)
                } else {
                    i++
                }
            }
            val m = pts.size - 1
            if (m < 2) return orthogonalRoute(parent, child)

            val h = List(m) { horizontal(pts[it], pts[it + 1]) }
            fun within(v: Float, lo: Float, hi: Float): Float {
                val margin = min(10f, (hi - lo) / 2)
                return v.coerceIn(lo + margin, hi - margin)
            }
            val c = List(m) { k ->
                val a = pts[k]
                val b = pts[k + 1]
                // the end points sit wherever the border is hit: the first and last leg follow the user's bendpoint
                val from = if (k == 0) b else a
                val to = if (k == m - 1) a else b
                var v = if (h[k]) (from.y + to.y) / 2 else (from.x + to.x) / 2
                if (k == 0) v = if (h[k]) within(v, parent.top, parent.bottom) else within(v, parent.left, parent.right)
                if (k == m - 1) v = if (h[k]) within(v, child.top, child.bottom) else within(v, child.left, child.right)
                v.roundToInt().toFloat()
            }
            val bends = (0 until m - 1).map { k -> if (h[k]) Point(c[k + 1], c[k]) else Point(c[k], c[k + 1]) }
            fun end(r: Rect, horizontalSegment: Boolean, coordinate: Float, toward: Point): Point {
                val mid = center(r)
                return if (horizontalSegment) Point(if (toward.x >= mid.x) r.right else r.left, coordinate)
                else Point(coordinate, if (toward.y >= mid.y) r.bottom else r.top)
            }
            val start = end(parent, h.first(), c.first(), bends.first())
            val finish = end(child, h.last(), c.last(), bends.last())

            // drop repeated points and bends that lie on a straight run (e.g. after clamping)
            val route = mutableListOf(start)
            for (p in bends + finish) if (p != route.last()) route += p
            var j = 1
            while (j < route.size - 1) {
                val (a, b, d) = Triple(route[j - 1], route[j], route[j + 1])
                if ((a.x == b.x && b.x == d.x) || (a.y == b.y && b.y == d.y)) route.removeAt(j) else j++
            }
            fun anchor(r: Rect, p: Point) = Anchor(((p.x - r.left) / r.width * 100).toDouble(), ((p.y - r.top) / r.height * 100).toDouble())
            return OrthogonalRoute(
                anchor(parent, route.first()), anchor(child, route.last()),
                route.subList(1, route.size - 1).map { org.ermaster2.model.Point(it.x.roundToInt(), it.y.roundToInt()) },
            )
        }

        fun compute(diagram: Diagram, style: DiagramStyle): DiagramLayout {
            val fkColumnIds = diagram.relationships.flatMap { r -> r.columns.map { it.childColumnId } }.toSet()
            val tables = diagram.tables.associate { it.id to tableBox(it, diagram.displayName(it), fkColumnIds, style) }
            val notes = diagram.notes.map { noteBox(it, style) }
            // several self relationships of one table are nested: the n-th lies further out
            val selfCount = mutableMapOf<String, Int>()
            val lines = diagram.relationships.mapNotNull { r ->
                val parent = tables[r.parentTableId]?.rect ?: return@mapNotNull null
                val child = tables[r.childTableId]?.rect ?: return@mapNotNull null
                val nesting = if (r.parentTableId == r.childTableId) {
                    val n = selfCount.getOrElse(r.parentTableId) { 0 }
                    selfCount[r.parentTableId] = n + 1
                    n
                } else 0
                RelationshipLine(r, route(r, parent, child, style, nesting))
            }
            val nodeRects = tables.mapValues { it.value.rect } + notes.associate { it.note.id to it.rect }
            val categories = diagram.categories.mapNotNull { c ->
                categoryRect(c, nodeRects, style)?.let { CategoryBox(c, it, Rect.makeXYWH(it.left, it.top, it.width, style.headerHeight)) }
            }
            val noteConnections = diagram.noteConnections.mapNotNull { c ->
                val note = nodeRects[c.noteId] ?: return@mapNotNull null
                val target = nodeRects[c.targetId] ?: return@mapNotNull null
                NoteConnectionLine(c, borderPoint(note, center(target)), borderPoint(target, center(note)))
            }
            return DiagramLayout(tables, notes, lines, categories, noteConnections)
        }

        private fun categoryRect(c: Category, nodeRects: Map<String, Rect>, style: DiagramStyle): Rect? {
            c.bounds?.let { b -> return Rect.makeXYWH(b.x.toFloat(), b.y.toFloat(), (b.width ?: 0).toFloat(), (b.height ?: 0).toFloat()) }
            val members = c.nodeIds.mapNotNull { nodeRects[it] }
            if (members.isEmpty()) return null
            val m = style.categoryMargin
            return Rect.makeLTRB(
                members.minOf { it.left } - m, members.minOf { it.top } - m - style.headerHeight,
                members.maxOf { it.right } + m, members.maxOf { it.bottom } + m,
            )
        }

        private fun tableBox(table: Table, title: String, fkColumnIds: Set<String>, style: DiagramStyle): TableBox {
            val rows = table.columns.map { c ->
                val fk = c.id in fkColumnIds
                val role = when {
                    c.primaryKey && fk -> ColumnRole.PRIMARY_AND_FOREIGN_KEY
                    c.primaryKey -> ColumnRole.PRIMARY_KEY
                    fk -> ColumnRole.FOREIGN_KEY
                    else -> ColumnRole.NORMAL
                }
                role to columnText(c)
            }
            // the header also carries a marker on the right
            val marker = marker(table)?.let { style.font.textWidth(it) + style.padding } ?: 0f
            val contentWidth = max(
                style.headerFont.textWidth(title) + 2 * style.padding + marker,
                (rows.maxOfOrNull { style.font.textWidth(it.second) } ?: 0f) + style.rowIndent + style.padding,
            )
            val width = max(table.bounds.width?.toFloat() ?: 0f, max(contentWidth, style.minTableWidth))
            val height = style.headerHeight + max(rows.size, 1) * style.rowHeight + style.bottomPadding

            val x = table.bounds.x.toFloat()
            val y = table.bounds.y.toFloat()
            val rect = Rect.makeXYWH(x, y, width, height)
            val header = Rect.makeXYWH(x, y, width, style.headerHeight)
            val rowBoxes = table.columns.zip(rows).mapIndexed { i, (c, r) ->
                RowBox(c, r.first, r.second, Rect.makeXYWH(x, y + style.headerHeight + i * style.rowHeight, width, style.rowHeight))
            }
            return TableBox(table, title, rect, header, rowBoxes)
        }

        /** Marker in the header of a view. */
        const val VIEW_MARKER = "view"

        /** Marker in the header of a table with row-level security, only where it is on: policies alone protect nothing. */
        const val ROW_SECURITY_MARKER = "RLS"

        fun marker(table: Table): String? = if (table.isView) VIEW_MARKER else ROW_SECURITY_MARKER.takeIf { table.rowSecurity.enabled }

        /** Row text as in ERMaster: `name type (NN)`, unique + NOT NULL as `(UNN)`, unique only as `(U)`. */
        fun columnText(c: Column): String {
            val flags = when {
                c.unique && c.notNull -> " (UNN)"
                c.unique -> " (U)"
                c.notNull -> " (NN)"
                else -> ""
            }
            return "${c.name} ${c.type}$flags".trimEnd()
        }

        private fun noteBox(note: Note, style: DiagramStyle): NoteBox {
            val x = note.bounds.x.toFloat()
            val y = note.bounds.y.toFloat()
            val raw = note.text.replace("\t", "    ").lines()
            val naturalWidth = (raw.maxOfOrNull { style.font.textWidth(it) } ?: 0f) + 2 * style.padding + style.noteFold
            val width = note.bounds.width?.toFloat() ?: min(max(naturalWidth, style.minNoteWidth), style.maxNoteWidth)
            val lines = raw.flatMap { wrap(it, style.font, width - 2 * style.padding - style.noteFold / 2) }
            val height = note.bounds.height?.toFloat() ?: (lines.size * style.noteLineHeight + 2 * style.padding)
            return NoteBox(note, Rect.makeXYWH(x, y, width, height), lines)
        }

        /**
         * Breaks [line] into lines no wider than [maxWidth]: at spaces, and inside a word that does not fit on its
         * own line (Japanese and Chinese text has no spaces) between characters.
         */
        private fun wrap(line: String, font: TextFont, maxWidth: Float): List<String> {
            if (line.isEmpty() || font.textWidth(line) <= maxWidth) return listOf(line)
            val result = mutableListOf<String>()
            var current = ""
            for (word in line.split(' ')) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                when {
                    font.textWidth(candidate) <= maxWidth -> current = candidate
                    current.isNotEmpty() && font.textWidth(word) <= maxWidth -> { result += current; current = word }
                    else -> {
                        // the word does not fit on a line of its own: fill the line up character by character
                        var rest = candidate
                        while (font.textWidth(rest) > maxWidth) {
                            val cut = fittingPrefix(rest, font, maxWidth)
                            result += rest.substring(0, cut).trimEnd()
                            rest = rest.substring(cut).trimStart()
                        }
                        current = rest
                    }
                }
            }
            result += current
            return result
        }

        /**
         * Length of the longest start of [text] that fits into [maxWidth], at least one character; never splits a
         * surrogate pair, keeps closing punctuation (、。」…) with the character before it and opening brackets (「（…)
         * with the character after it. Measures piece by piece, so that a long line without spaces stays linear.
         */
        private fun fittingPrefix(text: String, font: TextFont, maxWidth: Float): Int {
            var end = 0
            var width = 0f
            while (end < text.length) {
                var next = end + 1
                if (text[end].isHighSurrogate() && next < text.length) next++
                while (next < text.length && text[next] in CLOSING_PUNCTUATION) next++
                val pieceWidth = font.textWidth(text.substring(end, next))
                if (end > 0 && width + pieceWidth > maxWidth) break
                width += pieceWidth
                end = next
            }
            var cut = end
            while (cut > 1 && cut < text.length && text[cut - 1] in OPENING_BRACKETS) cut--
            return if (cut > 0 && text[cut - 1] !in OPENING_BRACKETS) cut else end
        }

        /** Characters that must not start a line in Japanese text (kinsoku). */
        private const val CLOSING_PUNCTUATION = "、。，．,.!?！？:;：；・’”)）」』】〕〉》］｝ー々ゝゞヽヾぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮヵヶ"

        /** Characters that must not end a line in Japanese text (kinsoku). */
        private const val OPENING_BRACKETS = "(（「『【〔〈《［｛‘“"

        /**
         * Routing as in ERMaster: from anchor to anchor, via bendpoints. Without a fixed
         * anchor, the line aims at the center and is clipped at the box border.
         */
        private fun route(r: Relationship, parent: Rect, child: Rect, style: DiagramStyle, nesting: Int = 0): List<Point> {
            if (r.parentTableId == r.childTableId) {
                return selfLoop(parent, style, nesting, r.bendpoints.firstOrNull()?.let { Point(it.x.toFloat(), it.y.toFloat()) })
            }
            val inner = r.bendpoints.map { Point(it.x.toFloat(), it.y.toFloat()) }
            val parentAnchor = r.parentAnchor?.let { anchorPoint(parent, it) }
            val childAnchor = r.childAnchor?.let { anchorPoint(child, it) }
            val start = parentAnchor ?: borderPoint(parent, inner.firstOrNull() ?: childAnchor ?: center(child))
            val end = childAnchor ?: borderPoint(child, inner.lastOrNull() ?: parentAnchor ?: center(parent))
            return listOf(start) + inner + end
        }

        private fun anchorPoint(rect: Rect, anchor: Anchor) =
            Point(rect.left + rect.width * (anchor.xPercent / 100).toFloat(), rect.top + rect.height * (anchor.yPercent / 100).toFloat())

        /**
         * Self relationship: a rectangular loop around one corner of the table. Without [corner] it goes out on the right
         * and back in at the bottom (as in ERMaster). [corner] (the relationship's first bendpoint, set by dragging the
         * loop's handle) is the outer corner of the loop; it also picks the table corner the loop goes around.
         * [nesting] > 0 puts further self relationships of the same table outside the earlier ones.
         */
        private fun selfLoop(rect: Rect, style: DiagramStyle, nesting: Int, corner: Point?): List<Point> {
            val d = style.selfLoopDistance
            val gap = style.selfLoopSpacing * nesting
            val c = center(rect)
            val right = corner?.let { it.x >= c.x } ?: true
            val down = corner?.let { it.y >= c.y } ?: true
            // where the legs leave and enter the table: near the corner, nested loops further inside along the border
            val insetY = (min(d, rect.height / 3) + gap).coerceAtMost(rect.height - 4f)
            val insetX = (min(2 * d, rect.width / 3) + gap).coerceAtMost(rect.width - 4f)
            val sideX = if (right) rect.right else rect.left
            val sideY = if (down) rect.bottom - insetY else rect.top + insetY
            val edgeX = if (right) rect.right - insetX else rect.left + insetX
            val edgeY = if (down) rect.bottom else rect.top
            val min = style.selfLoopSpacing
            val cx = when {
                corner == null -> rect.right + d + gap
                right -> max(corner.x, rect.right + min)
                else -> min(corner.x, rect.left - min)
            }
            val cy = when {
                corner == null -> rect.bottom + d + gap
                down -> max(corner.y, rect.bottom + min)
                else -> min(corner.y, rect.top - min)
            }
            return listOf(Point(sideX, sideY), Point(cx, sideY), Point(cx, cy), Point(edgeX, cy), Point(edgeX, edgeY))
        }

        private fun center(r: Rect) = Point((r.left + r.right) / 2, (r.top + r.bottom) / 2)

        /** Intersection of the segment center → [toward] with the rectangle's border. */
        internal fun borderPoint(rect: Rect, toward: Point): Point {
            val c = center(rect)
            val dx = toward.x - c.x
            val dy = toward.y - c.y
            if (dx == 0f && dy == 0f) return c
            val sx = if (dx != 0f) (rect.width / 2) / abs(dx) else Float.MAX_VALUE
            val sy = if (dy != 0f) (rect.height / 2) / abs(dy) else Float.MAX_VALUE
            val s = min(min(sx, sy), 1f)
            return Point(c.x + dx * s, c.y + dy * s)
        }
    }
}
