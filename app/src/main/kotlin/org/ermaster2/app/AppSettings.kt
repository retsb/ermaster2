package org.ermaster2.app

import org.ermaster2.model.Language
import org.ermaster2.dialect.DdlOptions
import org.ermaster2.model.Database
import org.ermaster2.dbimport.PostgresConnection
import java.util.Locale
import java.util.prefs.Preferences

/** The user's language choice; [SYSTEM] follows the language of the operating system. */
enum class LanguageSetting(val key: String) {
    SYSTEM("system"),
    GERMAN("de"),
    ENGLISH("en"),
    ;

    fun resolve(locale: Locale = Locale.getDefault()): Language = when (this) {
        SYSTEM -> Language.of(locale.language)
        GERMAN -> Language.GERMAN
        ENGLISH -> Language.ENGLISH
    }
}

/** User-wide app settings (Java Preferences: ~/.java on Linux, the registry on Windows). */
object AppSettings {
    /** Export options per database; PostgreSQL keeps the node of earlier versions. */
    private fun sqlExport(database: Database): Preferences =
        Preferences.userRoot().node(if (database == Database.POSTGRESQL) "org/ermaster2/sql-export" else "org/ermaster2/sql-export/${database.id}")
    private val ui: Preferences by lazy { Preferences.userRoot().node("org/ermaster2/ui") }

    fun loadLanguage(): LanguageSetting = runCatching {
        val key = ui.get("language", LanguageSetting.SYSTEM.key)
        LanguageSetting.entries.firstOrNull { it.key == key }
    }.getOrNull() ?: LanguageSetting.SYSTEM

    fun saveLanguage(setting: LanguageSetting) {
        try {
            ui.put("language", setting.key)
            ui.flush()
        } catch (_: Exception) {
        }
    }

    /** Snapping to other tables and notes while dragging (default: on). */
    fun loadSnapping(): Boolean = runCatching { ui.getBoolean("snapping", true) }.getOrDefault(true)

    fun saveSnapping(on: Boolean) {
        runCatching { ui.putBoolean("snapping", on); ui.flush() }
    }

    /** Database for new models: the one chosen last (default: PostgreSQL). */
    fun loadDatabase(): Database = runCatching { Database.ofId(ui.get("database", Database.POSTGRESQL.id)) }.getOrNull() ?: Database.POSTGRESQL

    fun saveDatabase(database: Database) {
        runCatching { ui.put("database", database.id); ui.flush() }
    }

    private val pgImport: Preferences by lazy { Preferences.userRoot().node("org/ermaster2/postgres-import") }

    /** Last PostgreSQL connection of the import, without password, and the schemas (comma-separated). */
    fun loadPostgresImport(): Pair<PostgresConnection, String> = runCatching {
        PostgresConnection(
            host = pgImport.get("host", "localhost"), port = pgImport.getInt("port", 5432),
            database = pgImport.get("database", ""), user = pgImport.get("user", System.getProperty("user.name").orEmpty()),
        ) to pgImport.get("schemas", "")
    }.getOrDefault(PostgresConnection() to "")

    fun savePostgresImport(connection: PostgresConnection, schemas: String) {
        runCatching {
            pgImport.put("host", connection.host)
            pgImport.putInt("port", connection.port)
            pgImport.put("database", connection.database)
            pgImport.put("user", connection.user)
            pgImport.put("schemas", schemas)
            pgImport.flush()
        }
    }

    fun loadDdlOptions(database: Database): DdlOptions {
        val d = DdlOptions()
        return runCatching {
            val sqlExport = sqlExport(database)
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

    /** Errors while saving (e.g. read-only profile) are harmless and ignored. */
    fun saveDdlOptions(database: Database, o: DdlOptions) {
        try {
            val sqlExport = sqlExport(database)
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
