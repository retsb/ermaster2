package org.ermaster2.app

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextStyle
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.Bounds
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Note
import org.ermaster2.model.NoteConnection
import org.ermaster2.model.Relationship
import org.ermaster2.model.Rgb
import org.ermaster2.model.Table
import org.ermaster2.model.ViewDefinition
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ThemeUiTest {

    @AfterTest
    fun reset() {
        Appearance.dark = false
    }

    private fun diagram() = Diagram(
        tables = listOf(
            Table(
                "t1", "project", Bounds(0, 0), comment = "Projekte",
                columns = listOf(Column("c1", "id", "bigint", notNull = true, primaryKey = true), Column("c2", "name", "text", notNull = true)),
            ),
            Table(
                "t2", "task", Bounds(320, 0),
                columns = listOf(
                    Column("c3", "id", "bigint", notNull = true, primaryKey = true),
                    Column("c4", "project_id", "bigint", notNull = true),
                    Column("c5", "title", "varchar(200)"),
                ),
            ),
            Table("t3", "label", Bounds(320, 200), color = Rgb(0xE0, 0x7B, 0x39), columns = listOf(Column("c6", "id", "bigint", primaryKey = true, notNull = true))),
            Table(
                "v1", "open_tasks", Bounds(0, 200), view = ViewDefinition("SELECT id, title FROM task"),
                columns = listOf(Column("c7", "id", "bigint"), Column("c8", "title", "varchar(200)")),
            ),
        ),
        relationships = listOf(Relationship("r1", parentTableId = "t1", childTableId = "t2", columns = listOf(ColumnPair("c4", "c1")))),
        notes = listOf(Note("n1", "Aufgaben gehören\nzu genau einem Projekt", Bounds(600, 30))),
        noteConnections = listOf(NoteConnection("nc1", "n1", "t2")),
        categories = listOf(Category("k1", "Planung", listOf("t1", "t2"))),
    )

    private val dir: Path = Files.createDirectories(Path.of("build/test-output"))

    @Test
    fun `the user interface is written in the shipped font`() = runDesktopComposeUiTest {
        var styles = emptyList<TextStyle>()
        setContent {
            AppTheme { styles = listOf(LocalTextStyle.current, MaterialTheme.typography.bodyMedium, MaterialTheme.typography.labelLarge, MaterialTheme.typography.titleMedium) }
        }
        waitForIdle()
        assertEquals(setOf(AppTypography.bodyMedium.fontFamily), styles.map { it.fontFamily }.toSet())
        assertNotNull(AppTypography.bodyMedium.fontFamily)
    }

    @Test
    fun `theme setting keys are stable`() {
        assertEquals(listOf("system", "light", "dark"), ThemeSetting.entries.map { it.key })
    }

    @Test
    fun `hints, key names and placeholders are readable in both schemes`() {
        fun contrast(a: Color, b: Color) = (maxOf(a.luminance(), b.luminance()) + 0.05f) / (minOf(a.luminance(), b.luminance()) + 0.05f)
        for ((name, scheme, extra) in listOf(Triple("light", AppColors, LightExtraColors), Triple("dark", AppDarkColors, DarkExtraColors))) {
            fun check(what: String, color: Color, background: Color) =
                assertTrue(contrast(color, background) >= 4.5f, "$name: $what has contrast ${contrast(color, background)}")
            // fields lie on the surface, also in the grey box of an opened column
            check("primary key", extra.primaryKey, scheme.surface)
            check("foreign key", extra.foreignKey, scheme.surface)
            check("foreign key in an opened column", extra.foreignKey, scheme.surfaceVariant)
            check("placeholder", extra.placeholder, scheme.surface)
            for ((what, color) in listOf("keyword" to extra.sqlKeyword, "string" to extra.sqlString, "comment" to extra.sqlComment, "number" to extra.sqlNumber, "function" to extra.sqlFunction, "quoted name" to extra.sqlIdentifier)) check("SQL $what", color, scheme.surface)
            for ((kind, color) in listOf("error" to scheme.error, "warning" to extra.warning)) {
                check(kind, color, scheme.surface)
                check("$kind in its box", color, color.copy(alpha = HINT_BACKGROUND).compositeOver(scheme.surface))
                check("$kind in an opened index", color, scheme.surfaceVariant)
            }
            check("warning in the bar of an external change", extra.warning, scheme.tertiaryContainer)
        }
    }

    @Test
    fun `dark editor`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = EditorState(diagram())
        Appearance.dark = true
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        // select the table "task": its column list shows the key colors of the dark scheme
        editor.selection = setOf("t2")
        waitForIdle()
        val image = onRoot().captureToImage().toAwtImage()
        // the same model for looking at the web viewer (?file=theme-sample.erm2)
        Files.writeString(dir.resolve("theme-sample.erm2"), NativeFormat.write(editor.diagram))
        // an empty spot of the drawing area has the dark background
        val canvas = onNodeWithTag("diagram").fetchSemanticsNode().boundsInRoot
        assertEquals(DarkExtraColors.canvas.toArgb(), image.getRGB(canvas.right.toInt() - 30, canvas.bottom.toInt() - 30))
    }

    @Test
    fun `dialogs follow the app-wide appearance`() = runDesktopComposeUiTest(width = 1100, height = 650) {
        Appearance.dark = true
        var background = 0
        setContent {
            AppTheme {
                background = MaterialTheme.colorScheme.surface.toArgb()
                Surface { SqlExportPanel(diagram(), {}, {}, {}) }
            }
        }
        waitForIdle()
        assertEquals(AppDarkColors.surface.toArgb(), background)
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", dir.resolve("sql-export-dark.png").toFile())
    }
}
