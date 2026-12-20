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
import org.ermaster2.model.Txt

@Composable
fun McpDialog(service: McpService, onClose: () -> Unit) {
    DialogWindow(
        onCloseRequest = onClose, title = Txt.mcpDialog.aiInterfaceMcp, icon = AppIcon.painter,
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
            Txt.mcpDialog.throughModelContextProtocolMcp,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                settings.enabled,
                onCheckedChange = { on -> onUpdate(settings.copy(enabled = on, port = port ?: settings.port)) },
                modifier = Modifier.testTag("mcp-enabled"),
            )
            Text(Txt.mcpDialog.switchMcpServer)
            Spacer(Modifier.width(24.dp))
            OutlinedTextField(
                portText, { portText = it }, Modifier.width(120.dp).testTag("mcp-port"),
                label = { Text(Txt.common.port) }, singleLine = true, isError = port == null,
            )
            if (port != null && port != settings.port) {
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { onUpdate(settings.copy(port = port)) }, Modifier.testTag("mcp-apply-port")) { Text(Txt.mcpDialog.apply) }
            }
        }
        if (port == null) {
            Text(Txt.mcpDialog.portBetween102465535, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(8.dp))
        val status = when {
            error != null -> Txt.mcpDialog.startFailedPortUse(port = settings.port, error = error)
            runningUrl != null -> Txt.mcpDialog.runningReachableComputerOnly(runningUrl = runningUrl)
            else -> Txt.mcpDialog.off
        }
        Text(
            status, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("mcp-status"),
            color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        val token = settings.token
        if (token != null) {
            Spacer(Modifier.height(16.dp))
            Text(Txt.mcpDialog.setupClaudeCodeRunOnce, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            val command = McpServer.claudeCodeCommand(settings.port, token)
            Code(command, "mcp-command")
            Spacer(Modifier.height(12.dp))
            Text(Txt.mcpDialog.otherMcpClientsStreamableHttp, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            val json = """{ "type": "http", "url": "http://127.0.0.1:${settings.port}/mcp", "headers": { "Authorization": "Bearer $token" } }"""
            Code(json, "mcp-json")
            Spacer(Modifier.height(8.dp))
            Text(
                Txt.mcpDialog.anyoneWhoKnowsTokenCan,
                style = MaterialTheme.typography.bodySmall, color = muted,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { clipboard.text = command; copied = Txt.mcpDialog.commandCopied }, Modifier.testTag("mcp-copy-command")) {
                    Text(Txt.mcpDialog.copyCommand)
                }
                OutlinedButton(onClick = { clipboard.text = json; copied = Txt.mcpDialog.configurationCopied }) {
                    Text(Txt.mcpDialog.copyJson)
                }
                OutlinedButton(onClick = { onRenewToken(); copied = null }, Modifier.testTag("mcp-renew")) { Text(Txt.mcpDialog.newToken) }
                copied?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = muted) }
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(Txt.mcpDialog.withoutAppRunningStdio, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            Txt.mcpDialog.aiClientStartsInstalledProgram,
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
        Spacer(Modifier.height(4.dp))
        if (launcher != null) {
            val stdioCommand = McpServer.claudeCodeStdioCommand(launcher)
            Code(stdioCommand, "mcp-stdio-command")
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { clipboard.text = stdioCommand; stdioCopied = true }, Modifier.testTag("mcp-copy-stdio")) {
                    Text(Txt.mcpDialog.copyCommand)
                }
                if (stdioCopied) Text(Txt.mcpDialog.commandCopied, style = MaterialTheme.typography.bodySmall, color = muted)
            }
        } else {
            Text(
                Txt.mcpDialog.onlyAvailableInstalledProgramSession,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("mcp-stdio-missing"),
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            Button(onClick = onClose) { Text(Txt.common.close) }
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
