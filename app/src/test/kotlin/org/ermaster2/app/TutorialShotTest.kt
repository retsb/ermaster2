package org.ermaster2.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.ermaster2.cli.Cli
import org.ermaster2.format.NativeFormat
import org.ermaster2.format.read
import org.ermaster2.model.Diagram
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Title image of the command line tutorial (docs/tutorial-cli.md): commands beside the app that has the file open. The
 * commands really run, and the app takes over the changed file as its file watcher would.
 */
@OptIn(ExperimentalTestApi::class)
class TutorialShotTest {

    @TempDir
    lateinit var dir: Path

    @AfterTest
    fun reset() {
        Texts.language = Language.GERMAN
    }

    private val terminal = StringBuilder()

    private fun command(vararg args: String) {
        val out = ByteArrayOutputStream()
        val stream = PrintStream(out, true, Charsets.UTF_8)
        val language = Texts.language
        val code = Cli(stream, stream, "".byteInputStream(), dir).run(listOf("library.erm2") + args)
        Texts.language = language
        val text = out.toString(Charsets.UTF_8)
        assertEquals(0, code, text)
        terminal.append("$ ermaster2-cli library.erm2 ${args.first()}")
        args.drop(1).forEach { terminal.append(if (' ' in it) " \\\n    \"$it\"" else " $it") }
        terminal.append("\n").append(text.replace(dir.toString() + java.io.File.separator, "")).append("\n")
    }

    private fun model(): Diagram = NativeFormat.read(dir.resolve("library.erm2"))

    @Test
    fun `the app shows what the command line changes`() = runDesktopComposeUiTest(width = 1640, height = 720) {
        command("new-model", "postgresql")
        command("add-table", "book", "id bigint primary key identity always", "title text not null")
        command("add-table", "member", "id bigint primary key identity always", "name text not null")
        val editor = EditorState(model())
        command("add-table", "loan", "id bigint primary key identity always", "lent_on date not null")
        command("add-relationship", "book", "loan")
        command("add-relationship", "member", "loan")
        command("auto-arrange")
        terminal.append("$ ▌")
        setContent {
            AppTheme {
                Surface {
                    Row {
                        Box(Modifier.width(520.dp).fillMaxHeight().background(Color(0xFF1E1E2E)).padding(16.dp)) {
                            Column {
                                terminal.lines().forEach {
                                    Text(it, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp, softWrap = false, color = if (it.startsWith("$") || it.startsWith("    ")) Color(0xFFA6E3A1) else Color(0xFFCDD6F4))
                                }
                            }
                        }
                        Box(Modifier.weight(1f)) { MainLayout(editor) {} }
                    }
                }
            }
        }
        waitForIdle()
        editor.onFileChanged(model())
        waitForIdle()
        val loan = editor.diagram.tables.single { it.name == "loan" }.id
        assertTrue(loan in assertNotNull(editor.externalChange).diff.highlighted)
        manualShot("tutorial-cli") { onRoot().captureToImage().toAwtImage() }
    }
}
