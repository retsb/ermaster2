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
import org.ermaster2.edit.DatabaseConversion
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class ConvertUiTest {

    private val shop = Diagram(
        tables = listOf(
            Table(
                "t1", "customer", Bounds(0, 0), schema = "shop",
                columns = listOf(
                    Column("c1", "id", "bigserial", notNull = true, primaryKey = true),
                    Column("c2", "email", "text", notNull = true, unique = true),
                    Column("c3", "profile", "text"),
                    Column("c4", "created", "timestamptz", notNull = true, default = ColumnDefault.Expression("now()")),
                    Column("c5", "tags", "text[]"),
                    Column("c6", "settings", "jsonb", default = ColumnDefault.Expression("jsonb_build_object('lang', 'de')")),
                ),
                indexes = listOf(Index("i1", "customer_settings", method = "gin", columns = listOf(IndexColumn("c6")))),
            ),
            Table(
                "t2", "orders", Bounds(300, 0), schema = "shop",
                columns = listOf(
                    Column("d1", "id", "bigserial", notNull = true, primaryKey = true),
                    Column("d2", "customer_id", "bigint", notNull = true),
                    Column("d3", "note", "text"),
                ),
            ),
        ),
        relationships = listOf(Relationship("r1", null, "t1", "t2", listOf(ColumnPair("d2", "c1")))),
        database = Database.POSTGRESQL,
    )

    @Test
    fun `the dialog shows choices and the report and passes the choices on`() = runDesktopComposeUiTest(width = 900, height = 780) {
        var saved: Triple<Database, Map<String, Int>, DatabaseConversion.Result>? = null
        setContent { AppTheme { Surface { ConvertPanel(shop, Database.MYSQL, { emptyMap() }, { db, c, r -> saved = Triple(db, c, r) }, {}) } } }
        onNodeWithText("Für welche Datenbank soll das Modell gespeichert werden?").assertExists()
        onNodeWithTag("convert-postgresql").assertDoesNotExist()
        onNodeWithText("text (2 Spalten)").assertExists()
        onNodeWithTag("rule-text-0").assertTextContains("longtext", substring = true)
        onNodeWithText("Tabelle customer: Index customer_settings entfernt (MySQL hat die Methode gin nicht)", substring = true).assertExists()
        onNodeWithText("Spalte customer.settings: Default „jsonb_build_object('lang', 'de')“ prüfen", substring = true).assertExists()
        onNodeWithTag("rule-timestamptz-1").performClick()
        waitForIdle()
        onNodeWithText("Spalte customer.created: timestamptz → timestamp (in UTC umgerechnet, nur Zeitpunkte bis 2038)", substring = true).assertExists()
        manualShot("convert") { onRoot().captureToImage().toAwtImage() }
        onNodeWithText("Speichern unter…").performClick()
        val (db, choices, result) = saved!!
        assertEquals(Database.MYSQL, db)
        assertEquals(mapOf("timestamptz" to 1), choices)
        assertEquals("timestamp", result.diagram.tables[0].columns[3].type)
    }

    @Test
    fun `switching the target recomputes the report`() = runDesktopComposeUiTest(width = 900, height = 780) {
        setContent { AppTheme { Surface { ConvertPanel(shop, Database.MYSQL, { emptyMap() }, { _, _, _ -> }, {}) } } }
        onNodeWithTag("convert-sqlite").performClick()
        waitForIdle()
        onNodeWithText("Tabelle customer: Index customer_settings entfernt (SQLite hat die Methode gin nicht)", substring = true).assertExists()
        onNodeWithTag("rule-text").assertDoesNotExist()
    }

    @Test
    fun `the proposed file name carries the target database`() {
        assertEquals("shop-mysql.erm2", convertedFileName("shop.erm2", Database.MYSQL))
        assertEquals("shop-mysql.erm2", convertedFileName("shop-postgresql.erm2", Database.MYSQL))
        assertEquals("shop-sqlite.erm2", convertedFileName("shop.erm", Database.SQLITE))
        assertEquals("my-shop-mariadb.erm2", convertedFileName("my-shop.erm2", Database.MARIADB))
    }
}
