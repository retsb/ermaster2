package org.ermaster2.render

import org.jetbrains.skia.Color
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle

/**
 * Aussehen des Diagramms: Schriften, Maße und Farben.
 * Die Maße sind so gewählt, dass Tabellen etwa so groß werden wie in ERMaster und
 * vorhandene Layouts aus .erm-Dateien ohne Überlappungen bleiben.
 */
class DiagramStyle(
    fontFamily: String = "sans-serif",
    fontSize: Float = 13f,
    val headerHeight: Float = 26f,
    val rowHeight: Float = 22f,
    val bottomPadding: Float = 8f,
    val padding: Float = 8f,
    /** Platz links vor dem Spaltentext (für das Schlüsselsymbol). */
    val rowIndent: Float = 28f,
    val minTableWidth: Float = 120f,
    val cornerRadius: Float = 6f,
    val minNoteWidth: Float = 80f,
    val maxNoteWidth: Float = 320f,
    val noteLineHeight: Float = 18f,
    val noteFold: Float = 12f,
    val selfLoopDistance: Float = 24f,
    /** Abstand einer berechneten Kategoriefläche zu ihren Elementen. */
    val categoryMargin: Float = 16f,
    val colors: Colors = Colors(),
) {
    val font: Font = Font(FontMgr.default.matchFamilyStyle(fontFamily, FontStyle.NORMAL), fontSize)
    val headerFont: Font = Font(FontMgr.default.matchFamilyStyle(fontFamily, FontStyle.BOLD), fontSize)

    data class Colors(
        val background: Int = Color.WHITE,
        /** Kopfzeile, falls die Tabelle keine eigene Farbe hat. */
        val defaultHeader: Int = Color.makeRGB(0x5B, 0x6E, 0xC4),
        val tableFill: Int = Color.WHITE,
        val tableBorder: Int = Color.makeRGB(0x55, 0x5E, 0x70),
        val text: Int = Color.makeRGB(0x22, 0x22, 0x22),
        val primaryKeyText: Int = Color.makeRGB(0xC6, 0x28, 0x28),
        val foreignKeyText: Int = Color.makeRGB(0x2E, 0x7D, 0x32),
        val primaryKeyIcon: Int = Color.makeRGB(0xE0, 0xA8, 0x00),
        val foreignKeyIcon: Int = Color.makeRGB(0x8A, 0x8A, 0x8A),
        val line: Int = Color.makeRGB(0x30, 0x30, 0x30),
        val defaultNote: Int = Color.makeRGB(0xFF, 0xF4, 0xB8),
        val selection: Int = Color.makeRGB(0x1E, 0x88, 0xE5),
        /** Hinterlegung der referenzierten Spalten einer markierten Beziehung. */
        val referencedHighlight: Int = Color.makeRGB(0xFF, 0xD6, 0xD6),
        /** Hinterlegung der FK-Spalten einer markierten Beziehung. */
        val referencingHighlight: Int = Color.makeRGB(0xD4, 0xF5, 0xD4),
        val defaultCategory: Int = Color.makeRGB(0xB0, 0xB8, 0xD0),
        /** Deckkraft der Kategorieflächen (0–255). */
        val categoryAlpha: Int = 0x70,
    )
}
