package org.ermaster2.model

/**
 * Fachmodell eines ER-Diagramms. Unveränderlich: Änderungen erzeugen eine neue Instanz,
 * Undo/Redo arbeitet mit Zuständen.
 *
 * Bezüge zwischen Elementen laufen über stabile IDs (z. B. Index → Spalte, Beziehung → Tabelle),
 * nie über Namen, damit Umbenennen nichts zerbricht.
 */
data class Diagram(
    val tables: List<Table> = emptyList(),
    val relationships: List<Relationship> = emptyList(),
    val notes: List<Note> = emptyList(),
    val categories: List<Category> = emptyList(),
) {
    fun table(id: String): Table? = tables.firstOrNull { it.id == id }
}

data class Table(
    val id: String,
    val name: String,
    val bounds: Bounds,
    val schema: String? = null,
    val comment: String = "",
    val columns: List<Column> = emptyList(),
    /** Name des Primärschlüssel-Constraints; `null` = von der Datenbank vergeben. */
    val primaryKeyName: String? = null,
    val indexes: List<Index> = emptyList(),
    val uniqueConstraints: List<UniqueConstraint> = emptyList(),
    /** Freitext-Constraints (SQL), die das Modell (noch) nicht strukturiert abbildet. */
    val rawConstraints: List<String> = emptyList(),
    /** Freitext-Optionen hinter der schließenden Klammer von CREATE TABLE. */
    val rawOptions: String = "",
    val color: Rgb? = null,
) {
    val primaryKey: List<Column> get() = columns.filter { it.primaryKey }
    fun column(id: String): Column? = columns.firstOrNull { it.id == id }
}

data class Column(
    val id: String,
    val name: String,
    /** PostgreSQL-Typ, wie er in der DDL steht, z. B. `varchar(128)`, `bigint[]`, `jsonb`. */
    val type: String,
    val notNull: Boolean = false,
    val primaryKey: Boolean = false,
    /** Einspaltiger Unique-Constraint direkt an der Spalte. */
    val unique: Boolean = false,
    val uniqueName: String? = null,
    val default: ColumnDefault? = null,
    /** Freitext-Constraint an der Spalte, z. B. `CHECK (x > 0)`. */
    val rawConstraint: String = "",
    val collation: String? = null,
    val comment: String = "",
)

/** Default einer Spalte: entweder ein Wert (wird als SQL-Literal geschrieben) oder ein SQL-Ausdruck. */
sealed interface ColumnDefault {
    /** Wert, z. B. `medium` → `'medium'`. */
    data class Literal(val value: String) : ColumnDefault

    /** SQL-Ausdruck, unverändert übernommen, z. B. `CURRENT_TIMESTAMP`, `0`, `'{}'::jsonb`. */
    data class Expression(val sql: String) : ColumnDefault
}

data class Index(
    val id: String,
    val name: String,
    val unique: Boolean = false,
    /** Zugriffsmethode (btree, hash, gin, gist, brin, spgist); `null` = Standard der Datenbank (btree). */
    val method: String? = null,
    val columns: List<IndexColumn> = emptyList(),
    val comment: String = "",
)

data class IndexColumn(
    val columnId: String,
    val descending: Boolean = false,
)

/** Mehrspaltiger Unique-Constraint. */
data class UniqueConstraint(
    val id: String,
    val name: String? = null,
    val columnIds: List<String>,
)

/**
 * Fremdschlüsselbeziehung: die Kindtabelle referenziert die Elterntabelle.
 * Die FK-Spalten selbst sind normale Spalten der Kindtabelle.
 */
data class Relationship(
    val id: String,
    /** Name des FK-Constraints; `null` = von der Datenbank vergeben. */
    val name: String? = null,
    val parentTableId: String,
    val childTableId: String,
    val columns: List<ColumnPair>,
    val onUpdate: ReferentialAction? = null,
    val onDelete: ReferentialAction? = null,
    val parentCardinality: Cardinality = Cardinality.ONE,
    val childCardinality: Cardinality = Cardinality.ZERO_OR_MANY,
    val bendpoints: List<Point> = emptyList(),
    /** Fester Andockpunkt an der Elterntabelle; `null` = automatisch (Richtung Mitte). */
    val parentAnchor: Anchor? = null,
    /** Fester Andockpunkt an der Kindtabelle; `null` = automatisch (Richtung Mitte). */
    val childAnchor: Anchor? = null,
)

/** Andockpunkt relativ zur Kastengröße in Prozent (0 = links/oben, 100 = rechts/unten). */
data class Anchor(val xPercent: Int, val yPercent: Int)

data class ColumnPair(val childColumnId: String, val parentColumnId: String)

enum class ReferentialAction(val sql: String) {
    NO_ACTION("NO ACTION"),
    RESTRICT("RESTRICT"),
    CASCADE("CASCADE"),
    SET_NULL("SET NULL"),
    SET_DEFAULT("SET DEFAULT");

    companion object {
        fun parse(sql: String): ReferentialAction? = entries.firstOrNull { it.sql.equals(sql.trim(), ignoreCase = true) }
    }
}

enum class Cardinality(val notation: String) {
    ONE("1"),
    ZERO_OR_ONE("0..1"),
    ZERO_OR_MANY("0..n"),
    ONE_OR_MANY("1..n");

    companion object {
        fun parse(notation: String): Cardinality? = entries.firstOrNull { it.notation == notation.trim() }
    }
}

data class Note(
    val id: String,
    val text: String,
    val bounds: Bounds,
    val color: Rgb? = null,
)

/** Teilansicht des Diagramms (Tab unter der Zeichenfläche). */
data class Category(
    val id: String,
    val name: String,
    /** IDs der enthaltenen Tabellen und Notizen. */
    val nodeIds: List<String>,
    /** Fläche im Diagramm; `null` = aus den enthaltenen Elementen berechnet. */
    val bounds: Bounds? = null,
    val color: Rgb? = null,
)

/** Position und Größe auf der Zeichenfläche. Breite/Höhe `null` = automatisch aus dem Inhalt. */
data class Bounds(
    val x: Int,
    val y: Int,
    val width: Int? = null,
    val height: Int? = null,
)

data class Point(val x: Int, val y: Int)

data class Rgb(val r: Int, val g: Int, val b: Int)
