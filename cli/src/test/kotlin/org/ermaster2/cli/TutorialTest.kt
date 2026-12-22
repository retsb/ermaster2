package org.ermaster2.cli

import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Runs the tutorial (docs/tutorial-cli.md and docs/tutorial-cli.en.md) as a reader would: every command in a `bash` block,
 * in order. A `text` block after it shows (parts of) the output, line by line (indented by spaces, not tabs). An image `images/tutorial-cli-<n>.png` shows the
 * model at that point; it is written to `build/test-output`, from where it goes to `docs/images`.
 */
class TutorialTest {

    @TempDir
    lateinit var dir: Path

    @Test
    fun `the German tutorial works`() = tutorial("tutorial-cli.md")

    @Test
    fun `the English tutorial works`() = tutorial("tutorial-cli.en.md")

    private fun tutorial(name: String) {
        val text = Files.readString(Path.of("../docs", name)).replace("\r\n", "\n")
        val images = Files.createDirectories(Path.of("build/test-output"))
        var output = ""
        var model = ""
        var commands = 0
        var shown = 0
        for (part in PARTS.findAll(text)) {
            val (language, block, image) = part.destructured
            when {
                image.isNotEmpty() -> {
                    run(listOf(model, "export-image", "--path", image, "--scale", "1", "--overwrite"))
                    Files.copy(dir.resolve(image), images.resolve(image), StandardCopyOption.REPLACE_EXISTING)
                    shown++
                }
                language == "bash" -> {
                    output = ""
                    block.replace("\\\n", " ").lines().filter { it.startsWith("ermaster2-cli ") }.forEach { line ->
                        val args = words(line.substringBefore(" > ")).drop(1)
                        model = args.first()
                        val (code, answer) = run(args)
                        // validate-model fails on purpose where the tutorial shows an error
                        val expected = if (args[1] == "validate-model" && "error: " in answer) 1 else 0
                        assertEquals(expected, code, "$name: $line\n$answer")
                        output += answer
                        commands++
                    }
                }
                language == "text" -> block.lines().filter { it.isNotBlank() && it.trim() != "…" }.forEach { assertContains(output, it.trim(), message = name) }
            }
        }
        assertTrue(commands > 10 && shown > 2, "$commands commands, $shown images")
    }

    private fun run(args: List<String>): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val stream = PrintStream(out, true, Charsets.UTF_8)
        val code = Cli(stream, stream, "".byteInputStream(), dir).run(args)
        return code to out.toString(Charsets.UTF_8).replace(dir.toString() + File.separator, "")
    }

    /** Words of a shell line with single and double quotes. */
    private fun words(line: String): List<String> =
        Regex("""(?:"(?:\\.|[^"\\])*"|'[^']*'|[^\s"'])+""").findAll(line).map { word ->
            Regex(""""((?:\\.|[^"\\])*)"|'([^']*)'|([^"']+)""").findAll(word.value).joinToString("") { m ->
                m.groupValues[1].replace(Regex("""\\(["\\$`])"""), "$1") + m.groupValues[2] + m.groupValues[3]
            }
        }.toList()

    private companion object {
        /** Code blocks and the images of the model. */
        val PARTS = Regex("""^```(\w+)\n(.*?)^```$|^!\[[^\]]*]\(images/(tutorial-cli-\d\.png)\)$""", setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL))
    }
}
