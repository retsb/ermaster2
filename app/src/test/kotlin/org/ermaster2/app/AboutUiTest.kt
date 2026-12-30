package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class AboutUiTest {

    @AfterTest
    fun reset() {
        Texts.language = Language.GERMAN
    }

    @Test
    fun `the version comes from gradle properties and the license texts are packed`() {
        val expected = Files.readAllLines(Path.of("../gradle.properties")).first { it.startsWith("version=") }.substringAfter('=')
        assertEquals(expected, AppInfo.version)
        assertTrue("Apache License" in assertNotNull(AppInfo.legalText("LICENSE")))
        assertTrue("Third-party notices" in assertNotNull(AppInfo.legalText("THIRD-PARTY-NOTICES.md")))
        assertTrue(ProjectLinks.manual.endsWith("/docs/manual.md"))
    }

    @Test
    fun `about dialog shows version, license and third-party components`() = runDesktopComposeUiTest(width = 640, height = 560) {
        var closed = false
        setContent { AppTheme { Surface { AboutPanel(onClose = { closed = true }) } } }

        onNodeWithTag("about-version").assertTextContains("Version ${AppInfo.version}")
        onNodeWithText("Lizenz: Apache License 2.0").assertExists()
        onNodeWithText(ProjectLinks.PROJECT).assertExists()

        onNodeWithText("Komponenten von Dritten").performClick()
        waitForIdle()
        onNodeWithTag("about-legal").assertTextContains("Third-party notices", substring = true)
        manualShot("about") { onRoot().captureToImage().toAwtImage() }

        onNodeWithText("Lizenz").performClick()
        waitForIdle()
        onNodeWithTag("about-legal").assertTextContains("Apache License", substring = true)

        onNodeWithText("Schließen").performClick()
        assertTrue(closed)
    }

    @Test
    fun `about dialog in English`() = runDesktopComposeUiTest(width = 640, height = 560) {
        Texts.language = Language.ENGLISH
        setContent { AppTheme { Surface { AboutPanel(onClose = {}) } } }
        onNodeWithText("License: Apache License 2.0").assertExists()
        onNodeWithText("Third-party components").assertExists()
        assertTrue(ProjectLinks.manual.endsWith("/docs/manual.en.md"))
    }
}
