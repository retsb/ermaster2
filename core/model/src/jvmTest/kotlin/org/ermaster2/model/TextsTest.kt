package org.ermaster2.model

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class TextsTest {

    @Test
    fun `German locales give German, all others English`() {
        assertEquals(Language.GERMAN, Language.of(Locale.GERMANY.language))
        assertEquals(Language.GERMAN, Language.of("de-AT"))
        assertEquals(Language.ENGLISH, Language.of(Locale.US.language))
        assertEquals(Language.ENGLISH, Language.of("fr-FR"))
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
