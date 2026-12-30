package org.ermaster2.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.ermaster2.dbimport.ServerConnection
import org.ermaster2.model.Database
import org.ermaster2.model.Language
import java.util.Locale
import java.util.prefs.Preferences

fun LanguageSetting.resolve(locale: Locale = Locale.getDefault()): Language = resolve(locale.language)

/** The settings of the editor in [AppSettings]. */
class StoredEditorSettings : EditorSettings {
    private var snaps by mutableStateOf(AppSettings.loadSnapping())
    private var inDialogs by mutableStateOf(AppSettings.loadPropertiesInDialogs())
    private var chosenLanguage by mutableStateOf(AppSettings.loadLanguage())
    private var chosenTheme by mutableStateOf(AppSettings.loadTheme())

    override var snapping: Boolean
        get() = snaps
        set(value) { snaps = value; AppSettings.saveSnapping(value) }
    override var propertiesInDialogs: Boolean
        get() = inDialogs
        set(value) { inDialogs = value; AppSettings.savePropertiesInDialogs(value) }
    override var language: LanguageSetting
        get() = chosenLanguage
        set(value) { chosenLanguage = value; AppSettings.saveLanguage(value) }
    override var theme: ThemeSetting
        get() = chosenTheme
        set(value) { chosenTheme = value; AppSettings.saveTheme(value) }
}

/** User-wide app settings (Java Preferences: ~/.java on Linux, the registry on Windows). */
object AppSettings {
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

    /** Properties in dialogs instead of the panel beside the canvas (default: off). */
    fun loadPropertiesInDialogs(): Boolean = runCatching { ui.getBoolean("properties-in-dialogs", false) }.getOrDefault(false)

    fun savePropertiesInDialogs(on: Boolean) {
        runCatching { ui.putBoolean("properties-in-dialogs", on); ui.flush() }
    }

    fun loadPanelWidths(): PanelWidths = runCatching {
        PanelWidths(ui.getFloat("palette-width", PanelWidths.PALETTE), ui.getFloat("properties-width", PanelWidths.PROPERTIES))
    }.getOrDefault(PanelWidths())

    fun savePanelWidths(widths: PanelWidths) {
        runCatching { ui.putFloat("palette-width", widths.palette); ui.putFloat("properties-width", widths.properties); ui.flush() }
    }

    /** Size of the main window in dp (when it is not maximized) and whether it is maximized. */
    data class WindowSize(val width: Float = 1400f, val height: Float = 860f, val maximized: Boolean = false) {

        /** Fits on a screen with room for [maxWidth] × [maxHeight]: the size may come from a larger one. */
        fun fitted(maxWidth: Float, maxHeight: Float) =
            copy(width = minOf(maxOf(width, 600f), maxWidth), height = minOf(maxOf(height, 400f), maxHeight))

        /** After a change: the size of a maximized window is the screen's, so the one to go back to is kept. */
        fun changed(width: Float, height: Float, maximized: Boolean) =
            if (maximized) copy(maximized = true) else WindowSize(width, height)
    }

    fun loadWindowSize(): WindowSize = runCatching {
        val d = WindowSize()
        WindowSize(ui.getFloat("window-width", d.width), ui.getFloat("window-height", d.height), ui.getBoolean("window-maximized", d.maximized))
    }.getOrDefault(WindowSize())

    fun saveWindowSize(size: WindowSize) {
        runCatching {
            ui.putFloat("window-width", size.width)
            ui.putFloat("window-height", size.height)
            ui.putBoolean("window-maximized", size.maximized)
            ui.flush()
        }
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
}
