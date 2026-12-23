package org.ermaster2.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.ermaster2.model.Txt

/** Red for errors, amber for warnings; neither is used for anything else (docs/ux-guidelines.md, section 6). */
@Composable
internal fun hintColor(isError: Boolean): Color = if (isError) MaterialTheme.colorScheme.error else extraColors.warning

/**
 * ✖ in a disc (error) or ! in a triangle (warning), drawn on a 16×16 grid. Not the characters ✖ and ⚠: the system's
 * emoji font draws them in colors of its own.
 */
@Composable
internal fun HintIcon(isError: Boolean, modifier: Modifier = Modifier) {
    val color = hintColor(isError)
    val sign = MaterialTheme.colorScheme.surface
    val description = if (isError) Txt.common.error else Txt.common.warning
    Canvas(modifier.size(14.dp).semantics { contentDescription = description }) {
        scale(size.width / 16f, size.height / 16f, pivot = Offset.Zero) {
            if (isError) {
                drawCircle(color, 7.5f, Offset(8f, 8f))
                drawLine(sign, Offset(5.3f, 5.3f), Offset(10.7f, 10.7f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                drawLine(sign, Offset(10.7f, 5.3f), Offset(5.3f, 10.7f), strokeWidth = 1.8f, cap = StrokeCap.Round)
            } else {
                val triangle = Path().apply { moveTo(8f, 1.8f); lineTo(14.8f, 14f); lineTo(1.2f, 14f); close() }
                drawPath(triangle, color)
                drawPath(triangle, color, style = Stroke(1.6f, join = StrokeJoin.Round))
                drawLine(sign, Offset(8f, 5.8f), Offset(8f, 9.6f), strokeWidth = 1.7f, cap = StrokeCap.Round)
                drawCircle(sign, 1f, Offset(8f, 12.2f))
            }
        }
    }
}

/** A finding: its icon and the text, both in the color of its kind. */
@Composable
internal fun HintText(isError: Boolean, text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        HintIcon(isError, Modifier.padding(top = 1.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = hintColor(isError), maxLines = maxLines)
    }
}
