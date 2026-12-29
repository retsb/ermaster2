package org.ermaster2.app

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.dialects.Dialects
import org.ermaster2.edit.ClipboardEdits
import org.ermaster2.edit.DatabaseConversion
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.DiagramSearch
import org.ermaster2.edit.DiagramValidator
import org.ermaster2.edit.ForeignKeyIndexes
import org.ermaster2.edit.SchemaDiff
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.ViewDefinition
import org.ermaster2.render.AutoArrange
import org.ermaster2.render.DiagramRenderer
import org.ermaster2.render.DiagramStyle
import org.ermaster2.render.ImageExport
import org.ermaster2.render.svg
import org.ermaster2.render.visibleArea
import org.jetbrains.skia.Surface
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * Large generated models (#111). The time of every function grows with the size of the model, not with its square:
 * a fixed limit in seconds would depend on the machine.
 */
class LargeModelTest {

    /** [n] tables with up to three foreign keys each: to a table all refer to, in a tree (with CASCADE) and in a chain; one view per 4 tables. */
    private fun model(n: Int): Diagram {
        fun parents(i: Int) = if (i == 0) emptyList() else listOf(0, i / 3, i - 1).distinct()
        val tables = (0 until n).map { i ->
            val own = listOf(Column("c$i-id", "id", "bigint", notNull = true, primaryKey = true)) +
                (1..8).map { Column("c$i-$it", "value_$it", if (it % 2 == 0) "varchar(100)" else "integer", comment = "Value $it") }
            val keys = parents(i).map { Column("c$i-fk$it", "table_${it}_id", "bigint", notNull = true) }
            Table(
                "t$i", "table_$i", Bounds(0, 0), comment = "Table $i", columns = own + keys,
                indexes = listOf(Index("i$i", "table_${i}_ix", columns = listOf(IndexColumn("c$i-1")))),
            )
        }
        val relationships = (0 until n).flatMap { i ->
            parents(i).map { p ->
                val onDelete = if (p == i / 3) ReferentialAction.CASCADE else null
                Relationship("r$i-$p", "table_${i}_fk$p", "t$p", "t$i", listOf(ColumnPair("c$i-fk$p", "c$p-id")), onDelete = onDelete)
            }
        }
        val views = (0 until n / 4).map { i ->
            val sql = "SELECT a.id, a.value_1, b.value_2 AS other FROM table_$i a JOIN table_${i + 1} b ON b.id = a.id"
            Table("v$i", "view_$i", Bounds(0, 0), view = ViewDefinition(sql))
        }
        return AutoArrange.arrange(ViewColumns.refresh(Diagram(tables + views, relationships)), DiagramStyle())
    }

    /** Every third table renamed, a column of every other one changed, and every tenth table deleted. */
    private fun changed(d: Diagram): Diagram = DiagramEdits.delete(d, d.tables.filterIndexed { i, _ -> i % 10 == 9 }.map { it.id }.toSet()).let { kept ->
        kept.copy(tables = kept.tables.mapIndexed { i, t ->
            when {
                t.isView -> t
                i % 3 == 0 -> t.copy(name = "new_${t.name}")
                i % 3 == 1 -> t.copy(columns = t.columns.map { if (it.name == "value_1") it.copy(type = "bigint") else it })
                else -> t
            }
        })
    }

    private val small = model(125)
    private val large = model(1000)

    /**
     * Computing time of one run in milliseconds, after some to warm up: the better of two averages. Time of this thread
     * instead of the clock's: a busy machine takes the processor away from the test, and the large model, which runs
     * longer, loses more by that (#144). Averages, because Windows counts this time in steps of 16 ms.
     */
    private fun millis(run: () -> Any?): Double {
        val warm = System.nanoTime() + 150_000_000
        do run() while (System.nanoTime() < warm)
        return (1..2).minOf {
            val start = threads.currentThreadCpuTime
            var runs = 0
            do {
                run()
                runs++
            } while (threads.currentThreadCpuTime - start < 100_000_000)
            (threads.currentThreadCpuTime - start) / 1e6 / runs
        }
    }

    private val threads = ManagementFactory.getThreadMXBean()

    /** [prepare] makes the input of [run] from the model; its time does not count. */
    private fun <T> grows(name: String, prepare: (Diagram) -> T, run: (T) -> Any?): DynamicTest = DynamicTest.dynamicTest(name) {
        val a = prepare(small)
        val b = prepare(large)
        var before = millis { run(a) }
        var after = millis { run(b) }
        fun tooSlow() = after >= 100 && after >= before * 30
        // other tests and containers running at the same time can slow down one measurement: quadratic code stays slow
        repeat(5) {
            if (tooSlow()) {
                before = minOf(before, millis { run(a) })
                after = minOf(after, millis { run(b) })
            }
        }
        println("%-32s %8.1f ms %8.1f ms  x%.1f".format(name, before, after, after / before))
        // 8 times the tables: about 8 times the time, 64 times if it were quadratic; short times vary too much to say
        assertFalse(tooSlow(), "$name: 125 tables %.1f ms, 1000 tables %.1f ms".format(before, after))
    }

    private fun grows(name: String, run: (Diagram) -> Any?): DynamicTest = grows(name, { it }, run)

    private fun converted(d: Diagram, database: Database) = if (d.database == database) d else DatabaseConversion.convert(d, database).diagram

    @TestFactory
    fun `the time grows with the size of the model`(): List<DynamicTest> = listOf(
        grows("automatic layout") { AutoArrange.arrange(it, DiagramStyle()) },
        grows("model check") { ModelCheck.check(it) },
        grows("validation") { DiagramValidator.check(it) },
        grows("search") { DiagramSearch.find(it, "value_7") },
        grows("missing foreign key indexes") { ForeignKeyIndexes.missing(it) },
        grows("create foreign key indexes") { ForeignKeyIndexes.addAll(it) },
        grows("columns of the views") { ViewColumns.refresh(it) },
        grows("columns of the views from functions", { d ->
            d.copy(
                tables = d.tables.map { t -> if (t.isView) t.copy(view = ViewDefinition("SELECT f.id, f.value_1 FROM ${t.name}_rows(1) f")) else t },
                sqlBlocks = d.tables.filter { it.isView }.mapIndexed { i, t ->
                    SqlBlock("b$i", "${t.name}_rows", SqlPosition.BEFORE_VIEWS, "CREATE FUNCTION ${t.name}_rows(n integer) RETURNS SETOF table_$i LANGUAGE sql AS 'SELECT 1'")
                },
            )
        }) { ViewColumns.refresh(it) },
        grows("write .erm2") { NativeFormat.write(it) },
        grows("read .erm2", { NativeFormat.write(it) }) { NativeFormat.read(it) },
        grows("copy and paste everything") { d -> ClipboardEdits.paste(d, ClipboardEdits.extract(d, d.tables.map { it.id }.toSet()), 20, 20) },
        grows("delete half of the tables") { d -> DiagramEdits.delete(d, d.tables.filterIndexed { i, _ -> i % 2 == 0 }.map { it.id }.toSet()) },
        grows("100 changes and undo") { d ->
            val editor = EditorState(d)
            repeat(100) { i -> editor.edit { DiagramEdits.moveNodes(it, setOf("t$i"), 5, 5) } }
            repeat(100) { editor.undo() }
        },
        grows("compare two versions", { it to changed(it) }) { (old, new) -> SchemaDiff.of(old, new) },
        grows("migration script", { it to changed(it) }) { (old, new) -> Dialects.migration(new.database).generate(old, new) },
        grows("migration script for MySQL", { d -> converted(d, Database.MYSQL).let { it to changed(it) } }) { (old, new) -> Dialects.migration(new.database).generate(old, new) },
        grows("migration script for SQLite", { d -> converted(d, Database.SQLITE).let { it to changed(it) } }) { (old, new) -> Dialects.migration(new.database).generate(old, new) },
        grows("diagram layout") { DiagramRenderer().layout(it) },
        grows("draw", { DiagramRenderer().layout(it) }) { layout ->
            Surface.makeRasterN32Premul(1600, 1000).use { surface ->
                surface.canvas.scale(0.1f, 0.1f)
                DiagramRenderer().render(layout, surface.canvas)
            }
        },
        grows("draw zoomed in", { DiagramRenderer().layout(it) }) { layout ->
            Surface.makeRasterN32Premul(1600, 1000).use { surface -> DiagramRenderer().render(layout, surface.canvas, visible = visibleArea(0f, 0f, 1f, 1600f, 1000f)) }
        },
        grows("SVG export") { ImageExport.svg(it) },
    ) + Database.entries.flatMap { database ->
        listOfNotNull(
            if (database == small.database) null else grows("convert to ${database.id}") { DatabaseConversion.convert(it, database) },
            grows("model check ${database.id}", { converted(it, database) }) { ModelCheck.check(it) },
            grows("SQL export ${database.id}", { converted(it, database) }) { Dialects.of(database).generate(it) },
            grows("SQL import ${database.id}", { Dialects.of(database).generate(converted(it, database)) }) { DdlImporter.import(it, database) },
        )
    }

    @Test
    fun `leaving out tables outside the window does not change the picture`() {
        val layout = DiagramRenderer().layout(small)
        fun picture(x: Float, y: Float, zoom: Float, visible: Boolean): ByteArray = Surface.makeRasterN32Premul(800, 600).use { surface ->
            surface.canvas.translate(x, y).scale(zoom, zoom)
            DiagramRenderer().render(layout, surface.canvas, selection = setOf("t3"), visible = if (visible) visibleArea(x, y, zoom, 800f, 600f) else null)
            surface.makeImageSnapshot().use { it.encodeToData()!!.bytes }
        }
        for ((x, y, zoom) in listOf(Triple(0f, 0f, 1f), Triple(-333f, -777f, 1f), Triple(-900f, -500f, 2f), Triple(50f, 40f, 0.3f))) {
            assertContentEquals(picture(x, y, zoom, visible = false), picture(x, y, zoom, visible = true), "$x, $y, $zoom")
        }
        // and they are left out: nothing is drawn where the window shows an empty part of the diagram
        Surface.makeRasterN32Premul(800, 600).use { surface ->
            fun bytes() = surface.makeImageSnapshot().use { it.encodeToData()!!.bytes }
            val empty = bytes()
            DiagramRenderer().render(layout, surface.canvas, visible = visibleArea(1e6f, 1e6f, 1f, 800f, 600f))
            assertContentEquals(empty, bytes())
        }
    }

    @Test
    fun `a large model survives file, export and import`() {
        assertEquals(large, NativeFormat.read(NativeFormat.write(large)))
        val imported = DdlImporter.import(Dialects.of(large.database).generate(large), large.database).diagram
        assertEquals(large.tables.map { it.name }.sorted(), imported.tables.map { it.name }.sorted())
        assertEquals(large.relationships.size, imported.relationships.size)
        assertEquals(emptyList(), ForeignKeyIndexes.missing(ForeignKeyIndexes.addAll(large)))
    }
}
