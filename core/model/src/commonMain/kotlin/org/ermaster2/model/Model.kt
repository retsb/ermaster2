package org.ermaster2.model

/**
 * Domain model of an ER diagram. Immutable: changes create a new instance,
 * undo/redo works with states.
 *
 * References between elements use stable IDs (e.g. index → column, relationship → table),
 * never names, so that renaming breaks nothing.
 */
data class Diagram(
    val tables: List<Table> = emptyList(),
    val relationships: List<Relationship> = emptyList(),
    val notes: List<Note> = emptyList(),
    val categories: List<Category> = emptyList(),
    val noteConnections: List<NoteConnection> = emptyList(),
    /** Database the model is built for; fixed when the model is created. */
    val database: Database = Database.POSTGRESQL,
    /**
     * Schema of the tables and views without one of their own; `null` = the current schema of the connection a script
     * runs in, which the model does not know.
     */
    val defaultSchema: String? = null,
    /** Options of the SQL export; the defaults if the model was never exported with others. */
    val exportOptions: DdlOptions = DdlOptions(),
    /**
     * Names of the extensions the model needs (PostgreSQL `CREATE EXTENSION`), besides those the export finds itself by the
     * types and indexes that use them (`DialectConfig.extensionsUsed`).
     */
    val extensions: List<String> = emptyList(),
    /** SQL of the user's own that the export writes along (functions, types, grants …); within a [SqlPosition] in this order. */
    val sqlBlocks: List<SqlBlock> = emptyList(),
) {
    // looked up for every relationship in many places: a search through the list each time is slow in large models
    private val tablesById: Map<String, Table> by lazy(LazyThreadSafetyMode.PUBLICATION) { tables.asReversed().associateBy { it.id } }

    /** Table with this ID (the first one if there are several). */
    fun table(id: String): Table? = tablesById[id]

    /** Schema [t] is in: its own or [defaultSchema]; `null` = the current schema of the connection. */
    fun schemaOf(t: Table): String? = t.schema?.ifBlank { null } ?: defaultSchema?.ifBlank { null }

    /** Every table with the schema it is in ([schemaOf]), for code that writes or compares qualified names. */
    fun withSchemasResolved(): Diagram =
        if (defaultSchema.isNullOrBlank()) this else copy(tables = tables.map { if (it.schema.isNullOrBlank()) it.copy(schema = defaultSchema) else it })

    /**
     * An imported diagram whose tables all name their schema: [current] (the connection's current schema) becomes
     * [defaultSchema] if there are tables in it, otherwise the schema most tables are in; those tables lose their own.
     * Unchanged if a table has no schema: the default would move it.
     */
    fun withDefaultSchemaOfTables(current: String?): Diagram {
        if (tables.isEmpty() || tables.any { it.schema.isNullOrBlank() }) return this
        val counts = tables.groupingBy { it.schema!! }.eachCount()
        val default = current?.takeIf { it in counts } ?: counts.maxBy { it.value }.key
        return copy(defaultSchema = default, tables = tables.map { if (it.schema == default) it.copy(schema = null) else it })
    }

    /** `schema.name` if [t] has a schema of its own that differs from [defaultSchema], otherwise the name. */
    fun displayName(t: Table): String = t.schema?.takeIf { it.isNotBlank() && it != defaultSchema }?.let { "$it.${t.name}" } ?: t.name

    /** The schemas of the tables and [defaultSchema], sorted. */
    val schemasInUse: List<String> get() = (tables.map { it.schema } + defaultSchema).filterNotNull().filter { it.isNotBlank() }.distinct().sorted()
}

/** SQL the model does not represent in structured form, e.g. a function, a type or grants; [sql] is written as it is. */
data class SqlBlock(
    val id: String,
    val name: String,
    val position: SqlPosition = SqlPosition.BEFORE_TABLES,
    val sql: String = "",
)

/** Where the export writes a [SqlBlock]. */
enum class SqlPosition {
    /** After the drop section, extensions and schemas: what tables need (types, sequences, functions in defaults and checks). */
    BEFORE_TABLES,

    /** After tables, indexes and foreign keys: functions that need tables and may be used by views. */
    BEFORE_VIEWS,

    /** Behind everything else: triggers, grants. */
    AT_END,
}

/** Databases a model can be built for; [id] is the name in `.erm2` and of the dialect configuration file. */
enum class Database(val id: String) {
    POSTGRESQL("postgresql"),
    SQLITE("sqlite"),
    MYSQL("mysql"),
    MARIADB("mariadb"),
    H2("h2"),
    ORACLE("oracle"),
    SQLSERVER("sqlserver");

    companion object {
        fun ofId(id: String): Database? = entries.firstOrNull { it.id == id }
    }
}

data class Table(
    val id: String,
    val name: String,
    val bounds: Bounds,
    val schema: String? = null,
    val comment: String = "",
    val columns: List<Column> = emptyList(),
    /** Name of the primary key constraint; `null` = assigned by the database. */
    val primaryKeyName: String? = null,
    val indexes: List<Index> = emptyList(),
    val uniqueConstraints: List<UniqueConstraint> = emptyList(),
    val checkConstraints: List<CheckConstraint> = emptyList(),
    /** Free-text constraints (SQL) that the model does not (yet) represent in structured form. */
    val rawConstraints: List<String> = emptyList(),
    /** Free-text options after the closing parenthesis of CREATE TABLE. */
    val rawOptions: String = "",
    /** SQLite `STRICT`: the database enforces the column types (only INT, INTEGER, REAL, TEXT, BLOB, ANY). */
    val strict: Boolean = false,
    /** SQLite `WITHOUT ROWID`: the table is stored by its primary key, which is required then. */
    val withoutRowid: Boolean = false,
    /** Which rows a role sees and changes (PostgreSQL). */
    val rowSecurity: RowSecurity = RowSecurity(),
    val color: Rgb? = null,
    /**
     * Non-null: this node is a view, not a table. Tables and views share the schema's namespace in PostgreSQL (the database's in SQLite),
     * and both are drawn, moved, copied and grouped the same way. A view has no keys, indexes or constraints;
     * its [columns] document the result (name, type, comment) and are not part of the DDL.
     */
    val view: ViewDefinition? = null,
) {
    val primaryKey: List<Column> get() = columns.filter { it.primaryKey }
    fun column(id: String): Column? = columns.firstOrNull { it.id == id }
    val isView: Boolean get() = view != null
}

/** Query of a view. */
data class ViewDefinition(
    /** The query after `AS`, e.g. `SELECT … FROM …`. */
    val sql: String = "",
    /** `CREATE MATERIALIZED VIEW`: the result is stored and refreshed with `REFRESH MATERIALIZED VIEW`. */
    val materialized: Boolean = false,
    /** PostgreSQL `security_invoker`: the view reads with the rights of who uses it, so that row-level security of its tables applies; otherwise with those of its owner. */
    val securityInvoker: Boolean = false,
)

/** Row-level security of a table. The [policies] have no effect unless it is [enabled]. */
data class RowSecurity(
    /** `ENABLE ROW LEVEL SECURITY`: rows are only accessible as far as a policy allows. */
    val enabled: Boolean = false,
    /** `FORCE ROW LEVEL SECURITY`: also for the owner of the table. */
    val forced: Boolean = false,
    val policies: List<Policy> = emptyList(),
)

/** Policy of row-level security: which rows [roles] may access with [command]. */
data class Policy(
    val id: String,
    /** Unique per table. */
    val name: String,
    val command: PolicyCommand = PolicyCommand.ALL,
    /** Names of roles, also `current_user`, `session_user` and `current_role`; empty = everyone (`PUBLIC`). */
    val roles: List<String> = emptyList(),
    /** `AS RESTRICTIVE`: has to be fulfilled besides the others, instead of one permissive policy being enough. */
    val restrictive: Boolean = false,
    /** `USING`: condition for existing rows, as SQL. */
    val using: String = "",
    /** `WITH CHECK`: condition for new and changed rows, as SQL; empty = that of [using]. */
    val check: String = "",
    val comment: String = "",
)

/** What a [Policy] applies to; only some statements have existing rows ([using]) or new ones ([check]). */
enum class PolicyCommand(val using: Boolean, val check: Boolean) {
    ALL(true, true),
    SELECT(true, false),
    INSERT(false, true),
    UPDATE(true, true),
    DELETE(true, false),
}

data class Column(
    val id: String,
    val name: String,
    /** PostgreSQL type as written in the DDL, e.g. `varchar(128)`, `bigint[]`, `jsonb`. */
    val type: String,
    val notNull: Boolean = false,
    val primaryKey: Boolean = false,
    /** Single-column unique constraint directly on the column. */
    val unique: Boolean = false,
    val uniqueName: String? = null,
    val default: ColumnDefault? = null,
    /** Free-text constraint on the column, e.g. `CHECK (x > 0)`. */
    val rawConstraint: String = "",
    val collation: String? = null,
    val comment: String = "",
    /** Identity column (`GENERATED … AS IDENTITY`); `null` = none. */
    val identity: Identity? = null,
)

/** Generated key of a column; which kinds a database offers is in its configuration (`keyGeneration`). */
enum class Identity(val sql: String) {
    ALWAYS("GENERATED ALWAYS AS IDENTITY"),
    BY_DEFAULT("GENERATED BY DEFAULT AS IDENTITY"),

    /**
     * SQLite: `INTEGER PRIMARY KEY AUTOINCREMENT` (keys are never reused); a plain `INTEGER PRIMARY KEY` generates keys too.
     * MySQL and MariaDB: `AUTO_INCREMENT` on an integer column that starts a key.
     */
    AUTOINCREMENT("AUTOINCREMENT"),
}

/** Default of a column: either a value (written as an SQL literal) or an SQL expression. */
sealed interface ColumnDefault {
    /** Value, e.g. `medium` → `'medium'`. */
    data class Literal(val value: String) : ColumnDefault

    /** SQL expression, taken over unchanged, e.g. `CURRENT_TIMESTAMP`, `0`, `'{}'::jsonb`. */
    data class Expression(val sql: String) : ColumnDefault
}

data class Index(
    val id: String,
    val name: String,
    val unique: Boolean = false,
    /** Access method (btree, hash, gin, gist, brin, spgist; pgvector: hnsw, ivfflat); `null` = database default (btree). */
    val method: String? = null,
    val columns: List<IndexColumn> = emptyList(),
    /** Additional columns stored in the index (`INCLUDE`), only for index-only scans. */
    val includeColumnIds: List<String> = emptyList(),
    /** Condition of a partial index (`WHERE …`), as SQL. */
    val where: String? = null,
    /** For UNIQUE: NULL values count as equal (`NULLS NOT DISTINCT`, PostgreSQL 15 and later). */
    val nullsNotDistinct: Boolean = false,
    val comment: String = "",
    /** Storage parameters of the method as SQL, written as `WITH (…)`, e.g. `m = 16, ef_construction = 64`; empty = none. */
    val options: String = "",
)

/** Element of an index: a column or an expression (e.g. `lower(name)`). */
data class IndexColumn(
    /** Column; `null` if [expression] is set. */
    val columnId: String?,
    val descending: Boolean = false,
    /** SQL expression instead of a column. */
    val expression: String? = null,
    /** Operator class, e.g. `jsonb_path_ops` or `gin_trgm_ops`. */
    val operatorClass: String? = null,
)

/** Multi-column unique constraint. */
data class UniqueConstraint(
    val id: String,
    val name: String? = null,
    val columnIds: List<String>,
    /** NULL values count as equal (PostgreSQL 15 and later). */
    val nullsNotDistinct: Boolean = false,
    val deferrable: Boolean = false,
    /** Only with [deferrable]: checked at the end of the transaction. */
    val initiallyDeferred: Boolean = false,
)

/** Check constraint: condition as SQL, e.g. `price >= 0`. */
data class CheckConstraint(
    val id: String,
    val name: String? = null,
    val expression: String,
)

/**
 * Foreign key relationship: the child table references the parent table.
 * The FK columns themselves are ordinary columns of the child table.
 */
data class Relationship(
    val id: String,
    /** Name of the FK constraint; `null` = assigned by the database. */
    val name: String? = null,
    val parentTableId: String,
    val childTableId: String,
    val columns: List<ColumnPair>,
    val onUpdate: ReferentialAction? = null,
    val onDelete: ReferentialAction? = null,
    val parentCardinality: Cardinality = Cardinality.ONE,
    val childCardinality: Cardinality = Cardinality.ZERO_OR_MANY,
    val bendpoints: List<Point> = emptyList(),
    /** Fixed anchor on the parent table; `null` = automatic (toward the center). */
    val parentAnchor: Anchor? = null,
    /** Fixed anchor on the child table; `null` = automatic (toward the center). */
    val childAnchor: Anchor? = null,
    /**
     * The FK columns were created together with the relationship and are removed with it.
     * `false` for relationships over columns that existed before: those columns stay.
     */
    val ownsColumns: Boolean = true,
)

/** Anchor relative to the box size in percent (0 = left/top, 100 = right/bottom). */
data class Anchor(val xPercent: Double, val yPercent: Double)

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

/**
 * Dashed line from a note to the table or note it refers to. Documentation only, no effect on SQL.
 */
data class NoteConnection(
    val id: String,
    val noteId: String,
    /** Table or other note. */
    val targetId: String,
)

/** Partial view of the diagram (tab below the canvas). */
data class Category(
    val id: String,
    val name: String,
    /** IDs of the contained tables and notes. */
    val nodeIds: List<String>,
    /** Area in the diagram; `null` = computed from the contained elements. */
    val bounds: Bounds? = null,
    val color: Rgb? = null,
)

/** Position and size on the canvas. Width/height `null` = automatic from the content. */
data class Bounds(
    val x: Int,
    val y: Int,
    val width: Int? = null,
    val height: Int? = null,
)

data class Point(val x: Int, val y: Int)

data class Rgb(val r: Int, val g: Int, val b: Int)
