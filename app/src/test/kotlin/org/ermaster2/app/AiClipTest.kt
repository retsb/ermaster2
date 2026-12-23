package org.ermaster2.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.ermaster2.aiops.ModelOps
import org.ermaster2.aiops.OpResult
import org.ermaster2.aiops.Position
import org.ermaster2.edit.ForeignKeyIndexes
import org.ermaster2.format.NativeFormat
import org.ermaster2.mcp.McpTools
import org.ermaster2.mcp.ModelHost
import org.ermaster2.model.Diagram
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import java.awt.BasicStroke
import java.awt.Polygon
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The clip of the work with an AI for README and website (#96): `build/test-output/ai-clip-en.gif` and `ai-clip.gif` (German), each
 * with a still picture (`.png`). The tools of the MCP server really run on the open model, and the user interface is the real one; the prompts
 * and the choice of the calls are given.
 */
@OptIn(ExperimentalTestApi::class)
class AiClipTest {

    @AfterTest
    fun reset() {
        Texts.language = Language.GERMAN
    }

    @Test
    fun `clip with the English user interface`() =
        clip("ai-clip-en", Language.ENGLISH, "Add product reviews: 1 to 5 stars, by customer", "Add the missing indexes", "Keep")

    @Test
    fun `clip with the German user interface`() =
        clip("ai-clip", Language.GERMAN, "Ergänze Produktbewertungen: 1 bis 5 Sterne, je Kunde", "Lege die fehlenden Indizes an", "Behalten")

    /** What the terminal shows. */
    private var terminal by mutableStateOf(AnnotatedString(""))

    private class EditorHost(val editor: EditorState) : ModelHost {
        override suspend fun name() = editor.name
        override suspend fun <T> read(block: (Diagram) -> T): T = block(editor.diagram)
        override suspend fun change(block: (Diagram) -> OpResult): String = editor.applyAiChange { block(it).let { r -> r.diagram to r.message } }
    }

    private fun clip(name: String, language: Language, first: String, second: String, keep: String) = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
        Texts.language = language
        val editor = EditorState(shop())
        val gif = AnimatedGif()
        setContent {
            AppTheme {
                Surface {
                    Column {
                        Box(Modifier.height(TERMINAL.dp).fillMaxWidth().background(Color(0xFF1E1E2E)).padding(14.dp)) {
                            Text(terminal, fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 20.sp, color = PLAIN)
                        }
                        Box(Modifier.weight(1f)) { MainLayout(editor, PanelWidths(properties = 320f)) {} }
                    }
                }
            }
        }
        editor.view(ViewCommand.FIT_ALL)

        fun shot(millis: Int, pointer: Pair<Int, Int>? = null): BufferedImage {
            waitForIdle()
            return onRoot().captureToImage().toAwtImage().also { if (pointer != null) it.drawPointer(pointer.first, pointer.second); gif.add(it, millis) }
        }

        fun prompt(text: String) {
            val before = terminal
            for (end in 0..text.length step 2) {
                terminal = before + styled("> ", PROMPT) + styled(text.take(end), WHITE) + styled("▌", PROMPT)
                shot(if (end == 0) 700 else 70)
            }
            terminal = before + styled("> ", PROMPT) + styled(text, WHITE) + AnnotatedString("\n")
            shot(700)
        }

        fun call(tool: String, arguments: String, shown: String, millis: Int) {
            terminal += styled("● ", CALL) + styled(tool, WHITE) + AnnotatedString(if (shown.isEmpty()) "" else " $shown")
            shot(350)
            val answer = runBlocking { McpTools.tools.single { it.name == tool }.run(EditorHost(editor), McpTools.Args(Json.parseToJsonElement(arguments).jsonObject)) }
            terminal += styled("  ${answer.lines().first()}\n", DIM)
            shot(millis)
        }

        prompt(first)
        call(
            "add_table",
            """{"name":"review","comment":"Rating of a product","columns":[
                {"name":"id","type":"bigint","primary_key":true,"identity":"by_default"},
                {"name":"stars","type":"smallint","not_null":true},
                {"name":"comment","type":"text"},
                {"name":"created_at","type":"timestamptz","not_null":true,"default":"now()"}]}""",
            "review", 900,
        )
        call("move_elements", """{"positions":[{"element":"review","x":330,"y":300}]}""", "review", 700)
        call("add_check_constraint", """{"table":"review","expression":"stars BETWEEN 1 AND 5"}""", "stars BETWEEN 1 AND 5", 700)
        call("add_relationship", """{"parent":"product","child":"review","on_delete":"CASCADE"}""", "product → review", 900)
        call("add_relationship", """{"parent":"customer","child":"review"}""", "customer → review", 1800)
        terminal += AnnotatedString("\n")
        assertEquals(2, ForeignKeyIndexes.missing(editor.diagram).size)
        prompt(second)
        call("add_foreign_key_indexes", "{}", "", 1500)
        assertEquals("No problems found.", ModelOps.validate(editor.diagram))
        val still = shot(500)

        val button = onNodeWithText(keep).fetchSemanticsNode().boundsInRoot
        val target = button.center.x.toInt() to button.center.y.toInt()
        for (step in 1..8) shot(50, target.first - 20 * (8 - step) to target.second + 26 * (8 - step))
        shot(500, target)
        onNodeWithText(keep).performClick()
        shot(400, target)
        assertNull(editor.externalChange)
        shot(2500)

        val dir = Files.createDirectories(Path.of("build/test-output"))
        ImageIO.write(still, "png", dir.resolve("$name.png").toFile())
        gif.write(dir.resolve("$name.gif"))
        println("$name.gif: ${Files.size(dir.resolve("$name.gif")) / 1024} KB, ${gif.millis / 1000.0} s")
        assertTrue(Files.size(dir.resolve("$name.gif")) < 2_000_000, "the clip is too large for a README")
    }

    /** The heart of `samples/shop.erm2`: few tables, so that they are large enough to read in a README. */
    private fun shop(): Diagram {
        val sample = NativeFormat.read(Files.readString(Path.of("../samples/shop.erm2")))
        val few = ModelOps.dropTables(sample, listOf("address", "category", "monthly_revenue")).diagram
        return ModelOps.moveElements(
            few.copy(notes = emptyList(), noteConnections = emptyList(), categories = emptyList()),
            listOf(Position("customer", 40, 40), Position("orders", 330, 40), Position("order_item", 630, 40), Position("product", 630, 300)),
        ).diagram
    }

    private fun styled(text: String, color: Color) = buildAnnotatedString { withStyle(SpanStyle(color)) { append(text) } }

    /** A mouse pointer with its tip at ([x], [y]). */
    private fun BufferedImage.drawPointer(x: Int, y: Int) = createGraphics().run {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val arrow = Polygon(intArrayOf(0, 0, 5, 9, 12, 8, 14), intArrayOf(0, 20, 15, 24, 22, 14, 14), 7).apply { translate(x, y) }
        color = java.awt.Color.BLACK
        fill(arrow)
        color = java.awt.Color.WHITE
        stroke = BasicStroke(1.5f)
        draw(arrow)
        dispose()
    }

    private companion object {
        const val WIDTH = 1240
        const val HEIGHT = 800
        const val TERMINAL = 232
        val PLAIN = Color(0xFFCDD6F4)
        val WHITE = Color(0xFFFFFFFF)
        val DIM = Color(0xFF9399B2)
        val PROMPT = Color(0xFFA6E3A1)
        val CALL = Color(0xFF89B4FA)
    }
}
