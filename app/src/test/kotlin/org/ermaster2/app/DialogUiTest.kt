package org.ermaster2.app

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.dbimport.JdbcDriver
import org.ermaster2.dbimport.ServerConnection
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Language
import org.ermaster2.model.Table
import org.ermaster2.model.Texts
import org.ermaster2.model.Txt
import java.awt.Container
import javax.swing.JButton
import javax.swing.JOptionPane
import javax.swing.UIManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** All dialogs end the same way: buttons at the bottom right, the main action last, always in view; Esc closes. */
@OptIn(ExperimentalTestApi::class)
class DialogUiTest {

    private val shop = Diagram(tables = listOf(Table("t", "customer", Bounds(0, 0), columns = listOf(Column("c", "id", "bigint", primaryKey = true, notNull = true)))))

    /** Shows [dialog] in a window of its real size and checks the order of its [buttons], left to right. */
    private fun check(width: Int, height: Int, vararg buttons: String, dialog: @Composable () -> Unit) = runDesktopComposeUiTest(width, height) {
        setContent { AppTheme { Surface { dialog() } } }
        val bounds = buttons.map { label ->
            val button: SemanticsNodeInteraction = onNode(hasText(label) and hasClickAction() and hasAnyAncestor(hasTestTag("dialog-footer")))
            button.fetchSemanticsNode().boundsInRoot
        }
        assertEquals(bounds.sortedBy { it.left }, bounds, "order of ${buttons.toList()}")
        assertEquals(1, bounds.map { it.top }.distinct().size, "one row: $bounds")
        // nothing squeezed: every button is as high as the others and lies inside the window
        assertEquals(1, bounds.map { it.height }.distinct().size, "same height: $bounds")
        assertTrue(bounds.last().right in width - 24f..width.toFloat(), "at the right: ${bounds.last()}")
        assertTrue(bounds.last().bottom in height - 24f..height.toFloat(), "at the bottom: ${bounds.last()}")
    }

    /** The longest footers must fit with the labels of every language. */
    private fun inEveryLanguage(test: () -> Unit) {
        val before = Texts.language
        try {
            Language.entries.forEach { Texts.language = it; test() }
        } finally {
            Texts.language = before
        }
    }

    @Test
    fun `new model`() = check(504, 651, "Abbrechen", "Anlegen") { NewModelPanel(Database.POSTGRESQL, {}, {}) }

    @Test
    fun `SQL file import`() = check(504, 661, "Abbrechen", "Importieren") { SqlImportPanel("shop.sql", null, Database.SQLITE, {}, {}) }

    @Test
    fun `server import also in a low window`() = check(464, 400, "Abbrechen", "Importieren") {
        ServerImportPanel(Database.POSTGRESQL, ServerConnection("localhost", 5432, "shop", "me", ""), "", { _, _ -> error("not read") }, { _, _, _ -> }, {})
    }

    @Test
    fun `driver in every language`() = inEveryLanguage {
        check(604, 341, Txt.common.cancel, Txt.driverDialog.localJarFile, Txt.driverDialog.downloadAboutMb(megabytes = JdbcDriver.ORACLE.megabytes)) {
            DriverPanel(JdbcDriver.ORACLE, { error("not loaded") }, { null }, { error("not loaded") }, {}, {})
        }
    }

    @Test
    fun convert() = check(884, 741, "Abbrechen", "Speichern unter…") { ConvertPanel(shop, Database.MYSQL, { emptyMap() }, { _, _, _ -> }, {}) }

    @Test
    fun `tables from a spreadsheet`() = check(844, 681, "Abbrechen", "Einfügen (1 Tabelle, 1 Spalte)") { TsvPanel(shop, "a\tb\tint", "", {}, {}) }

    @Test
    fun `SQL export with unsaved changes in every language`() = inEveryLanguage {
        check(1084, 721, Txt.sqlExportDialog.saveModel, Txt.common.close, Txt.sqlExportDialog.copyClipboard, Txt.sqlExportDialog.save) {
            SqlExportPanel(shop, {}, {}, {}, unsaved = true)
        }
    }

    @Test
    fun about() = check(624, 521, "Schließen") { AboutPanel {} }

    @Test
    fun `Esc closes`() = runDesktopComposeUiTest(504, 651) {
        var closed = 0
        // stands in for the window, which hands on the keys nothing has used
        setContent { AppTheme { Box(Modifier.onKeyEvent { closeByKey(it) { closed++ } }) { NewModelPanel(Database.POSTGRESQL, {}, {}) } } }
        onNodeWithTag("database-h2").performClick()
        onNodeWithTag("database-h2").performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertEquals(1, closed)
    }

    @Test
    fun `Swing questions have the main action rightmost`() {
        val before = listOf("OptionPane.isYesLast", "OptionPane.buttonOrientation").associateWith { UIManager.getDefaults()[it] }
        try {
            orderQuestionButtons()
            val pane = JOptionPane("?", JOptionPane.WARNING_MESSAGE, JOptionPane.DEFAULT_OPTION, null, arrayOf("Save", "Discard", "Cancel"), "Save")
            pane.setSize(600, 200)
            fun layout(c: Container) { c.doLayout(); c.components.filterIsInstance<Container>().forEach { layout(it) } }
            layout(pane)
            fun buttons(c: Container): List<JButton> = c.components.flatMap { if (it is JButton) listOf(it) else if (it is Container) buttons(it) else emptyList() }
            assertEquals(listOf("Cancel", "Discard", "Save"), buttons(pane).sortedBy { it.x }.map { it.text })
        } finally {
            before.forEach { (key, value) -> UIManager.put(key, value) }
        }
    }
}
