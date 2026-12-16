package org.ermaster2.app

import org.ermaster2.postgres.DdlOptions
import java.util.prefs.Preferences

/** Benutzerweite Einstellungen der App (Java Preferences: unter Linux in ~/.java, unter Windows in der Registry). */
object AppSettings {
    private val sqlExport: Preferences by lazy { Preferences.userRoot().node("org/ermaster2/sql-export") }

    fun loadDdlOptions(): DdlOptions {
        val d = DdlOptions()
        return runCatching {
            DdlOptions(
                dropTables = sqlExport.getBoolean("dropTables", d.dropTables),
                createSchemas = sqlExport.getBoolean("createSchemas", d.createSchemas),
                foreignKeys = sqlExport.getBoolean("foreignKeys", d.foreignKeys),
                indexes = sqlExport.getBoolean("indexes", d.indexes),
                comments = sqlExport.getBoolean("comments", d.comments),
                serialAsIdentity = sqlExport.getBoolean("serialAsIdentity", d.serialAsIdentity),
            )
        }.getOrDefault(d)
    }

    /** Fehler beim Speichern (z. B. schreibgeschütztes Profil) sind unkritisch und werden ignoriert. */
    fun saveDdlOptions(o: DdlOptions) {
        try {
            sqlExport.putBoolean("dropTables", o.dropTables)
            sqlExport.putBoolean("createSchemas", o.createSchemas)
            sqlExport.putBoolean("foreignKeys", o.foreignKeys)
            sqlExport.putBoolean("indexes", o.indexes)
            sqlExport.putBoolean("comments", o.comments)
            sqlExport.putBoolean("serialAsIdentity", o.serialAsIdentity)
            sqlExport.flush()
        } catch (_: Exception) {
        }
    }
}
