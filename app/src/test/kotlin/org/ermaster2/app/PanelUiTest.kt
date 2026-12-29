package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Properties panel: fixed header, folded hints, sections without content, row icons; widths of the side panes. */
@OptIn(ExperimentalTestApi::class)
class PanelUiTest {

    private fun editor(types: List<String>) = EditorState(
        Diagram(tables = listOf(Table("t1", "customer", Bounds(0, 0), columns = types.mapIndexed { i, type -> Column("c$i", "field_$i", type, primaryKey = i == 0, notNull = i == 0) }))),
    ).apply { selection = setOf("t1") }

    @Test
    fun `the header stays while the panel scrolls`() = runDesktopComposeUiTest(width = 1400, height = 500) {
        val editor = editor(List(20) { "bigint" })
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithText("Tabelle löschen").performScrollTo()
        waitForIdle()
        onNodeWithTag("panel-header").assertIsDisplayed().assertTextEquals("Tabelle  customer")
        editor.selection = emptySet()
        waitForIdle()
        onNodeWithTag("panel-header").assertTextEquals("Diagramm")
    }

    @Test
    fun `many hints are folded, a click leads into the field`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor(listOf("bigint", "", "varchar(x)", ""))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithText("Spalte customer.field_1: Typ fehlt").assertDoesNotExist()
        manualShot("panel-hints") { onRoot().captureToImage().toAwtImage() }
        onNodeWithTag("element-hints").performClick()
        waitForIdle()
        onNodeWithText("Spalte customer.field_3: Typ fehlt").performClick()
        waitForIdle()
        assertEquals("c3", editor.focusedColumnId)
        onNodeWithTag("type-c3").assertIsFocused()
    }

    @Test
    fun `sections without content share one row of buttons`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor(listOf("bigint", "text"))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        val index = onNodeWithText("+ Index").fetchSemanticsNode().boundsInRoot
        val freeText = onNodeWithText("+ Freitext").fetchSemanticsNode().boundsInRoot
        assertEquals(index.top, freeText.top)

        onNodeWithText("+ Check").performClick()
        waitForIdle()
        onNodeWithText("Check-Constraints (1)").assertExists()
        onNodeWithText("+ Check").assertExists() // now in the header of its section
        onNodeWithText("Indizes (0)").assertDoesNotExist()
    }

    @Test
    fun `icons move and delete a column`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor(listOf("bigint", "text", "date")).apply { focusedColumnId = "c2" }
        fun names() = editor.diagram.tables.single().columns.map { it.name }
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithContentDescription("Nach unten").assertIsNotEnabled() // it is the last one
        onNodeWithContentDescription("Nach oben").performClick()
        waitForIdle()
        assertEquals(listOf("field_0", "field_2", "field_1"), names())
        onNodeWithContentDescription("Löschen").performClick()
        waitForIdle()
        assertEquals(listOf("field_0", "field_1"), names())
    }

    @Test
    fun `the side panes are resized by their splitters`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = editor(listOf("bigint"))
        var saved: PanelWidths? = null
        setContent { AppTheme { Surface { MainLayout(editor, PanelWidths(), { saved = it }) {} } } }
        fun left() = onNodeWithTag("splitter-properties").fetchSemanticsNode().boundsInRoot.left
        val before = left()
        fun drag(tag: String, dx: Float) = onNodeWithTag(tag).performMouseInput {
            moveTo(center); press(); repeat(10) { moveBy(Offset(dx / 10, 0f)) }; release()
        }
        drag("splitter-properties", -150f)
        waitForIdle()
        assertTrue(abs(before - left() - 150f) < 25f, "moved by ${before - left()}")
        assertTrue(saved!!.properties > 500f)
        assertEquals(PanelWidths.PALETTE, saved!!.palette)

        // not narrower than readable
        drag("splitter-palette", -190f)
        waitForIdle()
        assertEquals(150f, saved!!.palette)

        onNodeWithTag("splitter-properties").performMouseInput { doubleClick() }
        waitForIdle()
        assertEquals(PanelWidths.PROPERTIES, saved!!.properties)
    }

    @Test
    fun `dragging one splitter keeps the width the other pane has with more room`() = runDesktopComposeUiTest(width = 800, height = 700) {
        var saved: PanelWidths? = null
        setContent { AppTheme { Surface { MainLayout(editor(listOf("bigint")), PanelWidths(196f, 700f), { saved = it }) {} } } }
        onNodeWithTag("splitter-palette").performMouseInput { moveTo(center); press(); repeat(10) { moveBy(Offset(-4f, 0f)) }; release() }
        waitForIdle()
        assertEquals(700f, saved!!.properties)
    }

    @Test
    fun `widths fit into a small window`() {
        assertEquals(PanelWidths(150f, 320f), PanelWidths(196f, 900f).fitted(600f))
        assertEquals(PanelWidths(196f, 604f), PanelWidths(196f, 900f).fitted(1000f))
        assertEquals(PanelWidths(), PanelWidths().fitted(1400f))
        // a wide palette gives way too, the canvas keeps its room
        assertEquals(PanelWidths(180f, 320f), PanelWidths(360f, 400f).fitted(700f))
    }

    @Test
    fun `the remembered window size fits the screen and survives maximizing`() {
        val large = AppSettings.WindowSize(3000f, 1700f)
        assertEquals(AppSettings.WindowSize(1536f, 824f), large.fitted(1536f, 824f))
        assertEquals(AppSettings.WindowSize(600f, 400f), AppSettings.WindowSize(10f, 10f).fitted(1536f, 824f))
        assertEquals(large.copy(maximized = true), large.changed(3840f, 2100f, maximized = true))
        assertEquals(AppSettings.WindowSize(1000f, 700f), large.copy(maximized = true).changed(1000f, 700f, maximized = false))
    }
}
