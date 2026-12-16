package org.ermaster2.render

import org.ermaster2.model.Anchor
import org.ermaster2.model.Bounds
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Relationship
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
    fun `Zeilentext wie in ERMaster`() {
        assertEquals("id bigserial (NN)", DiagramLayout.columnText(parent.columns[0]))
        assertEquals("x text (UNN)", DiagramLayout.columnText(Column("c", "x", "text", notNull = true, unique = true)))
        assertEquals("x text (U)", DiagramLayout.columnText(Column("c", "x", "text", unique = true)))
        assertEquals("x jsonb", DiagramLayout.columnText(Column("c", "x", "jsonb")))
    }

    @Test
    fun `Tabellen sind mindestens so breit wie ihr Inhalt und so hoch wie ihre Zeilen`() {
        val box = layout(fk).tables.getValue("t2")
        val longest = style.font.measureTextWidth(box.rows[1].text)
        assertTrue(box.rect.width >= longest + style.rowIndent)
        assertEquals(style.headerHeight + 2 * style.rowHeight + style.bottomPadding, box.rect.height)
        assertEquals(ColumnRole.FOREIGN_KEY, box.rows[1].role)
        assertEquals(ColumnRole.PRIMARY_KEY, box.rows[0].role)
        // gespeicherte Breite bleibt erhalten, wenn der Inhalt hineinpasst
        assertEquals(200f, layout().tables.getValue("t1").rect.width)
    }

    @Test
    fun `Linie beginnt und endet auf den Kastenrändern`() {
        val l = layout(fk)
        val line = l.relationships.single()
        val p = l.tables.getValue("t1").rect
        val c = l.tables.getValue("t2").rect
        assertEquals(p.right, line.points.first().x, 0.01f)
        assertEquals(c.left, line.points.last().x, 0.01f)
    }

    @Test
    fun `feste Andockpunkte werden in Prozent der Kastengröße umgerechnet`() {
        val l = layout(fk.copy(parentAnchor = Anchor(100.0, 50.0), childAnchor = Anchor(0.0, 25.0)))
        val p = l.tables.getValue("t1").rect
        val c = l.tables.getValue("t2").rect
        val line = l.relationships.single().points
        assertEquals(Point(p.right, p.top + p.height / 2), line.first())
        assertEquals(Point(c.left, c.top + c.height / 4), line.last())
    }

    @Test
    fun `Selbstbeziehung läuft rechts heraus und unten wieder hinein`() {
        val l = layout(fk.copy(childTableId = "t1"))
        val r = l.tables.getValue("t1").rect
        val pts = l.relationships.single().points
        assertEquals(r.right, pts.first().x)
        assertEquals(r.bottom, pts.last().y)
    }

    @Test
    fun `Randpunkt liegt auf der Verbindungslinie zur Mitte`() {
        val rect = Rect.makeXYWH(0f, 0f, 100f, 50f)
        assertEquals(Point(100f, 25f), DiagramLayout.borderPoint(rect, Point(300f, 25f)))
        assertEquals(Point(50f, 0f), DiagramLayout.borderPoint(rect, Point(50f, -100f)))
    }

    @Test
    fun `Kategorie ohne gespeicherte Fläche umschließt ihre Elemente`() {
        val l = layout(categories = listOf(Category("k", "alle", listOf("t1", "t2"))))
        val area = l.categories.single().rect
        l.tables.values.forEach { t ->
            assertTrue(area.left <= t.rect.left && area.right >= t.rect.right && area.top <= t.rect.top && area.bottom >= t.rect.bottom)
        }
    }

    @Test
    fun `Treffertests für Tabelle, Spalte, Linie und Rahmenauswahl`() {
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
        assertTrue(kotlin.math.abs(a.x - b.x) < 0.01f || kotlin.math.abs(a.y - b.y) < 0.01f, "Segment $a → $b ist schräg")
    }

    @Test
    fun `rechtwinklige Linie nebeneinander, übereinander und versetzt`() {
        val side = routed(Bounds(0, 0), Bounds(400, 10))
        assertEquals(2, side.size); assertOrthogonal(side)
        val stacked = routed(Bounds(0, 0), Bounds(20, 300))
        assertEquals(2, stacked.size); assertOrthogonal(stacked)
        val diagonal = routed(Bounds(0, 0), Bounds(500, 400))
        assertEquals(4, diagonal.size); assertOrthogonal(diagonal)
    }

    @Test
    fun `Anfasser für markierte Tabelle und Beziehung`() {
        val d = fk.copy(bendpoints = listOf(org.ermaster2.model.Point(300, 200)))
        val l = layout(d)
        val t = l.tables.getValue("t1").rect
        assertEquals(Handle.TableWidth("t1"), l.handleAt(t.right, (t.top + t.bottom) / 2, setOf("t1"), 4f))
        assertEquals(null, l.handleAt(t.right, (t.top + t.bottom) / 2, emptySet(), 4f))
        assertEquals(Handle.Bendpoint("r1", 0), l.handleAt(300f, 200f, setOf("r1"), 4f))
        val first = l.relationships.single().points.let { Point((it[0].x + it[1].x) / 2, (it[0].y + it[1].y) / 2) }
        assertEquals(Handle.NewBendpoint("r1", 0), l.handleAt(first.x, first.y, setOf("r1"), 4f))
    }
}
