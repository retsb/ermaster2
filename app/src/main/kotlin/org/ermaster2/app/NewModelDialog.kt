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
import org.ermaster2.model.tr

/** "New model": the database is chosen once, when the model is created. */
@Composable
fun NewModelDialog(initial: Database, onCreate: (Database) -> Unit, onClose: () -> Unit) {
    DialogWindow(onCloseRequest = onClose, title = tr("Neues Modell", "New model"), icon = AppIcon.painter, state = rememberDialogState(width = 520.dp, height = 380.dp)) {
        AppTheme {
            Surface(Modifier.fillMaxSize()) { NewModelPanel(initial, onCreate, onClose) }
        }
    }
}

@Composable
internal fun NewModelPanel(initial: Database, onCreate: (Database) -> Unit, onCancel: () -> Unit) {
    var selected by remember { mutableStateOf(initial) }
    Column(Modifier.padding(20.dp).testTag("new-model")) {
        Text(tr("Für welche Datenbank ist das Modell?", "Which database is the model for?"), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            tr("Sie bestimmt Typen, Namen, Funktionen und das SQL. Ändern lässt sie sich nur, solange das Modell keine Tabellen hat.",
                "It decides types, names, features and the SQL. It can only be changed while the model has no tables."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
            Button(onClick = { onCreate(selected) }) { Text(tr("Anlegen", "Create")) }
            OutlinedButton(onClick = onCancel) { Text(tr("Abbrechen", "Cancel")) }
        }
    }
}

private fun describe(db: Database): String = when (db) {
    Database.POSTGRESQL -> tr("Server-Datenbank: Schemas, Identity, viele Typen, Kommentare in der Datenbank",
        "Server database: schemas, identity, many types, comments in the database")
    Database.SQLITE -> tr("Datei-Datenbank: freie Typnamen, INTEGER PRIMARY KEY, STRICT und WITHOUT ROWID",
        "File database: free type names, INTEGER PRIMARY KEY, STRICT and WITHOUT ROWID")
}
