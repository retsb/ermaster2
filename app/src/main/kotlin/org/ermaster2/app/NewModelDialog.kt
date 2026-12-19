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
    DialogWindow(onCloseRequest = onClose, title = tr("Neues Modell", "New model"), icon = AppIcon.painter, state = rememberDialogState(width = 520.dp, height = 620.dp)) {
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
    title: String = tr("Für welche Datenbank ist das Modell?", "Which database is the model for?"),
    hint: String = tr("Sie bestimmt Typen, Namen, Funktionen und das SQL. Ändern lässt sie sich nur, solange das Modell keine Tabellen hat.",
        "It decides types, names, features and the SQL. It can only be changed while the model has no tables."),
    action: String = tr("Anlegen", "Create"),
    tag: String = "new-model",
    databases: List<Database> = Database.entries,
) {
    var selected by remember { mutableStateOf(initial) }
    Column(Modifier.padding(20.dp).testTag(tag)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        databases.forEach { db ->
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
            OutlinedButton(onClick = onCancel) { Text(tr("Abbrechen", "Cancel")) }
        }
    }
}

/** The databases whose SQL files the import reads (Oracle follows with its import, #59). */
internal val SQL_IMPORTS: List<Database> = Database.entries - Database.ORACLE

/** Import of an SQL file: for which database it is written (preselected: [guess], else [fallback]). */
@Composable
fun SqlImportDialog(fileName: String, guess: Database?, fallback: Database, onImport: (Database) -> Unit, onClose: () -> Unit) {
    DialogWindow(onCloseRequest = onClose, title = tr("SQL-Datei importieren", "Import SQL file"), icon = AppIcon.painter, state = rememberDialogState(width = 520.dp, height = 560.dp)) {
        AppTheme {
            Surface(Modifier.fillMaxSize()) { SqlImportPanel(fileName, guess, fallback, onImport, onClose) }
        }
    }
}

@Composable
internal fun SqlImportPanel(fileName: String, guess: Database?, fallback: Database, onImport: (Database) -> Unit, onCancel: () -> Unit) =
    NewModelPanel(
        guess?.takeIf { it in SQL_IMPORTS } ?: fallback.takeIf { it in SQL_IMPORTS } ?: Database.POSTGRESQL, onImport, onCancel,
        title = tr("Für welche Datenbank ist „$fileName“ geschrieben?", "Which database is “$fileName” written for?"),
        hint = (if (guess != null) tr("Vorausgewählt nach typischen Schlüsselwörtern in der Datei. ", "Preselected by typical words in the file. ")
        else tr("Die Datei enthält keine eindeutigen Hinweise. ", "The file gives no clear hint. ")) +
            tr("Die Datenbank bestimmt, wie Namen und Typen gelesen werden, und gilt danach für das Modell.",
                "The database decides how names and types are read, and the model is for it afterwards."),
        action = tr("Importieren", "Import"),
        tag = "sql-import",
        databases = SQL_IMPORTS,
    )

private fun describe(db: Database): String = when (db) {
    Database.POSTGRESQL -> tr("Server-Datenbank: Schemas, Identity, viele Typen, Kommentare in der Datenbank",
        "Server database: schemas, identity, many types, comments in the database")
    Database.SQLITE -> tr("Datei-Datenbank: freie Typnamen, INTEGER PRIMARY KEY, STRICT und WITHOUT ROWID",
        "File database: free type names, INTEGER PRIMARY KEY, STRICT and WITHOUT ROWID")
    Database.MYSQL -> tr("Server-Datenbank: keine Schemas, AUTO_INCREMENT, unsigned, ENUM, Kommentare in der Datenbank",
        "Server database: no schemas, AUTO_INCREMENT, unsigned, ENUM, comments in the database")
    Database.MARIADB -> tr("Server-Datenbank wie MySQL, dazu uuid, inet6, Systemversionierung, UNIQUE auch über TEXT",
        "Server database like MySQL, plus uuid, inet6, system versioning, UNIQUE over TEXT too")
    Database.H2 -> tr("Java-Datenbank, eingebettet oder als Server: Schemas, Identity, Arrays, ENUM, Kommentare in der Datenbank",
        "Java database, embedded or as a server: schemas, identity, arrays, ENUM, comments in the database")
    Database.ORACLE -> tr("Server-Datenbank ab 23ai: Schemas als Benutzer, Identity, number und varchar2, JSON, VECTOR, Kommentare in der Datenbank",
        "Server database from 23ai on: schemas as users, identity, number and varchar2, JSON, VECTOR, comments in the database")
}
