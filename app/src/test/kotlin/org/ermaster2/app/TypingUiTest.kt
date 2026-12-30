package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.model.Diagram
import kotlin.test.Test
import kotlin.test.assertEquals

/** Typing faster than the model and the user interface follow (#225). */
@OptIn(ExperimentalTestApi::class)
class TypingUiTest {

    @Test
    fun `a field keeps what was typed while the model lags behind, and takes over other changes`() = runComposeUiTest {
        var shown by mutableStateOf("")
        val sent = mutableListOf<String>()
        setContent { AppTheme { Surface { CompactField(shown, { sent += it }, tag = "field") } } }
        val field = onNodeWithTag("field")

        field.performTextInput("a")
        waitForIdle()
        field.performTextInput("b")
        waitForIdle()
        assertEquals(listOf("a", "ab"), sent)

        // the first letter comes back only now
        shown = "a"
        waitForIdle()
        field.assertTextEquals("ab")
        shown = "ab"
        waitForIdle()
        field.assertTextEquals("ab")

        // undone, or changed elsewhere: also back to a text that was typed before
        shown = "a"
        waitForIdle()
        field.assertTextEquals("a")
        shown = "other"
        waitForIdle()
        field.assertTextEquals("other")
    }

    @Test
    fun `a letter taken back before the model has shown it reaches the model as well`() = runComposeUiTest {
        var shown by mutableStateOf("")
        val sent = mutableListOf<String>()
        setContent { AppTheme { Surface { CompactField(shown, { sent += it }, tag = "field") } } }
        val field = onNodeWithTag("field")
        field.performTextInput("a")
        waitForIdle()
        field.performTextClearance()
        waitForIdle()
        assertEquals(listOf("a", ""), sent)

        // later on the same text is a change of the model, such as redo
        shown = "a"
        waitForIdle()
        field.assertTextEquals("a")
    }

    @Test
    fun `another model in the canvas knows about the focus`() = runComposeUiTest {
        var editor by mutableStateOf(EditorState())
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        waitForIdle()
        assertEquals(true, editor.canvasFocused)
        editor = EditorState()
        waitForIdle()
        assertEquals(true, editor.canvasFocused)
    }

    @Test
    fun `keys pressed before the name field has the focus choose no tool`() = runComposeUiTest {
        val editor = EditorState(DiagramEdits.addTable(Diagram(), 100, 100).first)
        val id = editor.diagram.tables.single().id
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        val diagram = onNodeWithTag("diagram")
        diagram.performMouseInput { click(Offset(30f, 400f)) }
        waitForIdle()

        mainClock.autoAdvance = false
        editor.editName(id)
        diagram.performKeyInput { pressKey(Key.T); pressKey(Key.Delete) }
        assertEquals(Tool.SELECT, editor.tool)
        assertEquals(1, editor.diagram.tables.size)

        mainClock.autoAdvance = true
        waitForIdle()
        diagram.performMouseInput { click(Offset(30f, 400f)) }
        waitForIdle()
        diagram.performKeyInput { pressKey(Key.T) }
        assertEquals(Tool.TABLE, editor.tool)
    }
}
