package org.ermaster2.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import org.ermaster2.model.tr
import java.awt.Desktop
import java.net.URI

/** Facts about the running program, for the "About" dialog. */
internal object AppInfo {
    /** Set by the launcher (`-Dermaster2.version`, from `gradle.properties`); "dev" when started otherwise. */
    val version: String get() = System.getProperty("ermaster2.version") ?: "dev"
    const val PROJECT_URL = "https://github.com/retsb/ermaster2"
    val manualUrl: String get() = "$PROJECT_URL/blob/main/docs/" + tr("manual.md", "manual.en.md")
    val runtime: String get() =
        "Java ${System.getProperty("java.version")} (${System.getProperty("java.vendor")}), " +
            "${System.getProperty("os.name")} ${System.getProperty("os.version")} ${System.getProperty("os.arch")}"

    /** License texts packed into the jar (`legal/` in the resources); null if missing. */
    fun legalText(file: String): String? =
        AppInfo::class.java.getResourceAsStream("/legal/$file")?.use { it.readBytes().decodeToString() }

    /** Opens [url] in the browser; false if the system cannot. */
    fun browse(url: String): Boolean = runCatching {
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) return false
        Desktop.getDesktop().browse(URI(url))
        true
    }.getOrDefault(false)
}

@Composable
fun AboutDialog(onClose: () -> Unit) {
    DialogWindow(
        onCloseRequest = onClose, title = tr("Über ERMaster2", "About ERMaster2"), icon = AppIcon.painter,
        state = rememberDialogState(width = 640.dp, height = 560.dp),
    ) {
        AppTheme {
            Surface(Modifier.fillMaxSize()) { AboutPanel(onClose) }
        }
    }
}

private enum class LegalText(val file: String) { LICENSE("LICENSE"), NOTICES("THIRD-PARTY-NOTICES.md") }

@Composable
internal fun AboutPanel(onClose: () -> Unit) {
    var shown by remember { mutableStateOf<LegalText?>(null) }
    Column(Modifier.padding(20.dp).testTag("about")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon.painter?.let { Image(it, contentDescription = null, modifier = Modifier.size(64.dp)) }
            Spacer(Modifier.width(16.dp))
            Column {
                Text("ERMaster2", style = MaterialTheme.typography.headlineSmall)
                Text("Version ${AppInfo.version}", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("about-version"))
                Text(tr("Editor für ER-Diagramme", "Editor for ER diagrams"), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(16.dp))
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Text(
            tr("Unabhängiges Projekt, angelehnt an das Eclipse-Plugin ERMaster; es enthält keinen Code daraus und ist nicht mit dessen Autoren verbunden.",
                "Independent project, modeled on the Eclipse plugin ERMaster; it contains no code from it and is not affiliated with its authors."),
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
        Spacer(Modifier.height(8.dp))
        Text(tr("Lizenz: Apache License 2.0", "License: Apache License 2.0"), style = MaterialTheme.typography.bodyMedium)
        Text(
            AppInfo.PROJECT_URL,
            style = MaterialTheme.typography.bodyMedium.copy(textDecoration = TextDecoration.Underline),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable { AppInfo.browse(AppInfo.PROJECT_URL) },
        )
        Spacer(Modifier.height(8.dp))
        SelectionContainer {
            Text(AppInfo.runtime, style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { shown = if (shown == LegalText.LICENSE) null else LegalText.LICENSE }) {
                Text(tr("Lizenz", "License"))
            }
            OutlinedButton(onClick = { shown = if (shown == LegalText.NOTICES) null else LegalText.NOTICES }) {
                Text(tr("Komponenten von Dritten", "Third-party components"))
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = onClose) { Text(tr("Schließen", "Close")) }
        }
        shown?.let { legal ->
            Spacer(Modifier.height(12.dp))
            val text = AppInfo.legalText(legal.file) ?: tr("Text nicht gefunden.", "Text not found.")
            SelectionContainer(Modifier.weight(1f).fillMaxWidth()) {
                Text(
                    text,
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp,
                    modifier = Modifier.verticalScroll(rememberScrollState()).testTag("about-legal"),
                )
            }
        }
    }
}
