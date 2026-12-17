package org.ermaster2.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Palette icons in the spirit of ERMaster's (small tables, relationship lines, note sheet, dashed category frame),
 * drawn as vectors on a 16×16 grid in the diagram's colors.
 */
@Composable
fun ToolIcon(tool: Tool, modifier: Modifier = Modifier, size: Dp = 20.dp, enabled: Boolean = true) {
    val colors = extraColors
    Canvas(modifier.size(size)) {
        scale(this.size.width / 16f, this.size.height / 16f, pivot = Offset.Zero) {
            val alpha = if (enabled) 1f else 0.35f
            with(IconPainter(this, alpha, colors)) { draw(tool) }
        }
    }
}

private val TABLE_HEADER = Color(0xFF5B6EC4)
private val VIEW_HEADER = Color(0xFF2F8C86)
private val KEY = Color(0xFFE0A800)
private val PLUS = Color(0xFF2E9E4F)
private val CATEGORY = Color(0xFF3FA34D)

private class IconPainter(val s: DrawScope, val alpha: Float, colors: ExtraColors) {
    private val INK = colors.iconInk
    private val ROW_LINE = colors.iconRowLine
    private val NOTE_FILL = colors.iconNoteFill
    private val FILL = colors.iconFill

    private val line = Stroke(width = 1f)

    fun draw(tool: Tool) = when (tool) {
        Tool.SELECT -> select()
        Tool.TABLE -> { table(1f, 3f, 12f, 12f, TABLE_HEADER, rows = 2); plus(13f, 3.5f) }
        Tool.VIEW -> { table(0.5f, 1.5f, 12f, 11f, VIEW_HEADER, rows = 2); magnifier(11f, 10.5f) }
        Tool.RELATIONSHIP -> {
            table(0.5f, 0.5f, 7f, 6f, TABLE_HEADER, rows = 1)
            table(8.5f, 9.5f, 7f, 6f, TABLE_HEADER, rows = 1)
            polyline(4f to 6.5f, 4f to 12.5f, 8.5f to 12.5f)
            crowsFoot(8.5f, 12.5f, horizontal = true)
        }
        Tool.EXISTING_COLUMNS_RELATIONSHIP -> {
            table(0.5f, 2f, 6f, 12f, TABLE_HEADER, rows = 3)
            table(9.5f, 2f, 6f, 12f, TABLE_HEADER, rows = 3)
            key(2.2f, 8f)
            polyline(6.5f to 8.5f, 9.5f to 8.5f)
            crowsFoot(9.5f, 8.5f, horizontal = true)
        }
        Tool.MANY_TO_MANY -> {
            table(0.5f, 0.5f, 5.5f, 5f, TABLE_HEADER, rows = 1)
            table(10f, 0.5f, 5.5f, 5f, TABLE_HEADER, rows = 1)
            table(5.25f, 10.5f, 5.5f, 5f, TABLE_HEADER, rows = 1)
            polyline(3.25f to 5.5f, 3.25f to 13f, 5.25f to 13f)
            crowsFoot(5.25f, 13f, horizontal = true)
            polyline(12.75f to 5.5f, 12.75f to 13f, 10.75f to 13f)
            crowsFoot(10.75f, 13f, horizontal = true, reversed = true)
        }
        Tool.SELF_RELATIONSHIP -> {
            table(0.5f, 5.5f, 10f, 10f, TABLE_HEADER, rows = 2)
            val loop = Path().apply {
                moveTo(10.5f, 11f)
                cubicTo(16.5f, 11f, 16.5f, 1f, 10.5f, 1f)
                cubicTo(7f, 1f, 5.5f, 2.5f, 5.5f, 5.5f)
            }
            s.drawPath(loop, INK.a(), style = Stroke(1.1f))
            crowsFoot(5.5f, 5.5f, horizontal = false)
        }
        Tool.NOTE -> note(2.5f, 0.5f, 11f, 15f)
        Tool.NOTE_CONNECTION -> {
            note(0.5f, 0.5f, 6f, 7.5f, lines = 2)
            table(8.5f, 9f, 7f, 6.5f, TABLE_HEADER, rows = 1)
            s.drawPath(
                Path().apply { moveTo(6.5f, 4.5f); lineTo(12f, 4.5f); lineTo(12f, 9f) }, INK.a(),
                style = Stroke(1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.5f, 1.2f))),
            )
        }
        Tool.CATEGORY -> {
            s.drawRect(CATEGORY.copy(alpha = 0.15f * alpha), Offset(0.5f, 2.5f), Size(15f, 11f))
            s.drawRect(CATEGORY.copy(alpha = 0.55f * alpha), Offset(0.5f, 2.5f), Size(15f, 3f))
            s.drawRect(
                CATEGORY.a(), Offset(0.5f, 2.5f), Size(15f, 11f),
                style = Stroke(1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f, 1.2f))),
            )
            table(3f, 7f, 5f, 5f, TABLE_HEADER, rows = 0)
            table(9.5f, 7f, 4f, 5f, TABLE_HEADER, rows = 0)
        }
    }

    private fun Color.a() = copy(alpha = this.alpha * this@IconPainter.alpha)

    private fun select() {
        val p = Path().apply {
            moveTo(3f, 0.8f); lineTo(3f, 13.2f); lineTo(6.1f, 10.3f); lineTo(8.4f, 15.2f)
            lineTo(10.4f, 14.3f); lineTo(8.2f, 9.6f); lineTo(12.4f, 9.6f); close()
        }
        s.drawPath(p, FILL.a())
        s.drawPath(p, INK.a(), style = line)
    }

    /** Small table: colored header, light (dark theme: dark) body with row lines, dark border. */
    private fun table(x: Float, y: Float, w: Float, h: Float, header: Color, rows: Int) {
        val headerHeight = minOf(3f, h / 2.5f)
        s.drawRect(FILL.a(), Offset(x, y), Size(w, h))
        s.drawRect(header.a(), Offset(x, y), Size(w, headerHeight))
        val body = h - headerHeight
        for (i in 1..rows) {
            val ry = y + headerHeight + body * i / (rows + 1)
            s.drawLine(ROW_LINE.a(), Offset(x + 1.2f, ry), Offset(x + w - 1.2f, ry), strokeWidth = 0.8f)
        }
        s.drawRoundRect(INK.a(), Offset(x, y), Size(w, h), CornerRadius(0.6f), style = line)
    }

    private fun plus(cx: Float, cy: Float) {
        s.drawCircle(FILL.a(), 3f, Offset(cx, cy))
        s.drawLine(PLUS.a(), Offset(cx - 2.2f, cy), Offset(cx + 2.2f, cy), strokeWidth = 1.6f)
        s.drawLine(PLUS.a(), Offset(cx, cy - 2.2f), Offset(cx, cy + 2.2f), strokeWidth = 1.6f)
    }

    private fun magnifier(cx: Float, cy: Float) {
        s.drawCircle(FILL.copy(alpha = 0.85f * alpha), 3f, Offset(cx, cy))
        s.drawCircle(INK.a(), 3f, Offset(cx, cy), style = Stroke(1.2f))
        s.drawLine(INK.a(), Offset(cx + 2.2f, cy + 2.2f), Offset(cx + 4.4f, cy + 4.4f), strokeWidth = 1.8f)
    }

    private fun key(x: Float, y: Float) {
        s.drawCircle(KEY.a(), 1.3f, Offset(x, y + 0.5f))
        s.drawLine(KEY.a(), Offset(x + 1f, y + 0.5f), Offset(x + 3.6f, y + 0.5f), strokeWidth = 1f)
        s.drawLine(KEY.a(), Offset(x + 3f, y + 0.5f), Offset(x + 3f, y + 1.6f), strokeWidth = 0.9f)
    }

    private fun polyline(vararg points: Pair<Float, Float>) {
        val p = Path().apply {
            moveTo(points[0].first, points[0].second)
            points.drop(1).forEach { lineTo(it.first, it.second) }
        }
        s.drawPath(p, INK.a(), style = Stroke(1.1f))
    }

    /** "Many" end of a relationship at (x, y), the toes pointing at the table. */
    private fun crowsFoot(x: Float, y: Float, horizontal: Boolean, reversed: Boolean = false) {
        val d = if (reversed) 2f else -2f
        if (horizontal) {
            s.drawLine(INK.a(), Offset(x + d, y), Offset(x, y - 1.8f), strokeWidth = 1f)
            s.drawLine(INK.a(), Offset(x + d, y), Offset(x, y + 1.8f), strokeWidth = 1f)
        } else {
            s.drawLine(INK.a(), Offset(x, y - 2f), Offset(x - 1.8f, y), strokeWidth = 1f)
            s.drawLine(INK.a(), Offset(x, y - 2f), Offset(x + 1.8f, y), strokeWidth = 1f)
        }
    }

    /** Sheet with a folded top-right corner and text lines. */
    private fun note(x: Float, y: Float, w: Float, h: Float, lines: Int = 4) {
        val fold = minOf(3.5f, w / 3f)
        val p = Path().apply {
            moveTo(x, y); lineTo(x + w - fold, y); lineTo(x + w, y + fold); lineTo(x + w, y + h); lineTo(x, y + h); close()
        }
        s.drawPath(p, NOTE_FILL.a())
        s.drawPath(p, INK.a(), style = line)
        s.drawPath(
            Path().apply { moveTo(x + w - fold, y); lineTo(x + w - fold, y + fold); lineTo(x + w, y + fold) },
            INK.a(), style = Stroke(0.8f),
        )
        val top = y + fold + 1.2f
        val step = (h - fold - 2.4f) / lines
        for (i in 0 until lines) {
            val ly = top + step * i + step / 2
            val end = if (i == lines - 1) x + w * 0.6f else x + w - 1.5f
            s.drawLine(ROW_LINE.a(), Offset(x + 1.5f, ly), Offset(end, ly), strokeWidth = 0.9f)
        }
    }
}
