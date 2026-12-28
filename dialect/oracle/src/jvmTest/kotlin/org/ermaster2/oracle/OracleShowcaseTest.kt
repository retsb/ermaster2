package org.ermaster2.oracle

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Oracle showcase of the corpus (#111); the database tests run it in Oracle and, converted, in every other database. */
class OracleShowcaseTest {

    /** `corpus/showcase/oracle.erm2` is what its DDL imports to, apart from what only the diagram has. */
    @Test
    fun `the showcase model matches its DDL`() {
        val dir = TestCorpus.dir.resolve("showcase")
        val imported = DdlImporter.import(dir.resolve("oracle.sql").readText(), Database.ORACLE)
        assertEquals(emptyList(), imported.warnings.filter { "eigenes SQL" !in it })
        val model = TestCorpus.load(dir.resolve("oracle.erm2"))
        assertEquals(Database.ORACLE, model.database)
        for (o in listOf(DdlOptions(), DdlOptions(dropTables = true), DdlOptions(comments = false))) {
            assertEquals(OracleDdlGenerator.generate(imported.diagram, o), OracleDdlGenerator.generate(model, o), "$o")
        }
    }
}
