package org.ermaster2.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.ermaster2.model.Rgb
import org.ermaster2.model.Txt

/** Tabs below the canvas: "Alle" ("All") and one per category. */
@Composable
fun CategoryTabs(editor: EditorState, modifier: Modifier = Modifier) {
    fun show(categoryId: String?) {
        editor.showCategory(categoryId)
        // who only looks wants to see all of it
        if (editor.readOnly) editor.view(ViewCommand.FIT_ALL)
        editor.focusCanvas()
    }
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp).testTag("category-tabs"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab(Txt.common.all, null, editor.activeCategoryId == null) { show(null) }
        editor.diagram.categories.forEach { c ->
            Tab("${c.name} (${c.nodeIds.size})", c.color, editor.activeCategoryId == c.id) { show(c.id) }
        }
    }
}

@Composable
private fun Tab(label: String, color: Rgb?, active: Boolean, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Column(Modifier.clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 4.dp).width(IntrinsicSize.Max)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (color != null) {
                Box(Modifier.size(9.dp).background(Color(color.r, color.g, color.b), CircleShape))
                Spacer(Modifier.width(5.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (active) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(3.dp))
        Box(Modifier.height(2.dp).fillMaxWidth().background(if (active) accent else Color.Transparent))
    }
}
