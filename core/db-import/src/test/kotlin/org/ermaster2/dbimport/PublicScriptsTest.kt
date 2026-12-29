package org.ermaster2.dbimport

import org.ermaster2.dialect.ModelCheck
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Language
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Texts
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The SQL file import reads the DDL scripts of other projects (`corpus/public/<database>/`, #111) with exactly the
 * numbers and notes of `corpus/public/expected.txt`. The database tests of the dialects run the exports.
 */
class PublicScriptsTest {

    /** Real scripts of every database: whatever the check of own SQL says about them is wrong. */
    @Test
    fun `the check of own SQL finds no typing errors in scripts that work`() {
        val wrong = Database.entries.flatMap { database ->
            val files = TestCorpus.scripts(database) + listOf(TestCorpus.dir.resolve("showcase/${database.id}.sql"))
            files.flatMap { file ->
                val block = SqlBlock("own", file.name, SqlPosition.AT_END, file.readText())
                Texts.inLanguage(Language.ENGLISH) { ModelCheck.check(Diagram(database = database, sqlBlocks = listOf(block))) }.map { "${database.id}: ${it.message}" }.filterNot { "has no table" in it }
            }
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    private fun ownSql(d: Diagram): String? =
        SqlPosition.entries.map { p -> p to d.sqlBlocks.count { it.position == p } }.filter { it.second > 0 }
            .joinToString { (position, n) -> "$n $position" }.ifEmpty { null }?.let { "  own SQL: $it" }

    /** Nothing in the blocks is missing in the model or comes too late, and each reads as whole statements. */
    @Test
    fun `the check finds nothing in the own SQL of these scripts`() {
        val found = Database.entries.flatMap { database ->
            TestCorpus.scripts(database).flatMap { file ->
                val d = Texts.inLanguage(Language.ENGLISH) { DdlImporter.import(file.readText(), database) }.diagram
                val out = Path.of("build/test-output/own-sql/${database.id}-${file.name}")
                Files.createDirectories(out.parent)
                out.writeText(d.sqlBlocks.joinToString("\n") { "=== ${it.position} ${it.name}\n${it.sql}\n" })
                val ids = d.sqlBlocks.map { it.id }.toSet()
                Texts.inLanguage(Language.ENGLISH) { ModelCheck.check(d) }.filter { it.elementId in ids }.map { "${database.id}/${file.name}: ${it.message}" }
            }
        }
        assertEquals("", found.joinToString("\n"))
    }

    @Test
    fun `scripts of other projects give the expected tables and notes`() {
        val actual = Database.entries.sortedBy { it.id }.flatMap { database ->
            TestCorpus.scripts(database).map { file ->
                val sql = file.readText()
                val result = Texts.inLanguage(Language.ENGLISH) { DdlImporter.import(sql, database) }
                val tables = result.diagram.tables.filter { !it.isView }
                val numbers = listOf(
                    "tables" to tables.size,
                    "views" to result.diagram.tables.size - tables.size,
                    "columns" to tables.sumOf { it.columns.size },
                    "primary keys" to tables.count { it.primaryKey.isNotEmpty() },
                    "foreign keys" to result.diagram.relationships.size,
                    "unique" to tables.sumOf { t -> t.uniqueConstraints.size + t.columns.count { it.unique } },
                    "checks" to tables.sumOf { it.checkConstraints.size },
                    "indexes" to tables.sumOf { it.indexes.size },
                )
                (
                    listOf("${database.id}/${file.name}: " + numbers.joinToString { (what, n) -> "$n $what" }) +
                        "  taken for ${DdlImporter.guessDatabase(sql)?.id}" + listOfNotNull(result.diagram.defaultSchema?.let { "  default schema $it" }) + result.warnings.map { "  $it" } + listOfNotNull(ownSql(result.diagram))
                    ).joinToString("\n")
            }
        }.joinToString("\n\n", postfix = "\n")
        val out = Path.of("build/test-output/public-scripts.txt")
        Files.createDirectories(out.parent)
        out.writeText(actual)
        assertTrue(actual.length > 1, "no scripts in corpus/public")
        val expected = TestCorpus.dir.resolve("public/expected.txt")
        assertEquals(if (Files.exists(expected)) expected.readText() else "", actual, "compare with $out")
    }
}
