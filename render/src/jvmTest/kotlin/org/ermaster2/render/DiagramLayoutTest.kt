package org.ermaster2.render

import org.ermaster2.model.Anchor
import org.ermaster2.model.Bounds
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Note
import org.ermaster2.model.NoteConnection
import org.ermaster2.model.Policy
import org.ermaster2.model.Relationship
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.Table
import org.jetbrains.skia.Point
import org.jetbrains.skia.Rect
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DiagramLayoutTest {

    private val style = DiagramStyle()

    private val parent = Table(
        "t1", "parent", Bounds(0, 0, width = 200),
        columns = listOf(Column("c1", "id", "bigserial", notNull = true, primaryKey = true)),
    )
    private val child = Table(
        "t2", "child", Bounds(400, 0),
        columns = listOf(
            Column("c2", "id", "bigserial", notNull = true, primaryKey = true),
            Column("c3", "parent_id_with_a_rather_long_name", "bigint", notNull = true),
        ),
    )
    private val fk = Relationship("r1", parentTableId = "t1", childTableId = "t2", columns = listOf(ColumnPair("c3", "c1")))

    private fun layout(vararg relationships: Relationship, categories: List<Category> = emptyList()) =
        DiagramLayout.compute(Diagram(listOf(parent, child), relationships.toList(), categories = categories), style)

    @Test
    fun `row text as in ERMaster`() {
        assertEquals("id bigserial (NN)", DiagramLayout.columnText(parent.columns[0]))
        assertEquals("x text (UNN)", DiagramLayout.columnText(Column("c", "x", "text", notNull = true, unique = true)))
        assertEquals("x text (U)", DiagramLayout.columnText(Column("c", "x", "text", unique = true)))
        assertEquals("x jsonb", DiagramLayout.columnText(Column("c", "x", "jsonb")))
    }

    @Test
    fun `tables are at least as wide as their content and as tall as their rows`() {
        val box = layout(fk).tables.getValue("t2")
        val longest = style.font.textWidth(box.rows[1].text)
        assertTrue(box.rect.width >= longest + style.rowIndent)
        assertEquals(style.headerHeight + 2 * style.rowHeight + style.bottomPadding, box.rect.height)
        assertEquals(ColumnRole.FOREIGN_KEY, box.rows[1].role)
        assertEquals(ColumnRole.PRIMARY_KEY, box.rows[0].role)
        // stored width is kept if the content fits
        assertEquals(200f, layout().tables.getValue("t1").rect.width)
    }

    @Test
    fun `line starts and ends on the box borders`() {
        val l = layout(fk)
        val line = l.relationships.single()
        val p = l.tables.getValue("t1").rect
        val c = l.tables.getValue("t2").rect
        assertEquals(p.right, line.points.first().x, 0.01f)
        assertEquals(c.left, line.points.last().x, 0.01f)
    }

    @Test
    fun `fixed anchors are converted from percent of the box size`() {
        val l = layout(fk.copy(parentAnchor = Anchor(100.0, 50.0), childAnchor = Anchor(0.0, 25.0)))
        val p = l.tables.getValue("t1").rect
        val c = l.tables.getValue("t2").rect
        val line = l.relationships.single().points
        assertEquals(Point(p.right, p.top + p.height / 2), line.first())
        assertEquals(Point(c.left, c.top + c.height / 4), line.last())
    }

    @Test
    fun `self relationship leaves on the right and re-enters at the bottom`() {
        val l = layout(fk.copy(childTableId = "t1"))
        val r = l.tables.getValue("t1").rect
        val pts = l.relationships.single().points
        assertEquals(r.right, pts.first().x)
        assertEquals(r.bottom, pts.last().y)
    }

    @Test
    fun `several self relationships are nested and can be told apart`() {
        val first = fk.copy(childTableId = "t1")
        val second = fk.copy(id = "r2", childTableId = "t1")
        val l = layout(first, second)
        val (a, b) = l.relationships.map { it.points }
        val r = l.tables.getValue("t1").rect
        // the second loop lies outside the first: further right and further down, legs further inside along the border
        assertTrue(b[2].x > a[2].x && b[2].y > a[2].y)
        assertTrue(b[0].y < a[0].y && b.last().x < a.last().x)
        assertTrue(b.all { p -> a.none { it == p } })
        // each one is hit on its own outer leg
        assertEquals("r1", l.relationshipAt(a[2].x, (a[1].y + a[2].y) / 2, 3f))
        assertEquals("r2", l.relationshipAt(b[2].x, (b[1].y + b[2].y) / 2, 3f))
        assertEquals(r.right, b.first().x)
    }

    @Test
    fun `the corner of a self relationship loop is dragged and picks the table corner`() {
        val loop = fk.copy(childTableId = "t1")
        // unselected: no handle; selected without bendpoint: a new-bendpoint handle at the outer corner
        val plain = layout(loop)
        val corner = plain.relationships.single().points[2]
        assertEquals(emptyList(), plain.handles(emptySet()))
        assertEquals(Handle.NewBendpoint("r1", 0), plain.handleAt(corner.x, corner.y, setOf("r1"), 4f))

        // a bendpoint further out makes the loop larger; the handle moves along
        val larger = layout(loop.copy(bendpoints = listOf(org.ermaster2.model.Point(400, 150))))
        val pts = larger.relationships.single().points
        assertEquals(Point(400f, 150f), pts[2])
        assertEquals(Handle.Bendpoint("r1", 0), larger.handleAt(400f, 150f, setOf("r1"), 4f))

        // up and to the left of the table: the loop goes around the top left corner
        val r = plain.tables.getValue("t1").rect
        val topLeft = layout(loop.copy(bendpoints = listOf(org.ermaster2.model.Point(-60, -40)))).relationships.single().points
        assertEquals(r.left, topLeft.first().x)
        assertEquals(r.top, topLeft.last().y)
        assertEquals(Point(-60f, -40f), topLeft[2])

        // a corner inside the table is pushed out so that the loop stays visible
        val inside = layout(loop.copy(bendpoints = listOf(org.ermaster2.model.Point((r.right - 5).toInt(), (r.bottom - 5).toInt())))).relationships.single().points
        assertTrue(inside[2].x > r.right && inside[2].y > r.bottom)
    }

    @Test
    fun `border point lies on the line to the center`() {
        val rect = Rect.makeXYWH(0f, 0f, 100f, 50f)
        assertEquals(Point(100f, 25f), DiagramLayout.borderPoint(rect, Point(300f, 25f)))
        assertEquals(Point(50f, 0f), DiagramLayout.borderPoint(rect, Point(50f, -100f)))
    }

    @Test
    fun `category without stored area encloses its elements`() {
        val l = layout(categories = listOf(Category("k", "alle", listOf("t1", "t2"))))
        val area = l.categories.single().rect
        l.tables.values.forEach { t ->
            assertTrue(area.left <= t.rect.left && area.right >= t.rect.right && area.top <= t.rect.top && area.bottom >= t.rect.bottom)
        }
    }

    @Test
    fun `hit tests for table, column, line and marquee selection`() {
        val l = layout(fk)
        val p = l.tables.getValue("t1").rect
        val c = l.tables.getValue("t2").rect
        assertEquals("t1", l.elementAt(p.left + 5, p.top + 5))
        assertEquals("c3", l.columnAt("t2", c.left + 30, l.tables.getValue("t2").rows[1].rect.top + 3)?.id)
        val line = l.relationships.single().points
        val mid = Point((line.first().x + line.last().x) / 2, (line.first().y + line.last().y) / 2 + 2)
        assertEquals("r1", l.elementAt(mid.x, mid.y))
        assertEquals(null, l.elementAt(mid.x, mid.y + 50))
        assertEquals(setOf("t1"), l.nodesIn(Rect.makeLTRB(p.left - 1, p.top - 1, p.right + 1, p.bottom + 1)))
        assertEquals(setOf("t1", "t2"), l.nodesIn(Rect.makeLTRB(-10f, -10f, 2000f, 2000f)))
    }

    private fun routed(parentAt: Bounds, childAt: Bounds): List<Point> {
        val tables = listOf(parent.copy(bounds = parentAt), child.copy(bounds = childAt))
        val first = DiagramLayout.compute(Diagram(tables, listOf(fk)), style)
        val route = DiagramLayout.orthogonalRoute(first.tables.getValue("t1").rect, first.tables.getValue("t2").rect)
        val r = fk.copy(parentAnchor = route.parentAnchor, childAnchor = route.childAnchor, bendpoints = route.bendpoints)
        return DiagramLayout.compute(Diagram(tables, listOf(r)), style).relationships.single().points
    }

    private fun assertOrthogonal(points: List<Point>) = points.zipWithNext().forEach { (a, b) ->
        assertTrue(kotlin.math.abs(a.x - b.x) < 0.01f || kotlin.math.abs(a.y - b.y) < 0.01f, "segment $a → $b is diagonal")
    }

    @Test
    fun `note connection runs border to border, is hit and counts for the bounds`() {
        val note = Note("n1", "Hinweis", Bounds(0, 300, 100, 40))
        val l = DiagramLayout.compute(
            Diagram(listOf(parent, child), notes = listOf(note), noteConnections = listOf(NoteConnection("nc1", "n1", "t1"))), style,
        )
        val line = l.noteConnections.single()
        assertEquals(300f, line.from.y) // top border of the note
        assertEquals(l.tables.getValue("t1").rect.bottom, line.to.y) // bottom border of the table
        val mid = Point((line.from.x + line.to.x) / 2, (line.from.y + line.to.y) / 2)
        assertEquals("nc1", l.elementAt(mid.x, mid.y))
        // a connection to a missing element is not drawn
        val broken = DiagramLayout.compute(Diagram(listOf(parent), notes = listOf(note), noteConnections = listOf(NoteConnection("nc1", "n1", "x"))), style)
        assertTrue(broken.noteConnections.isEmpty())
    }

    @Test
    fun `FK columns stay marked when the parent table is not shown, without a line`() {
        val l = DiagramLayout.compute(Diagram(listOf(child), listOf(fk)), style)
        assertEquals(ColumnRole.FOREIGN_KEY, l.tables.getValue("t2").rows[1].role)
        assertTrue(l.relationships.isEmpty())
    }

    @Test
    fun `a category is hit on its title strip and its frame, not inside`() {
        val l = layout(categories = listOf(Category("k1", "Kern", emptyList(), Bounds(0, 300, 400, 200))))
        assertEquals("k1", l.elementAt(200f, 310f)) // title strip
        assertEquals("k1", l.elementAt(2f, 400f)) // left edge
        assertEquals("k1", l.elementAt(403f, 400f)) // just outside the right edge
        assertEquals("k1", l.elementAt(200f, 498f)) // bottom edge
        assertEquals(null, l.elementAt(200f, 400f)) // inside: free for frame selection
        assertEquals(null, l.elementAt(200f, 520f)) // outside
    }

    @Test
    fun `orthogonal line side by side, stacked and offset`() {
        val side = routed(Bounds(0, 0), Bounds(400, 10))
        assertEquals(2, side.size); assertOrthogonal(side)
        val stacked = routed(Bounds(0, 0), Bounds(20, 300))
        assertEquals(2, stacked.size); assertOrthogonal(stacked)
        val diagonal = routed(Bounds(0, 0), Bounds(500, 400))
        assertEquals(4, diagonal.size); assertOrthogonal(diagonal)
    }

    /** Squares the line drawn with [bendpoints] between tables at [parentAt] and [childAt]; returns the new line. */
    private fun squared(parentAt: Bounds, childAt: Bounds, vararg bendpoints: Pair<Int, Int>, image: String? = null): Pair<Relationship, List<Point>> {
        val tables = listOf(parent.copy(bounds = parentAt), child.copy(bounds = childAt))
        val drawn = fk.copy(bendpoints = bendpoints.map { (x, y) -> org.ermaster2.model.Point(x, y) })
        val before = DiagramLayout.compute(Diagram(tables, listOf(drawn)), style)
        val route = DiagramLayout.orthogonalize(
            before.relationships.single().points, before.tables.getValue("t1").rect, before.tables.getValue("t2").rect,
        )
        val r = drawn.copy(parentAnchor = route.parentAnchor, childAnchor = route.childAnchor, bendpoints = route.bendpoints)
        val after = DiagramLayout.compute(Diagram(tables, listOf(r)), style)
        if (image != null) {
            // before and after for looking at: build/test-output/orthogonal-<image>-{before,after}.png
            val dir = java.nio.file.Files.createDirectories(java.nio.file.Path.of("build/test-output"))
            java.nio.file.Files.write(dir.resolve("orthogonal-$image-before.png"), ImageExport.png(Diagram(tables, listOf(drawn))))
            java.nio.file.Files.write(dir.resolve("orthogonal-$image-after.png"), ImageExport.png(Diagram(tables, listOf(r))))
        }
        return r to after.relationships.single().points
    }

    @Test
    fun `orthogonal squares a roughly drawn line instead of routing it anew`() {
        // parent at the top left, child far below on the right; the user drew down, across and down again
        val (r, line) = squared(Bounds(0, 0, width = 200), Bounds(600, 400), 100 to 200, 640 to 212, image = "z")
        assertOrthogonal(line)
        // the bendpoints only moved to the nearest right angle: x of the first leg, mean height of the cross leg
        assertEquals(listOf(org.ermaster2.model.Point(100, 206), org.ermaster2.model.Point(640, 206)), r.bendpoints)
        val p = DiagramLayout.compute(Diagram(listOf(parent, child.copy(bounds = Bounds(600, 400)))), style).tables
        assertEquals(p.getValue("t1").rect.bottom, line.first().y) // leaves the parent downwards
        assertEquals(p.getValue("t2").rect.top, line.last().y) // enters the child from above
    }

    @Test
    fun `orthogonal keeps an L and merges legs of the same direction`() {
        // one bend near the corner: an L, not the Z through the middle
        val (l, lLine) = squared(Bounds(0, 0, width = 200), Bounds(600, 400), 660 to 30, image = "l")
        assertOrthogonal(lLine)
        assertEquals(1, l.bendpoints.size)
        // two bends almost in line with the start: one horizontal leg, then down
        val (m, mLine) = squared(Bounds(0, 0, width = 200), Bounds(600, 400), 300 to 28, 660 to 34)
        assertOrthogonal(mLine)
        assertEquals(1, m.bendpoints.size)
        // a bend far off the tables is clamped so that the line still starts at the table border
        val (c, cLine) = squared(Bounds(0, 0, width = 200), Bounds(600, 400), 400 to -200)
        assertOrthogonal(cLine)
        assertTrue(c.parentAnchor!!.xPercent in 0.0..100.0 && c.parentAnchor!!.yPercent in 0.0..100.0)
        // without bendpoints the computed route as before
        val (s, _) = squared(Bounds(0, 0), Bounds(400, 10))
        assertTrue(s.bendpoints.isEmpty())
    }

    @Test
    fun `handles for selected table and relationship`() {
        val d = fk.copy(bendpoints = listOf(org.ermaster2.model.Point(300, 200)))
        val l = layout(d)
        val t = l.tables.getValue("t1").rect
        assertEquals(Handle.TableWidth("t1"), l.handleAt(t.right, (t.top + t.bottom) / 2, setOf("t1"), 4f))
        assertEquals(null, l.handleAt(t.right, (t.top + t.bottom) / 2, emptySet(), 4f))
        assertEquals(Handle.Bendpoint("r1", 0), l.handleAt(300f, 200f, setOf("r1"), 4f))
        val first = l.relationships.single().points.let { Point((it[0].x + it[1].x) / 2, (it[0].y + it[1].y) / 2) }
        assertEquals(Handle.NewBendpoint("r1", 0), l.handleAt(first.x, first.y, setOf("r1"), 4f))
    }

    @Test
    fun `the header names the schema where it differs from the default and makes room for it`() {
        fun box(default: String?, schema: String?) = DiagramLayout.compute(
            Diagram(listOf(Table("t", "customer", Bounds(0, 0), schema = schema)), defaultSchema = default), style,
        ).tables.getValue("t")
        assertEquals("customer", box(null, null).title)
        assertEquals("customer", box("sales", null).title)
        assertEquals("customer", box("sales", "sales").title)
        assertEquals("sales.customer", box(null, "sales").title)
        val long = box("sales", "a_schema_with_a_rather_long_name")
        assertEquals("a_schema_with_a_rather_long_name.customer", long.title)
        assertTrue(long.rect.width >= style.headerFont.textWidth(long.title) + 2 * style.padding)
    }

    @Test
    fun `only a table with row-level security switched on is marked, and makes room for it`() {
        fun table(security: RowSecurity) = Table("t", "a_table_with_a_rather_long_name", Bounds(0, 0), rowSecurity = security)
        val policy = Policy("p", "p", using = "true")
        assertEquals(null, DiagramLayout.marker(table(RowSecurity())))
        assertEquals(null, DiagramLayout.marker(table(RowSecurity(forced = true, policies = listOf(policy)))), "policies alone protect nothing")
        assertEquals("RLS", DiagramLayout.marker(table(RowSecurity(enabled = true))))
        fun width(security: RowSecurity) = DiagramLayout.compute(Diagram(listOf(table(security))), style).tables.getValue("t").rect.width
        assertTrue(width(RowSecurity(enabled = true)) >= width(RowSecurity()) + style.font.textWidth("RLS"))
        assertTrue(">RLS<" in ImageExport.svg(Diagram(listOf(table(RowSecurity(enabled = true))))).decodeToString().replace(Regex("\\s"), ""))
    }
}
