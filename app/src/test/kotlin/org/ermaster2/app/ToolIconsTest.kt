package org.ermaster2.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ToolIconsTest {

    @Test
    fun `every tool has an icon, enlarged sheet for review`() = runDesktopComposeUiTest(width = 1100, height = 220) {
        setContent {
            Row(Modifier.background(Color.White).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tool.entries.forEach { ToolIcon(it, size = 96.dp) }
            }
        }
        val image = onRoot().captureToImage().toAwtImage()
        val dir = Files.createDirectories(Path.of("build/test-output"))
        ImageIO.write(image, "png", dir.resolve("tool-icons.png").toFile())
        // each icon draws something (not just background)
        Tool.entries.indices.forEach { i ->
            val x0 = 8 + i * 108
            val colored = (x0 until x0 + 96).sumOf { x -> (8 until 104).count { y -> image.getRGB(x, y) and 0xFFFFFF != 0xFFFFFF } }
            assertTrue(colored > 200, "${Tool.entries[i]}: $colored")
        }
    }
}
