package org.ermaster2.render

import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.ViewDefinition
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AutoArrangeTest {

    private val style = DiagramStyle()
    private val outDir: Path = Files.createDirectories(Path.of("build/test-output"))

    private fun table(id: String, columns: Int = 2, view: Boolean = false) = Table(
        id, id, Bounds(0, 0), columns = (1..columns).map { Column("$id$it", "c$it", "bigint") },
        view = if (view) ViewDefinition("SELECT 1") else null,
    )

    private fun fk(parent: String, child: String) = Relationship("$parent-$child", null, parent, child, listOf(ColumnPair("${child}1", "${parent}1")))

    /** No two tables overlap (with a little air between them). */
    private fun assertNoOverlap(d: Diagram) {
        val rects = DiagramLayout.compute(d, style).tables.values.map { it.table.name to it.rect }
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                val (a, ra) = rects[i]
                val (b, rb) = rects[j]
                assertTrue(!ra.intersect(rb).let { it != null && it.width > 0 && it.height > 0 }, "$a overlaps $b")
            }
        }
    }

    /** Pieces of lines that run through a table they do not belong to. */
    private fun linesBehindTables(d: Diagram): List<String> {
        val layout = DiagramLayout.compute(d, style)
        return layout.relationships.filter { it.relationship.parentTableId != it.relationship.childTableId }.flatMap { line ->
            val r = line.relationship
            layout.tables.values.filter { it.table.id != r.parentTableId && it.table.id != r.childTableId }.filter { box ->
                line.points.zipWithNext().any { (a, b) -> java.awt.geom.Rectangle2D.Float(box.rect.left, box.rect.top, box.rect.width, box.rect.height).intersectsLine(a.x.toDouble(), a.y.toDouble(), b.x.toDouble(), b.y.toDouble()) }
            }.map { "${r.id} behind ${it.table.name}" }
        }
    }

    private fun shot(d: Diagram, name: String) = Files.write(outDir.resolve("auto-arrange-$name.png"), ImageExport.png(d, 1f))

    @Test
    fun `a table without parents stands beside its first child, and lines stay straight where they can`() {
        // the library of the command line tutorial: members used to stand at the far left, with lines running behind it
        val d = AutoArrange.arrange(
            Diagram(
                tables = listOf(table("books", 5), table("members", 7), table("loans", 6), table("authors", 3), table("book_authors", 3), table("book_copies", 3)),
                relationships = listOf(fk("members", "loans"), fk("books", "book_authors"), fk("authors", "book_authors"), fk("books", "book_copies"), fk("book_copies", "loans")),
            ),
            style,
        )
        shot(d, "library")
        val x = d.tables.associate { it.name to it.bounds.x }
        assertEquals(x["book_copies"], x["members"])
        assertEquals(emptyList(), linesBehindTables(d))
        assertEquals(emptyList(), d.relationships.flatMap { it.bendpoints })
        assertNoOverlap(d)
    }

    @Test
    fun `lines across columns, in cycles and in very wide diagrams run beside the tables`() {
        val names = (0 until 40).map { "t$it" }
        val chain = names.zipWithNext().map { (a, b) -> fk(a, b) }
        val far = (2 until 40).map { fk("t0", "t$it") } + (6 until 40).map { fk("t${it / 3}", "t$it") }
        val cycle = listOf(fk("t30", "t2"), fk("t39", "t0"))
        val random = kotlin.random.Random(83)
        val models = listOf(chain + far, chain + far + cycle) + List(20) {
            List(60) { fk("t${random.nextInt(40)}", "t${random.nextInt(40)}") }.distinctBy { it.id }
        }
        models.forEachIndexed { i, relationships ->
            val d = AutoArrange.arrange(Diagram(tables = names.map { table(it, 1 + it.length * 2) }, relationships = relationships), style)
            if (i == 5) shot(d, "random")
            assertNoOverlap(d)
            assertEquals(emptyList(), linesBehindTables(d), "model $i")
            assertTrue(DiagramLayout.compute(d, style).bounds!!.top >= 0)
        }
    }

    @Test
    fun `tables with many children do not make the diagram drift down`() {
        // the layer of the children is split into several columns, each with a lane for the lines to the next ones
        for (count in listOf(10, 20, 60, 200)) {
            for ((shape, parent) in listOf<Pair<String, (Int) -> Int>>("hub" to { 0 }, "tree" to { (it - 1) / 4 })) {
                val relationships = (1 until count).map { fk("t${parent(it)}", "t$it") }
                val d = AutoArrange.arrange(Diagram(tables = List(count) { table("t$it", 3 + it * 7 % 9) }, relationships = relationships), style)
                if (count == 60) shot(d, "$shape-60")
                val rects = DiagramLayout.compute(d, style).tables.values.map { it.rect }
                val height = rects.maxOf { it.bottom } - rects.minOf { it.top }
                val target = kotlin.math.sqrt(rects.sumOf { (it.width + 60.0) * (it.height + 60) }) * 0.8
                assertTrue(height <= 2 * target, "$shape with $count tables: $height high, target $target")
                assertNoOverlap(d)
                assertEquals(emptyList(), linesBehindTables(d), "$shape with $count tables")
            }
        }
    }

    @Test
    fun `parents stand left of their children, unconnected tables and views on the right`() {
        val d = AutoArrange.arrange(
            Diagram(
                tables = listOf(table("item"), table("orders"), table("customer"), table("country"), table("notes"), table("report", view = true)),
                relationships = listOf(fk("customer", "orders"), fk("orders", "item"), fk("country", "customer"), fk("orders", "orders")),
            ),
            style,
        )
        val x = d.tables.associate { it.name to it.bounds.x }
        assertTrue(x.getValue("country") < x.getValue("customer"))
        assertTrue(x.getValue("customer") < x.getValue("orders"))
        assertTrue(x.getValue("orders") < x.getValue("item"))
        assertTrue(x.getValue("item") < x.getValue("notes"))
        assertEquals(x.getValue("notes"), x.getValue("report"))
        assertNoOverlap(d)
    }

    @Test
    fun `a cycle of foreign keys is arranged too`() {
        val d = AutoArrange.arrange(
            Diagram(tables = listOf(table("a"), table("b"), table("c")), relationships = listOf(fk("a", "b"), fk("b", "c"), fk("c", "a"))),
            style,
        )
        assertEquals(3, d.tables.map { it.bounds.x to it.bounds.y }.toSet().size)
        assertNoOverlap(d)
    }

    @TestFactory
    fun `test models arranged anew have no overlapping tables`(): List<DynamicTest> {
        val corpus = Path.of(System.getProperty("ermaster2.corpus"))
        assumeTrue(Files.isDirectory(corpus), "corpus/ not available")
        val files = TestCorpus.modelFiles()
        return files.map { file ->
            DynamicTest.dynamicTest(file.name) {
                val imported = TestCorpus.load(file)
                val d = AutoArrange.arrange(imported.copy(tables = imported.tables.map { it.copy(bounds = Bounds(0, 0)) }, categories = emptyList()), style)
                assertNoOverlap(d)
                assertEquals(emptyList(), linesBehindTables(d))
                val bent = d.relationships.count { it.bendpoints.isNotEmpty() }
                println("%-28s %4d tables %4d lines, %d with bendpoints, was %d behind tables".format(file.name, d.tables.size, d.relationships.size, bent, linesBehindTables(imported).size))
                shot(d, file.name.substringBefore('.'))
            }
        }
    }
}
