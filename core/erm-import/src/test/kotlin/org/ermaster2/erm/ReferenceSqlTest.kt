package org.ermaster2.erm

import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Diagram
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
 * Prüft den Import gegen die DDL, die ERMaster selbst zu den Testdateien erzeugt hat (die SQL-Dateien in testdata).
 * Verglichen werden Tabellen, Spalten (Name, Typ, Default, NOT NULL, UNIQUE), Primärschlüssel,
 * Tabellen-Constraints, Fremdschlüssel, Indizes und Kommentare.
 */
class ReferenceSqlTest {

    private val testdata: Path = Path.of(System.getProperty("ermaster2.testdata"))

    /** Abweichungen, die an veralteten Referenz-SQLs liegen (Modell nach dem letzten Export geändert). */
    private val knownDifferences = mapOf(
        // dim.erm enthält nur noch den neuen Index; dim.sql stammt von vorher
        "dim.sql" to setOf(
            "Index fehlt: SqlIndex(name=ix_test_1, table=test, unique=false, columns=[dim_container_id], method=null)",
            "Index zusätzlich: SqlIndex(name=test_dim_container_id_external_reference_idx, table=test, unique=true, " +
                "columns=[dim_container_id, external_reference], method=null)",
        ),
    )

    @TestFactory
    fun `Import entspricht der von ERMaster erzeugten DDL`(): List<DynamicTest> {
        assumeTrue(Files.isDirectory(testdata), "testdata/ nicht vorhanden")
        val sqlFiles = Files.walk(testdata).use { s -> s.filter { it.extension == "sql" }.sorted().toList() }
        return sqlFiles.map { sql ->
            DynamicTest.dynamicTest(sql.name) {
                val erm = sql.resolveSibling(sql.nameWithoutExtension + ".erm")
                val diagram = ErmImporter.import(erm).diagram
                val differences = compare(diagram, ReferenceSql.parse(sql.readText())) - knownDifferences[sql.name].orEmpty()
                if (differences.isNotEmpty()) fail("${differences.size} Abweichung(en):\n" + differences.joinToString("\n"))
            }
        }
    }

    private fun compare(diagram: Diagram, ref: ReferenceSql.Script): List<String> {
        val diffs = mutableListOf<String>()
        fun check(what: String, expected: Any?, actual: Any?) {
            if (expected != actual) diffs += "$what: erwartet <$expected>, ist <$actual>"
        }
        fun checkSet(what: String, expected: List<Any>, actual: List<Any>) {
            val missing = expected.map { it.toString() } - actual.map { it.toString() }.toSet()
            val extra = actual.map { it.toString() } - expected.map { it.toString() }.toSet()
            missing.forEach { diffs += "$what fehlt: $it" }
            extra.forEach { diffs += "$what zusätzlich: $it" }
        }

        val tables = diagram.tables.associateBy { it.name }
        check("Tabellen", ref.tables.keys.sorted(), tables.keys.sorted())

        for ((name, refTable) in ref.tables) {
            val table = tables[name] ?: continue
            check("$name: Spalten", refTable.columns.map { it.name }, table.columns.map { it.name })
            for (refCol in refTable.columns) {
                val col = table.columns.firstOrNull { it.name == refCol.name } ?: continue
                val where = "$name.${col.name}"
                check("$where Typ", refCol.type, col.type)
                check("$where Default", refCol.default, col.default?.toSql())
                check("$where NOT NULL", refCol.notNull, col.notNull)
                check("$where UNIQUE", refCol.unique, col.unique)
                val refComment = refTable.columnComments[col.name] ?: ref.columnComments[name to col.name]
                if (refComment != null) check("$where Kommentar", normalize(refComment), normalize(col.comment))
            }
            check("$name: Primärschlüssel", refTable.primaryKey, table.primaryKey.map { it.name })

            val uniques = table.uniqueConstraints.map { u ->
                val cols = u.columnIds.map { id -> table.column(id)!!.name }.joinToString(", ")
                (if (u.name != null) "CONSTRAINT ${u.name} " else "") + "UNIQUE ($cols)"
            }
            check("$name: Tabellen-Constraints", refTable.tableConstraints.sorted(), (uniques + table.rawConstraints).sorted())

            val refComment = refTable.comment ?: ref.tableComments[name]
            if (refComment != null) check("$name: Kommentar", normalize(refComment), normalize(table.comment))
        }

        val tablesById = diagram.tables.associateBy { it.id }
        val fks = diagram.relationships.map { r ->
            val child = tablesById.getValue(r.childTableId)
            val parent = tablesById.getValue(r.parentTableId)
            ReferenceSql.SqlForeignKey(
                child.name, r.columns.map { child.column(it.childColumnId)!!.name },
                parent.name, r.columns.map { parent.column(it.parentColumnId)!!.name },
                r.onUpdate?.sql, r.onDelete?.sql,
            )
        }
        checkSet("Fremdschlüssel", ref.foreignKeys, fks)

        val indexes = diagram.tables.flatMap { t ->
            t.indexes.map { i ->
                ReferenceSql.SqlIndex(i.name, t.name, i.unique, i.columns.map { c ->
                    t.column(c.columnId!!)!!.name + if (c.descending) " DESC" else ""
                }, i.method?.takeIf { it != "btree" })
            }
        }
        checkSet("Index", ref.indexes, indexes)
        return diffs
    }

    private fun ColumnDefault.toSql() = when (this) {
        is ColumnDefault.Literal -> "'" + value.replace("'", "''") + "'"
        is ColumnDefault.Expression -> sql
    }

    private fun normalize(s: String) = s.replace(Regex("""\s+"""), " ").trim()
}
