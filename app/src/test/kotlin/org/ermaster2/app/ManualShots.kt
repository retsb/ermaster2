package org.ermaster2.app

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

/**
 * Writes a screenshot for the manuals: `build/test-output/<name>.png` with the German UI (docs/manual.md), then
 * `<name>-en.png` with the English UI (docs/manual.en.md). The UI keeps its state while the language switches
 * ([ObservableLanguage]); texts that were stored as plain strings earlier (e.g. a status message) stay as they are.
 */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.manualShot(name: String, capture: () -> BufferedImage) {
    val dir = Files.createDirectories(Path.of("build/test-output"))
    val before = Texts.language
    try {
        Texts.language = Language.GERMAN
        waitForIdle()
        ImageIO.write(capture(), "png", dir.resolve("$name.png").toFile())
        Texts.language = Language.ENGLISH
        waitForIdle()
        ImageIO.write(capture(), "png", dir.resolve("$name-en.png").toFile())
    } finally {
        Texts.language = before
        waitForIdle()
    }
}

/** All roots drawn on top of each other: popups (menus, suggestion lists) are separate roots. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.layeredCapture(): BufferedImage {
    val layers = onAllNodes(isRoot()).fetchSemanticsNodes().indices.map { onAllNodes(isRoot())[it].captureToImage().toAwtImage() }
    val image = BufferedImage(layers[0].width, layers[0].height, BufferedImage.TYPE_INT_ARGB)
    image.createGraphics().apply { layers.forEach { drawImage(it, 0, 0, null) }; dispose() }
    return image
}
