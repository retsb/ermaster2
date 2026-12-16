package org.ermaster2.render

import org.ermaster2.erm.ErmImporter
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
        for (i in rects.indices) for (j in i + 1 until rects.size) {
            val (a, ra) = rects[i]
            val (b, rb) = rects[j]
            assertTrue(!ra.intersect(rb).let { it != null && it.width > 0 && it.height > 0 }, "$a overlaps $b")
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
        val testdata = Path.of(System.getProperty("ermaster2.testdata"))
        assumeTrue(Files.isDirectory(testdata), "testdata/ nicht vorhanden")
        val files = Files.walk(testdata).use { s -> s.filter { it.extension == "erm" }.sorted().toList() }
        return files.map { file ->
            DynamicTest.dynamicTest(file.name) {
                val imported = ErmImporter.import(file).diagram
                val d = AutoArrange.arrange(imported.copy(tables = imported.tables.map { it.copy(bounds = Bounds(0, 0)) }, categories = emptyList()), style)
                assertNoOverlap(d)
                if (file.name == "project.erm") Files.write(outDir.resolve("auto-arrange.png"), ImageExport.png(d))
            }
        }
    }
}
