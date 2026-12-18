package org.ermaster2.model

import kotlin.concurrent.Volatile

/** Languages of the user interface (also import hints and the headings of generated SQL). */
enum class Language(val code: String) {
    GERMAN("de"),
    ENGLISH("en"),
    ;

    companion object {
        /** German for a German system language (ISO code such as "de"), English otherwise. */
        fun of(languageCode: String): Language = if (languageCode.lowercase().startsWith(GERMAN.code)) GERMAN else ENGLISH
    }
}

/**
 * Current UI language. The texts sit in the code as German/English pairs ([tr]), so no translation can go missing.
 * Default is German; the app sets the user's choice at start.
 */
object Texts {
    /** Where the language is kept; the desktop app plugs in observable state so that the UI follows a switch. */
    var store: LanguageStore = PlainLanguageStore()
        set(value) {
            value.language = field.language
            field = value
        }

    var language: Language
        get() = evaluating ?: store.language
        set(value) {
            store.language = value
        }

    // set only while [inBothLanguages] runs; on the calling thread, which is the UI thread in the app
    private var evaluating: Language? = null

    /**
     * Evaluates [text] once in German and once in English, without switching the UI: a text that stays on screen
     * for a while (a status message) can then follow a later language switch.
     */
    fun <T> inBothLanguages(text: () -> T): Pair<T, T> = inLanguage(Language.GERMAN, text) to inLanguage(Language.ENGLISH, text)

    /** Evaluates [text] in [language], without switching the UI; on the UI thread, as [inBothLanguages]. */
    fun <T> inLanguage(language: Language, text: () -> T): T {
        val outer = evaluating
        try {
            evaluating = language
            return text()
        } finally {
            evaluating = outer
        }
    }
}

/** Keeps the current UI language. */
interface LanguageStore {
    var language: Language
}

private class PlainLanguageStore : LanguageStore {
    @Volatile
    override var language: Language = Language.GERMAN
}

/** The text in the current language. */
fun tr(de: String, en: String): String = if (Texts.language == Language.ENGLISH) en else de
