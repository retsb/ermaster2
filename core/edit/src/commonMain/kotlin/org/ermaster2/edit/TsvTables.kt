package org.ermaster2.edit

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.AutoPlacement
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import org.ermaster2.model.Txt

/**
 * Tables and columns from tab-separated text, as copied from a spreadsheet: one row per column. New tables are created,
 * rows for existing tables add columns to them; existing columns stay unchanged.
 *
 * The first row is a header if it names at least two known fields (German, English or Japanese, any order, see [Field]);
 * otherwise the fields are in the order [DEFAULT_ORDER]. An empty table cell means the table of the row above;
 * rows before the first table name go to the table given as default (e.g. the selected one). Without a header a row without any tab may be a
 * table name, but also anything else that was in the clipboard (a link, a sentence): there only what looks like a name becomes a table.
 */
object TsvTables {

    enum class Field(vararg val names: String) {
        SCHEMA("schema", "スキーマ"),
        TABLE("tabelle", "table", "tabellenname", "table name", "tablename", "entität", "entity", "テーブル", "テーブル名", "エンティティ"),
        COLUMN(
            "spalte", "column", "spaltenname", "column name", "columnname", "name", "feld", "field", "physischer name", "physical name", "attribut", "attribute",
            "カラム", "カラム名", "列", "列名", "物理名", "項目名", "フィールド",
        ),
        LOGICAL_NAME("logischer name", "logical name", "bezeichnung", "label", "論理名", "論理名称"),
        TYPE("typ", "type", "datentyp", "data type", "datatype", "sql-typ", "sql type", "型", "データ型"),
        LENGTH("länge", "length", "größe", "size", "len", "長さ", "桁数", "サイズ"),
        SCALE("nachkommastellen", "dezimalstellen", "scale", "decimal", "decimals", "小数桁数", "小数桁", "小数点以下桁数"),
        NOT_NULL("nn", "not null", "notnull", "pflicht", "pflichtfeld", "required", "mandatory", "必須", "非null"),
        NULLABLE("nullable", "null", "null erlaubt", "optional", "null許可", "null 許可"),
        PRIMARY_KEY("pk", "primärschlüssel", "primary key", "primarykey", "schlüssel", "key", "主キー", "キー"),
        UNIQUE("unique", "eindeutig", "uq", "uk", "ユニーク", "一意"),
        DEFAULT("default", "standardwert", "vorgabe", "vorgabewert", "default value", "デフォルト", "デフォルト値", "初期値", "既定値"),
        COMMENT(
            "kommentar", "comment", "beschreibung", "description", "bemerkung", "remarks", "remark", "notiz", "note",
            "コメント", "備考", "説明",
        ),
        ;

        /** Column heading in the preview. */
        val label: String
            get() = when (this) {
                SCHEMA -> Txt.propertiesPanel.schema
                TABLE -> Txt.common.table
                COLUMN -> Txt.tsvTables.column
                LOGICAL_NAME -> Txt.tsvTables.logicalName
                TYPE -> Txt.common.type
                LENGTH -> Txt.tsvTables.length
                SCALE -> Txt.tsvTables.scale
                NOT_NULL -> "NOT NULL"
                NULLABLE -> Txt.tsvTables.nullable
                PRIMARY_KEY -> Txt.common.primaryKey
                UNIQUE -> Txt.tsvTables.unique
                DEFAULT -> Txt.propertiesPanel.defaultValue
                COMMENT -> Txt.common.comment
            }
    }

    /** Fields of text without a header row. */
    val DEFAULT_ORDER = listOf(Field.TABLE, Field.COLUMN, Field.TYPE, Field.NOT_NULL, Field.PRIMARY_KEY, Field.DEFAULT, Field.COMMENT)

    /** `orders`, `public.orders`, `Order-Items`, `顧客`, but no link and no sentence. */
    private val TABLE_NAME = Regex("""[\p{L}\p{N}_][\p{L}\p{M}\p{N}_$#-]*(\.[\p{L}\p{N}_][\p{L}\p{M}\p{N}_$#-]*)?""")

    private fun String.shortened() = if (length > 60) take(60) + "…" else this

    /** A table to create ([existingId] `null`) or to extend, with its new columns. */
    data class PlannedTable(val existingId: String?, val schema: String?, val name: String, val columns: List<Column>)

    data class Plan(
        /** Field of each column of the text; `null` = not recognized, ignored. */
        val fields: List<Field?>,
        val header: Boolean,
        val tables: List<PlannedTable>,
        /** Rows skipped or read with doubt, with their row number. */
        val messages: List<String>,
    ) {
        val newTables: Int get() = tables.count { it.existingId == null }
        val newColumns: Int get() = tables.sumOf { it.columns.size }
        val isEmpty: Boolean get() = tables.all { it.columns.isEmpty() } && newTables == 0
    }

    /** Reads [text] against [diagram]; [defaultTable] takes rows before the first table name. */
    fun plan(text: String, diagram: Diagram, defaultTable: String = ""): Plan {
        val config = DialectConfig.of(diagram.database)
        // row numbers count the empty rows too, as the spreadsheet shows them
        val numbered = rows(text).withIndex().filter { (_, row) -> row.any { it.isNotBlank() } }
        if (numbered.isEmpty()) return Plan(emptyList(), false, emptyList(), emptyList())
        val rows = numbered.map { it.value }
        val recognized = rows.first().map(::field)
        val header = recognized.count { it != null } >= 2 || (rows.first().size == 1 && recognized.single() != null)
        val fields = if (header) recognized.mapIndexed { i, f -> f.takeIf { recognized.indexOf(f) == i } } else DEFAULT_ORDER
        val messages = mutableListOf<String>()
        val tables = LinkedHashMap<String, PlannedTable>()
        fun key(schema: String?, name: String) = "${schema.orEmpty()}.$name".let { if (config.identifiers.caseInsensitive) it.lowercase() else it }

        val default = diagram.defaultSchema?.ifBlank { null }
        fun isDefault(schema: String?) = schema.equals(default, ignoreCase = config.identifiers.caseInsensitive)
        val existing = diagram.tables.groupBy { key(null, it.name) }

        /** The table the text means: the one in the schema; `public.a` also finds `a` where the diagram has no default schema. */
        fun existing(schema: String?, name: String): Table? {
            val found = config.inSchema(diagram, existing[key(null, name)].orEmpty(), schema)
            return if (schema != null || !config.features.schemas) found.firstOrNull() else found.firstOrNull { isDefault(diagram.schemaOf(it)) }
        }

        var current = defaultTable.trim()
        rows.forEachIndexed { index, row ->
            if (header && index == 0) return@forEachIndexed
            val line = numbered[index].index + 1
            fun note(text: String) { messages += Txt.tsvTables.atRow(line = line, text = text) }
            fun cell(f: Field) = fields.indexOf(f).takeIf { it >= 0 }?.let { row.getOrNull(it) }?.trim().orEmpty()
            fun flag(f: Field): Boolean? {
                val value = cell(f)
                if (value.isEmpty()) return null
                return yesNo(value) ?: run {
                    note(Txt.tsvTables.underNotUnderstoodYesNo(text = value, label = f.label))
                    false
                }
            }

            if (!header && row.size == 1 && !TABLE_NAME.matches(row.single().trim())) return@forEachIndexed note(Txt.tsvTables.notTableNameSkipped(text = row.single().trim().shortened()))
            cell(Field.TABLE).takeIf { it.isNotEmpty() }?.let { current = it }
            val columnName = cell(Field.COLUMN)
            if (current.isEmpty()) return@forEachIndexed note(Txt.tsvTables.noTableGivenSkipped)

            var schema = cell(Field.SCHEMA).ifEmpty { null }
            var tableName = current
            if (schema == null && config.features.schemas && tableName.count { it == '.' } == 1) {
                schema = tableName.substringBefore('.')
                tableName = tableName.substringAfter('.')
            }
            if (!config.features.schemas || isDefault(schema)) schema = null
            val target = existing(schema, tableName)
            val tableKey = target?.id ?: key(schema, tableName)
            if (target?.isView == true) return@forEachIndexed note(Txt.tsvTables.viewSkipped(tableName = tableName))
            val planned = tables.getOrPut(tableKey) { PlannedTable(target?.id, schema, target?.name ?: tableName, emptyList()) }
            if (columnName.isEmpty()) {
                // a row with a table name only creates the table
                if (cell(Field.TYPE).isNotEmpty()) note(Txt.tsvTables.noColumnNameSkipped)
                return@forEachIndexed
            }

            fun sameName(a: String) = if (config.identifiers.caseInsensitive) a.equals(columnName, ignoreCase = true) else a == columnName
            if (target?.columns?.any { sameName(it.name) } == true) {
                return@forEachIndexed note(Txt.tsvTables.existsAlreadyStaysUnchanged(plannedName = planned.name, columnName = columnName))
            }
            if (planned.columns.any { sameName(it.name) }) {
                return@forEachIndexed note(Txt.tsvTables.appearsTwiceSkipped(plannedName = planned.name, columnName = columnName))
            }
            val primaryKey = flag(Field.PRIMARY_KEY) == true
            val notNull = flag(Field.NOT_NULL) ?: flag(Field.NULLABLE)?.not() ?: false
            val column = Column(
                id = DiagramEdits.newId("c"),
                name = columnName,
                type = type(cell(Field.TYPE), cell(Field.LENGTH), cell(Field.SCALE)),
                notNull = notNull || primaryKey,
                primaryKey = primaryKey,
                unique = flag(Field.UNIQUE) == true && !primaryKey,
                default = defaultOf(cell(Field.DEFAULT)),
                comment = listOf(cell(Field.LOGICAL_NAME), cell(Field.COMMENT)).filter { it.isNotEmpty() }.joinToString("\n"),
            )
            tables[tableKey] = planned.copy(columns = planned.columns + column)
        }
        return Plan(fields, header, tables.values.toList(), messages)
    }

    /** Applies [plan]: new tables below the diagram, new columns at the end of existing tables. Returns the IDs of all tables touched. */
    fun apply(d: Diagram, plan: Plan): Pair<Diagram, Set<String>> {
        var result = d
        val created = mutableSetOf<String>()
        val touched = mutableSetOf<String>()
        for (p in plan.tables) {
            if (p.existingId != null) {
                if (p.columns.isEmpty()) continue
                result = DiagramEdits.updateTable(result, p.existingId) { it.copy(columns = it.columns + p.columns) }
                touched += p.existingId
            } else {
                val table = Table(DiagramEdits.newId("t"), p.name, Bounds(0, 0), schema = p.schema, columns = p.columns)
                result = result.copy(tables = result.tables + table)
                created += table.id
            }
        }
        return AutoPlacement.place(result, created) to touched + created
    }

    /** Field named by a header cell. */
    fun field(cell: String): Field? {
        val name = cell.trim().lowercase().replace(Regex("""[\s_\-]+"""), " ").trim(' ', ':', '?', '*', '.')
        return Field.entries.firstOrNull { name in it.names }
    }

    /** `x`, `ja`, `yes`, `1`, `✓`, `○` … and `nein`, `no`, `0`, `-`, `×` …; `null` = neither. */
    fun yesNo(value: String): Boolean? = when (value.trim().lowercase()) {
        "x", "✓", "✔", "ja", "j", "yes", "y", "true", "wahr", "1", "nn", "not null", "pk", "p", "primary key", "u", "uq", "unique", "*",
        "○", "◯", "〇", "●", "◎", "はい", "有", "あり", "必須" -> true
        "nein", "n", "no", "false", "falsch", "0", "-", "null", "×", "✕", "いいえ", "無", "なし", "－", "ー" -> false
        else -> null
    }

    private fun type(type: String, length: String, scale: String): String {
        if (type.isEmpty() || '(' in type || length.isEmpty()) return type
        return if (scale.isEmpty()) "$type($length)" else "$type($length,$scale)"
    }

    /** `'text'` and plain words are values; numbers, function calls, `CURRENT_…`, `true`/`false` and casts are expressions. */
    private fun defaultOf(value: String): ColumnDefault? {
        if (value.isEmpty()) return null
        if (value.length >= 2 && value.startsWith("'") && value.endsWith("'")) return ColumnDefault.Literal(value.substring(1, value.length - 1).replace("''", "'"))
        val expression = value.toDoubleOrNull() != null || '(' in value || "::" in value ||
            value.lowercase() in setOf("true", "false", "null") || value.uppercase().startsWith("CURRENT_")
        return if (expression) ColumnDefault.Expression(value) else ColumnDefault.Literal(value)
    }

    /** Rows and cells; cells in double quotes may contain tabs, line breaks and doubled quotes (as spreadsheets copy them). */
    fun rows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var i = 0
        var quoted = false
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                quoted && c == '"' -> quoted = false
                quoted -> cell.append(c)
                c == '"' && cell.isEmpty() -> quoted = true
                c == '\t' -> { row += cell.toString(); cell.clear() }
                c == '\r' -> Unit
                c == '\n' -> { row += cell.toString(); cell.clear(); rows += row; row = mutableListOf() }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row }
        return rows
    }
}
