package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.Diagram
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Screenshots of the whole editor with the sample model `samples/shop.erm2` (build/test-output → docs/images/): for the
 * top of the README with the English UI, light and dark (readme-light.png, readme-dark.png); for the manuals
 * editor.png and editor-dark.png (with their English variants) and language-ja.png; for the website's page on `.erm` files
 * (#153) erm-import.png and erm-import-en.png, with an ERMaster model of another project (`corpus/public/README.md`).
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

    @Test
    fun `manual screenshots show the sample model`() {
        for ((name, dark) in listOf("editor" to false, "editor-dark" to true)) {
            runDesktopComposeUiTest(width = 1640, height = 940) {
                val editor = EditorState(shop())
                Appearance.dark = dark
                setContent { AppTheme { Surface { MainLayout(editor) {} } } }
                editor.selection = setOf(editor.diagram.tables.single { it.name == "orders" }.id)
                waitForIdle()
                manualShot(name) { onRoot().captureToImage().toAwtImage() }
            }
        }
    }

    @Test
    fun `the Japanese screenshot shows the sample model with Japanese names`() = runDesktopComposeUiTest(width = 1640, height = 940) {
        val editor = EditorState(japanese(shop()))
        Texts.language = Language.JAPANESE
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf(editor.diagram.tables.single { it.name == "注文" }.id)
        waitForIdle()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", Files.createDirectories(Path.of("build/test-output")).resolve("language-ja.png").toFile())
    }

    @Test
    fun `the website screenshot shows an ERMaster file just opened`() = runDesktopComposeUiTest(width = 1280, height = 760) {
        val editor = open(Path.of(System.getProperty("ermaster2.corpus"), "public/erm/maihamadb.erm"))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.view(ViewCommand.FIT_ALL)
        waitForIdle()
        assertTrue(editor.importWarnings.isNotEmpty(), "the page explains the import notes")
        manualShot("erm-import") { onRoot().captureToImage().toAwtImage() }
    }

    private fun shop(): Diagram = NativeFormat.read(Files.readString(Path.of("../samples/shop.erm2")))

    /** The sample model with its names and texts in Japanese; a name without a translation fails. */
    private fun japanese(d: Diagram): Diagram {
        fun name(s: String) = checkNotNull(JAPANESE[s]) { "No Japanese name for $s" }
        return d.copy(
            tables = d.tables.map { t ->
                val table = name(t.name)
                t.copy(
                    name = table, comment = t.comment.ifEmpty { null }?.let { name(it) }.orEmpty(),
                    columns = t.columns.map { it.copy(name = name(it.name)) },
                    indexes = t.indexes.mapIndexed { i, index -> index.copy(name = "${table}_索引${i + 1}") },
                    checkConstraints = t.checkConstraints.map { it.copy(name = "${table}_検査", expression = it.expression.replace("status", "状態").replace("quantity", "数量")) },
                )
            },
            notes = d.notes.map { it.copy(text = "価格は注文明細にコピーされるため、\n後の価格変更は既存の注文に\n影響しません。") },
            categories = d.categories.map { it.copy(name = name(it.name)) },
        )
    }

    private companion object {
        val JAPANESE = mapOf(
            "customer" to "顧客", "address" to "住所", "orders" to "注文", "order_item" to "注文明細", "product" to "商品",
            "category" to "分類", "monthly_revenue" to "月別売上",
            "Registered customers" to "登録済みの顧客", "Billing and shipping addresses" to "請求先と配送先の住所",
            "One order of a customer" to "顧客の注文 1 件", "Line of an order" to "注文の明細行", "Article of the catalog" to "カタログの商品",
            "Product group, nested" to "商品グループ（階層）", "Revenue per month" to "月ごとの売上",
            "id" to "番号", "email" to "メールアドレス", "name" to "名称", "newsletter" to "ニュースレター", "created_at" to "登録日時",
            "customer_id" to "顧客番号", "street" to "番地", "postal_code" to "郵便番号", "city" to "市区町村", "country" to "国",
            "shipping_address_id" to "配送先番号", "status" to "状態", "ordered_at" to "注文日時",
            "order_id" to "注文番号", "position" to "行番号", "product_id" to "商品番号", "quantity" to "数量", "unit_price" to "単価",
            "category_id" to "分類番号", "sku" to "商品コード", "price" to "価格", "tags" to "タグ",
            "parent_id" to "上位分類", "month" to "月", "revenue" to "売上",
            "Customers" to "顧客管理", "Orders" to "注文管理", "Catalog" to "カタログ",
        )
    }

    private fun shot(dark: Boolean) = runDesktopComposeUiTest(width = 1640, height = 940) {
        val diagram = shop()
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
