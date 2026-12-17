package org.ermaster2.sqlite

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.dialect.DdlOptions
import org.ermaster2.model.Database
import kotlin.test.Test
import kotlin.test.assertEquals

/** Import of DDL files: what the export writes is read back so that exporting it again gives the same script. */
class SqliteDdlImportTest {

    @Test
    fun `the exported sample model is read back and exported again unchanged`() {
        for (o in listOf(DdlOptions(), DdlOptions(dropTables = true), DdlOptions(comments = false))) {
            val ddl = SqliteDdlGenerator.generate(SqliteSamples.diagram, o)
            assertEquals(Database.SQLITE, DdlImporter.guessDatabase(ddl))
            val back = DdlImporter.import(ddl, Database.SQLITE)
            assertEquals(emptyList(), back.warnings, "$o")
            assertEquals(ddl, SqliteDdlGenerator.generate(back.diagram, o), "$o")
        }
        // comments: table and column from inside CREATE TABLE, index and view from the line before
        val back = DdlImporter.import(SqliteDdlGenerator.generate(SqliteSamples.diagram), Database.SQLITE).diagram
        val customer = back.tables.single { it.name == "customer" }
        assertEquals("Customers of the shop", customer.comment)
        assertEquals("login", customer.columns.single { it.name == "email" }.comment)
        assertEquals("for the status list", customer.indexes.single { it.name == "customer_status" }.comment)
        assertEquals("Who buys", back.tables.single { it.name == "active_customer" }.comment)
    }
}
