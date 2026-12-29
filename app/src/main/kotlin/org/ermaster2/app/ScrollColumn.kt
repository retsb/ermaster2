package org.ermaster2.app

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A column that scrolls and shows a scroll bar as long as there is more than the visible part. The bar lies in [inset] at the
 * right of the [content], which is always kept free: otherwise the text would wrap anew when the bar appears.
 */
@Composable
internal fun ScrollColumn(modifier: Modifier = Modifier, inset: Dp = 12.dp, contentModifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Box(modifier, propagateMinConstraints = true) {
        Column(Modifier.verticalScroll(scroll).padding(end = inset).then(contentModifier), content = content)
        // before the first layout the maximum is not known
        if (scroll.maxValue in 1 until Int.MAX_VALUE) {
            VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.matchParentSize().wrapContentWidth(Alignment.End).testTag("scrollbar"))
        }
    }
}
