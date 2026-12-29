package org.ermaster2.format

import org.ermaster2.edit.DiagramValidator
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Anchor
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Note
import org.ermaster2.model.NoteConnection
import org.ermaster2.model.Policy
import org.ermaster2.model.PolicyCommand
import org.ermaster2.model.Relationship
import org.ermaster2.model.Rgb
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.ViewDefinition
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeFormatTest {

    private val sample = Diagram(
        tables = listOf(
            Table(
                "t1", "project", Bounds(10, 20, width = 200), color = Rgb(255, 0, 128), comment = "Projekte",
                columns = listOf(
                    Column("c1", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.ALWAYS),
                    Column("c2", "status", "text", default = ColumnDefault.Literal("neu")),
                    Column("c3", "created", "timestamptz", default = ColumnDefault.Expression("now()")),
                    Column("c4", "embedding", "vector(3)"),
                ),
                indexes = listOf(
                    Index("i1", "project_embedding_idx", method = "hnsw", columns = listOf(IndexColumn("c4", operatorClass = "vector_cosine_ops")),
                        options = "m = 16, ef_construction = 64"),
                ),
            ),
        ),
        notes = listOf(Note("n1", "Zeile 1\nZeile \"2\"", Bounds(0, 0), Rgb(1, 2, 3))),
        noteConnections = listOf(NoteConnection("nc1", "n1", "t1")),
    ).let { d ->
        d.copy(tables = d.tables + Table(
            "v1", "open_project", Bounds(300, 20), comment = "offene Projekte",
            columns = listOf(Column("vc1", "id", "bigint")), view = ViewDefinition("SELECT id FROM project", materialized = true),
        ))
    }

    @Test
    fun `writing and reading yields the same model`() {
        assertEquals(sample, NativeFormat.read(NativeFormat.write(sample)))
    }

    @Test
    fun `relationship over existing columns keeps its flag, older files default to owned columns`() {
        val child = Table("t2", "task", Bounds(300, 0), columns = listOf(Column("k1", "project_id", "bigint")))
        val diagram = sample.copy(
            tables = sample.tables + child,
            relationships = listOf(Relationship("r1", parentTableId = "t1", childTableId = "t2", columns = listOf(ColumnPair("k1", "c1")), ownsColumns = false)),
        )
        val text = NativeFormat.write(diagram)
        assertTrue("\"ownsColumns\": false" in text, text)
        assertEquals(diagram, NativeFormat.read(text))
        assertTrue(NativeFormat.read(text.replace("\"ownsColumns\": false", "\"name\": null")).relationships.single().ownsColumns)
    }

    /** Other programs write 100 for 100.0 (jq, JavaScript, an AI). */
    @Test
    fun `anchors may be whole numbers`() {
        val child = Table("t2", "task", Bounds(300, 0), columns = listOf(Column("k1", "project_id", "bigint")))
        val relationship = Relationship(
            "r1", parentTableId = "t1", childTableId = "t2", columns = listOf(ColumnPair("k1", "c1")),
            parentAnchor = Anchor(100.0, 50.0), childAnchor = Anchor(0.0, 33.5),
        )
        val diagram = sample.copy(tables = sample.tables + child, relationships = listOf(relationship))
        val text = NativeFormat.write(diagram)
        val whole = text.replace(Regex("""(\d)\.0\b"""), "$1")
        assertTrue("\"x\": 100.0" in text && "\"x\": 100," in whole && "\"y\": 33.5" in whole, whole)
        assertEquals(emptyList(), schemaErrors(whole))
        assertEquals(diagram, NativeFormat.read(whole))
    }

    @Test
    fun `file is compact and readable`() {
        val text = NativeFormat.write(sample)
        assertTrue(text.startsWith("{\n  \"format\": \"ermaster2\",\n  \"version\": 2,\n  \"database\": \"postgresql\","), text)
        assertTrue("\"color\": \"#ff0080\"" in text)
        assertTrue("\"defaultSql\": \"now()\"" in text)
        assertFalse("\"unique\": false" in text, "default values are omitted")
    }

    @Test
    fun `newer versions and foreign files are rejected`() {
        val newer = NativeFormat.write(sample).replace("\"version\": 2", "\"version\": 99")
        assertTrue("neueren Version" in assertFailsWith<NativeFormatException> { NativeFormat.read(newer) }.message!!)
        assertFailsWith<NativeFormatException> { NativeFormat.read("""{"format":"other","version":1,"diagram":{}}""") }
        assertFailsWith<NativeFormatException> { NativeFormat.read("<xml/>") }
    }

    @Test
    fun `the database is required, version 1 files are not read`() {
        val text = NativeFormat.write(sample)
        assertTrue("\"database\": \"postgresql\"" in text, text)
        fun message(file: String) = assertFailsWith<NativeFormatException> { NativeFormat.read(file) }.message!!
        assertEquals("Die Datei gibt keine Datenbank an („database“ fehlt)", message(text.replace("  \"database\": \"postgresql\",\n", "")))
        assertEquals("Unbekannte Datenbank „db2“", message(text.replace("\"database\": \"postgresql\"", "\"database\": \"db2\"")))
        assertEquals("Die Datei hat ein veraltetes Format (Version 1); bitte aus der .erm-Quelle neu importieren.",
            message("""{"format": "ermaster2", "version": 1, "diagram": {}}"""))
    }

    @Test
    fun `an SQLite model keeps its database, table options and AUTOINCREMENT`() {
        val lite = Diagram(
            tables = listOf(
                Table(
                    "t1", "tag", Bounds(0, 0), strict = true, withoutRowid = true,
                    columns = listOf(Column("c1", "id", "INTEGER", primaryKey = true, notNull = true, identity = Identity.AUTOINCREMENT)),
                ),
            ),
            database = Database.SQLITE,
        )
        val text = NativeFormat.write(lite)
        assertTrue("\"database\": \"sqlite\"" in text && "\"strict\": true" in text && "\"withoutRowid\": true" in text && "\"AUTOINCREMENT\"" in text, text)
        assertEquals(lite, NativeFormat.read(text))
        assertEquals(emptyList(), schemaErrors(text))
    }

    @Test
    fun `unknown fields from later versions do no harm`() {
        val text = NativeFormat.write(sample).replace("\"name\": \"project\",", "\"name\": \"project\",\n      \"future\": 42,")
        assertEquals(sample, NativeFormat.read(text))
    }

    @Test
    fun `saving to a file replaces atomically`(@TempDir dir: Path) {
        val file = dir.resolve("model.erm2")
        NativeFormat.write(sample, file)
        NativeFormat.write(sample.copy(notes = emptyList()), file)
        assertEquals(sample.copy(notes = emptyList()), NativeFormat.read(file))
        assertEquals(listOf("model.erm2"), Files.list(dir).use { s -> s.map { it.name }.toList() })
    }

    @Test
    fun `saving keeps the permissions of the file and gives a new one the usual ones`(@TempDir dir: Path) {
        assumeTrue(dir.fileSystem.supportedFileAttributeViews().contains("posix"), "POSIX permissions only")
        // a new file gets what any new file of the user gets (umask), not owner-only
        val file = dir.resolve("model.erm2")
        NativeFormat.write(sample, file)
        val usual = Files.getPosixFilePermissions(Files.createFile(dir.resolve("plain.txt")))
        assertEquals(usual, Files.getPosixFilePermissions(file))
        // an existing file keeps its permissions, e.g. readable by the group in a shared folder
        val shared = PosixFilePermissions.fromString("rw-rw-r--")
        Files.setPosixFilePermissions(file, shared)
        NativeFormat.write(sample.copy(notes = emptyList()), file)
        assertEquals(shared, Files.getPosixFilePermissions(file))
        // a symbolic link stays a link; its target gets the new content
        val link = Files.createSymbolicLink(dir.resolve("link.erm2"), file)
        NativeFormat.write(sample, link)
        assertTrue(Files.isSymbolicLink(link))
        assertEquals(sample, NativeFormat.read(file))
        assertEquals(setOf("model.erm2", "plain.txt", "link.erm2"), Files.list(dir).use { s -> s.map { it.name }.toList() }.toSet())
    }

    /** Problems of a file against the published schema `docs/erm2.schema.json`. */
    private fun schemaErrors(text: String): List<String> =
        schema.validate(tools.jackson.databind.json.JsonMapper.builder().build().readTree(text)).map { it.toString() }

    private val schema by lazy {
        com.networknt.schema.SchemaRegistry.withDefaultDialect(com.networknt.schema.SpecificationVersion.DRAFT_2020_12)
            .getSchema(Files.readString(Path.of("../../docs/erm2.schema.json")))
    }

    @Test
    fun `the sample model matches the published schema, and broken files are caught by it`() {
        assertEquals(emptyList(), schemaErrors(NativeFormat.write(sample)))
        val wrong = NativeFormat.write(sample).replace("\"childCardinality\": \"ZERO_OR_ONE\"", "\"childCardinality\": \"MANY\"")
            .replace("\"name\": \"project\"", "\"nmae\": \"project\"")
        assertTrue(schemaErrors(wrong).size >= 1, wrong)
    }

    @Test
    fun `the example in docs format md is valid`() {
        val doc = Files.readString(Path.of("../../docs/format.md"))
        val examples = Regex("```json\\r?\\n(.*?)```", RegexOption.DOT_MATCHES_ALL).findAll(doc).map { it.groupValues[1] }
            .filter { "\"format\": \"ermaster2\"" in it && "…" !in it }.toList()
        assertEquals(1, examples.size)
        examples.forEach { text ->
            assertEquals(emptyList(), schemaErrors(text))
            assertEquals(emptyList(), DiagramValidator.check(NativeFormat.read(text)))
        }
    }

    @Test
    fun `the file name for another database carries the database`() {
        assertEquals("shop-mysql.erm2", NativeFormat.fileNameFor("shop.erm2", Database.MYSQL))
        assertEquals("shop-mysql.erm2", NativeFormat.fileNameFor("shop-postgresql.erm2", Database.MYSQL))
        assertEquals("shop-sqlite.erm2", NativeFormat.fileNameFor("shop.erm", Database.SQLITE))
        assertEquals("my-shop-mariadb.erm2", NativeFormat.fileNameFor("my-shop.erm2", Database.MARIADB))
    }

    @Test
    fun `the sample models in samples are valid`() {
        val files = Files.list(Path.of("../../samples")).use { s -> s.filter { it.toString().endsWith(".erm2") }.toList() }
        assertTrue(files.isNotEmpty())
        files.forEach { file ->
            val text = Files.readString(file)
            assertEquals(emptyList(), schemaErrors(text), file.toString())
            assertEquals(emptyList(), DiagramValidator.check(NativeFormat.read(text)), file.toString())
        }
    }

    @Test
    fun `tables and notes without position are placed below the others`() {
        val text = """
            {"format": "ermaster2", "version": 2, "database": "postgresql", "diagram": {
              "tables": [
                {"id": "a", "name": "a", "bounds": {"x": 100, "y": 50}, "columns": [{"id": "c", "name": "id", "type": "bigint"}]},
                {"id": "b", "name": "b"},
                {"id": "c", "name": "c"}
              ],
              "notes": [{"id": "n", "text": "hello"}]
            }}
        """.trimIndent()
        assertEquals(emptyList(), schemaErrors(text))
        val d = NativeFormat.read(text)
        val a = d.table("a")!!.bounds
        val b = d.table("b")!!.bounds
        val c = d.table("c")!!.bounds
        assertEquals(Bounds(100, 50), a)
        assertEquals(100, b.x)
        assertTrue(b.y > a.y + 40, "below a: $b")
        assertEquals(b.y, c.y)
        assertTrue(c.x > b.x + 200, "next to b: $c")
        assertTrue(d.notes.single().bounds.x > c.x)
    }

    @TestFactory
    fun `all test models survive saving and loading`(): List<DynamicTest> {
        val corpus = Path.of(System.getProperty("ermaster2.corpus"))
        assumeTrue(Files.isDirectory(corpus), "corpus/ not available")
        val files = TestCorpus.modelFiles()
        return files.map { file ->
            DynamicTest.dynamicTest(file.name) {
                val diagram = TestCorpus.load(file)
                val text = NativeFormat.write(diagram)
                assertEquals(diagram, NativeFormat.read(text))
                assertEquals(emptyList(), DiagramValidator.check(diagram), "imported model is consistent")
                assertEquals(emptyList(), schemaErrors(text), "file matches docs/erm2.schema.json")
            }
        }
    }

    @Test
    fun `the default schema is kept, a file without one has none`() {
        val d = sample.copy(defaultSchema = "sales")
        val text = NativeFormat.write(d)
        assertTrue("\"defaultSchema\": \"sales\"" in text, text)
        assertEquals(d, NativeFormat.read(text))
        assertTrue("defaultSchema" !in NativeFormat.write(sample))
        assertEquals(null, NativeFormat.read(NativeFormat.write(sample)).defaultSchema)
    }

    @Test
    fun `own SQL is kept in its order, only written when there is some`() {
        assertTrue("sqlBlocks" !in NativeFormat.write(sample))
        val d = sample.copy(sqlBlocks = listOf(SqlBlock("s2", "grants", SqlPosition.AT_END, "GRANT a TO b;\n"), SqlBlock("s1", "type", SqlPosition.BEFORE_TABLES, "CREATE TYPE x")))
        val text = NativeFormat.write(d)
        assertEquals(emptyList(), schemaErrors(text))
        assertEquals(d, NativeFormat.read(text))
    }

    @Test
    fun `the export options are kept, only those that differ from the default are written`() {
        assertTrue("exportOptions" !in NativeFormat.write(sample))
        val d = sample.copy(exportOptions = DdlOptions(dropTables = true, comments = false))
        val text = NativeFormat.write(d)
        assertEquals(emptyList(), schemaErrors(text))
        assertEquals(d, NativeFormat.read(text))
        assertTrue("\"dropTables\": true" in text && "\"comments\": false" in text && "foreignKeys" !in text, text)
        // every option on its own, so that none is mixed up with another
        val all = listOf(
            DdlOptions(dropTables = true), DdlOptions(extensions = false), DdlOptions(createSchemas = false), DdlOptions(foreignKeys = false),
            DdlOptions(indexes = false), DdlOptions(comments = false), DdlOptions(serialAsIdentity = true), DdlOptions(ownSql = false),
        )
        all.forEach { o ->
            val written = NativeFormat.write(sample.copy(exportOptions = o))
            assertEquals(emptyList(), schemaErrors(written))
            assertEquals(o, NativeFormat.read(written).exportOptions)
        }
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    fun `a file another program has open for a moment is saved all the same`() {
        val file = java.nio.file.Files.createTempDirectory("ermaster2").resolve("open.erm2")
        NativeFormat.write(Diagram(), file)
        // java.io opens files on Windows without letting others replace them, as virus scanners do
        val other = java.io.FileInputStream(file.toFile())
        val closing = kotlin.concurrent.thread {
            Thread.sleep(200)
            other.close()
        }
        val changed = Diagram(database = org.ermaster2.model.Database.SQLITE)
        NativeFormat.write(changed, file)
        closing.join()
        assertEquals(changed, NativeFormat.read(file))
        assertEquals(listOf(file), java.nio.file.Files.list(file.parent).use { it.toList() }, "no temporary file is left")
        file.toFile().parentFile.deleteRecursively()
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    fun `the new file may be open for a moment too, and a write-protected file is refused at once`() {
        val dir = java.nio.file.Files.createTempDirectory("ermaster2")
        val target = java.nio.file.Files.writeString(dir.resolve("a.erm2"), "old")
        val tmp = java.nio.file.Files.writeString(dir.resolve("a.tmp"), "new")
        val other = java.io.FileInputStream(tmp.toFile())
        val closing = kotlin.concurrent.thread {
            Thread.sleep(200)
            other.close()
        }
        replace(tmp, target)
        closing.join()
        assertEquals("new", java.nio.file.Files.readString(target))

        target.toFile().setWritable(false)
        val start = System.nanoTime()
        kotlin.test.assertFailsWith<java.nio.file.AccessDeniedException> { NativeFormat.write(Diagram(), target) }
        assertTrue((System.nanoTime() - start) / 1_000_000 < 600, "no waiting for a write-protected file")
        assertEquals(listOf(target), java.nio.file.Files.list(dir).use { it.toList() }, "no temporary file is left")
        target.toFile().setWritable(true)
        dir.toFile().deleteRecursively()
    }

    @Test
    fun `extensions are kept, a file without them has none`() {
        val d = sample.copy(extensions = listOf("pg_trgm", "postgis"))
        assertEquals(d, NativeFormat.read(NativeFormat.write(d)))
        assertTrue("extensions" !in NativeFormat.write(sample))
    }

    @Test
    fun `row-level security is kept, only written when there is some`() {
        assertTrue("rowSecurity" !in NativeFormat.write(sample) && "securityInvoker" !in NativeFormat.write(sample))
        val policies = listOf(Policy("p1", "p", PolicyCommand.UPDATE, listOf("app", "current_user"), true, "a > 0", "a > 1", "why"), Policy("p2", "q"))
        val table = Table("rls", "secured", Bounds(0, 0), columns = listOf(Column("rc", "a", "int")), rowSecurity = RowSecurity(enabled = true, forced = true, policies = policies))
        val view = Table("rlsv", "secured_view", Bounds(0, 0), view = ViewDefinition("SELECT a FROM secured", securityInvoker = true))
        val d = Diagram(listOf(table, view))
        val text = NativeFormat.write(d)
        assertEquals(emptyList(), schemaErrors(text))
        assertEquals(d, NativeFormat.read(text))
    }
}
