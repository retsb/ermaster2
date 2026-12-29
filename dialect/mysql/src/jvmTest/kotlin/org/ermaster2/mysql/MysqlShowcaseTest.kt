package org.ermaster2.mysql

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals

/** The MySQL and MariaDB showcases of the corpus (#111); the database tests run them natively and, converted, in every other database. */
class MysqlShowcaseTest {

    /** `corpus/showcase/mysql.erm2` and `mariadb.erm2` are what their DDL imports to, apart from what only the diagram has. */
    @Test
    fun `the showcase models match their DDL`() {
        val dir = TestCorpus.dir.resolve("showcase")
        for (database in listOf(Database.MYSQL, Database.MARIADB)) {
            val imported = DdlImporter.import(dir.resolve("${database.id}.sql").readText(), database)
            assertEquals(emptyList(), imported.warnings.filter { "eigenes SQL" !in it }, database.id)
            val model = TestCorpus.load(dir.resolve("${database.id}.erm2"))
            assertEquals(database, model.database)
            for (o in listOf(DdlOptions(), DdlOptions(dropTables = true), DdlOptions(comments = false))) {
                assertEquals(MysqlDdlGenerator.generate(imported.diagram, o), MysqlDdlGenerator.generate(model, o), "${database.id} $o")
            }
        }
    }
}
