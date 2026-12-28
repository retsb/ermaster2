package org.ermaster2.sqlite

import org.ermaster2.dialect.Dialect
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.OwnSql
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.Relationship
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.Txt

/**
 * Generates SQLite DDL from the model.
 *
 * Differences to PostgreSQL: foreign keys are part of `CREATE TABLE` (SQLite has no `ALTER TABLE … ADD CONSTRAINT`;
 * a table may reference one that is created later), there are no schemas and no `COMMENT ON`: comments become
 * `--` comments inside `CREATE TABLE`, which SQLite keeps in `sqlite_schema` (views and indexes: a `--` line before them). `AUTOINCREMENT` needs the primary key
 * on the column itself. What SQLite cannot do (schemas, index methods, INCLUDE, DEFERRABLE unique …) is left out;
 * the model check reports it.
 */
object SqliteDdlGenerator {

    private val config = DialectConfig.of(Database.SQLITE)
    private val naming = config.naming

    fun generate(diagram: Diagram, options: DdlOptions = diagram.exportOptions): String = Writer(diagram, options).write()

    private class Writer(val diagram: Diagram, val o: DdlOptions) {
        private val tables = diagram.tables.filter { !it.isView }.sortedBy { it.name.lowercase() }

        /** In diagram order, since a view may use another view. */
        private val views = diagram.tables.filter { it.isView }
        private val tablesById = tables.associateBy { it.id }
        private val foreignKeys = diagram.relationships.groupBy { it.childTableId }
        private val out = StringBuilder()

        fun write(): String {
            if (o.foreignKeys && diagram.relationships.any { foreignKey(it) != null }) {
                line(Txt.sqliteDdlGenerator.sqliteChecksForeignKeysOnly)
                line("PRAGMA foreign_keys = ON;")
                line()
            }
            if (o.dropTables) section(Txt.common.dropTables) {
                views.asReversed().forEach { line("DROP VIEW IF EXISTS ${q(it.name)};") }
                dropOrder().forEach { line("DROP TABLE IF EXISTS ${q(it.name)};") }
            }
            ownSql(SqlPosition.BEFORE_TABLES)
            section(Txt.common.tablesSection) { tables.forEach { createTable(it); line() } }
            val indexes = tables.flatMap { t -> t.indexes.mapNotNull { createIndex(t, it) } }
            if (o.indexes && indexes.isNotEmpty()) section(Txt.common.indexes) { indexes.forEach(::line) }
            ownSql(SqlPosition.BEFORE_VIEWS)
            if (views.isNotEmpty()) section(Txt.common.viewsSection) { views.forEach(::createView) }
            ownSql(SqlPosition.AT_END)
            return out.toString()
        }

        /** Child tables before their parents, so that dropping does not trip over foreign keys; cycles keep name order. */
        private fun dropOrder(): List<Table> {
            val parents = diagram.relationships.filter { it.parentTableId != it.childTableId }.groupBy({ it.childTableId }, { it.parentTableId })
            val done = linkedSetOf<String>()
            val visiting = mutableSetOf<String>()
            fun visit(id: String) {
                if (id in done || !visiting.add(id)) return
                parents[id].orEmpty().filter { it in tablesById }.forEach(::visit)
                done += id
            }
            tables.forEach { visit(it.id) }
            return done.map { tablesById.getValue(it) }.asReversed()
        }

        private fun ownSql(position: SqlPosition) {
            if (o.ownSql) out.append(OwnSql.section(diagram, position))
        }

        private fun section(title: String, body: () -> Unit) {
            line("/* $title */")
            line()
            body()
            line()
        }

        private fun line(text: String = "") {
            out.append(text).append('\n')
        }

        // ------------------------------------------------------------ CREATE TABLE

        private fun createTable(t: Table) {
            /** Items of the table with their comment (written behind the item). */
            val items = mutableListOf<Pair<String, String>>()
            val autoincrement = t.primaryKey.singleOrNull()?.takeIf { it.identity == Identity.AUTOINCREMENT }
            for (c in t.columns) {
                val parts = mutableListOf(q(c.name))
                c.type.trim().takeIf { it.isNotEmpty() }?.let { parts += it }
                if (c == autoincrement) parts += "PRIMARY KEY AUTOINCREMENT"
                c.collation?.takeIf { it.isNotBlank() }?.let { parts += "COLLATE ${q(it)}" }
                c.default?.let { parts += "DEFAULT ${defaultSql(it)}" }
                if (c.notNull) parts += "NOT NULL"
                if (c.unique) parts += (c.uniqueName?.let { "CONSTRAINT ${q(it)} " } ?: "") + "UNIQUE"
                c.rawConstraint.trim().takeIf { it.isNotEmpty() }?.let { parts += it }
                items += parts.joinToString(" ") to c.comment
            }
            if (t.primaryKey.isNotEmpty() && autoincrement == null) {
                items += constraintPrefix(t.primaryKeyName) + "PRIMARY KEY (${t.primaryKey.joinToString(", ") { q(it.name) }})" to ""
            }
            for (u in t.uniqueConstraints) {
                val cols = u.columnIds.mapNotNull { t.column(it)?.name }
                if (cols.isNotEmpty()) items += constraintPrefix(u.name) + "UNIQUE (${cols.joinToString(", ") { q(it) }})" to ""
            }
            for (c in t.checkConstraints) {
                if (c.expression.isNotBlank()) items += constraintPrefix(c.name) + "CHECK (${c.expression.trim()})" to ""
            }
            items += t.rawConstraints.map { it.trim() }.filter { it.isNotEmpty() }.map { it to "" }
            if (o.foreignKeys) {
                foreignKeys[t.id].orEmpty().sortedBy { it.name.orEmpty() }
                    .mapNotNull { foreignKey(it) }.forEach { items += it to "" }
            }

            line("CREATE TABLE ${q(t.name)}")
            line("(")
            if (o.comments && t.comment.isNotBlank()) line("\t" + comment(t.comment))
            items.forEachIndexed { i, (item, note) ->
                val text = "\t" + item + (if (i < items.lastIndex) "," else "")
                line(if (o.comments && note.isNotBlank()) "$text ${comment(note)}" else text)
            }
            val options = listOfNotNull("STRICT".takeIf { t.strict }, "WITHOUT ROWID".takeIf { t.withoutRowid }, t.rawOptions.trim().ifEmpty { null })
            line(")" + (if (options.isEmpty()) "" else " " + options.joinToString(", ")) + ";")
        }

        /** Comment on one line, behind `--` (line breaks become spaces). */
        private fun comment(text: String) = "-- " + text.trim().replace(Regex("""\s*\R\s*"""), " ")

        // ------------------------------------------------------------ Views, foreign keys, indexes

        private fun createView(v: Table) {
            val sql = v.view!!.sql.trim().removeSuffix(";").trimEnd()
            if (sql.isEmpty()) {
                line(Txt.common.viewNoQuerySkipped(qualifiedName = q(v.name)))
            } else {
                if (o.comments && v.comment.isNotBlank()) line(comment(v.comment))
                line("CREATE VIEW ${q(v.name)} AS")
                line("$sql;")
            }
            line()
        }

        private fun foreignKey(r: Relationship): String? {
            val child = tablesById[r.childTableId] ?: return null
            val parent = tablesById[r.parentTableId] ?: return null
            val pairs = r.columns.mapNotNull { p ->
                val c = child.column(p.childColumnId) ?: return@mapNotNull null
                val pc = parent.column(p.parentColumnId) ?: return@mapNotNull null
                c to pc
            }
            if (pairs.isEmpty()) return null
            return buildString {
                append(constraintPrefix(r.name))
                append("FOREIGN KEY (").append(pairs.joinToString(", ") { q(it.first.name) }).append(")")
                append(" REFERENCES ").append(q(parent.name))
                append(" (").append(pairs.joinToString(", ") { q(it.second.name) }).append(")")
                r.onUpdate?.let { append(" ON UPDATE ").append(it.sql) }
                r.onDelete?.let { append(" ON DELETE ").append(it.sql) }
            }
        }

        private fun createIndex(t: Table, i: Index): String? {
            val elements = i.columns.mapNotNull { ic ->
                val target = ic.expression?.trim()?.takeIf { it.isNotEmpty() }?.let { "($it)" }
                    ?: ic.columnId?.let { t.column(it) }?.let { q(it.name) }
                    ?: return@mapNotNull null
                target + if (ic.descending) " DESC" else ""
            }
            if (elements.isEmpty()) return null
            return buildString {
                if (o.comments && i.comment.isNotBlank()) append(comment(i.comment)).append('\n')
                append("CREATE ").append(if (i.unique) "UNIQUE " else "").append("INDEX ")
                append(q(i.name)).append(" ON ").append(q(t.name))
                append(" (").append(elements.joinToString(", ")).append(")")
                i.where?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" WHERE ").append(it) }
                append(";")
            }
        }
    }

    private fun q(name: String) = naming.quote(name)

    private fun constraintPrefix(name: String?) = name?.takeIf { it.isNotBlank() }?.let { "CONSTRAINT ${q(it)} " } ?: ""

    /** Literals as strings; expressions in parentheses, as SQLite requires for anything but a literal. */
    fun defaultSql(d: ColumnDefault): String = when (d) {
        is ColumnDefault.Literal -> naming.literal(d.value)
        is ColumnDefault.Expression -> d.sql.trim().let { if (it.startsWith("(") && it.endsWith(")")) it else "($it)" }
    }
}

/** SQLite: configuration `sqlite.json` and [SqliteDdlGenerator]. */
object SqliteDialect : Dialect {
    override val config: DialectConfig = DialectConfig.of(Database.SQLITE)
    override fun generate(diagram: Diagram, options: DdlOptions): String = SqliteDdlGenerator.generate(diagram, options)
}
