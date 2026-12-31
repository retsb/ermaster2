package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.dbimport.DbImportResult
import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.dbimport.JdbcDriver
import org.ermaster2.dbimport.ServerConnection
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.TsvTables
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Table
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Choosing the database of a model, and panels and export following it. */
@OptIn(ExperimentalTestApi::class)
class DatabaseUiTest {

    private val dir = Files.createDirectories(Path.of("build/test-output"))

    private val liteTable = Table(
        "t1", "tag", Bounds(40, 40),
        columns = listOf(Column("c1", "id", "INTEGER", notNull = true, primaryKey = true), Column("c2", "name", "TEXT", notNull = true)),
        indexes = listOf(Index("i1", "tag_name", unique = true, columns = listOf(IndexColumn("c2")))),
    )

    @Test
    fun `a new model asks for its database`() = runDesktopComposeUiTest(width = 520, height = 600) {
        var created: Database? = null
        var cancelled = false
        setContent { AppTheme { Surface { NewModelPanel(Database.POSTGRESQL, { created = it }, { cancelled = true }) } } }
        onNodeWithText("Für welche Datenbank ist das Modell?").assertExists()
        onNodeWithText("PostgreSQL").assertExists()
        onNodeWithText("MySQL").assertExists()
        onNodeWithText("MariaDB").assertExists()
        onNodeWithText("H2").assertExists()
        onNodeWithText("Oracle").assertExists()
        onNodeWithTag("database-sqlite").performClick()
        waitForIdle()
        manualShot("new-model") { onRoot().captureToImage().toAwtImage() }
        onNodeWithText("Anlegen").performClick()
        assertEquals(Database.SQLITE, created)
        onNodeWithText("Abbrechen").performClick()
        assertTrue(cancelled)
    }

    @Test
    fun `an empty model may switch its database, a model with tables shows it only`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val editor = EditorState(Diagram())
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithTag("status-database").assertTextEquals("PostgreSQL")
        onNodeWithTag("database-choice").performClick()
        waitForIdle()
        onNodeWithText("SQLite").performClick()
        waitForIdle()
        assertEquals(Database.SQLITE, editor.diagram.database)
        onNodeWithText("Datenbank auf SQLite umgestellt").assertExists()
        onNodeWithTag("status-database").assertTextEquals("SQLite")
        // a new table follows the database: INTEGER PRIMARY KEY, no identity
        editor.edit { DiagramEdits.addTable(it, 40, 40).first }
        waitForIdle()
        assertEquals(Column("x", "id", "INTEGER", notNull = true, primaryKey = true), editor.diagram.tables.single().columns.single().copy(id = "x"))
        onNodeWithTag("database-choice").assertDoesNotExist()
        onNodeWithText("Datenbank: SQLite").assertExists()
        // undo brings back the empty PostgreSQL model
        editor.undo()
        editor.undo()
        assertEquals(Diagram(), editor.diagram)
    }

    @Test
    fun `the SQLite table panel offers STRICT and WITHOUT ROWID instead of schema, method and INCLUDE`() = runDesktopComposeUiTest(width = 1400, height = 900) {
        val editor = EditorState(Diagram(tables = listOf(liteTable), database = Database.SQLITE))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t1")
        waitForIdle()
        onNodeWithText("Schema").assertDoesNotExist()
        onNodeWithText("Tabellenoptionen").assertDoesNotExist()
        onNodeWithTag("strict").performClick()
        onNodeWithTag("without-rowid").performClick()
        waitForIdle()
        assertTrue(editor.diagram.tables.single().let { it.strict && it.withoutRowid })
        onNodeWithText("▸ tag_name (name) – UNIQUE").performClick()
        waitForIdle()
        onNodeWithText("Methode").assertDoesNotExist()
        onNodeWithText("INCLUDE (zusätzlich gespeicherte Spalten)").assertDoesNotExist()
        onNodeWithText("NULLS NOT DISTINCT (NULL-Werte gelten als gleich)").assertDoesNotExist()
        onNodeWithText("Elemente (Spalte oder Ausdruck, DESC)").assertExists()
        onNodeWithText("WHERE (partieller Index)").assertExists()
        manualShot("sqlite-table") { onRoot().captureToImage().toAwtImage() }
    }

    @Test
    fun `a PostgreSQL table keeps schema, method and INCLUDE, without SQLite options`() = runDesktopComposeUiTest(width = 1400, height = 900) {
        val pg = liteTable.copy(columns = liteTable.columns.map { it.copy(type = it.type.lowercase()) })
        val editor = EditorState(Diagram(tables = listOf(pg)))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t1")
        waitForIdle()
        onNodeWithText("Schema").assertExists()
        onNodeWithTag("strict").assertDoesNotExist()
        onNodeWithTag("without-rowid").assertDoesNotExist()
        onNodeWithText("▸ tag_name (name) – UNIQUE").performClick()
        waitForIdle()
        onNodeWithText("Methode").assertExists()
        onNodeWithText("INCLUDE (zusätzlich gespeicherte Spalten)").assertExists()
    }

    @Test
    fun `the SQL export offers the options of the database`() = runDesktopComposeUiTest(width = 1100, height = 700) {
        val diagram = Diagram(tables = listOf(liteTable), database = Database.SQLITE)
        setContent { AppTheme { Surface { SqlExportPanel(diagram, {}, {}, {}) } } }
        onNodeWithText("Schemas anlegen").assertDoesNotExist()
        onNodeWithText("serial als IDENTITY").assertDoesNotExist()
        onNodeWithText("FOREIGN KEY in CREATE TABLE").assertExists()
        onNodeWithText("-- in CREATE TABLE").assertExists()
        onNodeWithText("CREATE TABLE tag", substring = true).assertExists()
        // popups are separate roots: capture the main one
        manualShot("sql-export-sqlite") { onAllNodes(isRoot())[0].captureToImage().toAwtImage() }
    }

    @Test
    fun `a SQLite database is imported as a new arranged SQLite model`() = runDesktopComposeUiTest(width = 1400, height = 800) {
        val file = Files.createTempDirectory("ui-import").resolve("shop.db")
        DriverManager.getConnection("jdbc:sqlite:$file").use { c ->
            c.createStatement().use {
                it.executeUpdate(
                    """
                    CREATE TABLE customer (
                        -- People who buy
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        name TEXT NOT NULL, -- full name
                        email TEXT NOT NULL UNIQUE COLLATE NOCASE
                    );
                    CREATE TABLE product (id INTEGER PRIMARY KEY, title TEXT NOT NULL, price REAL CHECK (price >= 0)) STRICT;
                    CREATE TABLE orders (
                        id INTEGER PRIMARY KEY,
                        customer_id INTEGER NOT NULL REFERENCES customer ON DELETE CASCADE,
                        created TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
                    );
                    CREATE TABLE order_item (
                        order_id INTEGER NOT NULL REFERENCES orders,
                        product_id INTEGER NOT NULL REFERENCES product,
                        amount INTEGER NOT NULL DEFAULT 1,
                        PRIMARY KEY (order_id, product_id)
                    ) WITHOUT ROWID;
                    CREATE INDEX orders_customer ON orders (customer_id);
                    CREATE TABLE settings (key TEXT PRIMARY KEY, value TEXT);
                    CREATE VIEW order_totals AS SELECT o.id, sum(i.amount) AS items FROM orders o JOIN order_item i ON i.order_id = o.id GROUP BY o.id;
                    """.trimIndent(),
                )
            }
        }
        val editor = importSqlite(file, org.sqlite.JDBC())
        val d = editor.diagram
        assertEquals(Database.SQLITE, d.database)
        assertEquals(listOf("customer", "product", "orders", "order_item", "settings", "order_totals"), d.tables.map { it.name })
        assertEquals(3, d.relationships.size)
        assertEquals(d.tables.size, d.tables.map { it.bounds.x to it.bounds.y }.toSet().size)
        assertEquals(listOf("items"), d.tables.last().columns.drop(1).map { it.name })
        assertEquals("„shop.db“ importiert: 5 Tabellen, 3 Beziehungen. Speichern legt eine .erm2-Datei an, die Datenbank bleibt unverändert.", editor.message)
        assertTrue(editor.dirty)
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf(d.tables.first().id)
        waitForIdle()
        onNodeWithTag("status-database").assertTextEquals("SQLite")
        manualShot("sqlite-import") { onRoot().captureToImage().toAwtImage() }
        file.parent.toFile().deleteRecursively()
    }

    @Test
    fun `the PostgreSQL import asks for the connection and reports failures in place`() = runDesktopComposeUiTest(width = 480, height = 640) {
        var asked: Pair<ServerConnection, List<String>>? = null
        var imported: Triple<ServerConnection, String, DbImportResult>? = null
        val result = DbImportResult(Diagram(tables = listOf(liteTable)), emptyList())
        var fail = true
        setContent {
            AppTheme {
                Surface {
                    ServerImportPanel(
                        Database.POSTGRESQL, ServerConnection(port = 5432, database = "", user = "shop_reader"), "",
                        read = { c, s -> asked = c to s; if (fail) error("FATAL: password authentication failed for user \"shop_reader\"") else result },
                        onImported = { c, s, r -> imported = Triple(c, s, r) },
                        onCancel = {},
                    )
                }
            }
        }
        // a database is needed
        onNodeWithText("Importieren").assertIsNotEnabled()
        onNodeWithTag("db-database").performTextInput("shop")
        onNodeWithTag("db-password").performTextInput("secret")
        onNodeWithTag("db-schemas").performTextInput("public, sales ,")
        onNodeWithText("Importieren").assertIsEnabled().performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodes(androidx.compose.ui.test.hasTestTag("db-error")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("db-error").assertTextEquals("Import fehlgeschlagen: FATAL: password authentication failed for user \"shop_reader\"")
        assertEquals(ServerConnection("localhost", 5432, "shop", "shop_reader", "secret") to listOf("public", "sales"), asked)
        manualShot("postgres-import") { onRoot().captureToImage().toAwtImage() }
        fail = false
        onNodeWithText("Importieren").performClick()
        waitUntil(timeoutMillis = 5000) { imported != null }
        // the password is not passed on (and so never stored)
        assertEquals(ServerConnection("localhost", 5432, "shop", "shop_reader", ""), imported!!.first)
        assertEquals("public, sales ,", imported!!.second)
        onNodeWithTag("db-port").performTextReplacement("x")
        onNodeWithText("Importieren").assertIsNotEnabled()
    }

    @Test
    fun `the MySQL import has no schema field`() = runDesktopComposeUiTest(width = 480, height = 640) {
        var asked: Pair<ServerConnection, List<String>>? = null
        setContent {
            AppTheme {
                Surface {
                    ServerImportPanel(
                        Database.MYSQL, ServerConnection(port = 3306, database = "shop", user = "shop_reader"), "",
                        read = { c, s -> asked = c to s; error("Access denied for user 'shop_reader'@'172.17.0.1' (using password: YES)") },
                        onImported = { _, _, _ -> }, onCancel = {},
                    )
                }
            }
        }
        onNodeWithText("Schema einer MySQL-Datenbank einlesen").assertExists()
        onNodeWithTag("db-schemas").assertDoesNotExist()
        onNodeWithTag("db-password").performTextInput("secret")
        onNodeWithText("Importieren").performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodes(androidx.compose.ui.test.hasTestTag("db-error")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(ServerConnection("localhost", 3306, "shop", "shop_reader", "secret") to emptyList<String>(), asked)
        manualShot("mysql-import") { onRoot().captureToImage().toAwtImage() }
    }

    @Test
    fun `the H2 import reads a database file or a server`() = runDesktopComposeUiTest(width = 480, height = 640) {
        var asked: Pair<ServerConnection, List<String>>? = null
        setContent {
            AppTheme {
                Surface {
                    ServerImportPanel(
                        Database.H2, ServerConnection(host = "", port = 9092, user = "sa"), "",
                        read = { c, s -> asked = c to s; error("Wrong user name or password [28000-260]") },
                        onImported = { _, _, _ -> }, onCancel = {},
                        chooseFile = { "/home/me/app/data.mv.db" },
                    )
                }
            }
        }
        // a file is the usual case: no host and port
        onNodeWithTag("db-host").assertDoesNotExist()
        onNodeWithText("Importieren").assertIsNotEnabled()
        onNodeWithText("Durchsuchen…").performClick()
        onNodeWithTag("db-schemas").performTextInput("shop")
        onNodeWithText("Importieren").assertIsEnabled().performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodes(androidx.compose.ui.test.hasTestTag("db-error")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(ServerConnection("", 9092, "/home/me/app/data.mv.db", "sa", "") to listOf("shop"), asked)
        manualShot("h2-import") { onRoot().captureToImage().toAwtImage() }
        // or a server
        onNodeWithTag("db-from-server").performClick()
        onNodeWithTag("db-host").assertTextContains("localhost")
        onNodeWithTag("db-database").performTextReplacement("~/app")
        onNodeWithText("Importieren").performClick()
        waitUntil(timeoutMillis = 5000) { asked?.first?.host == "localhost" }
        assertEquals(ServerConnection("localhost", 9092, "~/app", "sa", "") to listOf("shop"), asked)
    }

    @Test
    fun `the Oracle import asks for the service name and reads the own schema by default`() = runDesktopComposeUiTest(width = 480, height = 640) {
        var asked: Pair<ServerConnection, List<String>>? = null
        setContent {
            AppTheme {
                Surface {
                    ServerImportPanel(
                        Database.ORACLE, ServerConnection(port = defaultPort(Database.ORACLE), user = "shop"), "",
                        read = { c, s -> asked = c to s; error("ORA-01017: invalid credential or not authorized; logon denied") },
                        onImported = { _, _, _ -> }, onCancel = {},
                    )
                }
            }
        }
        assertEquals(1521, defaultPort(Database.ORACLE))
        onNodeWithTag("db-port").assertTextContains("1521")
        onNodeWithText("Dienstname (z. B. FREEPDB1)").assertExists()
        onNodeWithText("Schemas (leer: das eigene)").assertExists()
        onNodeWithTag("db-database").performTextInput("FREEPDB1")
        onNodeWithTag("db-password").performTextInput("secret")
        onNodeWithText("Importieren").assertIsEnabled().performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodes(androidx.compose.ui.test.hasTestTag("db-error")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(ServerConnection("localhost", 1521, "FREEPDB1", "shop", "secret") to emptyList<String>(), asked)
        manualShot("oracle-import") { onRoot().captureToImage().toAwtImage() }
    }

    @Test
    fun `a MySQL column offers AUTO_INCREMENT and the table has no schema`() = runDesktopComposeUiTest(width = 1400, height = 900) {
        val table = Table(
            "t1", "tag", Bounds(40, 40),
            columns = listOf(
                Column("c1", "id", "int unsigned", notNull = true, primaryKey = true, identity = Identity.AUTOINCREMENT),
                Column("c2", "name", "varchar(100)", notNull = true),
            ),
        )
        val editor = EditorState(Diagram(tables = listOf(table), database = Database.MYSQL))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t1")
        waitForIdle()
        onNodeWithTag("status-database").assertTextEquals("MySQL")
        onNodeWithText("Schema").assertDoesNotExist()
        onNodeWithTag("strict").assertDoesNotExist()
        editor.focusedColumnId = "c1"
        waitForIdle()
        manualShot("mysql-table") { onRoot().captureToImage().toAwtImage() }
        onNodeWithText("AUTO_INCREMENT ▾").assertExists()
    }

    @Test
    fun `the MySQL export writes MySQL`() = runDesktopComposeUiTest(width = 1100, height = 700) {
        val diagram = Diagram(
            tables = listOf(Table("t1", "tag", Bounds(40, 40), columns = listOf(Column("c1", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.AUTOINCREMENT)))),
            database = Database.MYSQL,
        )
        setContent { AppTheme { Surface { SqlExportPanel(diagram, {}, {}, {}) } } }
        onNodeWithText("Schemas anlegen").assertDoesNotExist()
        onNodeWithText("FOREIGN KEY in CREATE TABLE").assertDoesNotExist()
        onNodeWithText("AUTO_INCREMENT", substring = true).assertExists()
        manualShot("sql-export-mysql") { onAllNodes(isRoot())[0].captureToImage().toAwtImage() }
    }

    @Test
    fun `an H2 table keeps schema and identity, its indexes offer hash and spatial but no INCLUDE`() = runDesktopComposeUiTest(width = 1400, height = 900) {
        val table = Table(
            "t1", "tag", Bounds(40, 40), schema = "shop",
            columns = listOf(
                Column("c1", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.BY_DEFAULT),
                Column("c2", "name", "varchar(100)", notNull = true),
                Column("c3", "aliases", "varchar(100) array"),
            ),
            indexes = listOf(Index("i1", "tag_name", unique = true, method = "hash", columns = listOf(IndexColumn("c2")))),
        )
        val editor = EditorState(Diagram(tables = listOf(table), database = Database.H2))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t1")
        waitForIdle()
        onNodeWithTag("status-database").assertTextEquals("H2")
        onNodeWithText("Schema").assertExists()
        onNodeWithTag("strict").assertDoesNotExist()
        editor.focusedColumnId = "c1"
        waitForIdle()
        manualShot("h2-table") { onRoot().captureToImage().toAwtImage() }
        onNodeWithText("▸ tag_name (name) – UNIQUE, hash").performClick()
        waitForIdle()
        onNodeWithText("Methode").assertExists()
        onNodeWithText("INCLUDE (zusätzlich gespeicherte Spalten)").assertDoesNotExist()
    }

    @Test
    fun `the H2 export writes H2`() = runDesktopComposeUiTest(width = 1100, height = 700) {
        val diagram = Diagram(
            tables = listOf(
                Table(
                    "t1", "tag", Bounds(40, 40), schema = "shop",
                    columns = listOf(Column("c1", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.BY_DEFAULT), Column("c2", "aliases", "varchar(100) array")),
                ),
            ),
            database = Database.H2,
        )
        setContent { AppTheme { Surface { SqlExportPanel(diagram.copy(exportOptions = DdlOptions(dropTables = true)), {}, {}, {}) } } }
        onNodeWithText("Schemas anlegen").assertExists()
        onNodeWithText("serial als IDENTITY").assertDoesNotExist()
        onNodeWithText("Erweiterungen anlegen").assertDoesNotExist()
        onNodeWithText("CREATE TABLE shop.tag", substring = true).assertExists()
        manualShot("sql-export-h2") { onAllNodes(isRoot())[0].captureToImage().toAwtImage() }
    }

    @Test
    fun `an Oracle table keeps schema and identity, its indexes offer bitmap but no INCLUDE or WHERE`() = runDesktopComposeUiTest(width = 1400, height = 900) {
        val table = Table(
            "t1", "tag", Bounds(40, 40), schema = "shop",
            columns = listOf(
                Column("c1", "id", "number(19)", notNull = true, primaryKey = true, identity = Identity.BY_DEFAULT),
                Column("c2", "name", "varchar2(100 char)", notNull = true),
                Column("c3", "active", "boolean"),
            ),
            indexes = listOf(Index("i1", "tag_active", method = "bitmap", columns = listOf(IndexColumn("c3")))),
        )
        val editor = EditorState(Diagram(tables = listOf(table), database = Database.ORACLE))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t1")
        waitForIdle()
        onNodeWithTag("status-database").assertTextEquals("Oracle")
        onNodeWithText("Schema").assertExists()
        onNodeWithTag("strict").assertDoesNotExist()
        editor.focusedColumnId = "c1"
        waitForIdle()
        manualShot("oracle-table") { onRoot().captureToImage().toAwtImage() }
        onNodeWithText("▸ tag_active (active) – bitmap").performClick()
        waitForIdle()
        onNodeWithText("Methode").assertExists()
        onNodeWithText("INCLUDE (zusätzlich gespeicherte Spalten)").assertDoesNotExist()
    }

    @Test
    fun `the Oracle export writes Oracle`() = runDesktopComposeUiTest(width = 1100, height = 700) {
        val diagram = Diagram(
            tables = listOf(
                Table(
                    "t1", "tag", Bounds(40, 40), schema = "shop",
                    columns = listOf(Column("c1", "id", "number(19)", notNull = true, primaryKey = true, identity = Identity.BY_DEFAULT), Column("c2", "name", "varchar2(100 char)")),
                ),
            ),
            database = Database.ORACLE,
        )
        setContent { AppTheme { Surface { SqlExportPanel(diagram.copy(exportOptions = DdlOptions(dropTables = true)), {}, {}, {}) } } }
        onNodeWithText("Schemas anlegen").assertDoesNotExist()
        onNodeWithText("serial als IDENTITY").assertDoesNotExist()
        onNodeWithText("DROP TABLE IF EXISTS shop.tag CASCADE CONSTRAINTS PURGE;", substring = true).assertExists()
        onNodeWithText("CREATE TABLE shop.tag", substring = true).assertExists()
        manualShot("sql-export-oracle") { onAllNodes(isRoot())[0].captureToImage().toAwtImage() }
    }

    @Test
    fun `the SQL Server import asks for the database and reads all schemas by default`() = runDesktopComposeUiTest(width = 480, height = 640) {
        var asked: Pair<ServerConnection, List<String>>? = null
        setContent {
            AppTheme {
                Surface {
                    ServerImportPanel(
                        Database.SQLSERVER, ServerConnection(port = defaultPort(Database.SQLSERVER), user = "dev"), "",
                        read = { c, s -> asked = c to s; error("Login failed for user 'dev'.") },
                        onImported = { _, _, _ -> }, onCancel = {},
                    )
                }
            }
        }
        assertEquals(1433, defaultPort(Database.SQLSERVER))
        onNodeWithTag("db-port").assertTextContains("1433")
        onNodeWithText("Schemas (leer: alle)").assertExists()
        onNodeWithTag("db-database").performTextInput("shop")
        onNodeWithTag("db-password").performTextInput("secret")
        onNodeWithText("Importieren").assertIsEnabled().performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodes(androidx.compose.ui.test.hasTestTag("db-error")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(ServerConnection("localhost", 1433, "shop", "dev", "secret") to emptyList<String>(), asked)
        manualShot("sqlserver-import") { onRoot().captureToImage().toAwtImage() }
    }

    @Test
    fun `a SQL Server table keeps schema and IDENTITY, its indexes offer clustered, INCLUDE and WHERE`() = runDesktopComposeUiTest(width = 1400, height = 900) {
        val table = Table(
            "t1", "tag", Bounds(40, 40), schema = "shop",
            columns = listOf(
                Column("c1", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.AUTOINCREMENT),
                Column("c2", "name", "nvarchar(100)", notNull = true),
                Column("c3", "created", "datetime2"),
            ),
            indexes = listOf(Index("i1", "tag_created", method = "clustered", columns = listOf(IndexColumn("c3")))),
        )
        val editor = EditorState(Diagram(tables = listOf(table), database = Database.SQLSERVER))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t1")
        waitForIdle()
        onNodeWithTag("status-database").assertTextEquals("SQL Server")
        onNodeWithText("Schema").assertExists()
        onNodeWithTag("strict").assertDoesNotExist()
        editor.focusedColumnId = "c1"
        waitForIdle()
        manualShot("sqlserver-table") { onRoot().captureToImage().toAwtImage() }
        onNodeWithText("IDENTITY ▾").assertExists()
        onNodeWithText("▸ tag_created (created) – clustered").performClick()
        waitForIdle()
        onNodeWithText("Methode").assertExists()
        onNodeWithText("INCLUDE (zusätzlich gespeicherte Spalten)").assertExists()
    }

    @Test
    fun `the SQL Server export writes T-SQL in batches`() = runDesktopComposeUiTest(width = 1100, height = 700) {
        val diagram = Diagram(
            tables = listOf(
                Table(
                    "t1", "tag", Bounds(40, 40), schema = "shop",
                    columns = listOf(Column("c1", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.AUTOINCREMENT), Column("c2", "name", "nvarchar(100)")),
                ),
            ),
            database = Database.SQLSERVER,
        )
        setContent { AppTheme { Surface { SqlExportPanel(diagram.copy(exportOptions = DdlOptions(dropTables = true)), {}, {}, {}) } } }
        onNodeWithText("Schemas anlegen").assertExists()
        onNodeWithText("serial als IDENTITY").assertDoesNotExist()
        onNodeWithText("id bigint IDENTITY(1,1) NOT NULL", substring = true).assertExists()
        onNodeWithText("CREATE TABLE shop.tag", substring = true).assertExists()
        manualShot("sql-export-sqlserver") { onAllNodes(isRoot())[0].captureToImage().toAwtImage() }
    }

    @Test
    fun `a model read from a database counts as unsaved and is named after the database`() {
        val editor = importedEditor(DbImportResult(Diagram(tables = listOf(liteTable)), listOf("1 Trigger nicht übernommen: t")), "shop", "shop@localhost")
        assertTrue(editor.dirty)
        assertEquals("shop", editor.name)
        assertEquals("„shop@localhost“ importiert: 1 Tabellen, 0 Beziehungen. Speichern legt eine .erm2-Datei an, die Datenbank bleibt unverändert.", editor.message)
        assertEquals(listOf("1 Trigger nicht übernommen: t"), editor.importWarnings)
    }

    @Test
    fun `a missing JDBC driver is downloaded or taken from a local jar`() = runDesktopComposeUiTest(width = 620, height = 380) {
        var ready: java.sql.Driver? = null
        var attempt = 0
        var localJar: java.nio.file.Path? = null
        setContent {
            AppTheme {
                Surface {
                    DriverPanel(
                        JdbcDriver.SQLITE,
                        download = { progress ->
                            progress(6_000_000, 12_000_000)
                            if (attempt++ == 0) throw java.io.IOException("sqlite-jdbc-3.55.0.0.jar: Die Prüfsumme stimmt nicht; der Treiber wird nicht verwendet.")
                            org.sqlite.JDBC()
                        },
                        chooseJar = { java.nio.file.Path.of("/drivers/sqlite.jar") },
                        loadJar = { localJar = it; org.sqlite.JDBC() },
                        onReady = { ready = it }, onCancel = {},
                    )
                }
            }
        }
        onNodeWithText("JDBC-Treiber für SQLite benötigt").assertExists()
        onNodeWithTag("driver-license").assertTextEquals("Lizenz des Treibers: Apache-2.0")
        onNodeWithText("Herunterladen (ca. 12 MB)").performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodes(androidx.compose.ui.test.hasTestTag("driver-error")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("driver-error").assertTextEquals("sqlite-jdbc-3.55.0.0.jar: Die Prüfsumme stimmt nicht; der Treiber wird nicht verwendet.")
        assertEquals(null, ready)
        manualShot("driver-dialog") { onRoot().captureToImage().toAwtImage() }
        onNodeWithText("Herunterladen (ca. 12 MB)").performClick()
        waitUntil(timeoutMillis = 5000) { ready != null }
        ready = null
        onNodeWithText("Lokale jar-Datei …").performClick()
        waitUntil(timeoutMillis = 5000) { ready != null }
        assertEquals(java.nio.file.Path.of("/drivers/sqlite.jar"), localJar)
    }

    @Test
    fun `an SQL file is imported for the database chosen in the dialog`() = runDesktopComposeUiTest(width = 520, height = 600) {
        val file = Files.createTempDirectory("ui-sql").resolve("shop.sql")
        // Windows-1252 with umlauts, as old scripts often are
        Files.write(
            file,
            """
            CREATE TABLE kunde (id bigserial PRIMARY KEY, name varchar(80) NOT NULL);
            COMMENT ON TABLE kunde IS 'Käufer';
            CREATE TABLE bestellung (id bigserial PRIMARY KEY, kunde_id bigint NOT NULL REFERENCES kunde);
            CREATE VIEW umsatz AS SELECT k.name, count(*) AS anzahl FROM kunde k JOIN bestellung b ON b.kunde_id = k.id GROUP BY k.name;
            """.trimIndent().toByteArray(charset("windows-1252")),
        )
        val sql = SqlFile.read(file)
        val guess = DdlImporter.guessDatabase(sql.text)
        assertEquals(Database.POSTGRESQL, guess)
        var chosen: Database? = null
        setContent { AppTheme { Surface { SqlImportPanel("shop.sql", guess, Database.SQLITE, { chosen = it }, {}) } } }
        onNodeWithText("Für welche Datenbank ist „shop.sql“ geschrieben?").assertExists()
        onNodeWithTag("database-oracle").assertExists()
        manualShot("sql-import") { onRoot().captureToImage().toAwtImage() }
        onNodeWithText("Importieren").performClick()
        waitUntil { chosen != null }
        assertEquals(Database.POSTGRESQL, chosen)

        val editor = importSql(sql, chosen!!)
        val d = editor.diagram
        assertEquals(listOf("kunde", "bestellung", "umsatz"), d.tables.map { it.name })
        assertEquals("Käufer", d.tables[0].comment)
        // view columns come from the query
        assertEquals(listOf("name", "anzahl"), d.tables[2].columns.map { it.name })
        assertEquals(1, d.relationships.size)
        assertEquals("shop.sql", editor.name)
        assertEquals("„shop.sql“ importiert: 2 Tabellen, 1 Beziehungen. Speichern legt eine .erm2-Datei an, die SQL-Datei bleibt unverändert.", editor.message)
        assertTrue(editor.dirty)
        file.parent.toFile().deleteRecursively()
    }

    @Test
    fun `cells from a spreadsheet become tables and columns, in one undo step`() = runDesktopComposeUiTest(width = 860, height = 720) {
        val editor = EditorState(Diagram(tables = listOf(
            Table("t1", "customer", Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint", notNull = true, primaryKey = true))),
        )))
        val text = listOf(
            "Tabelle\tSpalte\tTyp\tLänge\tNN\tPK\tKommentar",
            "customer\temail\tvarchar\t200\tx\t\tLogin",
            "customer\tid\tbigint",
            "invoice\tid\tbigint\t\tx\tx",
            "\tcustomer_id\tbigint\t\tx",
            "\ttotal\tnumeric(10,2)\t\tvielleicht",
        ).joinToString("\n")
        var applied: TsvTables.Plan? = null
        setContent { AppTheme { Surface { TsvPanel(editor.diagram, text, "", { applied = it }, {}) } } }
        onNodeWithText("Neue Tabelle „invoice“: id bigint (PK), customer_id bigint, total numeric(10,2)").assertExists()
        onNodeWithText("„customer“ ergänzen: email varchar(200)").assertExists()
        onNodeWithText("Zeile 3: „customer.id“ gibt es schon, bleibt unverändert.").assertExists()
        manualShot("tsv-insert") { onRoot().captureToImage().toAwtImage() }
        onNodeWithText("Einfügen (1 Tabelle, 4 Spalten)").performClick()

        insertTsv(editor, applied!!)
        assertEquals(listOf("customer", "invoice"), editor.diagram.tables.map { it.name })
        assertEquals(listOf("id", "email"), editor.diagram.tables[0].columns.map { it.name })
        assertEquals(editor.diagram.tables.map { it.id }.toSet(), editor.selection)
        assertEquals("Eingefügt: 1 Tabelle, 4 Spalten (Strg+Z nimmt es zurück)", editor.message)
        editor.undo()
        assertEquals(listOf("customer"), editor.diagram.tables.map { it.name })
        assertEquals(1, editor.diagram.tables[0].columns.size)
    }

    @Test
    fun `the default schema of the diagram and the schema of several tables`() = runDesktopComposeUiTest(width = 1400, height = 900) {
        fun table(id: String, name: String, x: Int, y: Int, schema: String? = null) = Table(
            id, name, Bounds(x, y), schema = schema,
            columns = listOf(Column("$id-1", "id", "bigint", notNull = true, primaryKey = true), Column("$id-2", "name", "text")),
        )
        val editor = EditorState(
            Diagram(
                tables = listOf(
                    table("t1", "customer", 60, 60), table("t2", "invoice", 340, 60),
                    table("t3", "old_customer", 60, 240, "archive"), table("t4", "old_invoice", 340, 240, "archive"),
                ),
            ),
        )
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        onNodeWithTag("default-schema").performTextInput("sales")
        waitForIdle()
        assertEquals("sales", editor.diagram.defaultSchema)
        onNodeWithText("archive (2)").assertExists()
        manualShot("default-schema") { onRoot().captureToImage().toAwtImage() }

        // the tables of one schema are selected and moved together, in one undo step
        onNodeWithTag("select-schema-archive").performClick()
        waitForIdle()
        assertEquals(setOf("t3", "t4"), editor.selection)
        onNodeWithTag("common-schema").performTextReplacement("history")
        waitForIdle()
        assertEquals(listOf(null, null, "history", "history"), editor.diagram.tables.map { it.schema })
        editor.undo()
        assertEquals(listOf(null, null, "archive", "archive"), editor.diagram.tables.map { it.schema })

        // different schemas: the field is empty, the button takes them all into the default one
        editor.selectAll()
        waitForIdle()
        onNodeWithTag("common-schema").assertTextContains("verschiedene", substring = true)
        onNodeWithTag("into-default-schema").performClick()
        waitForIdle()
        assertEquals(listOf(null), editor.diagram.tables.map { it.schema }.distinct())
        onNodeWithText("2 Tabelle(n) ins Standardschema verschoben").assertExists()
        onNodeWithTag("into-default-schema").assertDoesNotExist()

        // a table says where it goes, and the schemas in use are offered
        editor.selection = setOf("t1")
        waitForIdle()
        onNodeWithText("Standard (sales)").assertExists()
        editor.edit { it.copy(defaultSchema = null) }
        waitForIdle()
        onNodeWithText("Standard (Schema der Verbindung)").assertExists()
    }
}
