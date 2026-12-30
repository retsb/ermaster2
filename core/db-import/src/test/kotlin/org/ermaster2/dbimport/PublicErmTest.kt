package org.ermaster2.dbimport

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.erm.ErmImporter
import org.ermaster2.erm.TestCorpus
import org.ermaster2.erm.import
import org.ermaster2.model.Diagram
import org.ermaster2.model.Relationship
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText
import kotlin.test.assertEquals

/**
 * ERMaster models of other projects (`corpus/public/erm/`, #111): what the import reads from them, and for those with
 * the SQL ERMaster generated (`<name>.sql`), that both say the same: comments and foreign keys only where the SQL has
 * them (JeeSite was exported without foreign keys, one of its scripts without comments).
 */
class PublicErmTest {

    private val dir: Path = TestCorpus.dir.resolve("public/erm")

    @TestFactory
    fun `the import reads all tables, columns, relationships and indexes`(): List<DynamicTest> {
        val expected = mapOf(
            "jeesite-mysql-cms.erm" to "mysql: 7 tables, 106 columns, 5 relationships, 33 indexes",
            "jeesite-mysql-sys.erm" to "mysql: 11 tables, 118 columns, 13 relationships, 25 indexes",
            "jeesite-oracle-cms.erm" to "oracle: 7 tables, 106 columns, 5 relationships, 26 indexes",
            "jeesite-oracle-sys.erm" to "oracle: 11 tables, 130 columns, 9 relationships, 27 indexes",
            "maihamadb.erm" to "mysql: 16 tables, 111 columns, 18 relationships, 14 indexes",
            "metadata-ms.erm" to "sqlite: 14 tables, 31 columns, 17 relationships, 0 indexes",
            "schoolapp.erm" to "h2: 4 tables, 19 columns, 4 relationships, 0 indexes",
        )
        val files = Files.list(dir).use { s -> s.filter { it.extension == "erm" }.sorted().toList() }
        assertEquals(expected.keys, files.map { it.name }.toSet())
        return files.map { file ->
            DynamicTest.dynamicTest(file.name) {
                val (d, notes) = ErmImporter.import(file)
                // apart from what every model with column groups and logical names says
                val others = notes.filterNot { it.endsWith("Spaltengruppe in normale Spalten aufgelöst") || it.endsWith("in den Kommentar übernommen") }
                assertEquals(if (file.name == "jeesite-oracle-sys.erm") listOf("1 Sequenz(en) nicht übernommen", "1 Trigger nicht übernommen") else emptyList(), others)
                val read = "${d.database.id}: ${d.tables.size} tables, ${d.tables.sumOf { it.columns.size }} columns, ${d.relationships.size} relationships, ${d.tables.sumOf { it.indexes.size }} indexes"
                assertEquals(expected[file.name], read)
            }
        }
    }

    @TestFactory
    fun `the import gives what ERMaster exported`(): List<DynamicTest> {
        val files = Files.list(dir).use { s -> s.filter { it.extension == "sql" }.sorted().toList() }
        assertEquals(5, files.size)
        return files.map { sql ->
            DynamicTest.dynamicTest(sql.name) {
                val model = dir.resolve(sql.nameWithoutExtension + ".erm").also { check(it.exists()) }
                val imported = ErmImporter.import(model).diagram
                val reference = DdlImporter.import(sql.readText(), imported.database)
                assertEquals(emptyList(), reference.warnings)
                val comments = reference.diagram.tables.any { t -> t.comment.isNotBlank() || t.columns.any { it.comment.isNotBlank() } }
                // the model got this column after the export
                val newer = if (sql.name == "schoolapp.sql") setOf("students.total_credits integer notnull=false default=null unique=false") else emptySet()
                val foreignKeys = reference.diagram.relationships.isNotEmpty()
                assertEquals(lines(reference.diagram, comments, foreignKeys).joinToString("\n"), (lines(imported, comments, foreignKeys) - newer).joinToString("\n"))
            }
        }
    }

    /** The SQL was exported with the logical names as comments; the import puts a differing one at the end of the comment. */
    private fun comment(text: String) = (Regex("""\(logischer Name: (.*)\)$""").find(text)?.groupValues?.get(1) ?: text).trim()

    private fun foreignKey(d: Diagram, r: Relationship): String {
        val child = d.table(r.childTableId)!!
        val parent = d.table(r.parentTableId)!!
        return "${child.name}: foreign key ${r.name} ${r.columns.map { child.column(it.childColumnId)?.name }} to ${parent.name} ${r.columns.map { parent.column(it.parentColumnId)?.name }} ${r.onUpdate} ${r.onDelete}"
    }

    /** Names in lower case: Oracle does not tell the case of names without quotes, and the SQL import folds them. */
    private fun lines(d: Diagram, comments: Boolean, foreignKeys: Boolean): List<String> = (d.tables.flatMap { t ->
        fun name(id: String?) = id?.let { t.column(it)?.name }
        listOf("${t.name}: primary key ${t.primaryKey.map { it.name }}") +
            // number(10,0) is number(10)
            t.columns.map { "${t.name}.${it.name} ${DialectConfig.of(d.database).typeSystem.normalize(it.type).replace(Regex("""(number\(\d+),0\)"""), "$1)")} notNull=${it.notNull || it.primaryKey} default=${it.default} unique=${it.unique}" } +
            t.indexes.map { i -> "${t.name}: index ${i.name} unique=${i.unique} ${i.columns.map { (name(it.columnId) ?: it.expression) + (if (it.descending) " DESC" else "") }}" } +
            t.uniqueConstraints.map { u -> "${t.name}: unique ${u.columnIds.map(::name)}" } +
            (if (comments) (listOf(t.name to t.comment) + t.columns.map { "${t.name}.${it.name}" to it.comment }).map { (of, text) -> "$of: comment ${comment(text)}" } else emptyList())
    } + (if (foreignKeys) d.relationships.map { foreignKey(d, it) } else emptyList())).map { it.lowercase() }.sorted()
}
