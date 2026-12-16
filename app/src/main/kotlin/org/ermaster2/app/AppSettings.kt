package org.ermaster2.app

import org.ermaster2.model.Language
import org.ermaster2.postgres.DdlOptions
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
    private val sqlExport: Preferences by lazy { Preferences.userRoot().node("org/ermaster2/sql-export") }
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

    /** Errors while saving (e.g. read-only profile) are harmless and ignored. */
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
