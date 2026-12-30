# User interface texts

Every text the user sees (UI, status messages, import warnings, model check findings, headings in the generated SQL,
default names) lives here, one file per language: `de.properties` (German, the reference), `en.properties` (English), `ja.properties` (Japanese).
At build time `core/model` turns them into the object `Txt` (`build/generated/texts`), one accessor per text:

```kotlin
Text(Txt.appMain.open)                                     // a text without placeholders: a property
editor.say { Txt.appMain.openingFailed(message = e.message) }  // with placeholders: a function, named arguments
```

`Txt` answers in the current language (`Texts.language`). A text that stays on screen and must follow a language
switch is kept in every language: `editor.say { … }` in the app, `Translated.of { … }` elsewhere.

## Format

```properties
# area: one section per source file (area = file name in lower camel case, "common" for texts used in several files)
area.name = Text with a {placeholder}
```

- A key is `area.name`, both lower camel case; in the code it is `Txt.area.name`.
- The text runs from after `=` to the end of the line; spaces around it are dropped. Escapes: `\n` (line break),
  `\t`, `\\`, and `\u0020` for a space at the start or end.
- Placeholders are `{name}`; a translation may put them in any order, but must use the same ones.
- No plural rules: where a count changes the wording, there are two keys (e.g. `tsvDialog.oneTable` and
  `tsvDialog.tables`) and the code picks one; otherwise "(s)" as in "{count} table(s)".
- Do not build sentences from pieces: give the whole sentence its own key, so that other languages can order it.
  This includes labels such as "Table {name}": no `Txt.x + name`, and no spaces at the start or end of a text that
  only exist to glue pieces together (Japanese puts no space after 。 or before （).
- Name keys after what the text says or does (`appMain.saveAsTitle`, `tableItems.addIndex`), not with numbers, and
  placeholders after what is put in (`{table}`, `{count}`, `{names}`), not `{value}`.
- Kotlin keywords (`in`, `is`, `object` …) cannot be key parts or placeholders; `\u` takes four hex digits.

## Checks

The build fails if a language lacks a key or has one too many, a text is empty, or the placeholders of a key differ
between the languages. Tests check the German texts verbatim.

## Adding a language

Add `<code>.properties` with every key, the entry to `Language` (`Texts.kt`, with the language's name in itself) and
to the map `languages` in `core/model/build.gradle.kts`, the entry to `LanguageSetting` (`ui`), whose menu item appears
under "Einstellungen → Sprache", the characters of its name in the symbols font of the page (`.claude/rules/web.md`), a UI test with a screenshot (as `LanguageUiTest` does for Japanese), and a note in
both manuals. Keep a glossary of the core terms next to the file (`glossary-<code>.md`), so that all texts use the
same words.

## Japanese

`ja.properties` was translated with the help of an AI and has not been reviewed by a native speaker yet; corrections
are welcome (issue #79). The terms: [`glossary-ja.md`](glossary-ja.md). Product names, SQL keywords and type names
(PK, NN, UNIQUE, varchar …) stay as they are.
