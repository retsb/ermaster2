package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Screenshots for the top of the README: the sample model `samples/shop.erm2` with the English UI, light and dark
 * (build/test-output/readme-light.png, readme-dark.png → docs/images/).
 */
@OptIn(ExperimentalTestApi::class)
class ReadmeShotTest {

    @AfterTest
    fun reset() {
        Appearance.dark = false
        Texts.language = Language.GERMAN
    }

    @Test
    fun `README screenshots show the sample model`() {
        for (dark in listOf(false, true)) shot(dark)
    }

    private fun shot(dark: Boolean) = runDesktopComposeUiTest(width = 1640, height = 940) {
        val diagram = NativeFormat.read(Files.readString(Path.of("../samples/shop.erm2")))
        val editor = EditorState(diagram)
        Texts.language = Language.ENGLISH
        Appearance.dark = dark
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        // the table "orders": the panel shows its columns, the canvas the selection
        val orders = diagram.tables.single { it.name == "orders" }
        editor.selection = setOf(orders.id)
        waitForIdle()
        val image = onRoot().captureToImage().toAwtImage()
        val file = Files.createDirectories(Path.of("build/test-output")).resolve(if (dark) "readme-dark.png" else "readme-light.png")
        ImageIO.write(image, "png", file.toFile())
        assertTrue(Files.size(file) > 0)
    }
}
