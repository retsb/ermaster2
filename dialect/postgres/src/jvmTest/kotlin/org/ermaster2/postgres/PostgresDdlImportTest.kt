package org.ermaster2.postgres

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.io.path.readText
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
        val corpus = System.getProperty("ermaster2.corpus")?.let { Path.of(it) }?.takeIf { Files.isDirectory(it) } ?: return samples
        val files = TestCorpus.modelFiles()
        return samples + files.map { it.name to TestCorpus.loadFor(it, Database.POSTGRESQL) }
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
                val broken = "„zunifo_sivu_zunifo_bozes“: nicht verstanden, übersprungen: CONSTRAINT datol_sivu_id_order_mipusi UNIQUE (datol_sivu_id, order_mipusi) DEFERRABLE"
                if (name in setOf("datol3.erm", "datol4.erm")) {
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

    /** `corpus/showcase/postgresql.erm2` is what its DDL imports to, apart from what only the diagram has. */
    @Test
    fun `the showcase model matches its DDL`() {
        val dir = TestCorpus.dir.resolve("showcase")
        val imported = DdlImporter.import(dir.resolve("postgresql.sql").readText(), Database.POSTGRESQL)
        assertEquals(emptyList(), imported.warnings.filter { "eigenes SQL" !in it })
        val model = TestCorpus.load(dir.resolve("postgresql.erm2"))
        for (o in options) assertEquals(PostgresDdlGenerator.generate(imported.diagram, o), PostgresDdlGenerator.generate(model, o), "$o")
    }
}
