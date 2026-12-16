package org.ermaster2.erm

import org.ermaster2.model.Anchor
import org.ermaster2.model.Bounds
import org.ermaster2.model.Cardinality
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Note
import org.ermaster2.model.Point
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Rgb
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.w3c.dom.Element
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/** Ergebnis eines Imports: das Modell und Hinweise auf Verworfenes oder Zweifelhaftes. */
data class ErmImportResult(val diagram: Diagram, val warnings: List<String>)

/**
 * Liest ERMaster-Dateien (*.erm, Formatstand 1.0) in das neue Modell ein. Nur Lesen, nie Schreiben.
 *
 * Übernommen werden Tabellen mit Spalten, Primärschlüssel, Indizes, Unique Keys, Freitext-Constraints,
 * Beziehungen, Notizen und Kategorien. Die Semantik folgt dem Original (XMLLoader, NormalColumn,
 * DDLCreator), siehe docs/bestandsanalyse.md Abschnitt 4.
 */
object ErmImporter {

    fun import(path: Path): ErmImportResult = Files.newInputStream(path).use { import(it) }

    fun import(input: InputStream): ErmImportResult {
        val root = parse(input)
        require(root.tagName == "diagram") { "Keine ERMaster-Datei: Wurzelelement ist <${root.tagName}>" }
        return ErmReader(root).read()
    }

    private fun parse(input: InputStream): Element {
        val factory = DocumentBuilderFactory.newInstance().apply {
            // Keine DTDs und externen Entitäten (XXE-Schutz)
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            isExpandEntityReferences = false
        }
        return factory.newDocumentBuilder().parse(input).documentElement
    }
}

/** Ein Eintrag aus dem ERMaster-Wörterbuch bzw. die eigenen Felder einer Spalte ohne Wörterbuch-Eintrag. */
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

    /** Spalten je Tabelle (neue Tabellen-ID → ERMaster-Spalten-ID → Spalte). */
    private val columnsByTable = mutableMapOf<String, LinkedHashMap<String, RawColumn>>()

    /** Alle Spalten über ihre ERMaster-ID (bei Spaltengruppen nicht eindeutig: erste gewinnt). */
    private val columnsByErmId = mutableMapOf<String, RawColumn>()
    private val relations = mutableMapOf<String, RawRelation>()

    fun read(): ErmImportResult {
        val contents = root.child("contents")
        reportIgnored()
        readDictionary()
        readColumnGroups()

        val tableElements = contents?.children("table").orEmpty()
        tableElements.forEach(::readColumnsAndRelations)

        val tables = tableElements.map(::buildTable)
        val relationships = relations.values.mapNotNull(::buildRelationship)
        val notes = contents?.children("note").orEmpty().map { e ->
            Note(id = noteId(e.text("id")), text = e.text("text"), bounds = e.bounds(), color = e.color())
        }
        val diagram = Diagram(
            tables = tables,
            relationships = relationships,
            notes = notes,
            categories = readCategories(),
        )
        return ErmImportResult(diagram, warnings.distinct())
    }

    // ---------------------------------------------------------------- Lesen

    private fun reportIgnored() {
        val contents = root.child("contents")
        fun count(parent: Element?, tag: String) = parent?.children(tag)?.size ?: 0
        count(contents, "view").takeIf { it > 0 }?.let { warn("$it View(s) nicht übernommen (noch nicht unterstützt)") }
        count(contents, "image").takeIf { it > 0 }?.let { warn("$it eingefügte(s) Bild(er) nicht übernommen") }
        count(root.child("sequence_set"), "sequence").takeIf { it > 0 }?.let { warn("$it Sequenz(en) nicht übernommen") }
        count(root.child("trigger_set"), "trigger").takeIf { it > 0 }?.let { warn("$it Trigger nicht übernommen") }
        count(root.child("tablespace_set"), "tablespace").takeIf { it > 0 }?.let { warn("$it Tablespace(s) nicht übernommen") }
        count(root.child("test_data_list"), "test_data").takeIf { it > 0 }?.let { warn("$it Testdatensatz/-sätze nicht übernommen") }
        val commentConnections = contents?.childElements()?.sumOf { node ->
            node.child("connections")?.children("comment_connection")?.size ?: 0
        } ?: 0
        if (commentConnections > 0) warn("$commentConnections Notiz-Verbindung(en) nicht übernommen")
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
                        warn("Tabelle $tableName: unbekannte Spaltengruppe ${e.textContent.trim()}")
                    } else {
                        groupColumns.forEach { addColumn(it, tableId, columns, expandedFromGroup = true) }
                        warn("Tabelle $tableName: Spaltengruppe in normale Spalten aufgelöst")
                    }
                }
            }
        }
        columnsByTable[tableId] = columns

        // Beziehungen hängen in ERMaster am Ziel-Knoten (= Kindtabelle)
        table.child("connections")?.children("relation")?.forEach { r ->
            val ermId = r.text("id")
            relations[ermId] = RawRelation(ermId, r.text("source"), r.text("target"), r)
        }
    }

    private fun addColumn(e: Element, tableId: String, into: MutableMap<String, RawColumn>, expandedFromGroup: Boolean) {
        val ermId = e.text("id")
        // Spalten einer Gruppe stehen in jeder Tabelle mit derselben ID; neue ID daher je Tabelle eindeutig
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

    // ---------------------------------------------------------------- Auflösen (Semantik von NormalColumn)

    /**
     * Die Spalte, von der eine FK-Spalte Name, Typ und Kommentar erbt: für die erste Beziehung der Spalte
     * die referenzierte Spalte, die in der Elterntabelle dieser Beziehung liegt.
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

    /** Typ-ID und Typdaten; FK-Spalten übernehmen den Typ der referenzierten Spalte (serial → integer). */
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

    // ---------------------------------------------------------------- Modell bauen

    private fun buildTable(e: Element): Table {
        val tableId = tableId(e.text("id"))
        val name = trimmed(e.text("physical_name"), "Tabelle")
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
                    if (col == null) warn("Tabelle $name, Index ${ie.text("name")}: unbekannte Spalte ${ce.text("id")}")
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
            comment = comment(e.text("description"), e.text("logical_name"), name, "Tabelle $name"),
            columns = columns,
            primaryKeyName = e.text("primary_key_name").ifBlank { null },
            indexes = indexes,
            uniqueConstraints = uniqueConstraints,
            rawConstraints = listOf(e.text("constraint")).filter { it.isNotBlank() },
            rawOptions = e.text("option"),
            color = e.color(),
        )
    }

    private fun buildColumn(c: RawColumn, tableName: String): Column {
        val e = c.element
        val name = trimmed(name(c), "Tabelle $tableName, Spalte")
        val typeWord = typeWord(c)
        val sqlType = ErmSqlTypes.byId(typeWord.typeId)
        return Column(
            id = c.id,
            name = name,
            type = with(typeWord) {
                ErmTypes.format(typeId, length, decimal, array, arrayDimension, args, sqlType) { warn("Tabelle $tableName, Spalte $name: $it") }
            },
            notNull = e.text("not_null") == "true",
            primaryKey = e.text("primary_key") == "true",
            unique = e.text("unique_key") == "true",
            uniqueName = e.text("unique_key_name").ifBlank { null },
            default = ErmDefaults.convert(e.text("default_value"), typeWord.typeId, sqlType),
            rawConstraint = e.text("constraint"),
            collation = e.text("collation").ifBlank { null },
            comment = comment(description(c), logicalName(c), name, "Tabelle $tableName, Spalte $name"),
        )
    }

    /** Namen mit Leerraum am Rand (Tippfehler in ERMaster) werden bereinigt. */
    private fun trimmed(name: String, what: String): String {
        val result = name.trim()
        if (result != name) warn("$what \"$result\": Leerzeichen am Namensrand entfernt")
        return result
    }

    /** Logische Namen gibt es im neuen Modell nicht; weicht er ab, wird er an den Kommentar angehängt. */
    private fun comment(description: String, rawLogicalName: String, physicalName: String, where: String): String {
        val logicalName = rawLogicalName.trim()
        if (logicalName.isEmpty() || logicalName == physicalName.trim()) return description
        warn("$where: logischer Name \"$logicalName\" in den Kommentar übernommen")
        return if (description.isBlank()) logicalName else "$description\n(logischer Name: $logicalName)"
    }

    private fun buildRelationship(r: RawRelation): Relationship? {
        val e = r.element
        val parentId = tableId(r.sourceNodeErmId)
        val childId = tableId(r.targetNodeErmId)
        val childColumns = columnsByTable[childId]
        if (columnsByTable[parentId] == null || childColumns == null) {
            warn("Beziehung ${r.ermId}: Tabelle nicht gefunden, übersprungen")
            return null
        }
        val pairs = childColumns.values
            .filter { r.ermId in it.relationErmIds }
            .mapNotNull { child -> referencedColumnFor(child, r)?.let { ColumnPair(child.id, it.id) } }
        if (pairs.isEmpty()) warn("Beziehung ${r.ermId}: keine Fremdschlüsselspalten gefunden")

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
            // Relative Knickpunkte (Selbstbeziehungen) berechnet die Darstellung selbst
            bendpoints = e.children("bendpoint").filter { it.text("relative") != "true" }
                .map { Point(it.int("x") ?: 0, it.int("y") ?: 0) },
            parentAnchor = e.anchor("source_xp", "source_yp"),
            childAnchor = e.anchor("target_xp", "target_yp"),
        )
    }

    private fun readCategories(): List<Category> {
        val nodeIds = buildMap {
            root.child("contents")?.childElements().orEmpty().forEach { node ->
                val ermId = node.text("id")
                when (node.tagName) {
                    "table" -> put(ermId, tableId(ermId))
                    "note" -> put(ermId, noteId(ermId))
                }
            }
        }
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
)

private fun Element.bounds() = Bounds(
    x = int("x") ?: 0,
    y = int("y") ?: 0,
    // ERMaster speichert -1 für "automatische Größe"
    width = int("width")?.takeIf { it > 0 },
    height = int("height")?.takeIf { it > 0 },
)

/** ERMaster speichert -1 für "automatisch". */
private fun Element.anchor(xTag: String, yTag: String): Anchor? {
    val x = int(xTag) ?: -1
    val y = int(yTag) ?: -1
    return if (x < 0 || y < 0) null else Anchor(x.toDouble(), y.toDouble())
}

private fun Element.color(): Rgb? = child("color")?.let { Rgb(it.int("r") ?: 0, it.int("g") ?: 0, it.int("b") ?: 0) }

/** Typen formatieren wie ERMasters Format.formatType für PostgreSQL. */
internal object ErmTypes {
    private val placeholder = Regex("""\([a-z](,[a-z])?\)""")

    fun format(
        typeId: String, length: Int?, decimal: Int?, array: Boolean, arrayDimension: Int?, args: String,
        sqlType: ErmSqlType?, warn: (String) -> Unit,
    ): String {
        if (typeId.isBlank()) {
            warn("kein Typ angegeben")
            return ""
        }
        var type = when {
            sqlType == null -> typeId.trim() // z. B. jsonb aus erweiterten Installationen: unverändert übernehmen
            sqlType.postgres == null -> {
                warn("Typ \"$typeId\" hat keine PostgreSQL-Entsprechung, unverändert übernommen")
                typeId.trim()
            }
            else -> sqlType.postgres
        }
        if (length != null && decimal != null) {
            type = type.replace(Regex("""\(.,.\)"""), "($length,$decimal)")
                .replaceFirst(Regex("""\([a-z]\)"""), "($length)")
                .replaceFirst(Regex("""\([a-z]\)"""), "($decimal)")
        } else if (length != null) {
            type = type.replace(Regex("""\(.\)"""), "($length)")
        }
        if (placeholder.containsMatchIn(type)) {
            warn("Typ \"$type\" ohne Länge, Platzhalter entfernt")
            type = type.replace(placeholder, "")
        }
        if (array) type += "[]".repeat(arrayDimension ?: 1)
        if (sqlType?.needsArgs == true) type += "($args)"
        return type
    }
}

// Bewusst nur direkte Kinder; der Original-Loader sucht in allen Nachfahren (siehe Analyse 4.2, Punkt 5).
internal fun Element.childElements(): List<Element> {
    val nodes = childNodes
    return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
}

internal fun Element.children(tag: String): List<Element> = childElements().filter { it.tagName == tag }

internal fun Element.child(tag: String): Element? = children(tag).firstOrNull()

internal fun Element.text(tag: String): String = child(tag)?.textContent.orEmpty()

internal fun Element.texts(tag: String): List<String> = children(tag).map { it.textContent.trim() }

internal fun Element.int(tag: String): Int? = child(tag)?.textContent?.trim()?.toIntOrNull()
