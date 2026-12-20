package org.ermaster2.app

import org.ermaster2.model.Language
import org.ermaster2.dialect.DdlOptions
import org.ermaster2.model.Database
import org.ermaster2.dbimport.ServerConnection
import java.util.Locale
import java.util.prefs.Preferences

/** The user's language choice; [SYSTEM] follows the language of the operating system. */
enum class LanguageSetting(val key: String) {
    SYSTEM("system"),
    GERMAN("de"),
    ENGLISH("en"),
    JAPANESE("ja"),
    ;

    fun resolve(locale: Locale = Locale.getDefault()): Language = when (this) {
        SYSTEM -> Language.of(locale.language)
        GERMAN -> Language.GERMAN
        ENGLISH -> Language.ENGLISH
        JAPANESE -> Language.JAPANESE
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

    /** Light, dark or like the system (default). */
    fun loadTheme(): ThemeSetting = runCatching {
        val key = ui.get("theme", ThemeSetting.SYSTEM.key)
        ThemeSetting.entries.firstOrNull { it.key == key }
    }.getOrNull() ?: ThemeSetting.SYSTEM

    fun saveTheme(setting: ThemeSetting) {
        runCatching { ui.put("theme", setting.key); ui.flush() }
    }

    /** Snapping to other tables and notes while dragging (default: on). */
    fun loadSnapping(): Boolean = runCatching { ui.getBoolean("snapping", true) }.getOrDefault(true)

    fun saveSnapping(on: Boolean) {
        runCatching { ui.putBoolean("snapping", on); ui.flush() }
    }

    private val mcp: Preferences by lazy { Preferences.userRoot().node("org/ermaster2/mcp") }

    /** MCP server for AI clients: on or off (default: off), port and token. */
    fun loadMcp(): McpSettings = runCatching {
        McpSettings(mcp.getBoolean("enabled", false), mcp.getInt("port", McpServer.DEFAULT_PORT), mcp.get("token", null))
    }.getOrDefault(McpSettings())

    fun saveMcp(settings: McpSettings) {
        runCatching {
            mcp.putBoolean("enabled", settings.enabled)
            mcp.putInt("port", settings.port)
            if (settings.token != null) mcp.put("token", settings.token) else mcp.remove("token")
            mcp.flush()
        }
    }

    /** Database for new models: the one chosen last (default: PostgreSQL). */
    fun loadDatabase(): Database = runCatching { Database.ofId(ui.get("database", Database.POSTGRESQL.id)) }.getOrNull() ?: Database.POSTGRESQL

    fun saveDatabase(database: Database) {
        runCatching { ui.put("database", database.id); ui.flush() }
    }

    /** Import settings per database; PostgreSQL keeps its node of earlier versions. */
    private fun serverImport(database: Database): Preferences =
        Preferences.userRoot().node(if (database == Database.POSTGRESQL) "org/ermaster2/postgres-import" else "org/ermaster2/${database.id}-import")

    /** Last server connection of the import from [database], without password, and the schemas (comma-separated). */
    fun loadServerImport(database: Database): Pair<ServerConnection, String> = runCatching {
        val p = serverImport(database)
        ServerConnection(
            // H2: an empty host means a database file, the usual case; its usual user is sa
            host = p.get("host", if (database == Database.H2) "" else "localhost"), port = p.getInt("port", defaultPort(database)),
            database = p.get("database", ""), user = p.get("user", if (database == Database.H2) "sa" else System.getProperty("user.name").orEmpty()),
        ) to p.get("schemas", "")
    }.getOrDefault(ServerConnection(port = defaultPort(database)) to "")

    fun saveServerImport(database: Database, connection: ServerConnection, schemas: String) {
        runCatching {
            val p = serverImport(database)
            p.put("host", connection.host)
            p.putInt("port", connection.port)
            p.put("database", connection.database)
            p.put("user", connection.user)
            p.put("schemas", schemas)
            p.flush()
        }
    }

    private fun convert(database: Database): Preferences = Preferences.userRoot().node("org/ermaster2/convert/${database.id}")

    /** Target last chosen in "Save for another database"; a database other than [source]. */
    fun loadConvertTarget(source: Database): Database = runCatching { Database.ofId(ui.get("convert-target", "")) }.getOrNull()
        ?.takeIf { it != source } ?: Database.entries.first { it != source }

    /** Choices per rule of the conversion to [target] (rule key → option). */
    fun loadConvertChoices(target: Database): Map<String, Int> = runCatching {
        val p = convert(target)
        p.keys().associateWith { p.getInt(it, 0) }
    }.getOrDefault(emptyMap())

    /** Errors while saving (e.g. read-only profile) are harmless and ignored. */
    fun saveConvert(target: Database, choices: Map<String, Int>) {
        try {
            ui.put("convert-target", target.id)
            ui.flush()
            val p = convert(target)
            p.clear()
            choices.forEach { (key, option) -> p.putInt(key, option) }
            p.flush()
        } catch (_: Exception) {
        }
    }

    fun loadDdlOptions(database: Database): DdlOptions {
        val d = DdlOptions()
        return runCatching {
            val sqlExport = sqlExport(database)
            DdlOptions(
                dropTables = sqlExport.getBoolean("dropTables", d.dropTables),
                extensions = sqlExport.getBoolean("extensions", d.extensions),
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
            sqlExport.putBoolean("extensions", o.extensions)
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
