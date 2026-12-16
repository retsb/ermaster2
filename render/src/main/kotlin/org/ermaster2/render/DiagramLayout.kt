package org.ermaster2.render

import org.ermaster2.model.Anchor
import org.ermaster2.model.Cardinality
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Note
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.jetbrains.skia.Font
import org.jetbrains.skia.Point
import org.jetbrains.skia.Rect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Rolle einer Spalte in der Darstellung. */
enum class ColumnRole { PRIMARY_KEY, FOREIGN_KEY, PRIMARY_AND_FOREIGN_KEY, NORMAL }

class RowBox(val column: Column, val role: ColumnRole, val text: String, val rect: Rect)

class TableBox(val table: Table, val rect: Rect, val header: Rect, val rows: List<RowBox>)

class NoteBox(val note: Note, val rect: Rect, val lines: List<String>)

class CategoryBox(val category: Category, val rect: Rect)

/** Anfasser an markierten Elementen. */
sealed interface Handle {
    /** Rechte Kante einer Tabelle: Breite ändern. */
    data class TableWidth(val tableId: String) : Handle
    /** Ecke rechts unten einer Notiz: Größe ändern. */
    data class NoteSize(val noteId: String) : Handle
    /** Vorhandener Knickpunkt [index] einer Beziehung. */
    data class Bendpoint(val relationshipId: String, val index: Int) : Handle
    /** Segmentmitte: Ziehen legt an Position [index] der Knickpunktliste einen neuen Knickpunkt an. */
    data class NewBendpoint(val relationshipId: String, val index: Int) : Handle
}

class HandleSpot(val handle: Handle, val x: Float, val y: Float)

/** Rechtwinklige Linienführung: feste Andockpunkte und Knickpunkte. */
data class OrthogonalRoute(val parentAnchor: Anchor, val childAnchor: Anchor, val bendpoints: List<org.ermaster2.model.Point>)

/**
 * Linienverlauf einer Beziehung. [points] beginnt am Rand der Elterntabelle und endet am Rand der Kindtabelle.
 */
class RelationshipLine(val relationship: Relationship, val points: List<Point>) {
    val parentCardinality: Cardinality get() = relationship.parentCardinality
    val childCardinality: Cardinality get() = relationship.childCardinality
}

/**
 * Berechnet Größen und Positionen aller Elemente. Wird von Darstellung und Export genutzt
 * und später vom Editor für Treffertests (Klick auf Tabelle, Spalte, Linie).
 */
class DiagramLayout(
    val tables: Map<String, TableBox>,
    val notes: List<NoteBox>,
    val relationships: List<RelationshipLine>,
    val categories: List<CategoryBox> = emptyList(),
) {
    /** Umschließendes Rechteck aller Elemente; `null` bei leerem Diagramm. */
    val bounds: Rect? by lazy {
        val rects = tables.values.map { it.rect } + notes.map { it.rect } + categories.map { it.rect } +
            relationships.flatMap { l -> l.points.map { Rect.makeXYWH(it.x, it.y, 0f, 0f) } }
        if (rects.isEmpty()) null
        else Rect.makeLTRB(rects.minOf { it.left }, rects.minOf { it.top }, rects.maxOf { it.right }, rects.maxOf { it.bottom })
    }

    // ------------------------------------------------------------ Treffertests (Modellkoordinaten)

    /** Rechteck einer Tabelle oder Notiz. */
    fun nodeRect(id: String): Rect? = tables[id]?.rect ?: notes.firstOrNull { it.note.id == id }?.rect

    /**
     * Oberstes Element am Punkt: Tabellen (zuoberst gezeichnet), dann Beziehungslinien, dann Notizen.
     * [tolerance] ist der Fangradius für Linien.
     */
    fun elementAt(x: Float, y: Float, tolerance: Float = 4f): String? {
        tables.values.reversed().firstOrNull { it.rect.contains(x, y) }?.let { return it.table.id }
        relationshipAt(x, y, tolerance)?.let { return it }
        return notes.reversed().firstOrNull { it.rect.contains(x, y) }?.note?.id
    }

    fun relationshipAt(x: Float, y: Float, tolerance: Float): String? = relationships.lastOrNull { line ->
        line.points.zipWithNext().any { (a, b) -> distanceToSegment(x, y, a, b) <= tolerance }
    }?.relationship?.id

    /** Spalte unter dem Punkt, falls er auf einer Spaltenzeile einer Tabelle liegt. */
    fun columnAt(tableId: String, x: Float, y: Float): Column? =
        tables[tableId]?.rows?.firstOrNull { it.rect.contains(x, y) }?.column

    /** Tabellen und Notizen, die vollständig im Rechteck liegen (Rahmenauswahl). */
    fun nodesIn(area: Rect): Set<String> =
        (tables.values.filter { area.containsRect(it.rect) }.map { it.table.id } +
            notes.filter { area.containsRect(it.rect) }.map { it.note.id }).toSet()

    /** Anfasser der markierten Elemente, in Zeichenreihenfolge. */
    fun handles(selection: Set<String>): List<HandleSpot> = buildList {
        for (id in selection) {
            tables[id]?.rect?.let { add(HandleSpot(Handle.TableWidth(id), it.right, (it.top + it.bottom) / 2)) }
            notes.firstOrNull { it.note.id == id }?.rect?.let { add(HandleSpot(Handle.NoteSize(id), it.right, it.bottom)) }
        }
        for (line in relationships) {
            val r = line.relationship
            if (r.id !in selection || r.parentTableId == r.childTableId) continue
            line.points.zipWithNext().forEachIndexed { i, (a, b) -> add(HandleSpot(Handle.NewBendpoint(r.id, i), (a.x + b.x) / 2, (a.y + b.y) / 2)) }
            r.bendpoints.indices.forEach { i -> add(HandleSpot(Handle.Bendpoint(r.id, i), line.points[i + 1].x, line.points[i + 1].y)) }
        }
    }

    /** Anfasser am Punkt; vorhandene Knickpunkte haben Vorrang vor Segmentmitten. */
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
         * Rechtwinklige Linie zwischen zwei Tabellen: gerade, wenn sich die Kästen waagrecht oder senkrecht
         * überlappen, sonst als Z mit zwei Knickpunkten. Andockpunkte werden exakt auf die Linie gelegt.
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

        fun compute(diagram: Diagram, style: DiagramStyle): DiagramLayout {
            val fkColumnIds = diagram.relationships.flatMap { r -> r.columns.map { it.childColumnId } }.toSet()
            val tables = diagram.tables.associate { it.id to tableBox(it, fkColumnIds, style) }
            val notes = diagram.notes.map { noteBox(it, style) }
            val lines = diagram.relationships.mapNotNull { r ->
                val parent = tables[r.parentTableId]?.rect ?: return@mapNotNull null
                val child = tables[r.childTableId]?.rect ?: return@mapNotNull null
                RelationshipLine(r, route(r, parent, child, style))
            }
            val nodeRects = tables.mapValues { it.value.rect } + notes.associate { it.note.id to it.rect }
            val categories = diagram.categories.mapNotNull { c -> categoryRect(c, nodeRects, style)?.let { CategoryBox(c, it) } }
            return DiagramLayout(tables, notes, lines, categories)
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

        private fun tableBox(table: Table, fkColumnIds: Set<String>, style: DiagramStyle): TableBox {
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
            val contentWidth = max(
                style.headerFont.measureTextWidth(table.name) + 2 * style.padding,
                (rows.maxOfOrNull { style.font.measureTextWidth(it.second) } ?: 0f) + style.rowIndent + style.padding,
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
            return TableBox(table, rect, header, rowBoxes)
        }

        /** Zeilentext wie in ERMaster: `name typ (NN)`, unique + NOT NULL als `(UNN)`, nur unique als `(U)`. */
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
            val naturalWidth = (raw.maxOfOrNull { style.font.measureTextWidth(it) } ?: 0f) + 2 * style.padding + style.noteFold
            val width = note.bounds.width?.toFloat() ?: min(max(naturalWidth, style.minNoteWidth), style.maxNoteWidth)
            val lines = raw.flatMap { wrap(it, style.font, width - 2 * style.padding - style.noteFold / 2) }
            val height = note.bounds.height?.toFloat() ?: (lines.size * style.noteLineHeight + 2 * style.padding)
            return NoteBox(note, Rect.makeXYWH(x, y, width, height), lines)
        }

        private fun wrap(line: String, font: Font, maxWidth: Float): List<String> {
            if (line.isEmpty() || font.measureTextWidth(line) <= maxWidth) return listOf(line)
            val result = mutableListOf<String>()
            var current = ""
            for (word in line.split(' ')) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (font.measureTextWidth(candidate) <= maxWidth || current.isEmpty()) current = candidate
                else { result += current; current = word }
            }
            result += current
            return result
        }

        /**
         * Linienführung wie in ERMaster: von Andockpunkt zu Andockpunkt, über Knickpunkte. Ohne festen
         * Andockpunkt zielt die Linie auf die Mitte und wird am Kastenrand abgeschnitten.
         */
        private fun route(r: Relationship, parent: Rect, child: Rect, style: DiagramStyle): List<Point> {
            if (r.parentTableId == r.childTableId) return selfLoop(parent, style)
            val inner = r.bendpoints.map { Point(it.x.toFloat(), it.y.toFloat()) }
            val parentAnchor = r.parentAnchor?.let { anchorPoint(parent, it) }
            val childAnchor = r.childAnchor?.let { anchorPoint(child, it) }
            val start = parentAnchor ?: borderPoint(parent, inner.firstOrNull() ?: childAnchor ?: center(child))
            val end = childAnchor ?: borderPoint(child, inner.lastOrNull() ?: parentAnchor ?: center(parent))
            return listOf(start) + inner + end
        }

        private fun anchorPoint(rect: Rect, anchor: Anchor) =
            Point(rect.left + rect.width * (anchor.xPercent / 100).toFloat(), rect.top + rect.height * (anchor.yPercent / 100).toFloat())

        /** Selbstbeziehung: rechts aus der Tabelle heraus, unten wieder hinein (wie in ERMaster). */
        private fun selfLoop(rect: Rect, style: DiagramStyle): List<Point> {
            val d = style.selfLoopDistance
            val startY = rect.bottom - min(style.selfLoopDistance, rect.height / 3)
            val endX = rect.right - min(2 * d, rect.width / 3)
            return listOf(
                Point(rect.right, startY),
                Point(rect.right + d, startY),
                Point(rect.right + d, rect.bottom + d),
                Point(endX, rect.bottom + d),
                Point(endX, rect.bottom),
            )
        }

        private fun center(r: Rect) = Point((r.left + r.right) / 2, (r.top + r.bottom) / 2)

        /** Schnittpunkt der Strecke Mitte → [toward] mit dem Rand des Rechtecks. */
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
