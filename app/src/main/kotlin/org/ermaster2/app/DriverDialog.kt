package org.ermaster2.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ermaster2.dbimport.JdbcDriver
import org.ermaster2.dbimport.JdbcDrivers
import org.ermaster2.model.tr
import java.nio.file.Path
import java.sql.Driver
import java.util.Locale

/** Asks for the JDBC driver of [driver] when it is needed for the first time in this session. */
@Composable
fun DriverDialog(driver: JdbcDriver, onReady: (Driver) -> Unit, onClose: () -> Unit) {
    DialogWindow(
        onCloseRequest = onClose, title = tr("Datenbanktreiber", "Database driver"), icon = AppIcon.painter,
        state = rememberDialogState(width = 520.dp, height = 380.dp),
    ) {
        AppTheme {
            Surface(Modifier.fillMaxSize()) {
                DriverPanel(
                    driver,
                    download = { progress -> JdbcDrivers.download(driver, progress = progress) },
                    chooseJar = { FileChooser.open(window, tr("JDBC-Treiber wählen (.jar)", "Choose JDBC driver (.jar)"), null, listOf("jar")) },
                    loadJar = { JdbcDrivers.loadLocal(driver, it) },
                    onReady = onReady, onCancel = onClose,
                )
            }
        }
    }
}

/** The question and its actions; [download] and [loadJar] run in the background (replaced in tests). */
@Composable
internal fun DriverPanel(
    driver: JdbcDriver,
    download: ((Long, Long) -> Unit) -> Driver,
    chooseJar: () -> Path?,
    loadJar: (Path) -> Driver,
    onReady: (Driver) -> Unit,
    onCancel: () -> Unit,
) {
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun run(action: () -> Driver) {
        busy = true
        error = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(action) }
            busy = false
            progress = null
            result.onSuccess(onReady).onFailure { error = it.message ?: it.javaClass.simpleName }
        }
    }

    Column(Modifier.padding(20.dp).testTag("driver-dialog")) {
        Text(tr("JDBC-Treiber für ${driver.title} benötigt", "JDBC driver for ${driver.title} needed"), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            tr(
                "ERMaster2 liefert keine Datenbanktreiber mit. Für den Import wird ${driver.fileName} geladen und bis zum Programmende " +
                    "verwendet; gespeichert wird er nicht. Der Download kommt von Maven Central und wird anhand seiner Prüfsumme kontrolliert.",
                "ERMaster2 ships no database drivers. For the import, ${driver.fileName} is loaded and used until the program ends; " +
                    "it is not stored. The download comes from Maven Central and is checked against its checksum.",
            ),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            tr("Lizenz des Treibers: ${driver.license}", "License of the driver: ${driver.license}"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("driver-license"),
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { run { download { read, total -> progress = read to total } } }, enabled = !busy) {
                Text(tr("Herunterladen (ca. ${driver.megabytes} MB)", "Download (about ${driver.megabytes} MB)"))
            }
            OutlinedButton(onClick = { chooseJar()?.let { jar -> run { loadJar(jar) } } }, enabled = !busy) {
                Text(tr("Lokale jar-Datei …", "Local jar file …"))
            }
        }
        TextButton(onClick = onCancel) { Text(tr("Abbrechen", "Cancel")) }
        progress?.let { (read, total) ->
            Spacer(Modifier.height(12.dp))
            if (total > 0) LinearProgressIndicator(progress = { read.toFloat() / total }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(
                megabytes(read) + if (total > 0) " / " + megabytes(total) else "",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("driver-progress"),
            )
        }
        error?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("driver-error"))
        }
    }
}

private fun megabytes(bytes: Long) = String.format(Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)
