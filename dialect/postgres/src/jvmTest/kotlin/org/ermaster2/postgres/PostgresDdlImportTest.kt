package org.ermaster2.postgres

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.dialect.DdlOptions
import org.ermaster2.erm.ErmImporter
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Import of DDL files: what the export writes is read back so that exporting it again gives the same script. */
class PostgresDdlImportTest {

    private val options = listOf(
        DdlOptions(),
        DdlOptions(dropTables = true, createSchemas = true),
        DdlOptions(serialAsIdentity = true),
    )

    private fun models(): List<Pair<String, Diagram>> {
        val samples = listOf(
            "index and constraint features" to Diagram(tables = listOf(featureTable)),
            "foreign keys to unique keys" to uniqueTargetDiagram,
            "views" to viewDiagram,
            "derived view columns" to derivedColumnsDiagram,
            "pgvector" to pgvectorDiagram,
        )
        val testdata = System.getProperty("ermaster2.testdata")?.let { Path.of(it) }?.takeIf { Files.isDirectory(it) } ?: return samples
        val files = Files.walk(testdata).use { s -> s.filter { it.extension == "erm" }.sorted().toList() }
        return samples + files.map { it.name to ErmImporter.import(it).diagram }
    }

    @TestFactory
    fun `exported DDL is read back and exported again unchanged`(): List<DynamicTest> = models().map { (name, model) ->
        // views without a query are not exported
        val diagram = model.copy(tables = model.tables.filter { !it.isView || it.view!!.sql.isNotBlank() })
        DynamicTest.dynamicTest(name) {
            for (o in options) {
                val ddl = PostgresDdlGenerator.generate(diagram, o)
                assertTrue(DdlImporter.guessDatabase(ddl) in setOf(Database.POSTGRESQL, null))
                val back = DdlImporter.import(ddl, Database.POSTGRESQL)
                // the unique constraint names a column the table does not have (PostgreSQL refuses it, see PostgresDatabaseTest)
                val broken = "„custom_type_custom_field“: nicht verstanden, übersprungen: CONSTRAINT issue_type_id_order_number UNIQUE (issue_type_id, order_number) DEFERRABLE"
                if (name in setOf("issue3.erm", "issue4.erm")) {
                    assertEquals(1, back.warnings.size, back.warnings.toString())
                    assertTrue(back.warnings.single().endsWith(broken), back.warnings.single())
                    continue
                }
                assertEquals(emptyList(), back.warnings, "$o")
                val again = PostgresDdlGenerator.generate(back.diagram, o)
                if (again != ddl) {
                    // both versions for a diff
                    val dir = Files.createDirectories(Path.of("build/test-output/ddl-import"))
                    Files.writeString(dir.resolve("$name.expected.sql"), ddl)
                    Files.writeString(dir.resolve("$name.actual.sql"), again)
                }
                assertEquals(ddl, again, "$o")
            }
        }
    }
}
