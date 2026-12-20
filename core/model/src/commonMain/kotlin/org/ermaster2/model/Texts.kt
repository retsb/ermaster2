package org.ermaster2.model

import kotlin.concurrent.Volatile

/** Languages of the user interface (also import hints and the headings of generated SQL). */
enum class Language(
    val code: String,
    /** The language's name in itself, as menus show it, so that it can be found in any UI language. */
    val nativeName: String,
) {
    GERMAN("de", "Deutsch"),
    ENGLISH("en", "English"),
    JAPANESE("ja", "日本語"),
    ;

    companion object {
        /** The language of a system or browser language (ISO code such as "de" or "ja-JP"); English for all others. */
        fun of(languageCode: String): Language =
            entries.firstOrNull { languageCode.lowercase().substringBefore('-').substringBefore('_') == it.code } ?: ENGLISH
    }
}

/**
 * Current UI language. The texts themselves are in `src/commonMain/texts`, one file per language, and are read
 * through the generated object [Txt] (`Txt.area.name`), which answers in this language; the build checks that no
 * translation is missing. Default is German; the app sets the user's choice at start.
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

    // set only while [inLanguage] runs; on the calling thread, which is the UI thread in the app
    private var evaluating: Language? = null

    /**
     * Evaluates [text] once in every language, without switching the UI: a text that stays on screen for a while
     * (a status message) can then follow a later language switch.
     */
    fun <T> inAllLanguages(text: () -> T): Map<Language, T> = Language.entries.associateWith { inLanguage(it, text) }

    /** Evaluates [text] in [language], without switching the UI; on the UI thread, as [inAllLanguages]. */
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

/**
 * A text in every language, for a text that stays on screen and must follow a language switch (a status message,
 * a finding); [text] is the current language's.
 */
data class Translated(val texts: Map<Language, String>) {
    val text: String get() = texts.getValue(Texts.language)

    override fun toString(): String = text

    companion object {
        /** [text] evaluated in every language, e.g. `Translated.of { Txt.area.name(x) }`. */
        fun of(text: () -> String): Translated = Translated(Texts.inAllLanguages(text))

        /** The same [text] in every language (a name, a message from a database). */
        fun same(text: String): Translated = Translated(Language.entries.associateWith { text })
    }
}
