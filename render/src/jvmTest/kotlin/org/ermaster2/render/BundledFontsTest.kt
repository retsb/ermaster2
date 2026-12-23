package org.ermaster2.render

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BundledFontsTest {

    /** Without a font of its own, the diagram looked different on every system, and on Windows had no metrics at all. */
    @Test
    fun `the diagram uses the shipped font on every system`() {
        val style = DiagramStyle()
        for ((font, bold) in listOf(style.font to false, style.headerFont to true)) {
            val typeface = font.font.typeface!!
            assertEquals("Noto Sans" to bold, typeface.familyName to typeface.isBold)
            assertTrue(font.metrics.ascent < -10f && font.metrics.descent > 2f, "${font.metrics}")
        }
        assertEquals(57.9f, style.font.textWidth("customer"), 1f)
    }
}
