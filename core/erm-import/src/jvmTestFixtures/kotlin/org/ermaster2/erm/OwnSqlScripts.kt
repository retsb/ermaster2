package org.ermaster2.erm

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import java.nio.file.Path
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Scripts with functions, types, triggers, sequences and grants (#177): the showcase and those of other projects. Imported and exported again
 * they have to run in an empty database, by the command line client of the database, since only that reads the script as a user has it read.
 */
object OwnSqlScripts {

    /** The scripts for [database] that hold own SQL, as models with everything in them, also the views. */
    fun models(database: Database): List<Pair<String, Diagram>> =
        (listOf(TestCorpus.dir.resolve("showcase/${database.id}.sql")) + TestCorpus.scripts(database))
            .map { it.name to load(it, database) }.filter { it.second.sqlBlocks.isNotEmpty() }

    fun load(file: Path, database: Database): Diagram = DdlImporter.import(file.readText(), database).diagram

    /** The import of the [export] gives the same blocks. */
    fun assertKeeps(d: Diagram, export: String) {
        fun blocks(d: Diagram) = d.sqlBlocks.map { "${it.position} ${it.name}\n${it.sql}" }
        val back = blocks(DdlImporter.import(export, d.database).diagram)
        assertTrue(d.sqlBlocks.isNotEmpty())
        assertEquals(blocks(d).joinToString("\n\n"), back.joinToString("\n\n"))
    }
}
