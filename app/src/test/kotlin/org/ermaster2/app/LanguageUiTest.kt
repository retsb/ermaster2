package org.ermaster2.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Language
import org.ermaster2.model.Table
import org.ermaster2.model.Texts
import org.ermaster2.postgres.PostgresDdlGenerator
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LanguageUiTest {

    @AfterTest
    fun reset() {
        Texts.language = Language.GERMAN
    }

    @Test
    fun `language setting resolves the system language`() {
        assertEquals(Language.GERMAN, LanguageSetting.SYSTEM.resolve(Locale.GERMANY))
        assertEquals(Language.ENGLISH, LanguageSetting.SYSTEM.resolve(Locale.UK))
        assertEquals(Language.GERMAN, LanguageSetting.GERMAN.resolve(Locale.UK))
        assertEquals(Language.ENGLISH, LanguageSetting.ENGLISH.resolve(Locale.GERMANY))
    }

    @Test
    fun `English user interface and SQL`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        Texts.language = Language.ENGLISH
        val editor = EditorState(
            Diagram(tables = listOf(Table("t1", "project", Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint", primaryKey = true, notNull = true))))),
        )
        setContent { MaterialTheme { Surface { MainLayout(editor) {} } } }

        onNodeWithText("Diagram").assertExists()
        onNodeWithText("Tables: 1").assertExists()
        onNodeWithText("All").assertExists()
        onNodeWithText("N:M relationship").performClick()
        waitForIdle()
        assertEquals(Tool.MANY_TO_MANY.hint, editor.message ?: Tool.MANY_TO_MANY.hint)
        onNodeWithText("Drag from one table to the other; a junction table is created between them").assertExists()

        onNodeWithText("Select").performClick()
        editor.selection = setOf("t1")
        waitForIdle()
        onNodeWithText("Delete table").assertExists()
        onNodeWithText("+ Column").assertExists()
        val dir = Files.createDirectories(Path.of("build/test-output"))
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("editor-en.png").toFile())

        val sql = PostgresDdlGenerator.generate(editor.diagram)
        assertTrue("/* Tables */" in sql, sql)
    }
}
