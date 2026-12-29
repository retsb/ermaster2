package org.ermaster2.format

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.ermaster2.model.Anchor
import org.ermaster2.model.AutoPlacement
import org.ermaster2.model.Bounds
import org.ermaster2.model.Cardinality
import org.ermaster2.model.Category
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Note
import org.ermaster2.model.NoteConnection
import org.ermaster2.model.Point
import org.ermaster2.model.Policy
import org.ermaster2.model.PolicyCommand
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Rgb
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition

/** The file is not a readable ERMaster2 document or comes from a newer version. */
class NativeFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Native file format `.erm2`: JSON with format identifier and version, stable IDs, indented and
 * thus well suited for version control. Empty or default values are omitted.
 *
 * The transfer classes below are deliberately separate from the model: the model stays free of
 * serialization, and format changes can be migrated here.
 */
object NativeFormat {
    const val FORMAT = "ermaster2"
    const val FORMAT_VERSION = 2
    const val EXTENSION = "erm2"

    /**
     * File name of a model saved for [database] from the file [name]: `shop.erm2` → `shop-mysql.erm2`; a name ending in
     * a database id has it replaced (`shop-postgresql.erm2` → `shop-mysql.erm2`); `shop.erm` counts by its base name.
     */
    fun fileNameFor(name: String, database: Database): String {
        val base = name.substringBeforeLast('.').let { b ->
            Database.entries.firstOrNull { b.endsWith("-${it.id}", ignoreCase = true) }?.let { b.dropLast(it.id.length + 1) } ?: b
        }
        return "$base-${database.id}.$EXTENSION"
    }

    private val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        encodeDefaults = false
        ignoreUnknownKeys = true
    }

    fun write(diagram: Diagram): String =
        json.encodeToString(FileDto.serializer(), FileDto(FORMAT, FORMAT_VERSION, diagram.database.id, diagram.toDto())) + "\n"

    fun read(text: String): Diagram {
        val file = try {
            json.decodeFromString(FileDto.serializer(), text)
        } catch (e: SerializationException) {
            throw NativeFormatException(Txt.nativeFormat.notValidErmaster2File(message = e.message), e)
        } catch (e: IllegalArgumentException) {
            throw NativeFormatException(Txt.nativeFormat.notValidErmaster2File(message = e.message), e)
        }
        if (file.format != FORMAT) throw NativeFormatException(Txt.nativeFormat.unknownFormat(format = file.format))
        if (file.version > FORMAT_VERSION) {
            throw NativeFormatException(Txt.nativeFormat.fileComesNewerVersionFormat(version = file.version))
        }
        if (file.version < FORMAT_VERSION) {
            throw NativeFormatException(Txt.nativeFormat.fileHasOutdatedFormatVersion(version = file.version))
        }
        val database = file.database?.let { Database.ofId(it) ?: throw NativeFormatException(Txt.nativeFormat.unknownDatabase(database = it)) }
            ?: throw NativeFormatException(Txt.nativeFormat.fileNamesNoDatabaseDatabase)
        // tables and notes without "bounds" (written by hand or by an AI) are placed below the others
        val unplaced = (file.diagram.tables.filter { it.bounds == null }.map { it.id } + file.diagram.notes.filter { it.bounds == null }.map { it.id }).toSet()
        return AutoPlacement.place(file.diagram.toModel(database), unplaced)
    }
}

// ------------------------------------------------------------ Transfer classes

@Serializable
private data class FileDto(
    val format: String,
    val version: Int,
    /** Database the model is built for ([Database.id]); required, nullable only for a clear message. */
    val database: String? = null,
    val diagram: DiagramDto,
)

@Serializable
private data class DiagramDto(
    val tables: List<TableDto> = emptyList(),
    val relationships: List<RelationshipDto> = emptyList(),
    val notes: List<NoteDto> = emptyList(),
    val categories: List<CategoryDto> = emptyList(),
    val noteConnections: List<NoteConnectionDto> = emptyList(),
    val defaultSchema: String? = null,
    val exportOptions: ExportOptionsDto? = null,
    val extensions: List<String> = emptyList(),
    val sqlBlocks: List<SqlBlockDto> = emptyList(),
)

@Serializable
private data class SqlBlockDto(val id: String, val name: String, val position: SqlPosition = SqlPosition.BEFORE_TABLES, val sql: String = "")

/** Options of the SQL export; only those that differ from the default are written. */
@Serializable
private data class ExportOptionsDto(
    val dropTables: Boolean = false,
    val extensions: Boolean = true,
    val createSchemas: Boolean = true,
    val foreignKeys: Boolean = true,
    val indexes: Boolean = true,
    val comments: Boolean = true,
    val serialAsIdentity: Boolean = false,
    val ownSql: Boolean = true,
)

@Serializable
private data class NoteConnectionDto(val id: String, val note: String, val target: String)

@Serializable
private data class TableDto(
    val id: String,
    val name: String,
    /** Missing = place automatically. */
    val bounds: BoundsDto? = null,
    val schema: String? = null,
    val comment: String = "",
    val color: String? = null,
    val columns: List<ColumnDto> = emptyList(),
    val primaryKeyName: String? = null,
    val indexes: List<IndexDto> = emptyList(),
    val uniqueConstraints: List<UniqueDto> = emptyList(),
    val checkConstraints: List<CheckDto> = emptyList(),
    val rawConstraints: List<String> = emptyList(),
    val rawOptions: String = "",
    /** SQLite: STRICT. */
    val strict: Boolean = false,
    /** SQLite: WITHOUT ROWID. */
    val withoutRowid: Boolean = false,
    /** PostgreSQL: row-level security. */
    val rowSecurity: RowSecurityDto? = null,
    /** Only for views. */
    val view: ViewDto? = null,
)

@Serializable
private data class ViewDto(val sql: String = "", val materialized: Boolean = false, val securityInvoker: Boolean = false)

@Serializable
private data class RowSecurityDto(val enabled: Boolean = false, val forced: Boolean = false, val policies: List<PolicyDto> = emptyList())

@Serializable
private data class PolicyDto(
    val id: String,
    val name: String,
    val command: PolicyCommand = PolicyCommand.ALL,
    val roles: List<String> = emptyList(),
    val restrictive: Boolean = false,
    val using: String = "",
    val check: String = "",
    val comment: String = "",
)

@Serializable
private data class ColumnDto(
    val id: String,
    val name: String,
    val type: String,
    val notNull: Boolean = false,
    val primaryKey: Boolean = false,
    val unique: Boolean = false,
    val uniqueName: String? = null,
    val identity: Identity? = null,
    /** Default as a value (written as a literal). */
    val defaultValue: String? = null,
    /** Default as an SQL expression. */
    val defaultSql: String? = null,
    val rawConstraint: String = "",
    val collation: String? = null,
    val comment: String = "",
)

@Serializable
private data class IndexDto(
    val id: String,
    val name: String,
    val unique: Boolean = false,
    val method: String? = null,
    val columns: List<IndexColumnDto> = emptyList(),
    val include: List<String> = emptyList(),
    val where: String? = null,
    val nullsNotDistinct: Boolean = false,
    val comment: String = "",
    /** Storage parameters, `WITH (…)`. */
    val options: String = "",
)

@Serializable
private data class IndexColumnDto(
    val column: String? = null,
    val expression: String? = null,
    val operatorClass: String? = null,
    val descending: Boolean = false,
)

@Serializable
private data class UniqueDto(
    val id: String,
    val name: String? = null,
    val columns: List<String>,
    val nullsNotDistinct: Boolean = false,
    val deferrable: Boolean = false,
    val initiallyDeferred: Boolean = false,
)

@Serializable
private data class CheckDto(val id: String, val name: String? = null, val expression: String)

@Serializable
private data class RelationshipDto(
    val id: String,
    val name: String? = null,
    val parent: String,
    val child: String,
    val columns: List<ColumnPairDto>,
    val onUpdate: ReferentialAction? = null,
    val onDelete: ReferentialAction? = null,
    val parentCardinality: Cardinality = Cardinality.ONE,
    val childCardinality: Cardinality = Cardinality.ZERO_OR_MANY,
    val bendpoints: List<PointDto> = emptyList(),
    val parentAnchor: AnchorDto? = null,
    val childAnchor: AnchorDto? = null,
    val ownsColumns: Boolean = true,
)

@Serializable
private data class ColumnPairDto(val child: String, val parent: String)

@Serializable
private data class NoteDto(val id: String, val text: String, val bounds: BoundsDto? = null, val color: String? = null)

@Serializable
private data class CategoryDto(
    val id: String,
    val name: String,
    val nodes: List<String> = emptyList(),
    val bounds: BoundsDto? = null,
    val color: String? = null,
)

@Serializable
private data class BoundsDto(val x: Int, val y: Int, val width: Int? = null, val height: Int? = null)

@Serializable
private data class PointDto(val x: Int, val y: Int)

@Serializable
private data class AnchorDto(@SerialName("x") val xPercent: Double, @SerialName("y") val yPercent: Double)

// ------------------------------------------------------------ Mapping model ↔ transfer classes

private fun Diagram.toDto() = DiagramDto(
    tables.map { it.toDto() }, relationships.map { it.toDto() }, notes.map { it.toDto() }, categories.map { it.toDto() },
    noteConnections.map { NoteConnectionDto(it.id, it.noteId, it.targetId) }, defaultSchema,
    exportOptions.takeIf { it != DdlOptions() }?.toDto(), extensions,
    sqlBlocks.map { SqlBlockDto(it.id, it.name, it.position, it.sql) },
)

private fun DdlOptions.toDto() = ExportOptionsDto(dropTables, extensions, createSchemas, foreignKeys, indexes, comments, serialAsIdentity, ownSql)

private fun ExportOptionsDto.toModel() = DdlOptions(dropTables, extensions, createSchemas, foreignKeys, indexes, comments, serialAsIdentity, ownSql)

private fun DiagramDto.toModel(database: Database) = Diagram(
    tables.map { it.toModel() }, relationships.map { it.toModel() }, notes.map { it.toModel() }, categories.map { it.toModel() },
    noteConnections.map { NoteConnection(it.id, it.note, it.target) }, database, defaultSchema?.ifBlank { null },
    exportOptions?.toModel() ?: DdlOptions(), extensions.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
    sqlBlocks.map { SqlBlock(it.id, it.name, it.position, it.sql) },
)

private fun Table.toDto() = TableDto(
    id, name, bounds.toDto(), schema, comment, color?.toHex(), columns.map { it.toDto() }, primaryKeyName,
    indexes.map { i ->
        IndexDto(
            i.id, i.name, i.unique, i.method, i.columns.map { IndexColumnDto(it.columnId, it.expression, it.operatorClass, it.descending) },
            i.includeColumnIds, i.where, i.nullsNotDistinct, i.comment, i.options,
        )
    },
    uniqueConstraints.map { UniqueDto(it.id, it.name, it.columnIds, it.nullsNotDistinct, it.deferrable, it.initiallyDeferred) },
    checkConstraints.map { CheckDto(it.id, it.name, it.expression) },
    rawConstraints, rawOptions, strict, withoutRowid,
    rowSecurity.takeIf { it != RowSecurity() }?.let { r ->
        RowSecurityDto(r.enabled, r.forced, r.policies.map { PolicyDto(it.id, it.name, it.command, it.roles, it.restrictive, it.using, it.check, it.comment) })
    },
    view?.let { ViewDto(it.sql, it.materialized, it.securityInvoker) },
)

private fun TableDto.toModel() = Table(
    id = id, name = name, bounds = bounds?.toModel() ?: Bounds(0, 0), schema = schema, comment = comment,
    columns = columns.map { it.toModel() }, primaryKeyName = primaryKeyName,
    indexes = indexes.map { i ->
        Index(
            i.id, i.name, i.unique, i.method, i.columns.map { IndexColumn(it.column, it.descending, it.expression, it.operatorClass) },
            i.include, i.where, i.nullsNotDistinct, i.comment, i.options,
        )
    },
    uniqueConstraints = uniqueConstraints.map { UniqueConstraint(it.id, it.name, it.columns, it.nullsNotDistinct, it.deferrable, it.initiallyDeferred) },
    checkConstraints = checkConstraints.map { CheckConstraint(it.id, it.name, it.expression) },
    rawConstraints = rawConstraints, rawOptions = rawOptions, strict = strict, withoutRowid = withoutRowid,
    rowSecurity = rowSecurity?.let { r ->
        RowSecurity(r.enabled, r.forced, r.policies.map { Policy(it.id, it.name, it.command, it.roles, it.restrictive, it.using, it.check, it.comment) })
    } ?: RowSecurity(),
    color = color?.let(::parseHex),
    view = view?.let { ViewDefinition(it.sql, it.materialized, it.securityInvoker) },
)

private fun Column.toDto() = ColumnDto(
    id, name, type, notNull, primaryKey, unique, uniqueName, identity,
    defaultValue = (default as? ColumnDefault.Literal)?.value,
    defaultSql = (default as? ColumnDefault.Expression)?.sql,
    rawConstraint = rawConstraint, collation = collation, comment = comment,
)

private fun ColumnDto.toModel() = Column(
    id = id, name = name, type = type, notNull = notNull, primaryKey = primaryKey, unique = unique, uniqueName = uniqueName,
    default = defaultSql?.let { ColumnDefault.Expression(it) } ?: defaultValue?.let { ColumnDefault.Literal(it) },
    rawConstraint = rawConstraint, collation = collation, comment = comment, identity = identity,
)

private fun Relationship.toDto() = RelationshipDto(
    id, name, parentTableId, childTableId, columns.map { ColumnPairDto(it.childColumnId, it.parentColumnId) },
    onUpdate, onDelete, parentCardinality, childCardinality, bendpoints.map { PointDto(it.x, it.y) },
    parentAnchor?.let { AnchorDto(it.xPercent, it.yPercent) }, childAnchor?.let { AnchorDto(it.xPercent, it.yPercent) },
    ownsColumns,
)

private fun RelationshipDto.toModel() = Relationship(
    id = id, name = name, parentTableId = parent, childTableId = child,
    columns = columns.map { ColumnPair(it.child, it.parent) }, onUpdate = onUpdate, onDelete = onDelete,
    parentCardinality = parentCardinality, childCardinality = childCardinality,
    bendpoints = bendpoints.map { Point(it.x, it.y) },
    parentAnchor = parentAnchor?.let { Anchor(it.xPercent, it.yPercent) }, childAnchor = childAnchor?.let { Anchor(it.xPercent, it.yPercent) },
    ownsColumns = ownsColumns,
)

private fun Note.toDto() = NoteDto(id, text, bounds.toDto(), color?.toHex())
private fun NoteDto.toModel() = Note(id, text, bounds?.toModel() ?: Bounds(0, 0), color?.let(::parseHex))

private fun Category.toDto() = CategoryDto(id, name, nodeIds, bounds?.toDto(), color?.toHex())
private fun CategoryDto.toModel() = Category(id, name, nodes, bounds?.toModel(), color?.let(::parseHex))

private fun Bounds.toDto() = BoundsDto(x, y, width, height)
private fun BoundsDto.toModel() = Bounds(x, y, width, height)

/** Colors as `#rrggbb`. */
private fun Rgb.toHex() = "#" + listOf(r, g, b).joinToString("") { it.toString(16).padStart(2, '0') }

private fun parseHex(text: String): Rgb {
    val m = Regex("#([0-9a-fA-F]{2})([0-9a-fA-F]{2})([0-9a-fA-F]{2})").matchEntire(text.trim())
        ?: throw NativeFormatException(Txt.nativeFormat.invalidColorExpectedRrggbb(text = text))
    return Rgb(m.groupValues[1].toInt(16), m.groupValues[2].toInt(16), m.groupValues[3].toInt(16))
}
