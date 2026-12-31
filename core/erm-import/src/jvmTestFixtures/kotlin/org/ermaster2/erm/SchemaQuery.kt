package org.ermaster2.erm

import org.ermaster2.dbimport.DbImportResult
import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import kotlin.io.path.readText
import kotlin.test.assertEquals

/**
 * The queries of the website (`site/queries/`, #244) that people run in their database to paste the result into the text field: each gives the
 * `CREATE` statements of the schema, one row per line. A dialect's test runs them wherever it reads a dump of the database.
 */
object SchemaQuery {

    fun text(database: Database): String = Path.of(System.getProperty("ermaster2.queries"), "${database.id}.sql").readText()

    /** What a user copies from the result of the query run by [c]: the heading and the rows. */
    fun run(c: Connection, database: Database): String = c.createStatement().use { st ->
        // as most tools do, without the semicolon at the end
        st.executeQuery(text(database).trim().removeSuffix(";")).use { rs ->
            (listOf(rs.metaData.getColumnLabel(1)) + buildList { while (rs.next()) add(rs.getString(1).orEmpty()) }).joinToString("\n")
        }
    }

    /** The import of the result, which the import recognizes as written for [database]; the text goes to [file] to look at. */
    fun import(c: Connection, database: Database, file: Path): DbImportResult {
        val sql = run(c, database)
        Files.createDirectories(file.parent)
        Files.writeString(file, sql)
        return DdlImporter.import(sql, database)
    }

    /** The query gives [expected], what the import from the database read, without a warning. */
    fun assertReads(c: Connection, storedModel: StoredModel, expected: Diagram, file: Path) {
        val back = import(c, expected.database, file)
        assertEquals(emptyList(), back.warnings, "$file")
        assertEquals(expected.database, DdlImporter.guessDatabase(file.readText()), "$file")
        storedModel.assertKeeps(expected, back.diagram)
    }
}
