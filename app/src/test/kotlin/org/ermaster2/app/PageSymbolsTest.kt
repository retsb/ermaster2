package org.ermaster2.app

import org.ermaster2.model.Language
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.io.path.readBytes
import kotlin.io.path.readLines
import kotlin.test.Test
import kotlin.test.assertEquals

/** The browser has no system fonts: a symbol that neither Noto Sans nor the page's symbol font has would show as a box there (#226). */
class PageSymbolsTest {

    // Japanese texts are drawn in the font for Japanese
    @Test
    fun `the fonts of the page have every symbol of the user interface`() {
        val fonts = listOf("NotoSans-Regular", "NotoSansSymbols-Subset").map {
            FontMgr.default.makeFromData(Data.makeFromBytes(Path.of("../web/src/wasmJsMain/composeResources/files/$it.ttf").readBytes()))!!
        }
        val sources = listOf("../ui/src/commonMain", "../ui/src/wasmJsMain", "../web/src/wasmJsMain/kotlin").flatMap { dir ->
            Files.walk(Path.of(dir)).use { s -> s.filter { it.extension == "kt" }.toList() }
        }
        val texts = listOf("de", "en").map { Path.of("../core/model/src/commonMain/texts/$it.properties") }
        val missing = (sources + texts).flatMap { file ->
            file.readLines().filter { l -> COMMENTS.none { l.trimStart().startsWith(it) } }.flatMap { line -> line.codePoints().toArray().filter { c -> c > 126 && fonts.none { it.getUTF32Glyph(c) != 0.toShort() } } }
                .map { "${String(Character.toChars(it))} in ${file.name}" }
        }.toSet()
        assertEquals(emptySet(), missing)
        // the menu names every language in itself, before the font for Japanese is there
        Language.entries.forEach { l -> assertEquals("", l.nativeName.filter { c -> fonts.none { it.getUTF32Glyph(c.code) != 0.toShort() } }, l.code) }
    }

    private companion object {
        val COMMENTS = listOf("//", "/*", "*", "#")
    }
}
