package org.ermaster2.model

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class TextsTest {

    @Test
    fun `system languages map to German, Japanese or else English`() {
        assertEquals(Language.GERMAN, Language.of(Locale.GERMANY.language))
        assertEquals(Language.GERMAN, Language.of("de-AT"))
        assertEquals(Language.ENGLISH, Language.of(Locale.US.language))
        assertEquals(Language.ENGLISH, Language.of("fr-FR"))
        assertEquals(Language.JAPANESE, Language.of("ja"))
        assertEquals(Language.JAPANESE, Language.of("ja-JP"))
        assertEquals(Language.ENGLISH, Language.of("jv"))
    }

    @Test
    fun `texts follow the current language`() {
        try {
            Texts.language = Language.ENGLISH
            assertEquals("Table", Txt.common.table)
            Texts.language = Language.GERMAN
            assertEquals("Tabelle", Txt.common.table)
            Texts.language = Language.JAPANESE
            assertEquals("テーブル", Txt.common.table)
        } finally {
            Texts.language = Language.GERMAN
        }
    }

    @Test
    fun `a translated text keeps every language and follows a switch`() {
        try {
            val text = Translated.of { Txt.common.table }
            assertEquals(mapOf(Language.GERMAN to "Tabelle", Language.ENGLISH to "Table", Language.JAPANESE to "テーブル"), text.texts)
            assertEquals("Tabelle", text.text)
            Texts.language = Language.ENGLISH
            assertEquals("Table", text.text)
            assertEquals("Table", Texts.inLanguage(Language.ENGLISH) { Txt.common.table })
        } finally {
            Texts.language = Language.GERMAN
        }
    }
}
