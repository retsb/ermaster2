package org.ermaster2.sqlserver

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals

/** The SQL Server showcase of the corpus (#111); the database tests run it in SQL Server and, converted, in every other database. */
class SqlServerShowcaseTest {

    /** `corpus/showcase/sqlserver.erm2` is what its DDL imports to, apart from what only the diagram has. */
    @Test
    fun `the showcase model matches its DDL`() {
        val dir = TestCorpus.dir.resolve("showcase")
        val imported = DdlImporter.import(dir.resolve("sqlserver.sql").readText(), Database.SQLSERVER)
        assertEquals(emptyList(), imported.warnings.filter { "eigenes SQL" !in it })
        val model = TestCorpus.load(dir.resolve("sqlserver.erm2"))
        assertEquals(Database.SQLSERVER, model.database)
        for (o in listOf(DdlOptions(), DdlOptions(dropTables = true), DdlOptions(comments = false))) {
            assertEquals(SqlServerDdlGenerator.generate(imported.diagram, o), SqlServerDdlGenerator.generate(model, o), "$o")
        }
    }
}
