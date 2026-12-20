package org.ermaster2.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.Database
import org.ermaster2.model.Txt

/** "New model": the database is chosen once, when the model is created. */
@Composable
fun NewModelDialog(initial: Database, onCreate: (Database) -> Unit, onClose: () -> Unit) {
    DialogWindow(onCloseRequest = onClose, title = Txt.newModelDialog.newModel, icon = AppIcon.painter, state = rememberDialogState(width = 520.dp, height = 620.dp)) {
        AppTheme {
            Surface(Modifier.fillMaxSize()) { NewModelPanel(initial, onCreate, onClose) }
        }
    }
}

@Composable
internal fun NewModelPanel(
    initial: Database,
    onCreate: (Database) -> Unit,
    onCancel: () -> Unit,
    title: String = Txt.newModelDialog.whichDatabaseModel,
    hint: String = Txt.newModelDialog.decidesTypesNamesFeaturesSql,
    action: String = Txt.common.create,
    tag: String = "new-model",
) {
    var selected by remember { mutableStateOf(initial) }
    Column(Modifier.padding(20.dp).testTag(tag)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Database.entries.forEach { db ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { selected = db }.padding(vertical = 2.dp).testTag("database-${db.id}"),
            ) {
                RadioButton(selected == db, onClick = { selected = db })
                Column {
                    Text(DialectConfig.of(db).name, style = MaterialTheme.typography.bodyLarge)
                    Text(describe(db), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onCreate(selected) }) { Text(action) }
            OutlinedButton(onClick = onCancel) { Text(Txt.common.cancel) }
        }
    }
}


/** Import of an SQL file: for which database it is written (preselected: [guess], else [fallback]). */
@Composable
fun SqlImportDialog(fileName: String, guess: Database?, fallback: Database, onImport: (Database) -> Unit, onClose: () -> Unit) {
    DialogWindow(onCloseRequest = onClose, title = Txt.newModelDialog.importSqlFile, icon = AppIcon.painter, state = rememberDialogState(width = 520.dp, height = 640.dp)) {
        AppTheme {
            Surface(Modifier.fillMaxSize()) { SqlImportPanel(fileName, guess, fallback, onImport, onClose) }
        }
    }
}

@Composable
internal fun SqlImportPanel(fileName: String, guess: Database?, fallback: Database, onImport: (Database) -> Unit, onCancel: () -> Unit) =
    NewModelPanel(
        guess ?: fallback, onImport, onCancel,
        title = Txt.newModelDialog.whichDatabaseWritten(fileName = fileName),
        hint = (if (guess != null) Txt.newModelDialog.preselectedTypicalWordsFile
        else Txt.newModelDialog.fileGivesNoClearHintHint) +
            Txt.newModelDialog.databaseDecidesHowNamesTypes,
        action = Txt.common.import,
        tag = "sql-import",
    )

private fun describe(db: Database): String = when (db) {
    Database.POSTGRESQL -> Txt.newModelDialog.serverDatabaseSchemasIdentityMany
    Database.SQLITE -> Txt.newModelDialog.fileDatabaseFreeTypeNames
    Database.MYSQL -> Txt.newModelDialog.serverDatabaseNoSchemasAuto
    Database.MARIADB -> Txt.newModelDialog.serverDatabaseLikeMysqlPlus
    Database.H2 -> Txt.newModelDialog.javaDatabaseEmbeddedServerSchemas
    Database.ORACLE -> Txt.newModelDialog.serverDatabase23aiSchemasUsers
}
