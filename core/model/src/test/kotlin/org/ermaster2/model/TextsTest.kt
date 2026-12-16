package org.ermaster2.model

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class TextsTest {

    @Test
    fun `German locales give German, all others English`() {
        assertEquals(Language.GERMAN, Language.of(Locale.GERMANY))
        assertEquals(Language.GERMAN, Language.of(Locale.forLanguageTag("de-AT")))
        assertEquals(Language.ENGLISH, Language.of(Locale.US))
        assertEquals(Language.ENGLISH, Language.of(Locale.FRANCE))
    }

    @Test
    fun `tr follows the current language`() {
        try {
            Texts.language = Language.ENGLISH
            assertEquals("Table", tr("Tabelle", "Table"))
            Texts.language = Language.GERMAN
            assertEquals("Tabelle", tr("Tabelle", "Table"))
        } finally {
            Texts.language = Language.GERMAN
        }
    }
}
