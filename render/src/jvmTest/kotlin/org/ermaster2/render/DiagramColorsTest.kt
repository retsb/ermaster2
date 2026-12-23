package org.ermaster2.render

import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Note
import org.ermaster2.model.Relationship
import org.ermaster2.model.Rgb
import org.ermaster2.model.Table
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DiagramColorsTest {

    private val diagram = Diagram(
        tables = listOf(
            Table("t1", "project", Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint", notNull = true, primaryKey = true), Column("c2", "name", "text"))),
            Table(
                "t2", "task", Bounds(300, 0),
                columns = listOf(Column("c3", "id", "bigint", notNull = true, primaryKey = true), Column("c4", "project_id", "bigint")),
            ),
        ),
        relationships = listOf(Relationship("r1", parentTableId = "t1", childTableId = "t2", columns = listOf(ColumnPair("c4", "c1")))),
        notes = listOf(Note("n1", "default note", Bounds(0, 150)), Note("n2", "own light color", Bounds(300, 150), Rgb(0xFF, 0xF4, 0xB8))),
    )

    /** WCAG contrast ratio of two opaque colors. */
    private fun contrast(a: Int, b: Int): Double {
        fun channel(c: Int) = (c / 255.0).let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        fun luminance(c: Int) = 0.2126 * channel(Color.getR(c)) + 0.7152 * channel(Color.getG(c)) + 0.0722 * channel(Color.getB(c))
        val (la, lb) = luminance(a) to luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    @Test
    fun `both schemes keep text readable`() {
        for ((name, c) in listOf("light" to DiagramStyle.Colors.LIGHT, "dark" to DiagramStyle.Colors.DARK)) {
            fun check(what: String, fg: Int, bg: Int, minimum: Double) =
                assertTrue(contrast(fg, bg) >= minimum, "$name: $what has contrast ${"%.2f".format(contrast(fg, bg))} < $minimum")
            check("text", c.text, c.tableFill, 7.0)
            check("primary key text", c.primaryKeyText, c.tableFill, 4.5)
            check("foreign key text", c.foreignKeyText, c.tableFill, 4.5)
            check("primary key text on its highlight", c.primaryKeyText, c.referencedHighlight, 4.5)
            check("foreign key text on its highlight", c.foreignKeyText, c.referencingHighlight, 4.5)
            check("text on the referenced highlight", c.text, c.referencedHighlight, 4.5)
            check("text on the referencing highlight", c.text, c.referencingHighlight, 4.5)
            check("header text", Color.WHITE, c.defaultHeader, 4.5)
            check("view header text", Color.WHITE, c.defaultViewHeader, 3.0)
            check("lines", c.line, c.background, 4.5)
            check("table border", c.tableBorder, c.background, 3.0)
            check("selection", c.selection, c.background, 3.0)
            val noteText = if (DiagramStyle.Colors.luminance(c.defaultNote) > 150) c.darkText else Color.WHITE
            check("note text", noteText, c.defaultNote, 4.5)
        }
        assertTrue(DiagramStyle.Colors.DARK.isDark)
        assertTrue(!DiagramStyle.Colors.LIGHT.isDark)
    }

    private fun pixels(colors: DiagramStyle.Colors): Pair<Bitmap, DiagramLayout> {
        val renderer = DiagramRenderer(colors = colors)
        val layout = renderer.layout(diagram)
        val area = ImageExport.area(layout)
        val surface = Surface.makeRasterN32Premul(area.width.toInt() + 1, area.height.toInt() + 1)
        surface.canvas.clear(colors.background)
        ImageExport.draw(layout, area, surface.canvas, renderer)
        val image = surface.makeImageSnapshot()
        Files.write(Files.createDirectories(Path.of("build/test-output")).resolve("colors-${if (colors.isDark) "dark" else "light"}.png"), image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        return Bitmap.makeFromImage(image) to layout
    }

    private fun Bitmap.at(layout: DiagramLayout, x: Float, y: Float): Int {
        val area = ImageExport.area(layout)
        return getColor((x - area.left).toInt(), (y - area.top).toInt())
    }

    @Test
    fun `the dark scheme draws tables dark, notes with own colors unchanged`() {
        val (bitmap, layout) = pixels(DiagramStyle.Colors.DARK)
        val table = layout.tables.getValue("t1").rect
        // right part of the last row: no text there
        assertEquals(DiagramStyle.Colors.DARK.tableFill, bitmap.at(layout, table.right - 4f, table.bottom - 4f))
        val ownNote = layout.notes.single { it.note.id == "n2" }.rect
        assertEquals(Color.makeRGB(0xFF, 0xF4, 0xB8), bitmap.at(layout, ownNote.left + 3f, ownNote.bottom - 3f))
        assertEquals(DiagramStyle.Colors.DARK.background, bitmap.at(layout, ImageExport.area(layout).left + 2f, ImageExport.area(layout).top + 2f))
    }

    @Test
    fun `image exports stay light`() {
        val png = ImageExport.png(diagram)
        val bitmap = Bitmap.makeFromImage(Image.makeFromEncoded(png))
        val layout = DiagramRenderer().layout(diagram)
        val table = layout.tables.getValue("t1").rect
        assertEquals(Color.WHITE, bitmap.at(layout, table.right - 4f, table.bottom - 4f))
        assertEquals(Color.WHITE, bitmap.getColor(2, 2))
        pixels(DiagramStyle.Colors.LIGHT)
    }
}
