package org.ermaster2.h2

import org.ermaster2.dialect.Dialect
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.OwnSql
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.Relationship
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.Txt

/**
 * Generates DDL for H2 2.x in its native mode (no compatibility mode).
 *
 * Structure as for PostgreSQL, but schemas come before dropping (H2 refuses `DROP … IF EXISTS` in a schema that does not
 * exist): tables (with primary keys, unique and check constraints), indexes, foreign keys via
 * `ALTER TABLE` (so that the order of the tables does not matter), views and comments. Names without quotes are stored
 * in upper case by H2, so lower-case names stay unquoted. What H2 lacks (collations, `INCLUDE`, partial and expression
 * indexes, operator classes, index options, deferrable constraints) is left out; the model check reports it.
 * References to missing columns or tables are skipped.
 */
object H2DdlGenerator {

    fun generate(diagram: Diagram, options: DdlOptions = diagram.exportOptions): String = Writer(diagram.withSchemasResolved(), options).write()

    private val config = DialectConfig.of(Database.H2)

    private class Writer(val diagram: Diagram, val o: DdlOptions) {
        private val tables = diagram.tables.filter { !it.isView }.sortedWith(compareBy({ it.schema.orEmpty() }, { it.name }))

        /** In diagram order, since a view may use another view. */
        private val views = diagram.tables.filter { it.isView }
        private val tablesById = diagram.tables.filter { !it.isView }.associateBy { it.id }
        private val out = StringBuilder()

        fun write(): String {
            // schemas first: DROP … IF EXISTS fails in H2 when the schema does not exist
            val schemas = config.schemasToCreate(tables + views)
            if (o.createSchemas && schemas.isNotEmpty()) section(Txt.common.schemasSection) {
                schemas.forEach { line("CREATE SCHEMA IF NOT EXISTS ${quoteIdentifier(it)};") }
            }
            if (o.dropTables) section(Txt.common.dropTables) {
                views.asReversed().forEach { line("DROP VIEW IF EXISTS ${it.qualifiedName()} CASCADE;") }
                tables.asReversed().forEach { line("DROP TABLE IF EXISTS ${it.qualifiedName()} CASCADE;") }
            }
            ownSql(SqlPosition.BEFORE_TABLES)
            section(Txt.common.tablesSection) { tables.forEach { createTable(it); line() } }

            val indexes = tables.flatMap { t -> t.indexes.mapNotNull { createIndex(t, it) } }
            if (o.indexes && indexes.isNotEmpty()) section(Txt.common.indexes) { indexes.forEach(::line) }
            val relationships = diagram.relationships.mapNotNull { r -> foreignKey(r)?.let { r to it } }
                .sortedWith(compareBy({ tablesById.getValue(it.first.childTableId).name }, { it.first.name.orEmpty() }))
            if (o.foreignKeys && relationships.isNotEmpty()) section(Txt.common.foreignKeys) {
                relationships.forEach { (_, sql) -> out.append(sql).append("\n\n") }
            }
            ownSql(SqlPosition.BEFORE_VIEWS)
            if (views.isNotEmpty()) section(Txt.common.viewsSection) { views.forEach(::createView) }
            if (o.comments) {
                val comments = tables.flatMap(::comments) + views.filter { it.view!!.sql.isNotBlank() }.flatMap(::comments)
                if (comments.isNotEmpty()) section(Txt.common.comments) { comments.forEach(::line) }
            }
            ownSql(SqlPosition.AT_END)
            return out.toString()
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
            val items = mutableListOf<String>()
            for (c in t.columns) {
                val parts = mutableListOf(quoteIdentifier(c.name), c.type.trim())
                c.identity?.let { parts += it.sql }
                c.default?.let { parts += "DEFAULT ${defaultSql(it)}" }
                if (c.notNull) parts += "NOT NULL"
                if (c.unique) parts += constraintPrefix(c.uniqueName) + "UNIQUE"
                c.rawConstraint.trim().takeIf { it.isNotEmpty() }?.let { parts += it }
                items += parts.joinToString(" ")
            }
            if (t.primaryKey.isNotEmpty()) {
                items += constraintPrefix(t.primaryKeyName) + "PRIMARY KEY (${t.primaryKey.joinToString(", ") { quoteIdentifier(it.name) }})"
            }
            for (u in t.uniqueConstraints) {
                val cols = u.columnIds.mapNotNull { t.column(it)?.name }
                if (cols.isEmpty()) continue
                items += constraintPrefix(u.name) + "UNIQUE " + (if (u.nullsNotDistinct) "NULLS NOT DISTINCT " else "") +
                    "(" + cols.joinToString(", ") { quoteIdentifier(it) } + ")"
            }
            for (c in t.checkConstraints) {
                if (c.expression.isNotBlank()) items += constraintPrefix(c.name) + "CHECK (${c.expression.trim()})"
            }
            items += t.rawConstraints.map { it.trim() }.filter { it.isNotEmpty() }

            line("CREATE TABLE ${t.qualifiedName()}")
            line("(")
            items.forEachIndexed { i, item -> line("\t" + item + if (i < items.lastIndex) "," else "") }
            line(")" + t.rawOptions.trim().let { if (it.isEmpty()) "" else " $it" } + ";")
        }

        // ------------------------------------------------------------ Views

        private fun createView(v: Table) {
            val sql = v.view!!.sql.trim().removeSuffix(";").trimEnd()
            if (sql.isEmpty()) {
                line(Txt.common.viewNoQuerySkipped(qualifiedName = v.qualifiedName()))
            } else {
                // a materialized view becomes a normal one: H2's do not survive closing a file database (2.3 and 2.4
                // cannot open the file again, 2.5 loses the view)
                line("CREATE VIEW ${v.qualifiedName()} AS")
                line("$sql;")
            }
            line()
        }

        // ------------------------------------------------------------ Foreign keys, indexes, comments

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
                append("ALTER TABLE ").append(child.qualifiedName()).append('\n')
                append("\tADD ").append(constraintPrefix(r.name))
                append("FOREIGN KEY (").append(pairs.joinToString(", ") { quoteIdentifier(it.first.name) }).append(")\n")
                // H2 looks for an unqualified parent in the child's schema, not in the default one
                val parentSchema = parent.schema?.ifBlank { null } ?: config.identifiers.defaultSchema.takeIf { !child.schema.isNullOrBlank() }
                append("\tREFERENCES ").append(qualify(parentSchema, parent.name))
                append(" (").append(pairs.joinToString(", ") { quoteIdentifier(it.second.name) }).append(")\n")
                r.onUpdate?.let { append("\tON UPDATE ").append(it.sql).append('\n') }
                r.onDelete?.let { append("\tON DELETE ").append(it.sql).append('\n') }
                append(';')
            }
        }

        private fun createIndex(t: Table, i: Index): String? {
            // H2 indexes columns only: elements with an expression are left out
            val elements = i.columns.mapNotNull { ic ->
                if (!ic.expression.isNullOrBlank()) return@mapNotNull null
                val column = ic.columnId?.let { t.column(it) } ?: return@mapNotNull null
                quoteIdentifier(column.name) + if (ic.descending) " DESC" else ""
            }
            if (elements.isEmpty()) return null
            val method = when (i.method?.trim()?.lowercase()) {
                "hash" -> "HASH "
                "spatial" -> "SPATIAL "
                else -> ""
            }
            return buildString {
                append("CREATE ")
                if (i.unique) append("UNIQUE ").append(if (i.nullsNotDistinct) "NULLS NOT DISTINCT " else "")
                // the index name lives in the table's schema and is therefore not qualified
                append(method).append("INDEX ").append(quoteIdentifier(i.name)).append(" ON ").append(t.qualifiedName())
                append(" (").append(elements.joinToString(", ")).append(");")
            }
        }

        private fun comments(t: Table): List<String> = buildList {
            // view columns take no comment (H2 refuses them since 2.5)
            val kind = if (t.isView) "VIEW" else "TABLE"
            if (t.comment.isNotBlank()) add("COMMENT ON $kind ${t.qualifiedName()} IS ${literal(t.comment)};")
            if (t.isView) return@buildList
            t.columns.filter { it.comment.isNotBlank() }.forEach {
                add("COMMENT ON COLUMN ${t.qualifiedName()}.${quoteIdentifier(it.name)} IS ${literal(it.comment)};")
            }
            t.indexes.filter { it.comment.isNotBlank() && it.columns.any { ic -> ic.expression.isNullOrBlank() && ic.columnId?.let(t::column) != null } }.forEach {
                add("COMMENT ON INDEX ${qualify(t.schema, it.name)} IS ${literal(it.comment)};")
            }
        }

        private fun Table.qualifiedName() = qualify(schema, name)
    }

    private fun constraintPrefix(name: String?) = name?.takeIf { it.isNotBlank() }?.let { "CONSTRAINT ${quoteIdentifier(it)} " } ?: ""

    private fun qualify(schema: String?, name: String) = config.naming.qualify(schema, name)

    fun defaultSql(d: ColumnDefault): String = when (d) {
        is ColumnDefault.Literal -> literal(d.value)
        is ColumnDefault.Expression -> d.sql
    }

    /** SQL string; H2 knows no backslash escapes. */
    fun literal(text: String): String = config.naming.literal(text)

    /** Quotes identifiers only when needed: for upper-case letters, special characters and reserved words. */
    fun quoteIdentifier(name: String): String = config.naming.quote(name)
}

/** H2: configuration `h2.json` and [H2DdlGenerator]. */
object H2Dialect : Dialect {
    override val config: DialectConfig = DialectConfig.of(Database.H2)
    override fun generate(diagram: Diagram, options: DdlOptions): String = H2DdlGenerator.generate(diagram, options)
}
