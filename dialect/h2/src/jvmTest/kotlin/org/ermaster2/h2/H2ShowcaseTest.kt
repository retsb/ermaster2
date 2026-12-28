package org.ermaster2.h2

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals

/** The H2 showcase of the corpus (#111); the database tests run it in H2 and, converted, in every other database. */
class H2ShowcaseTest {

    /** `corpus/showcase/h2.erm2` is what its DDL imports to, apart from what only the diagram has. */
    @Test
    fun `the showcase model matches its DDL`() {
        val dir = TestCorpus.dir.resolve("showcase")
        val imported = DdlImporter.import(dir.resolve("h2.sql").readText(), Database.H2)
        assertEquals(emptyList(), imported.warnings.filter { "eigenes SQL" !in it })
        val model = TestCorpus.load(dir.resolve("h2.erm2"))
        assertEquals(Database.H2, model.database)
        assertEquals("sales" to "sales", imported.diagram.defaultSchema to model.defaultSchema)
        for (o in listOf(DdlOptions(), DdlOptions(dropTables = true), DdlOptions(comments = false))) {
            assertEquals(H2DdlGenerator.generate(imported.diagram, o), H2DdlGenerator.generate(model, o), "$o")
        }
    }
}
