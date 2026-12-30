package org.ermaster2.erm

import org.ermaster2.model.Diagram
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A primary key whose order differs from that of the table's columns, for every database: the import moves the key's
 * columns, so that the export writes the key as it is in the database (#130).
 */
object KeyOrder {
    val statements = listOf(
        "CREATE TABLE key_order (a int NOT NULL, x int, b int NOT NULL, y int, PRIMARY KEY (b, a))",
        "CREATE TABLE key_child (id int NOT NULL PRIMARY KEY, p int, q int, FOREIGN KEY (p, q) REFERENCES key_order (b, a))",
    )

    /** [diagram] and [warnings] are what the import read, [ddl] is the export of [diagram]. */
    fun check(diagram: Diagram, warnings: List<String>, ddl: String) {
        val parent = diagram.tables.single { it.name == "key_order" }
        assertEquals(listOf("b", "x", "a", "y"), parent.columns.map { it.name })
        assertEquals(
            listOf("Tabelle „key_order“: Die Spalten des Primärschlüssels stehen in der Reihenfolge des Schlüssels (b, a), die von der Spaltenreihenfolge der Datenbank abweicht."),
            warnings,
        )
        val child = diagram.tables.single { it.name == "key_child" }
        assertEquals(
            setOf("p" to "b", "q" to "a"),
            diagram.relationships.single().columns.map { child.column(it.childColumnId)!!.name to parent.column(it.parentColumnId)!!.name }.toSet(),
        )
        assertTrue("PRIMARY KEY (b, a)" in ddl, ddl)
    }
}
