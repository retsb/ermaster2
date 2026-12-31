package org.ermaster2.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.Database
import org.ermaster2.model.Txt

/** "New model": the database is chosen once, when the model is created. */
@Composable
fun NewModelDialog(initial: Database, onCreate: (Database) -> Unit, onClose: () -> Unit) {
    AppDialog(Txt.newModelDialog.newModel, 520.dp, 690.dp, onClose) { NewModelPanel(initial, onCreate, onClose) }
}

@Composable
fun NewModelPanel(
    initial: Database,
    onCreate: (Database) -> Unit,
    onCancel: () -> Unit,
    title: String = Txt.newModelDialog.whichDatabaseModel,
    hint: String = Txt.newModelDialog.decidesTypesNamesFeaturesSql,
    action: String = Txt.common.create,
    tag: String = "new-model",
    /** Says what goes on once [action] was chosen, if that may take a while. */
    busy: String? = null,
) {
    var selected by remember { mutableStateOf(initial) }
    var working by remember { mutableStateOf(false) }
    AfterFrame(working) {
        onCreate(selected)
        working = false
    }
    DialogBody(tag, footer = {
        DialogFooter(onCancel, start = { if (working && busy != null) Text(busy, style = MaterialTheme.typography.bodyMedium) }) {
            Button(onClick = { if (busy == null) onCreate(selected) else working = true }, enabled = !working) { Text(action) }
        }
    }) {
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
    }
}

/** Import of an SQL file: for which database it is written (preselected: [guess], else [fallback]). */
@Composable
fun SqlImportDialog(fileName: String, guess: Database?, fallback: Database, onImport: (Database) -> Unit, onClose: () -> Unit) {
    AppDialog(Txt.newModelDialog.importSqlFile, 520.dp, 700.dp, onClose) { SqlImportPanel(fileName, guess, fallback, onImport, onClose) }
}

@Composable
fun SqlImportPanel(fileName: String, guess: Database?, fallback: Database, onImport: (Database) -> Unit, onCancel: () -> Unit) =
    NewModelPanel(
        guess ?: fallback, onImport, onCancel,
        title = Txt.newModelDialog.whichDatabaseWritten(fileName = fileName),
        hint = if (guess != null) Txt.newModelDialog.guessedHint else Txt.newModelDialog.noGuessHint,
        action = Txt.common.import,
        tag = "sql-import",
        busy = Txt.sqlImport.reading,
    )

private fun describe(db: Database): String = when (db) {
    Database.POSTGRESQL -> Txt.newModelDialog.serverDatabaseSchemasIdentityMany
    Database.SQLITE -> Txt.newModelDialog.fileDatabaseFreeTypeNames
    Database.MYSQL -> Txt.newModelDialog.serverDatabaseNoSchemasAuto
    Database.MARIADB -> Txt.newModelDialog.serverDatabaseLikeMysqlPlus
    Database.H2 -> Txt.newModelDialog.javaDatabaseEmbeddedServerSchemas
    Database.ORACLE -> Txt.newModelDialog.serverDatabase23aiSchemasUsers
    Database.SQLSERVER -> Txt.newModelDialog.serverDatabase2019SchemasIdentity
}
