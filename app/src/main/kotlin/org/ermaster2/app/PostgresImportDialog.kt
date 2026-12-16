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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ermaster2.dbimport.DbImportResult
import org.ermaster2.dbimport.PostgresConnection
import org.ermaster2.model.tr

/** "Import → PostgreSQL database": connection data, then the schema is read in the background. */
@Composable
fun PostgresImportDialog(driver: java.sql.Driver, onImported: (PostgresConnection, DbImportResult) -> Unit, onClose: () -> Unit) {
    DialogWindow(
        onCloseRequest = onClose, title = tr("Aus PostgreSQL importieren", "Import from PostgreSQL"), icon = AppIcon.painter,
        state = rememberDialogState(width = 480.dp, height = 640.dp),
    ) {
        AppTheme {
            Surface(Modifier.fillMaxSize()) {
                val (connection, schemas) = remember { AppSettings.loadPostgresImport() }
                PostgresImportPanel(connection, schemas, read = { c, s -> org.ermaster2.dbimport.PostgresImporter.import(c, driver, s) }, onImported = { c, s, result ->
                    AppSettings.savePostgresImport(c, s)
                    onImported(c, result)
                }, onCancel = onClose)
            }
        }
    }
}

/** The form; [read] runs in the background (replaced in tests). */
@Composable
internal fun PostgresImportPanel(
    initial: PostgresConnection,
    initialSchemas: String,
    read: (PostgresConnection, List<String>) -> DbImportResult,
    onImported: (PostgresConnection, String, DbImportResult) -> Unit,
    onCancel: () -> Unit,
) {
    var host by remember { mutableStateOf(initial.host) }
    var port by remember { mutableStateOf(initial.port.toString()) }
    var database by remember { mutableStateOf(initial.database) }
    var user by remember { mutableStateOf(initial.user) }
    var password by remember { mutableStateOf("") }
    var schemas by remember { mutableStateOf(initialSchemas) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val portNumber = port.trim().toIntOrNull()?.takeIf { it in 1..65535 }
    val ready = !busy && host.isNotBlank() && database.isNotBlank() && user.isNotBlank() && portNumber != null

    fun start() {
        if (!ready) return
        val connection = PostgresConnection(host.trim(), portNumber!!, database.trim(), user.trim(), password)
        busy = true
        error = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { read(connection, schemas.split(',').map { it.trim() }.filter { it.isNotEmpty() }) } }
            busy = false
            result.onSuccess { onImported(connection.copy(password = ""), schemas.trim(), it) }
                .onFailure { error = it.message ?: it.javaClass.simpleName }
        }
    }

    Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()).testTag("postgres-import")) {
        Text(tr("Schema einer PostgreSQL-Datenbank einlesen", "Read the schema of a PostgreSQL database"), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            tr("Gelesen werden nur Tabellen, Views, Schlüssel und Indizes (keine Daten); die Verbindung ist schreibgeschützt. Das Passwort wird nicht gespeichert.",
                "Only tables, views, keys and indexes are read (no data); the connection is read-only. The password is not stored."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(host, { host = it }, Modifier.weight(1f).testTag("pg-host"), label = { Text("Host") }, singleLine = true, enabled = !busy)
            OutlinedTextField(
                port, { port = it }, Modifier.width(100.dp).testTag("pg-port"), label = { Text("Port") }, singleLine = true, enabled = !busy,
                isError = portNumber == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
        OutlinedTextField(database, { database = it }, Modifier.fillMaxWidth().testTag("pg-database"), label = { Text(tr("Datenbank", "Database")) }, singleLine = true, enabled = !busy)
        OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth().testTag("pg-user"), label = { Text(tr("Benutzer", "User")) }, singleLine = true, enabled = !busy)
        OutlinedTextField(
            password, { password = it }, Modifier.fillMaxWidth().testTag("pg-password"), label = { Text(tr("Passwort", "Password")) }, singleLine = true,
            enabled = !busy, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        OutlinedTextField(
            schemas, { schemas = it }, Modifier.fillMaxWidth().testTag("pg-schemas"), label = { Text(tr("Schemas (leer: alle)", "Schemas (empty: all)")) },
            placeholder = { Text("public, sales") }, singleLine = true, enabled = !busy,
        )
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(tr("Import fehlgeschlagen: $it", "Import failed: $it"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("pg-error"))
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = ::start, enabled = ready) { Text(tr("Importieren", "Import")) }
            OutlinedButton(onClick = onCancel) { Text(tr("Abbrechen", "Cancel")) }
            if (busy) {
                CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
                Text(tr("Verbinde …", "Connecting …"), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
