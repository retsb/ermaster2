package org.ermaster2.postgres

import org.ermaster2.model.Diagram

/**
 * Erzeugt PostgreSQL-DDL aus dem Modell.
 * Stand Projektgerüst: nur Tabellenrümpfe; Spalten, Schlüssel, Indizes und Kommentare folgen.
 */
object PostgresDdlGenerator {

    fun generate(diagram: Diagram): String = buildString {
        for (table in diagram.tables.sortedBy { it.name }) {
            append("CREATE TABLE ").append(quoteIdentifier(table.name)).append(" (\n);\n\n")
        }
    }

    /** Setzt Bezeichner nur in Anführungszeichen, wenn nötig. */
    fun quoteIdentifier(name: String): String =
        if (name.matches(Regex("[a-z_][a-z0-9_$]*"))) name else "\"" + name.replace("\"", "\"\"") + "\""
}
