package org.ermaster2.model

import java.util.Locale

/** Languages of the user interface (also import hints and the headings of generated SQL). */
enum class Language(val code: String) {
    GERMAN("de"),
    ENGLISH("en"),
    ;

    companion object {
        /** German for a German system locale, English otherwise. */
        fun of(locale: Locale): Language = if (locale.language == GERMAN.code) GERMAN else ENGLISH
    }
}

/**
 * Current UI language. The texts sit in the code as German/English pairs ([tr]), so no translation can go missing.
 * Default is German; the app sets the user's choice at start.
 */
object Texts {
    @Volatile
    var language: Language = Language.GERMAN
}

/** The text in the current language. */
fun tr(de: String, en: String): String = if (Texts.language == Language.ENGLISH) en else de
