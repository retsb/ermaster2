package org.ermaster2.postgres

import org.ermaster2.erm.ErmImporter
import org.ermaster2.erm.ReferenceSql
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
 * Vergleicht die erzeugte DDL inhaltlich mit der DDL, die ERMaster zu den Testdateien erzeugt hat.
 * Beide Skripte werden mit demselben Parser gelesen; Formatierung und Reihenfolge spielen keine Rolle.
 */
class ReferenceDdlTest {

    private val testdata: Path = Path.of(System.getProperty("ermaster2.testdata"))

    /**
     * dim.sql ist älter als dim.erm (Index danach ersetzt), siehe ReferenceSqlTest im Importer.
     * In dtoa.erm hat eine Spalte einen abweichenden logischen Namen; den übernimmt der Import bewusst als Kommentar.
     */
    private val knownDifferences = mapOf(
        "dtoa.sql" to setOf(
            "rating_point.only_for_test_environment_type_ids: Kommentar: erwartet <null>, ist <only_for_these_test_environment_ids>",
        ),
        "dim.sql" to setOf(
            "Index fehlt: SqlIndex(name=ix_test_1, table=test, unique=false, columns=[dim_container_id], method=null)",
            "Index zusätzlich: SqlIndex(name=test_dim_container_id_external_reference_idx, table=test, unique=true, " +
                "columns=[dim_container_id, external_reference], method=null)",
        ),
    )

    @TestFactory
    fun `erzeugte DDL entspricht der von ERMaster`(): List<DynamicTest> {
        assumeTrue(Files.isDirectory(testdata), "testdata/ nicht vorhanden")
        val sqlFiles = Files.walk(testdata).use { s -> s.filter { it.extension == "sql" }.sorted().toList() }
        return sqlFiles.map { sql ->
            DynamicTest.dynamicTest(sql.name) {
                val diagram = ErmImporter.import(sql.resolveSibling(sql.nameWithoutExtension + ".erm")).diagram
                val generated = ReferenceSql.parse(PostgresDdlGenerator.generate(diagram))
                val differences = compare(ReferenceSql.parse(sql.readText()), generated) - knownDifferences[sql.name].orEmpty()
                if (differences.isNotEmpty()) fail("${differences.size} Abweichung(en):\n" + differences.joinToString("\n"))
            }
        }
    }

    private fun compare(expected: ReferenceSql.Script, actual: ReferenceSql.Script): List<String> {
        val diffs = mutableListOf<String>()
        fun check(what: String, e: Any?, a: Any?) {
            if (e != a) diffs += "$what: erwartet <$e>, ist <$a>"
        }
        fun checkSet(what: String, e: List<Any>, a: List<Any>) {
            (e.map { it.toString() } - a.map { it.toString() }.toSet()).forEach { diffs += "$what fehlt: $it" }
            (a.map { it.toString() } - e.map { it.toString() }.toSet()).forEach { diffs += "$what zusätzlich: $it" }
        }

        check("Tabellen", expected.tables.keys.sorted(), actual.tables.keys.sorted())
        for ((name, e) in expected.tables) {
            val a = actual.tables[name] ?: continue
            check("$name: Spalten", e.columns, a.columns)
            check("$name: Primärschlüssel", e.primaryKey, a.primaryKey)
            check("$name: Constraints", e.tableConstraints.sorted(), a.tableConstraints.sorted())
            check("$name: Kommentar", tableComment(expected, name), tableComment(actual, name))
            for (c in e.columns) {
                check("$name.${c.name}: Kommentar", columnComment(expected, name, c.name), columnComment(actual, name, c.name))
            }
        }
        checkSet("Fremdschlüssel", expected.foreignKeys, actual.foreignKeys)
        checkSet("Index", expected.indexes, actual.indexes)
        return diffs
    }

    // ERMaster schreibt Kommentare teils inline (--), teils als COMMENT ON; verglichen wird der Inhalt.
    private fun tableComment(s: ReferenceSql.Script, table: String) =
        normalize(s.tableComments[table] ?: s.tables[table]?.comment)

    private fun columnComment(s: ReferenceSql.Script, table: String, column: String) =
        normalize(s.columnComments[table to column] ?: s.tables[table]?.columnComments?.get(column))

    private fun normalize(text: String?) = text?.replace(Regex("""\s+"""), " ")?.trim()?.ifEmpty { null }
}
