package org.ermaster2.app

import org.ermaster2.dbimport.ServerConnection
import org.ermaster2.model.Database
import org.ermaster2.model.Language
import java.util.Locale
import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals

class AppSettingsTest {
    @BeforeTest
    @AfterTest
    fun clear() = MemoryPreferences.clear()

    private fun node(name: String) = Preferences.userRoot().node("org/ermaster2/$name")

    @Test
    fun `tests do not touch the settings of the user`() {
        assertIs<MemoryPreferences>(Class.forName(System.getProperty("java.util.prefs.PreferencesFactory")).getDeclaredConstructor().newInstance())
        AppSettings.saveLanguage(LanguageSetting.JAPANESE)
        assertEquals("ja", MemoryPreferences().userRoot().node("org/ermaster2/ui").get("language", null))
    }

    @Test
    fun `without stored settings the defaults hold`() {
        assertEquals(LanguageSetting.SYSTEM, AppSettings.loadLanguage())
        assertEquals(ThemeSetting.SYSTEM, AppSettings.loadTheme())
        assertEquals(true, AppSettings.loadSnapping())
        assertEquals(false, AppSettings.loadPropertiesInDialogs())
        assertEquals(PanelWidths(), AppSettings.loadPanelWidths())
        assertEquals(AppSettings.WindowSize(), AppSettings.loadWindowSize())
        assertEquals(McpSettings(enabled = false, port = McpServer.DEFAULT_PORT, token = null), AppSettings.loadMcp())
        assertEquals(Database.POSTGRESQL, AppSettings.loadDatabase())
    }

    @Test
    fun `settings are read back as they were saved`() {
        LanguageSetting.entries.forEach { AppSettings.saveLanguage(it); assertEquals(it, AppSettings.loadLanguage()) }
        ThemeSetting.entries.forEach { AppSettings.saveTheme(it); assertEquals(it, AppSettings.loadTheme()) }
        Database.entries.forEach { AppSettings.saveDatabase(it); assertEquals(it, AppSettings.loadDatabase()) }
        AppSettings.saveSnapping(false)
        assertEquals(false, AppSettings.loadSnapping())
        AppSettings.savePropertiesInDialogs(true)
        assertEquals(true, AppSettings.loadPropertiesInDialogs())
        PanelWidths(210f, 455f).let { AppSettings.savePanelWidths(it); assertEquals(it, AppSettings.loadPanelWidths()) }
        AppSettings.WindowSize(1000f, 700f, maximized = true).let { AppSettings.saveWindowSize(it); assertEquals(it, AppSettings.loadWindowSize()) }
    }

    @Test
    fun `unusable stored values fall back to the defaults`() {
        node("ui").apply {
            put("language", "xx"); put("theme", "purple"); put("database", "dbase"); put("window-width", "wide"); put("convert-target", "dbase")
        }
        node("mcp").put("port", "none")
        assertEquals(LanguageSetting.SYSTEM, AppSettings.loadLanguage())
        assertEquals(ThemeSetting.SYSTEM, AppSettings.loadTheme())
        assertEquals(Database.POSTGRESQL, AppSettings.loadDatabase())
        assertEquals(AppSettings.WindowSize(), AppSettings.loadWindowSize())
        assertEquals(McpServer.DEFAULT_PORT, AppSettings.loadMcp().port)
        assertEquals(Database.entries.first { it != Database.POSTGRESQL }, AppSettings.loadConvertTarget(Database.POSTGRESQL))
    }

    @Test
    fun `the system's language is followed, a chosen one stays`() {
        assertEquals(Language.JAPANESE, LanguageSetting.SYSTEM.resolve(Locale.JAPAN))
        assertEquals(Language.GERMAN, LanguageSetting.SYSTEM.resolve(Locale.GERMANY))
        assertEquals(Language.ENGLISH, LanguageSetting.ENGLISH.resolve(Locale.GERMANY))
        assertEquals(Language.GERMAN, LanguageSetting.GERMAN.resolve(Locale.JAPAN))
        assertEquals(Language.JAPANESE, LanguageSetting.JAPANESE.resolve(Locale.GERMANY))
    }

    @Test
    fun `the token of the AI interface is stored and removed`() {
        McpSettings(enabled = true, port = 9000, token = "abc").let { AppSettings.saveMcp(it); assertEquals(it, AppSettings.loadMcp()) }
        AppSettings.saveMcp(McpSettings(enabled = false, port = 9000, token = null))
        assertEquals(McpSettings(enabled = false, port = 9000, token = null), AppSettings.loadMcp())
    }

    @Test
    fun `every database keeps its last connection, never the password`() {
        val oracle = ServerConnection("db.example", 1522, "FREEPDB1", "scott", "secret")
        val postgres = ServerConnection("localhost", 5433, "shop", "me", "secret")
        AppSettings.saveServerImport(Database.ORACLE, oracle, "")
        AppSettings.saveServerImport(Database.POSTGRESQL, postgres, "public,sales")
        assertEquals(oracle.copy(password = "") to "", AppSettings.loadServerImport(Database.ORACLE))
        assertEquals(postgres.copy(password = "") to "public,sales", AppSettings.loadServerImport(Database.POSTGRESQL))
        listOf("oracle-import", "postgres-import").forEach { name ->
            assertEquals(setOf("host", "port", "database", "user", "schemas"), node(name).keys().toSet())
        }
    }

    @Test
    fun `an import from H2 proposes a file and the user sa`() {
        val (connection, schemas) = AppSettings.loadServerImport(Database.H2)
        assertEquals("" to "sa", connection.host to connection.user)
        assertEquals("", schemas)
        assertEquals("localhost", AppSettings.loadServerImport(Database.MYSQL).first.host)
    }

    @Test
    fun `saving for another database proposes the last target, but never the model's own database`() {
        AppSettings.saveConvert(Database.MYSQL, mapOf("a" to 1, "b" to 2))
        assertEquals(Database.MYSQL, AppSettings.loadConvertTarget(Database.POSTGRESQL))
        assertNotEquals(Database.MYSQL, AppSettings.loadConvertTarget(Database.MYSQL))
        assertEquals(mapOf("a" to 1, "b" to 2), AppSettings.loadConvertChoices(Database.MYSQL))
        assertEquals(emptyMap(), AppSettings.loadConvertChoices(Database.ORACLE))
        AppSettings.saveConvert(Database.MYSQL, mapOf("b" to 0))
        assertEquals(mapOf("b" to 0), AppSettings.loadConvertChoices(Database.MYSQL), "choices no longer made are forgotten")
    }
}
