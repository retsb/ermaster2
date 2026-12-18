package org.ermaster2.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import org.ermaster2.model.tr

@Composable
fun McpDialog(service: McpService, onClose: () -> Unit) {
    DialogWindow(
        onCloseRequest = onClose, title = tr("KI-Schnittstelle (MCP)", "AI interface (MCP)"), icon = AppIcon.painter,
        state = rememberDialogState(width = 720.dp, height = 760.dp),
    ) {
        AppTheme {
            Surface(Modifier.fillMaxSize()) {
                McpPanel(service.settings, service.runningUrl, service.error, service::update, service::renewToken, SystemClipboard, McpServer.installedLauncher(), onClose)
            }
        }
    }
}

/** Switch, port, status, token and the setup for AI clients of the MCP server; [launcher]: path of the installed program, for the stdio server. */
@Composable
internal fun McpPanel(
    settings: McpSettings,
    runningUrl: String?,
    error: String?,
    onUpdate: (McpSettings) -> Unit,
    onRenewToken: () -> Unit,
    clipboard: TextClipboard,
    launcher: String?,
    onClose: () -> Unit,
) {
    var portText by remember(settings.port) { mutableStateOf(settings.port.toString()) }
    val port = portText.trim().toIntOrNull()?.takeIf { it in 1024..65535 }
    var copied by remember { mutableStateOf<String?>(null) }
    var stdioCopied by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()).testTag("mcp")) {
        Text(
            tr("Über das Model Context Protocol (MCP) kann eine KI wie Claude Code das offene Modell lesen und ändern. " +
                "Ihre Änderungen erscheinen sofort hervorgehoben; Sie behalten oder verwerfen sie, gespeichert wird nur von Ihnen.",
                "Through the Model Context Protocol (MCP), an AI such as Claude Code can read and change the open model. " +
                    "Its changes show up highlighted at once; you keep or discard them, and only you save."),
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                settings.enabled,
                onCheckedChange = { on -> onUpdate(settings.copy(enabled = on, port = port ?: settings.port)) },
                modifier = Modifier.testTag("mcp-enabled"),
            )
            Text(tr("MCP-Server einschalten", "Switch the MCP server on"))
            Spacer(Modifier.width(24.dp))
            OutlinedTextField(
                portText, { portText = it }, Modifier.width(120.dp).testTag("mcp-port"),
                label = { Text("Port") }, singleLine = true, isError = port == null,
            )
            if (port != null && port != settings.port) {
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { onUpdate(settings.copy(port = port)) }, Modifier.testTag("mcp-apply-port")) { Text(tr("Übernehmen", "Apply")) }
            }
        }
        if (port == null) {
            Text(tr("Port zwischen 1024 und 65535", "Port between 1024 and 65535"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(8.dp))
        val status = when {
            error != null -> tr("Start fehlgeschlagen (Port ${settings.port} belegt?): $error", "Start failed (port ${settings.port} in use?): $error")
            runningUrl != null -> tr("Läuft: $runningUrl (nur von diesem Rechner erreichbar)", "Running: $runningUrl (reachable from this computer only)")
            else -> tr("Aus", "Off")
        }
        Text(
            status, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("mcp-status"),
            color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        val token = settings.token
        if (token != null) {
            Spacer(Modifier.height(16.dp))
            Text(tr("Einrichten in Claude Code (einmal im Terminal ausführen):", "Setup in Claude Code (run once in a terminal):"), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            val command = McpServer.claudeCodeCommand(settings.port, token)
            Code(command, "mcp-command")
            Spacer(Modifier.height(12.dp))
            Text(tr("Andere MCP-Clients (Streamable HTTP):", "Other MCP clients (Streamable HTTP):"), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            val json = """{ "type": "http", "url": "http://127.0.0.1:${settings.port}/mcp", "headers": { "Authorization": "Bearer $token" } }"""
            Code(json, "mcp-json")
            Spacer(Modifier.height(8.dp))
            Text(
                tr("Wer das Token kennt, kann das offene Modell lesen und ändern. Ein neues Token macht alte Einrichtungen ungültig.",
                    "Anyone who knows the token can read and change the open model. A new token invalidates earlier setups."),
                style = MaterialTheme.typography.bodySmall, color = muted,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { clipboard.text = command; copied = tr("Befehl kopiert.", "Command copied.") }, Modifier.testTag("mcp-copy-command")) {
                    Text(tr("Befehl kopieren", "Copy command"))
                }
                OutlinedButton(onClick = { clipboard.text = json; copied = tr("Konfiguration kopiert.", "Configuration copied.") }) {
                    Text(tr("JSON kopieren", "Copy JSON"))
                }
                OutlinedButton(onClick = { onRenewToken(); copied = null }, Modifier.testTag("mcp-renew")) { Text(tr("Neues Token", "New token")) }
                copied?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = muted) }
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(tr("Ohne laufende App (stdio)", "Without the app running (stdio)"), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            tr("Der KI-Client startet das installierte Programm selbst und bearbeitet damit .erm2-Dateien, auch wenn ERMaster2 nicht läuft. " +
                "Dafür braucht es weder den Server oben noch ein Token. Einmal im Terminal ausführen:",
                "The AI client starts the installed program itself and edits .erm2 files with it, even when ERMaster2 is not running. " +
                    "This needs neither the server above nor a token. Run once in a terminal:"),
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
        Spacer(Modifier.height(4.dp))
        if (launcher != null) {
            val stdioCommand = McpServer.claudeCodeStdioCommand(launcher)
            Code(stdioCommand, "mcp-stdio-command")
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { clipboard.text = stdioCommand; stdioCopied = true }, Modifier.testTag("mcp-copy-stdio")) {
                    Text(tr("Befehl kopieren", "Copy command"))
                }
                if (stdioCopied) Text(tr("Befehl kopiert.", "Command copied."), style = MaterialTheme.typography.bodySmall, color = muted)
            }
        } else {
            Text(
                tr("Nur im installierten Programm verfügbar: diese Sitzung wurde nicht über dessen Starter gestartet (z. B. aus Gradle). " +
                    "Die Pfade je System nennt das Handbuch.",
                    "Only available in the installed program: this session was not started through its launcher (e.g. from Gradle). " +
                        "The manual lists the paths for each system."),
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("mcp-stdio-missing"),
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            Button(onClick = onClose) { Text(tr("Schließen", "Close")) }
        }
    }
}

@Composable
private fun Code(text: String, tag: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
        SelectionContainer {
            Text(text, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(8.dp).testTag(tag))
        }
    }
}
