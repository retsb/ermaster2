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
import androidx.compose.material3.RadioButton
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
import org.ermaster2.dbimport.H2Importer
import org.ermaster2.dbimport.JdbcDriver
import org.ermaster2.dbimport.MysqlImporter
import org.ermaster2.dbimport.OracleImporter
import org.ermaster2.dbimport.PostgresImporter
import org.ermaster2.dbimport.ServerConnection
import org.ermaster2.dbimport.SqlServerImporter
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.Database
import org.ermaster2.model.Txt
import java.nio.file.Path

/** The databases read over a server connection, with their JDBC driver. */
internal val SERVER_IMPORTS: Map<Database, JdbcDriver> = linkedMapOf(
    Database.POSTGRESQL to JdbcDriver.POSTGRESQL,
    Database.MYSQL to JdbcDriver.MARIADB,
    Database.MARIADB to JdbcDriver.MARIADB,
    Database.H2 to JdbcDriver.H2,
    Database.ORACLE to JdbcDriver.ORACLE,
    Database.SQLSERVER to JdbcDriver.SQLSERVER,
)

/** Default port of the database server. */
internal fun defaultPort(database: Database): Int = when (database) {
    Database.MYSQL, Database.MARIADB -> MysqlImporter.DEFAULT_PORT
    Database.H2 -> H2Importer.DEFAULT_PORT
    Database.ORACLE -> OracleImporter.DEFAULT_PORT
    Database.SQLSERVER -> SqlServerImporter.DEFAULT_PORT
    else -> PostgresImporter.DEFAULT_PORT
}

/**
 * Reads the schema of a server database; [schemas] only for databases with schemas. H2: without a host,
 * [ServerConnection.database] is the path of a database file.
 */
private fun readServer(database: Database, c: ServerConnection, driver: java.sql.Driver, schemas: List<String>): DbImportResult = when (database) {
    // the server decides; a warning tells if it is the other one of the two
    Database.MYSQL, Database.MARIADB -> MysqlImporter.import(c, driver, expected = database)
    Database.ORACLE -> OracleImporter.import(c, driver, schemas)
    Database.SQLSERVER -> SqlServerImporter.import(c, driver, schemas)
    Database.H2 -> if (c.host.isEmpty()) H2Importer.import(Path.of(c.database), c.user, c.password, driver, schemas) else H2Importer.import(c, driver, schemas)
    else -> PostgresImporter.import(c, driver, schemas)
}

/** "Import → PostgreSQL/MySQL database": connection data, then the schema is read in the background. */
@Composable
fun ServerImportDialog(database: Database, driver: java.sql.Driver, onImported: (ServerConnection, DbImportResult) -> Unit, onClose: () -> Unit) {
    val name = DialectConfig.of(database).name
    DialogWindow(
        onCloseRequest = onClose, title = Txt.serverImportDialog.import(name = name), icon = AppIcon.painter,
        state = rememberDialogState(width = 480.dp, height = 640.dp),
    ) {
        AppTheme {
            Surface(Modifier.fillMaxSize()) {
                val (connection, schemas) = remember { AppSettings.loadServerImport(database) }
                // H2 also reads database files
                val chooseFile = if (database == Database.H2) {
                    { FileChooser.open(window, Txt.serverImportDialog.chooseH2DatabaseFile, null, listOf("db"))?.toString() }
                } else null
                ServerImportPanel(database, connection, schemas, read = { c, s -> readServer(database, c, driver, s) }, onImported = { c, s, result ->
                    AppSettings.saveServerImport(database, c, s)
                    onImported(c, result)
                }, onCancel = onClose, chooseFile = chooseFile)
            }
        }
    }
}

/**
 * The form; [read] runs in the background (replaced in tests). The schema field only for databases with schemas.
 * With [chooseFile] (H2) the database may also be a file: the connection then has no host and its database is the path.
 */
@Composable
internal fun ServerImportPanel(
    database: Database,
    initial: ServerConnection,
    initialSchemas: String,
    read: (ServerConnection, List<String>) -> DbImportResult,
    onImported: (ServerConnection, String, DbImportResult) -> Unit,
    onCancel: () -> Unit,
    chooseFile: (() -> String?)? = null,
) {
    val config = DialectConfig.of(database)
    val withSchemas = config.features.schemas
    var fromFile by remember { mutableStateOf(chooseFile != null && initial.host.isEmpty()) }
    var host by remember { mutableStateOf(initial.host.ifEmpty { "localhost" }) }
    var port by remember { mutableStateOf(initial.port.toString()) }
    var name by remember { mutableStateOf(initial.database) }
    var user by remember { mutableStateOf(initial.user) }
    var password by remember { mutableStateOf("") }
    var schemas by remember { mutableStateOf(initialSchemas) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val portNumber = port.trim().toIntOrNull()?.takeIf { it in 1..65535 }
    val ready = !busy && name.isNotBlank() && user.isNotBlank() && (fromFile || (host.isNotBlank() && portNumber != null))

    fun start() {
        if (!ready) return
        val connection = if (fromFile) ServerConnection("", portNumber ?: defaultPort(database), name.trim(), user.trim(), password)
        else ServerConnection(host.trim(), portNumber!!, name.trim(), user.trim(), password)
        busy = true
        error = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { read(connection, if (withSchemas) schemas.split(',').map { it.trim() }.filter { it.isNotEmpty() } else emptyList()) } }
            busy = false
            result.onSuccess { onImported(connection.copy(password = ""), schemas.trim(), it) }
                .onFailure { error = it.message ?: it.javaClass.simpleName }
        }
    }

    Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()).testTag("server-import")) {
        Text(Txt.serverImportDialog.readSchemaDatabase(database = config.name), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            Txt.serverImportDialog.onlyTablesViewsKeysIndexes,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        if (chooseFile != null) Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(fromFile, onClick = { fromFile = true }, Modifier.testTag("db-from-file"), enabled = !busy)
            Text(Txt.common.file, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(16.dp))
            RadioButton(!fromFile, onClick = { fromFile = false }, Modifier.testTag("db-from-server"), enabled = !busy)
            Text(Txt.serverImportDialog.server, style = MaterialTheme.typography.bodyMedium)
        }
        if (fromFile) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name, { name = it }, Modifier.weight(1f).testTag("db-database"), label = { Text(Txt.serverImportDialog.databaseFileMvDb) },
                    singleLine = true, enabled = !busy,
                )
                OutlinedButton(onClick = { chooseFile?.invoke()?.let { name = it } }, enabled = !busy) { Text(Txt.serverImportDialog.browse) }
            }
            Text(
                Txt.serverImportDialog.h2ReadsFileReadOnly,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(host, { host = it }, Modifier.weight(1f).testTag("db-host"), label = { Text(Txt.serverImportDialog.host) }, singleLine = true, enabled = !busy)
                OutlinedTextField(
                    port, { port = it }, Modifier.width(100.dp).testTag("db-port"), label = { Text(Txt.common.port) }, singleLine = true, enabled = !busy,
                    isError = portNumber == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth().testTag("db-database"),
                label = {
                    Text(when {
                        chooseFile != null -> Txt.serverImportDialog.databaseNamePathServer
                        database == Database.ORACLE -> Txt.serverImportDialog.serviceNameEGFreepdb1
                        else -> Txt.common.database
                    })
                },
                singleLine = true, enabled = !busy,
            )
        }
        OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth().testTag("db-user"), label = { Text(Txt.serverImportDialog.user) }, singleLine = true, enabled = !busy)
        OutlinedTextField(
            password, { password = it }, Modifier.fillMaxWidth().testTag("db-password"), label = { Text(Txt.serverImportDialog.password) }, singleLine = true,
            enabled = !busy, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        if (withSchemas) OutlinedTextField(
            schemas, { schemas = it }, Modifier.fillMaxWidth().testTag("db-schemas"),
            // Oracle: a schema is a user; all of them would include Oracle's own
            label = { Text(if (database == Database.ORACLE) Txt.serverImportDialog.schemasEmptyYourOwn else Txt.serverImportDialog.schemasEmptyAll) },
            placeholder = { Text(when (database) { Database.ORACLE -> "shop, sales"; Database.SQLSERVER -> "dbo, sales"; else -> "public, sales" }) }, singleLine = true, enabled = !busy,
        )
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(Txt.serverImportDialog.importFailed(message = it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("db-error"))
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = ::start, enabled = ready) { Text(Txt.common.import) }
            OutlinedButton(onClick = onCancel) { Text(Txt.common.cancel) }
            if (busy) {
                CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
                Text(Txt.serverImportDialog.connecting, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
