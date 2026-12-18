package org.ermaster2.dbimport

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.Bounds
import org.ermaster2.model.Cardinality
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import org.ermaster2.model.tr
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.Driver
import java.util.Properties

/** Result of reading a database: the model (all tables at 0,0 – arrange them afterwards) and notes for the user. */
data class DbImportResult(val diagram: Diagram, val warnings: List<String>)

/**
 * Reads the schema of a SQLite database file into a model for SQLite.
 *
 * The structure comes from SQLite itself (`pragma_table_list`, `pragma_table_xinfo`, `pragma_index_list`,
 * `pragma_foreign_key_list`); what SQLite does not report is read from the stored `CREATE` text: comments
 * (`--` inside `CREATE TABLE`, as ERMaster2 writes them), `AUTOINCREMENT`, collations, CHECK constraints,
 * generated columns, constraint names, index expressions and `WHERE`. The file is opened read-only.
 */
object SqliteImporter {

    private val HEADER = "SQLite format 3\u0000".toByteArray()

    /** Opens [path] read-only with [driver] (see [JdbcDrivers]). */
    fun import(path: Path, driver: Driver): DbImportResult {
        val head = Files.newInputStream(path).use { it.readNBytes(HEADER.size) }
        require(head.contentEquals(HEADER)) {
            tr("„${path.fileName}“ ist keine SQLite-Datenbank.", "“${path.fileName}” is not a SQLite database.")
        }
        // open_mode 1 = SQLITE_OPEN_READONLY
        val properties = Properties().apply { setProperty("open_mode", "1") }
        val connection = driver.connect("jdbc:sqlite:" + path.toAbsolutePath(), properties)
            ?: error("${driver.javaClass.name}: no SQLite driver")
        return connection.use(::import)
    }

    fun import(connection: Connection): DbImportResult = Reader(connection).read()

    private class Reader(val db: Connection) {
        private val warnings = mutableListOf<String>()
        private var nextId = 0
        private fun id(prefix: String) = prefix + ++nextId

        private fun warn(de: String, en: String) {
            warnings += tr(de, en)
        }

        private fun <T> query(sql: String, vararg args: Any?, row: (java.sql.ResultSet) -> T): List<T> =
            db.prepareStatement(sql).use { st ->
                args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
                st.executeQuery().use { rs -> buildList { while (rs.next()) add(row(rs)) } }
            }

        fun read(): DbImportResult {
            val schema = query("SELECT type, name, tbl_name, sql FROM sqlite_schema ORDER BY rowid") {
                SchemaEntry(it.getString(1), it.getString(2), it.getString(3), it.getString(4).orEmpty())
            }
            // type: table, view, shadow (internal tables of a virtual table) or virtual
            val kinds = query("SELECT name, type, wr, strict FROM pragma_table_list WHERE schema = 'main'") {
                it.getString(1) to Triple(it.getString(2), it.getInt(3) == 1, it.getInt(4) == 1)
            }.toMap()

            val read = mutableListOf<ReadTable>()
            for (e in schema.filter { it.type == "table" || it.type == "view" }) {
                if (DialectConfig.of(Database.SQLITE).identifiers.internalPrefix?.let { e.name.startsWith(it, ignoreCase = true) } == true) continue
                val (kind, withoutRowid, strict) = kinds[e.name] ?: continue
                when (kind) {
                    "shadow" -> continue
                    "virtual" -> warn(
                        "Virtuelle Tabelle „${e.name}“ wird nicht übernommen (ERMaster2 bildet nur normale Tabellen ab).",
                        "Virtual table “${e.name}” is not taken over (ERMaster2 models plain tables only).",
                    )
                    "view" -> read += ReadTable(view(e), e)
                    else -> read += table(e, strict, withoutRowid)
                }
            }
            val byName = read.associateBy { it.table.name.lowercase() }
            val relationships = read.filter { !it.table.isView }.flatMap { foreignKeys(it, byName) }
            val tables = read.map { it.table }

            val triggers = schema.filter { it.type == "trigger" }
            if (triggers.isNotEmpty()) warn(
                "${triggers.size} Trigger nicht übernommen (ERMaster2 bildet keine Trigger ab): ${triggers.joinToString(", ") { it.name }}",
                "${triggers.size} trigger(s) not taken over (ERMaster2 does not model triggers): ${triggers.joinToString(", ") { it.name }}",
            )
            return DbImportResult(Diagram(tables = tables, relationships = relationships, database = Database.SQLITE), warnings)
        }

        // ------------------------------------------------------------ Tables

        private fun table(e: SchemaEntry, strict: Boolean, withoutRowid: Boolean): ReadTable {
            val text = CreateTableText.parse(e.sql)
            val infos = query("SELECT name, type, \"notnull\", dflt_value, pk FROM pragma_table_xinfo(?)", e.name) {
                ColumnInfo(it.getString(1), it.getString(2).orEmpty(), it.getInt(3) == 1, it.getString(4), it.getInt(5))
            }
            val columnTexts = if (text.columns.size == infos.size) text.columns else {
                warn("Tabelle „${e.name}“: CREATE-Text nicht vollständig gelesen; Kommentare und Constraint-Namen fehlen eventuell.",
                    "Table “${e.name}”: CREATE text not fully read; comments and constraint names may be missing.")
                infos.map { ColumnText() }
            }
            val pkNames = infos.filter { it.pk > 0 }.sortedBy { it.pk }.map { it.name }
            if (pkNames != infos.filter { it.pk > 0 }.map { it.name }) warn(
                "Tabelle „${e.name}“: Der Primärschlüssel (${pkNames.joinToString(", ")}) hat eine andere Reihenfolge als die Spalten; übernommen wird die Spaltenreihenfolge.",
                "Table “${e.name}”: the primary key (${pkNames.joinToString(", ")}) is ordered differently from the columns; the column order is used.",
            )

            val indexes = query("SELECT name, \"unique\", origin, partial FROM pragma_index_list(?) ORDER BY seq DESC", e.name) {
                IndexInfo(it.getString(1), it.getInt(2) == 1, it.getString(3), it.getInt(4) == 1)
            }
            val indexColumns = indexes.associate { i ->
                // expression elements have no name: such an index does not make columns unique
                i.name to query("SELECT name FROM pragma_index_info(?) ORDER BY seqno", i.name) { it.getString(1) }
            }
            val uniqueSets = indexes.filter { it.origin == "u" }.map { i -> indexColumns.getValue(i.name).map { it.orEmpty() } }
            val singleUnique = uniqueSets.filter { it.size == 1 }.map { it.single().lowercase() }.toSet()

            val columns = infos.zip(columnTexts) { info, ct ->
                Column(
                    id = id("c"),
                    name = info.name,
                    type = ct.type ?: info.type,
                    notNull = info.notNull,
                    primaryKey = info.pk > 0,
                    unique = info.name.lowercase() in singleUnique,
                    uniqueName = ct.uniqueName ?: text.uniqueNames[listOf(info.name.lowercase())],
                    default = info.default?.let(::defaultOf),
                    rawConstraint = ct.raw.joinToString(" "),
                    collation = ct.collation,
                    comment = ct.comment,
                    identity = Identity.AUTOINCREMENT.takeIf { ct.autoincrement },
                )
            }
            val byName = columns.associateBy { it.name.lowercase() }
            val uniqueConstraints = uniqueSets.filter { it.size > 1 }.map { set ->
                UniqueConstraint(id("u"), text.uniqueNames[set.map { it.lowercase() }], set.mapNotNull { byName[it.lowercase()]?.id })
            }
            val sqlOf = schemaSql(e.name)
            val modelIndexes = indexes.filter { it.origin == "c" }.mapNotNull { i ->
                val sql = sqlOf[i.name] ?: return@mapNotNull null
                index(i, sql, byName, e.name)
            }
            val table = Table(
                id = id("t"), name = e.name, bounds = Bounds(0, 0), comment = text.comment, columns = columns,
                primaryKeyName = text.primaryKeyName ?: columnTexts.firstNotNullOfOrNull { it.primaryKeyName },
                indexes = modelIndexes, uniqueConstraints = uniqueConstraints,
                checkConstraints = text.checks.map { (name, expression) -> CheckConstraint(id("k"), name, expression) },
                rawConstraints = text.raw, strict = strict, withoutRowid = withoutRowid,
            )
            val fkNames = text.foreignKeyNames + columnTexts.zip(infos).mapNotNull { (ct, info) ->
                ct.foreignKeyName?.let { listOf(info.name.lowercase()) to it }
            }
            return ReadTable(table, e, fkNames.toMap(), uniqueSets.map { s -> s.map { it.lowercase() }.toSet() } +
                listOfNotNull(pkNames.map { it.lowercase() }.toSet().takeIf { it.isNotEmpty() }) +
                indexes.filter { it.origin == "c" && it.unique && !it.partial }.map { indexColumns.getValue(it.name) }
                    .filter { names -> names.none { it == null } }.map { names -> names.map { it!!.lowercase() }.toSet() })
        }

        private fun schemaSql(table: String): Map<String, String> =
            query("SELECT name, sql FROM sqlite_schema WHERE type = 'index' AND tbl_name = ? AND sql IS NOT NULL", table) {
                it.getString(1) to it.getString(2)
            }.toMap()

        /** `CREATE [UNIQUE] INDEX … ON t (elements) [WHERE …]`: elements are columns or expressions, with DESC. */
        private fun index(info: IndexInfo, sql: String, columns: Map<String, Column>, table: String): Index? {
            val tokens = SqlTokens.tokenize(sql).filter { !it.isComment }
            val on = tokens.indexOfFirst { it.isWord("ON") }
            val open = (on until tokens.size).firstOrNull { tokens[it].isSymbol("(") } ?: return null
            val close = SqlTokens.closing(tokens, open)
            val elements = SqlTokens.splitTopLevel(tokens.subList(open + 1, close)).map { element ->
                var code = element
                val descending = code.lastOrNull()?.isWord("DESC") == true
                if (descending || code.lastOrNull()?.isWord("ASC") == true) code = code.dropLast(1)
                val single = code.singleOrNull()?.takeIf { it.kind == Token.Kind.WORD || it.kind == Token.Kind.QUOTED }
                val column = single?.let { columns[it.name.lowercase()] }
                if (column != null) IndexColumn(column.id, descending)
                else IndexColumn(null, descending, expression = stripParentheses(SqlTokens.text(sql, code)))
            }
            val rest = tokens.drop(close + 1).filter { !it.isSymbol(";") }
            val where = if (rest.firstOrNull()?.isWord("WHERE") == true) SqlTokens.text(sql, rest.drop(1)) else null
            if (info.partial && where == null) warn("Index „${info.name}“ ($table): WHERE nicht gelesen.", "Index “${info.name}” ($table): WHERE not read.")
            return Index(id("i"), info.name, unique = info.unique, columns = elements, where = where)
        }

        // ------------------------------------------------------------ Views

        private fun view(e: SchemaEntry): Table {
            val tokens = SqlTokens.tokenize(e.sql).filter { !it.isComment }
            // CREATE [TEMP] VIEW [IF NOT EXISTS] name [(columns)] AS select
            val viewWord = tokens.indexOfFirst { it.isWord("VIEW") }
            var k = viewWord + 1
            if (tokens.getOrNull(k)?.isWord("IF") == true) k += 3
            k++ // name
            if (tokens.getOrNull(k)?.isSymbol(".") == true) k += 2
            if (tokens.getOrNull(k)?.isSymbol("(") == true) {
                warn("View „${e.name}“: Die Spaltenliste hinter dem Namen wird nicht übernommen; die Spalten heißen wie in der Abfrage.",
                    "View “${e.name}”: the column list after the name is not taken over; the columns are named as in the query.")
                k = SqlTokens.closing(tokens, k) + 1
            }
            val query = tokens.getOrNull(k)?.takeIf { it.isWord("AS") }?.let { e.sql.substring(it.end).trim().removeSuffix(";").trim() }.orEmpty()
            val columns = query("SELECT name, type FROM pragma_table_xinfo(?)", e.name) { Column(id("c"), it.getString(1), it.getString(2).orEmpty()) }
            return Table(id("t"), e.name, Bounds(0, 0), columns = columns, view = ViewDefinition(query))
        }

        // ------------------------------------------------------------ Foreign keys

        private fun foreignKeys(child: ReadTable, tables: Map<String, ReadTable>): List<Relationship> {
            val rows = query("SELECT id, seq, \"table\", \"from\", \"to\", on_update, on_delete FROM pragma_foreign_key_list(?)", child.entry.name) {
                ForeignKeyRow(it.getInt(1), it.getInt(2), it.getString(3), it.getString(4), it.getString(5), it.getString(6), it.getString(7))
            }
            return rows.groupBy { it.id }.toSortedMap().values.reversed().mapNotNull { group ->
                val fk = group.sortedBy { it.seq }
                val parent = tables[fk.first().table.lowercase()]?.takeIf { !it.table.isView }
                if (parent == null) {
                    warn("Fremdschlüssel von „${child.table.name}“ auf „${fk.first().table}“ nicht übernommen: Tabelle gibt es nicht.",
                        "Foreign key from “${child.table.name}” to “${fk.first().table}” not taken over: no such table.")
                    return@mapNotNull null
                }
                val parentColumns = if (fk.all { it.to == null }) parent.table.primaryKey.map { it.name } else fk.map { it.to.orEmpty() }
                val pairs = fk.zip(parentColumns).map { (row, to) ->
                    child.table.columns.firstOrNull { it.name.equals(row.from, ignoreCase = true) } to
                        parent.table.columns.firstOrNull { it.name.equals(to, ignoreCase = true) }
                }
                if (pairs.size != fk.size || pairs.any { it.first == null || it.second == null }) {
                    warn("Fremdschlüssel von „${child.table.name}“ auf „${parent.table.name}“ nicht übernommen: Spalten passen nicht.",
                        "Foreign key from “${child.table.name}” to “${parent.table.name}” not taken over: columns do not match.")
                    return@mapNotNull null
                }
                val childColumns = pairs.map { it.first!! }
                val names = childColumns.map { it.name.lowercase() }
                Relationship(
                    id = id("r"),
                    name = child.foreignKeyNames[names],
                    parentTableId = parent.table.id,
                    childTableId = child.table.id,
                    columns = pairs.map { ColumnPair(it.first!!.id, it.second!!.id) },
                    onUpdate = action(fk.first().onUpdate),
                    onDelete = action(fk.first().onDelete),
                    parentCardinality = if (childColumns.all { it.notNull }) Cardinality.ONE else Cardinality.ZERO_OR_ONE,
                    childCardinality = if (names.toSet() in child.uniqueSets) Cardinality.ZERO_OR_ONE else Cardinality.ZERO_OR_MANY,
                )
            }
        }

        /** `NO ACTION` is the default and stays unset. */
        private fun action(sql: String?) = sql?.let(ReferentialAction::parse)?.takeIf { it != ReferentialAction.NO_ACTION }
    }

    /** `'text'` becomes a value, anything else an expression (outer parentheses removed). */
    internal fun defaultOf(sql: String): ColumnDefault {
        val tokens = SqlTokens.tokenize(sql)
        tokens.singleOrNull()?.takeIf { it.kind == Token.Kind.STRING }?.let { return ColumnDefault.Literal(it.name) }
        return ColumnDefault.Expression(stripParentheses(sql.trim()))
    }

    /** `(x)` → `x` if the parentheses enclose the whole text. */
    internal fun stripParentheses(sql: String): String {
        val tokens = SqlTokens.tokenize(sql)
        return if (tokens.size >= 2 && tokens.first().isSymbol("(") && SqlTokens.closing(tokens, 0) == tokens.lastIndex) {
            sql.substring(tokens.first().end, tokens.last().start).trim()
        } else sql
    }

    private data class SchemaEntry(val type: String, val name: String, val table: String, val sql: String)
    private data class ColumnInfo(val name: String, val type: String, val notNull: Boolean, val default: String?, val pk: Int)
    private data class IndexInfo(val name: String, val unique: Boolean, val origin: String, val partial: Boolean)
    private data class ForeignKeyRow(
        val id: Int, val seq: Int, val table: String, val from: String, val to: String?, val onUpdate: String?, val onDelete: String?,
    )

    /** A table read so far, with what its foreign keys need: constraint names and unique column sets (lower case). */
    private class ReadTable(
        val table: Table,
        val entry: SchemaEntry,
        val foreignKeyNames: Map<List<String>, String> = emptyMap(),
        val uniqueSets: List<Set<String>> = emptyList(),
    )
}
