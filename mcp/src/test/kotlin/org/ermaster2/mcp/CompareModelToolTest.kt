package org.ermaster2.mcp

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.ermaster2.aiops.ModelOps
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.DiagramValidator
import org.ermaster2.format.NativeFormat
import org.ermaster2.format.read
import org.ermaster2.format.write
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Language
import org.ermaster2.model.Table
import org.ermaster2.model.Texts
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The tool `compare_model` with the models of the showcase, which hold about every feature of each database. */
class CompareModelToolTest {

    @TempDir
    lateinit var dir: Path

    private val showcase: List<Path> = Files.list(Path.of(System.getProperty("ermaster2.corpus"), "showcase")).use { files -> files.filter { it.extension == "erm2" }.sorted().toList() }

    private fun compare(model: Path, old: String): String = runBlocking {
        McpTools.tools.single { it.name == "compare_model" }.run(FileHost(model), McpTools.Args(JsonObject(mapOf("path" to JsonPrimitive(old)))))
    }

    private fun write(name: String, d: Diagram) = dir.resolve(name).also { NativeFormat.write(d, it) }

    @Test
    fun `a model does not differ from itself, and everything differs from an empty one`() {
        assertTrue(showcase.size >= 7)
        showcase.forEach { file ->
            val model = NativeFormat.read(file)
            write("model.erm2", model)
            assertEquals(ModelOps.NO_DIFFERENCES, compare(dir.resolve("model.erm2"), "model.erm2"), file.name)
            write("empty.erm2", Diagram(database = model.database))
            val added = compare(dir.resolve("model.erm2"), "empty.erm2").lines().drop(1)
            val removed = compare(dir.resolve("empty.erm2"), "model.erm2").lines().drop(1)
            assertEquals(added.filter { !it.startsWith("~ model") }.map { it.drop(1) }, removed.filter { !it.startsWith("~ model") }.map { it.drop(1) }, file.name)
            assertEquals(model.tables.size, added.count { it.startsWith("+ table ") || it.startsWith("+ view ") }, file.name)
        }
    }

    @Test
    fun `what was repaired in the older file is said`() {
        val file = showcase.first { it.name.startsWith("postgresql") }
        val model = NativeFormat.read(file)
        write("model.erm2", model)
        // a relationship to a table that is gone
        val lost = model.relationships.first().parentTableId
        write("old.erm2", model.copy(tables = model.tables.filter { it.id != lost }))
        val answer = compare(dir.resolve("model.erm2"), "old.erm2")
        assertTrue(answer.startsWith("Repaired on loading "), answer)
        // the tests run with the German UI, the answers are English
        val problems = DiagramValidator.repair(NativeFormat.read(dir.resolve("old.erm2"))).problems
        assertContains(answer, Texts.inLanguage(Language.ENGLISH) { problems.joinToString("; ") { it.message } })
        Files.writeString(dir.resolve("broken.erm2"), "{")
        assertContains(assertFailsWith<ModelFileException> { compare(dir.resolve("model.erm2"), "broken.erm2") }.message!!, " cannot be read: ")
        assertContains(answer, "+ table ")
    }

    @Test
    fun `a type or a column that has the name of the element is said`() {
        val id = Column("c1", "id", "bigint")
        val date = Column("c2", "date", "date")
        val table = Table("t1", "log", Bounds(0, 0), columns = listOf(id))
        write("old.erm2", Diagram(listOf(table)))
        write("model.erm2", Diagram(listOf(table.copy(columns = listOf(id, date), indexes = listOf(Index("i1", "date", columns = listOf(IndexColumn("c2"))))))))
        val answer = compare(dir.resolve("model.erm2"), "old.erm2")
        assertContains(answer, "+ column date: type date")
        assertContains(answer, "+ index date: columns date")
    }

    @Test
    fun `a deleted table takes its relationships along`() {
        val file = showcase.first { it.name.startsWith("postgresql") }
        val model = NativeFormat.read(file)
        val parent = model.table(model.relationships.first().parentTableId)!!
        write("old.erm2", model)
        write("model.erm2", DiagramEdits.delete(model, setOf(parent.id)))
        val answer = compare(dir.resolve("model.erm2"), "old.erm2")
        assertContains(answer, "- table ${parent.name}")
        assertContains(answer, "~ relationship loan_copy_fk: columns branch_id=branch_id, copy_number=copy_number → copy_number=copy_number\n")
        assertContains(answer, "- relationship member_home_branch_fk: columns home_branch_id=id; ")
    }
}
