package org.ermaster2.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.ermaster2.model.Txt

/** Esc that nothing in the dialog (such as an open menu) has used. */
fun closeByKey(e: KeyEvent, onClose: () -> Unit): Boolean =
    (e.type == KeyEventType.KeyDown && e.key == Key.Escape).also { if (it) onClose() }

/** Content of a dialog above its [footer], which stays in view. With [scroll] off the content scrolls its parts itself. */
@Composable
fun DialogBody(
    tag: String,
    modifier: Modifier = Modifier,
    /** Off for a dialog that is as high as its content, not a window with a size of its own. */
    fill: Boolean = true,
    scroll: Boolean = true,
    footer: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.testTag(tag).padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 12.dp)) {
        if (scroll) ScrollColumn(Modifier.weight(1f, fill), content = content) else Column(Modifier.weight(1f, fill), content = content)
        HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 8.dp))
        footer()
    }
}

/**
 * Buttons of a dialog at its bottom right: [close], then the [actions], the main one last. Without actions closing is the
 * main one. [start] takes what does not end the dialog or says how it is going, at the left.
 */
@Composable
fun DialogFooter(
    onClose: () -> Unit,
    close: String = Txt.common.cancel,
    start: @Composable RowScope.() -> Unit = {},
    closeModifier: Modifier = Modifier,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth().testTag("dialog-footer"), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically, start)
        if (actions == null) Button(onClick = onClose, closeModifier) { Text(close) }
        else {
            OutlinedButton(onClick = onClose, closeModifier) { Text(close) }
            actions()
        }
    }
}
