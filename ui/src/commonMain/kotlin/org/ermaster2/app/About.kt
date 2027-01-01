package org.ermaster2.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import org.ermaster2.model.Txt

/** Pages of the project: GitHub and the website. */
object ProjectLinks {
    const val PROJECT = "https://github.com/retsb/ermaster2"
    private const val FILES = "$PROJECT/blob/main"
    const val LICENSE = "$FILES/LICENSE"
    const val NOTICES = "$FILES/THIRD-PARTY-NOTICES.md"

    /** The manual in the language of the user interface. */
    val manual: String get() = "$FILES/docs/" + Txt.aboutDialog.manualEnMd

    /** The queries on the website that read the schema of an existing database (`site/app.js` opens them); the website is German and English. */
    val queries: String get() = "https://retsb.github.io/ermaster2/" + (if (Texts.language == Language.GERMAN) "de/" else "") + "#sqlQuery"
}

/** What the "About" dialogs of the app and the page say; [runtime] is what the program runs on. */
@Composable
fun AboutText(version: String, runtime: String, icon: Painter?, onLink: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        icon?.let {
            Image(it, contentDescription = null, modifier = Modifier.size(64.dp))
            Spacer(Modifier.width(16.dp))
        }
        Column {
            Text("ERMaster2", style = MaterialTheme.typography.headlineSmall)
            Text("Version $version", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("about-version"))
            Text(Txt.aboutDialog.editorErDiagrams, style = MaterialTheme.typography.bodyMedium)
        }
    }
    Spacer(Modifier.height(16.dp))
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Text(Txt.aboutDialog.independentProjectModeledEclipsePlugin, style = MaterialTheme.typography.bodySmall, color = muted)
    Spacer(Modifier.height(8.dp))
    Text(Txt.aboutDialog.licenseApacheLicense20, style = MaterialTheme.typography.bodyMedium)
    Text(
        ProjectLinks.PROJECT,
        style = MaterialTheme.typography.bodyMedium.copy(textDecoration = TextDecoration.Underline),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clickable { onLink(ProjectLinks.PROJECT) },
    )
    Spacer(Modifier.height(8.dp))
    SelectionContainer { Text(runtime, style = MaterialTheme.typography.bodySmall, color = muted) }
}

/** "About" in the page: the license texts are on GitHub. */
@Composable
fun PageAboutPanel(version: String, runtime: String, onLink: (String) -> Unit, onClose: () -> Unit) = DialogBody("about", footer = {
    DialogFooter(onClose, Txt.common.close, start = {
        OutlinedButton(onClick = { onLink(ProjectLinks.LICENSE) }) { Text(Txt.aboutDialog.license) }
        OutlinedButton(onClick = { onLink(ProjectLinks.NOTICES) }) { Text(Txt.aboutDialog.thirdPartyComponents) }
    })
}) { AboutText(version, runtime, icon = null, onLink) }
