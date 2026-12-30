package org.ermaster2.postgres

import org.ermaster2.erm.ErmImporter
import org.ermaster2.erm.KnownDifferences
import org.ermaster2.erm.ReferenceSql
import org.ermaster2.erm.import
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText
import kotlin.test.fail

/**
 * Compares the content of the generated DDL with the DDL that ERMaster generated for the test files.
 * Both scripts are read with the same parser; formatting and order do not matter.
 */
class ReferenceDdlTest {

    private val corpus: Path = Path.of(System.getProperty("ermaster2.corpus"))

    /**
     * Expected differences, e.g. a reference SQL file older than its model, or a differing logical name that the import
     * deliberately keeps as a comment. They name parts of the test corpus, so they are kept in a local file.
     */
    private val knownDifferences by lazy { KnownDifferences.read(corpus.resolve("known-differences-ddl.tsv")) }

    @TestFactory
    fun `generated DDL matches ERMaster's`(): List<DynamicTest> {
        assumeTrue(Files.isDirectory(corpus), "corpus/ not available")
        val sqlFiles = Files.walk(corpus.resolve("erm")).use { s -> s.filter { it.extension == "sql" }.sorted().toList() }
        return sqlFiles.map { sql ->
            DynamicTest.dynamicTest(sql.name) {
                val diagram = ErmImporter.import(sql.resolveSibling(sql.nameWithoutExtension + ".erm")).diagram
                val generated = ReferenceSql.parse(PostgresDdlGenerator.generate(diagram))
                val differences = compare(ReferenceSql.parse(sql.readText()), generated) - knownDifferences[sql.name].orEmpty()
                if (differences.isNotEmpty()) fail("${differences.size} difference(s):\n" + differences.joinToString("\n"))
            }
        }
    }

    private fun compare(expected: ReferenceSql.Script, actual: ReferenceSql.Script): List<String> {
        val diffs = mutableListOf<String>()
        fun check(what: String, e: Any?, a: Any?) {
            if (e != a) diffs += "$what: expected <$e>, actual <$a>"
        }
        fun checkSet(what: String, e: List<Any>, a: List<Any>) {
            (e.map { it.toString() } - a.map { it.toString() }.toSet()).forEach { diffs += "$what missing: $it" }
            (a.map { it.toString() } - e.map { it.toString() }.toSet()).forEach { diffs += "$what extra: $it" }
        }

        check("Tables", expected.tables.keys.sorted(), actual.tables.keys.sorted())
        for ((name, e) in expected.tables) {
            val a = actual.tables[name] ?: continue
            check("$name: columns", e.columns, a.columns)
            check("$name: primary key", e.primaryKey, a.primaryKey)
            check("$name: Constraints", e.tableConstraints.sorted(), a.tableConstraints.sorted())
            check("$name: comment", tableComment(expected, name), tableComment(actual, name))
            for (c in e.columns) {
                check("$name.${c.name}: comment", columnComment(expected, name, c.name), columnComment(actual, name, c.name))
            }
        }
        checkSet("Foreign keys", expected.foreignKeys, actual.foreignKeys)
        checkSet("Index", expected.indexes, actual.indexes)
        return diffs
    }

    // ERMaster writes comments partly inline (--), partly as COMMENT ON; the content is compared.
    private fun tableComment(s: ReferenceSql.Script, table: String) =
        normalize(s.tableComments[table] ?: s.tables[table]?.comment)

    private fun columnComment(s: ReferenceSql.Script, table: String, column: String) =
        normalize(s.columnComments[table to column] ?: s.tables[table]?.columnComments?.get(column))

    private fun normalize(text: String?) = text?.replace(Regex("""\s+"""), " ")?.trim()?.ifEmpty { null }
}
