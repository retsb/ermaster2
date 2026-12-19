package org.ermaster2.erm

import org.ermaster2.model.tr
import org.ermaster2.model.Anchor
import org.ermaster2.model.Bounds
import org.ermaster2.model.Cardinality
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Identity
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Note
import org.ermaster2.model.NoteConnection
import org.ermaster2.model.Point
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Rgb
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import org.w3c.dom.Element
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/** Result of an import: the model and notes on discarded or doubtful content. */
data class ErmImportResult(val diagram: Diagram, val warnings: List<String>)

/**
 * Reads ERMaster files (*.erm, format version 1.0) into the new model. Read-only, never writes.
 *
 * Imported are tables with columns, primary keys, indexes, unique keys, free-text constraints,
 * relationships, notes and categories. The semantics follow the original (XMLLoader, NormalColumn,
 * DDLCreator), see docs/analysis.md section 4.
 */
object ErmImporter {

    fun import(path: Path): ErmImportResult = Files.newInputStream(path).use { import(it) }

    fun import(input: InputStream): ErmImportResult {
        val root = parse(input)
        require(root.tagName == "diagram") { tr("Keine ERMaster-Datei: Wurzelelement ist <${root.tagName}>", "Not an ERMaster file: root element is <${root.tagName}>") }
        return ErmReader(root).read()
    }

    private fun parse(input: InputStream): Element {
        val factory = DocumentBuilderFactory.newInstance().apply {
            // no DTDs and external entities (XXE protection)
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            isExpandEntityReferences = false
        }
        return factory.newDocumentBuilder().parse(input).documentElement
    }
}

/** An entry from the ERMaster dictionary, or a column's own fields without a dictionary entry. */
private data class RawWord(
    val physicalName: String,
    val logicalName: String,
    val typeId: String,
    val length: Int?,
    val decimal: Int?,
    val array: Boolean,
    val arrayDimension: Int?,
    val args: String,
    val description: String,
    val unsigned: Boolean = false,
    val zerofill: Boolean = false,
)

private class RawColumn(
    val id: String,
    val ermId: String,
    val tableId: String,
    val word: RawWord,
    val referencedErmIds: List<String>,
    val relationErmIds: List<String>,
    val element: Element,
)

private class RawRelation(val ermId: String, val sourceNodeErmId: String, val targetNodeErmId: String, val element: Element)

private class ErmReader(private val root: Element) {

    private val warnings = mutableListOf<String>()
    private fun warn(message: String) = warnings.add(message)

    private val words = mutableMapOf<String, RawWord>()
    private val columnGroups = mutableMapOf<String, List<Element>>()

    /** Columns per table (new table ID → ERMaster column ID → column). */
    private val columnsByTable = mutableMapOf<String, LinkedHashMap<String, RawColumn>>()

    /** All columns by their ERMaster ID (not unique for column groups: the first one wins). */
    private val columnsByErmId = mutableMapOf<String, RawColumn>()
    private val relations = mutableMapOf<String, RawRelation>()

    /** Read first: column types depend on it. */
    private lateinit var database: Database

    fun read(): ErmImportResult {
        val contents = root.child("contents")
        database = readDatabase()
        reportIgnored()
        readDictionary()
        readColumnGroups()

        val tableElements = contents?.children("table").orEmpty()
        tableElements.forEach(::readColumnsAndRelations)

        val viewElements = contents?.children("view").orEmpty()
        viewElements.forEach(::readColumnsAndRelations)

        val tables = tableElements.map(::buildTable) + viewElements.map(::buildView)
        val relationships = relations.values.mapNotNull(::buildRelationship)
        val notes = contents?.children("note").orEmpty().map { e ->
            Note(id = noteId(e.text("id")), text = e.text("text"), bounds = e.bounds(), color = e.color())
        }
        val diagram = Diagram(
            tables = tables,
            relationships = relationships,
            notes = notes,
            categories = readCategories(),
            noteConnections = readNoteConnections(),
            database = database,
        )
        return ErmImportResult(diagram, warnings.distinct())
    }

    // ---------------------------------------------------------------- Reading

    /** `<settings><database>`: PostgreSQL, SQLite, MySQL, H2 and Oracle are taken over, other databases become PostgreSQL with a warning. */
    private fun readDatabase(): Database {
        val name = root.child("settings")?.text("database")?.trim().orEmpty()
        return when (name.lowercase()) {
            "postgresql", "" -> Database.POSTGRESQL
            "sqlite" -> Database.SQLITE
            "mysql" -> Database.MYSQL
            "h2" -> Database.H2
            "oracle" -> Database.ORACLE
            else -> Database.POSTGRESQL.also {
                warn(tr("Datenbank „$name“ wird noch nicht unterstützt; das Modell wird als PostgreSQL importiert.",
                    "Database “$name” is not supported yet; the model is imported as PostgreSQL."))
            }
        }
    }

    private fun reportIgnored() {
        val contents = root.child("contents")
        fun count(parent: Element?, tag: String) = parent?.children(tag)?.size ?: 0
        count(contents, "image").takeIf { it > 0 }?.let { warn(tr("$it eingefügte(s) Bild(er) nicht übernommen", "$it inserted image(s) not imported")) }
        count(root.child("sequence_set"), "sequence").takeIf { it > 0 }?.let { warn(tr("$it Sequenz(en) nicht übernommen", "$it sequence(s) not imported")) }
        count(root.child("trigger_set"), "trigger").takeIf { it > 0 }?.let { warn(tr("$it Trigger nicht übernommen", "$it trigger(s) not imported")) }
        count(root.child("tablespace_set"), "tablespace").takeIf { it > 0 }?.let { warn(tr("$it Tablespace(s) nicht übernommen", "$it tablespace(s) not imported")) }
        count(root.child("test_data_list"), "test_data").takeIf { it > 0 }?.let { warn(tr("$it Testdatensatz/-sätze nicht übernommen", "$it test data set(s) not imported")) }
    }

    private fun readDictionary() {
        root.child("dictionary")?.children("word")?.forEach { e -> words[e.text("id")] = e.toWord() }
    }

    private fun readColumnGroups() {
        root.child("column_groups")?.children("column_group")?.forEach { group ->
            columnGroups[group.text("id")] = group.child("columns")?.children("normal_column").orEmpty()
        }
    }

    private fun readColumnsAndRelations(table: Element) {
        val tableId = tableId(table.text("id"))
        val columns = LinkedHashMap<String, RawColumn>()
        val tableName = table.text("physical_name")

        for (e in table.child("columns")?.childElements().orEmpty()) {
            when (e.tagName) {
                "normal_column" -> addColumn(e, tableId, columns, expandedFromGroup = false)
                "column_group" -> {
                    val groupColumns = columnGroups[e.textContent.trim()]
                    if (groupColumns == null) {
                        warn(tr("Tabelle $tableName: unbekannte Spaltengruppe ${e.textContent.trim()}", "Table $tableName: unknown column group ${e.textContent.trim()}"))
                    } else {
                        groupColumns.forEach { addColumn(it, tableId, columns, expandedFromGroup = true) }
                        warn(tr("Tabelle $tableName: Spaltengruppe in normale Spalten aufgelöst", "Table $tableName: column group expanded into normal columns"))
                    }
                }
            }
        }
        columnsByTable[tableId] = columns

        // in ERMaster, relationships hang off the target node (= child table)
        table.child("connections")?.children("relation")?.forEach { r ->
            val ermId = r.text("id")
            relations[ermId] = RawRelation(ermId, r.text("source"), r.text("target"), r)
        }
    }

    private fun addColumn(e: Element, tableId: String, into: MutableMap<String, RawColumn>, expandedFromGroup: Boolean) {
        val ermId = e.text("id")
        // columns of a group appear in every table with the same ID; hence a new ID unique per table
        val id = if (expandedFromGroup) "c$ermId@$tableId" else "c$ermId"
        val word = words[e.text("word_id")] ?: e.toWord()
        val column = RawColumn(
            id = id,
            ermId = ermId,
            tableId = tableId,
            word = word,
            referencedErmIds = e.texts("referenced_column").filter { it.toIntOrNull() != null },
            relationErmIds = e.texts("relation").filter { it.toIntOrNull() != null },
            element = e,
        )
        into[ermId] = column
        columnsByErmId.putIfAbsent(ermId, column)
    }

    // ---------------------------------------------------------------- Resolving (semantics of NormalColumn)

    /**
     * The column from which an FK column inherits name, type and comment: for the column's first relationship,
     * the referenced column located in that relationship's parent table.
     */
    private fun referencedColumn(column: RawColumn): RawColumn? {
        for (relationId in column.relationErmIds) {
            val relation = relations[relationId] ?: continue
            referencedColumnFor(column, relation)?.let { return it }
        }
        return null
    }

    private fun referencedColumnFor(column: RawColumn, relation: RawRelation): RawColumn? {
        val parentColumns = columnsByTable[tableId(relation.sourceNodeErmId)] ?: return null
        return column.referencedErmIds.firstNotNullOfOrNull { parentColumns[it] }
    }

    private fun <T> inherited(column: RawColumn, seen: Set<RawColumn> = emptySet(), own: (RawWord) -> T, isSet: (T) -> Boolean): T {
        val ownValue = own(column.word)
        val parent = referencedColumn(column)
        if (parent == null || isSet(ownValue) || parent in seen) return ownValue
        return inherited(parent, seen + column, own, isSet)
    }

    private fun name(c: RawColumn) = inherited(c, own = { it.physicalName }, isSet = { it.isNotBlank() })
    private fun logicalName(c: RawColumn) = inherited(c, own = { it.logicalName }, isSet = { it.isNotBlank() })
    private fun description(c: RawColumn) = inherited(c, own = { it.description }, isSet = { it.isNotBlank() })

    /** Type ID and type data; FK columns take the type of the referenced column (serial → integer). */
    private fun typeWord(column: RawColumn, seen: Set<RawColumn> = emptySet()): RawWord {
        val parent = referencedColumn(column)
        if (parent == null || parent in seen) return column.word
        val parentWord = typeWord(parent, seen + column)
        return when (parentWord.typeId) {
            "serial" -> parentWord.copy(typeId = "integer")
            "bigserial" -> parentWord.copy(typeId = "bigint")
            else -> parentWord
        }
    }

    // ---------------------------------------------------------------- Building the model

    private fun buildTable(e: Element): Table {
        val tableId = tableId(e.text("id"))
        val name = trimmed(e.text("physical_name"), tr("Tabelle", "Table"))
        val rawColumns = columnsByTable.getValue(tableId)

        val columns = rawColumns.values.map { buildColumn(it, name) }

        val indexes = e.child("indexes")?.children("inidex").orEmpty().mapIndexed { i, ie ->
            Index(
                id = "$tableId.i$i",
                name = ie.text("name"),
                unique = ie.text("non_unique") != "true",
                method = ie.text("type").trim().lowercase().ifBlank { null },
                columns = ie.child("columns")?.children("column").orEmpty().mapNotNull { ce ->
                    val col = rawColumns[ce.text("id")]
                    if (col == null) warn(tr("Tabelle $name, Index ${ie.text("name")}: unbekannte Spalte ${ce.text("id")}", "Table $name, index ${ie.text("name")}: unknown column ${ce.text("id")}"))
                    col?.let { IndexColumn(it.id, descending = ce.text("desc") == "true") }
                },
                comment = ie.text("description"),
            )
        }
        val uniqueConstraints = e.child("complex_unique_key_list")?.children("complex_unique_key").orEmpty().map { ue ->
            UniqueConstraint(
                id = "u" + ue.text("id"),
                name = ue.text("name").ifBlank { null },
                columnIds = ue.child("columns")?.children("column").orEmpty().mapNotNull { rawColumns[it.text("id")]?.id },
            )
        }

        return Table(
            id = tableId,
            name = name,
            bounds = e.bounds(),
            schema = e.child("table_properties")?.text("schema")?.ifBlank { null },
            comment = comment(e.text("description"), e.text("logical_name"), name, tr("Tabelle $name", "Table $name")),
            columns = columns,
            primaryKeyName = e.text("primary_key_name").ifBlank { null },
            indexes = indexes,
            uniqueConstraints = uniqueConstraints,
            rawConstraints = listOf(e.text("constraint")).filter { it.isNotBlank() },
            rawOptions = listOf(mysqlOptions(e.child("table_properties")), e.text("option").trim()).filter { it.isNotEmpty() }.joinToString(" "),
            color = e.color(),
        )
    }

    /** MySQL table properties of ERMaster (storage engine, character set, collation) as table options. */
    private fun mysqlOptions(properties: Element?): String {
        if (database != Database.MYSQL || properties == null) return ""
        return listOfNotNull(
            properties.text("storage_engine").trim().ifEmpty { null }?.let { "ENGINE = $it" },
            properties.text("character_set").trim().ifEmpty { null }?.let { "DEFAULT CHARSET = $it" },
            properties.text("collation").trim().ifEmpty { null }?.let { "COLLATE = $it" },
        ).joinToString(" ")
    }

    /**
     * A view becomes a node with [ViewDefinition]; its columns keep name, type and comment only
     * (no keys or constraints on views).
     */
    private fun buildView(e: Element): Table {
        val tableId = tableId(e.text("id"))
        val name = trimmed(e.text("physical_name"), "View")
        val columns = columnsByTable.getValue(tableId).values.map { buildColumn(it, name) }.map {
            Column(it.id, it.name, it.type, comment = it.comment)
        }
        return Table(
            id = tableId,
            name = name,
            bounds = e.bounds(),
            schema = e.child("view_properties")?.text("schema")?.ifBlank { null },
            comment = comment(e.text("description"), e.text("logical_name"), name, "View $name"),
            columns = columns,
            color = e.color(),
            view = ViewDefinition(e.text("sql").trim()),
        )
    }

    private fun buildColumn(c: RawColumn, tableName: String): Column {
        val e = c.element
        val name = trimmed(name(c), tr("Tabelle $tableName, Spalte", "Table $tableName, column"))
        val typeWord = typeWord(c)
        val sqlType = ErmSqlTypes.byId(typeWord.typeId)
        return Column(
            id = c.id,
            name = name,
            type = with(typeWord) {
                ErmTypes.format(typeId, length, decimal, array, arrayDimension, args, sqlType, database) { warn(tr("Tabelle $tableName, Spalte $name: $it", "Table $tableName, column $name: $it")) } +
                    // MySQL: unsigned and zerofill of number types (ERMaster's dictionary)
                    if (database == Database.MYSQL && sqlType?.kind == ErmTypeKind.NUMBER) (if (unsigned) " unsigned" else "") + (if (zerofill) " zerofill" else "") else ""
            },
            notNull = e.text("not_null") == "true",
            primaryKey = e.text("primary_key") == "true",
            unique = e.text("unique_key") == "true",
            uniqueName = e.text("unique_key_name").ifBlank { null },
            default = ErmDefaults.convert(e.text("default_value"), typeWord.typeId, sqlType),
            rawConstraint = e.text("constraint"),
            collation = e.text("collation").ifBlank { null },
            comment = comment(description(c), logicalName(c), name, tr("Tabelle $tableName, Spalte $name", "Table $tableName, column $name")),
            identity = when {
                database == Database.MYSQL && e.text("auto_increment") == "true" -> Identity.AUTOINCREMENT
                // ERMaster wrote serial and bigserial as H2's IDENTITY, and for Oracle as a number with a sequence: an
                // integer with generated keys, today an identity column in both
                (database == Database.H2 || database == Database.ORACLE) && typeWord.typeId.trim() in setOf("serial", "bigserial") -> Identity.BY_DEFAULT
                else -> null
            },
        )
    }

    /** Names with surrounding whitespace (typos in ERMaster) are cleaned up. */
    private fun trimmed(name: String, what: String): String {
        val result = name.trim()
        if (result != name) warn(tr("$what \"$result\": Leerzeichen am Namensrand entfernt", "$what \"$result\": spaces at the edge of the name removed"))
        return result
    }

    /** The new model has no logical names; if one differs, it is appended to the comment. */
    private fun comment(description: String, rawLogicalName: String, physicalName: String, where: String): String {
        val logicalName = rawLogicalName.trim()
        if (logicalName.isEmpty() || logicalName == physicalName.trim()) return description
        warn(tr("$where: logischer Name \"$logicalName\" in den Kommentar übernommen", "$where: logical name \"$logicalName\" moved into the comment"))
        return if (description.isBlank()) logicalName else tr("$description\n(logischer Name: $logicalName)", "$description\n(logical name: $logicalName)")
    }

    private fun buildRelationship(r: RawRelation): Relationship? {
        val e = r.element
        val parentId = tableId(r.sourceNodeErmId)
        val childId = tableId(r.targetNodeErmId)
        val childColumns = columnsByTable[childId]
        if (parentId in viewIds || childId in viewIds) {
            warn(tr("Beziehung ${r.ermId} mit einer View weggelassen (Views haben keine Fremdschlüssel)", "Relationship ${r.ermId} with a view left out (views have no foreign keys)"))
            return null
        }
        if (columnsByTable[parentId] == null || childColumns == null) {
            warn(tr("Beziehung ${r.ermId}: Tabelle nicht gefunden, übersprungen", "Relationship ${r.ermId}: table not found, skipped"))
            return null
        }
        val pairs = childColumns.values
            .filter { r.ermId in it.relationErmIds }
            .mapNotNull { child -> referencedColumnFor(child, r)?.let { ColumnPair(child.id, it.id) } }
        if (pairs.isEmpty()) warn(tr("Beziehung ${r.ermId}: keine Fremdschlüsselspalten gefunden", "Relationship ${r.ermId}: no foreign key columns found"))

        return Relationship(
            id = "r" + r.ermId,
            name = e.text("name").ifBlank { null },
            parentTableId = parentId,
            childTableId = childId,
            columns = pairs,
            onUpdate = ReferentialAction.parse(e.text("on_update_action")),
            onDelete = ReferentialAction.parse(e.text("on_delete_action")),
            parentCardinality = Cardinality.parse(e.text("parent_cardinality")) ?: Cardinality.ONE,
            childCardinality = Cardinality.parse(e.text("child_cardinality")) ?: Cardinality.ZERO_OR_MANY,
            // relative bendpoints (self relationships) are computed by the rendering itself
            bendpoints = e.children("bendpoint").filter { it.text("relative") != "true" }
                .map { Point(it.int("x") ?: 0, it.int("y") ?: 0) },
            parentAnchor = e.anchor("source_xp", "source_yp"),
            childAnchor = e.anchor("target_xp", "target_yp"),
        )
    }

    private val viewIds: Set<String> by lazy {
        root.child("contents")?.children("view").orEmpty().map { tableId(it.text("id")) }.toSet()
    }

    /** Node IDs of the .erm file (shared by tables, notes, views …) → IDs of imported tables and notes. */
    private val nodeIds: Map<String, String> by lazy {
        buildMap {
            root.child("contents")?.childElements().orEmpty().forEach { node ->
                val ermId = node.text("id")
                when (node.tagName) {
                    "table", "view" -> put(ermId, tableId(ermId))
                    "note" -> put(ermId, noteId(ermId))
                }
            }
        }
    }

    /**
     * Note connections hang off their target node like relationships. Connections to elements that are
     * not imported (views, images) are left out with a warning.
     */
    private fun readNoteConnections(): List<NoteConnection> {
        val raw = root.child("contents")?.childElements().orEmpty()
            .flatMap { node -> node.child("connections")?.children("comment_connection").orEmpty() }
        val connections = raw.mapNotNull { e ->
            val source = nodeIds[e.text("source")] ?: return@mapNotNull null
            val target = nodeIds[e.text("target")] ?: return@mapNotNull null
            val (note, other) = if (source.startsWith("n")) source to target else target to source
            if (!note.startsWith("n")) null else NoteConnection("nc${e.text("id")}", note, other)
        }.distinctBy { setOf(it.noteId, it.targetId) }
        val skipped = raw.size - connections.size
        if (skipped > 0) warn(tr("$skipped Notiz-Verbindung(en) zu nicht übernommenen Elementen weggelassen", "$skipped note connection(s) to elements not imported left out"))
        return connections
    }

    private fun readCategories(): List<Category> {
        val categories = root.child("settings")?.child("category_settings")?.child("categories")
        return categories?.children("category").orEmpty().mapIndexed { i, ce ->
            Category(
                id = "k$i",
                name = ce.text("name"),
                nodeIds = ce.texts("node_element").mapNotNull { nodeIds[it] }.distinct(),
                bounds = ce.bounds().takeIf { it.width != null && it.height != null },
                color = ce.color(),
            )
        }
    }

    private fun tableId(ermId: String) = "t$ermId"
    private fun noteId(ermId: String) = "n$ermId"
}

private fun Element.toWord() = RawWord(
    physicalName = text("physical_name"),
    logicalName = text("logical_name"),
    typeId = text("type"),
    length = int("length"),
    decimal = int("decimal"),
    array = text("array") == "true",
    arrayDimension = int("array_dimension"),
    args = text("args"),
    description = text("description"),
    unsigned = text("unsigned") == "true",
    zerofill = text("zerofill") == "true",
)

private fun Element.bounds() = Bounds(
    x = int("x") ?: 0,
    y = int("y") ?: 0,
    // ERMaster stores -1 for "automatic size"
    width = int("width")?.takeIf { it > 0 },
    height = int("height")?.takeIf { it > 0 },
)

/** ERMaster stores -1 for "automatic". */
private fun Element.anchor(xTag: String, yTag: String): Anchor? {
    val x = int(xTag) ?: -1
    val y = int(yTag) ?: -1
    return if (x < 0 || y < 0) null else Anchor(x.toDouble(), y.toDouble())
}

private fun Element.color(): Rgb? = child("color")?.let { Rgb(it.int("r") ?: 0, it.int("g") ?: 0, it.int("b") ?: 0) }

/** Formats types like ERMaster's Format.formatType for PostgreSQL (and MySQL). */
internal object ErmTypes {
    private val placeholder = Regex("""\([a-z](,[a-z])?\)""")

    fun format(
        typeId: String, length: Int?, decimal: Int?, array: Boolean, arrayDimension: Int?, args: String,
        sqlType: ErmSqlType?, database: Database = Database.POSTGRESQL, warn: (String) -> Unit,
    ): String {
        val spelling: (ErmSqlType) -> String? = when (database) {
            Database.MYSQL -> ErmSqlType::mysql
            Database.H2 -> ErmSqlType::h2
            Database.ORACLE -> ErmSqlType::oracle
            else -> ErmSqlType::postgres
        }
        if (typeId.isBlank()) {
            warn(tr("kein Typ angegeben", "no type given"))
            return ""
        }
        var type = when {
            sqlType == null -> typeId.trim() // e.g. jsonb from extended installations: keep unchanged
            spelling(sqlType) == null -> {
                val db = when (database) {
                    Database.MYSQL -> "MySQL"
                    Database.H2 -> "H2"
                    Database.ORACLE -> "Oracle"
                    else -> "PostgreSQL"
                }
                warn(tr("Typ \"$typeId\" hat keine $db-Entsprechung, unverändert übernommen", "type \"$typeId\" has no $db equivalent, taken over unchanged"))
                typeId.trim()
            }
            else -> spelling(sqlType)!!
        }
        if (length != null && decimal != null) {
            type = type.replace(Regex("""\(.,.\)"""), "($length,$decimal)")
                .replaceFirst(Regex("""\([a-z]\)"""), "($length)")
                .replaceFirst(Regex("""\([a-z]\)"""), "($decimal)")
        } else if (length != null) {
            type = type.replace(Regex("""\(.\)"""), "($length)")
        }
        if (placeholder.containsMatchIn(type)) {
            warn(tr("Typ \"$type\" ohne Länge, Platzhalter entfernt", "type \"$type\" without length, placeholder removed"))
            type = type.replace(placeholder, "")
        }
        if (array) type += (if (database == Database.H2) " array" else "[]").repeat(arrayDimension ?: 1)
        if (sqlType?.needsArgs == true) type += "($args)"
        return type
    }
}

// Deliberately only direct children; the original loader searches all descendants (see analysis 4.2, item 5).
internal fun Element.childElements(): List<Element> {
    val nodes = childNodes
    return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
}

internal fun Element.children(tag: String): List<Element> = childElements().filter { it.tagName == tag }

internal fun Element.child(tag: String): Element? = children(tag).firstOrNull()

internal fun Element.text(tag: String): String = child(tag)?.textContent.orEmpty()

internal fun Element.texts(tag: String): List<String> = children(tag).map { it.textContent.trim() }

internal fun Element.int(tag: String): Int? = child(tag)?.textContent?.trim()?.toIntOrNull()
