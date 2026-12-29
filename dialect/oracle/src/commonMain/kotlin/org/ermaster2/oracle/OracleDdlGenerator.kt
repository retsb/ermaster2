package org.ermaster2.oracle

import org.ermaster2.dialect.Dialect
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.OwnSql
import org.ermaster2.edit.SchemaStatements
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import org.ermaster2.model.UniqueConstraint

/**
 * Generates DDL for Oracle Database 23ai and newer, as a script for SQL*Plus or SQLcl (statements end with `;`).
 *
 * Structure as for PostgreSQL: tables (with primary keys, unique and check constraints), indexes, foreign keys via
 * `ALTER TABLE` (so that the order of the tables does not matter), views and comments. A schema is a user in Oracle:
 * the script only qualifies names with it and says which users have to exist. Names without quotes are stored in upper
 * case, so lower-case names stay unquoted. Foreign keys get `ON DELETE CASCADE` or `SET NULL` only (Oracle has no
 * `ON UPDATE` and no `RESTRICT` or `SET DEFAULT`); Oracle has no index comments, they become `--` lines. What Oracle
 * lacks (collations under `MAX_STRING_SIZE = STANDARD`, `INCLUDE`, partial indexes, operator classes, index options,
 * `NULLS NOT DISTINCT`) is left out; the model check reports it. References to missing columns or tables are skipped.
 */
object OracleDdlGenerator {

    fun generate(diagram: Diagram, options: DdlOptions = diagram.exportOptions): String = Writer(diagram.withSchemasResolved(), options).write()

    private val config = DialectConfig.of(Database.ORACLE)

    /** Also gives single statements, for a migration. */
    internal class Writer(val diagram: Diagram, val o: DdlOptions) : SchemaStatements {
        override val tables = diagram.tables.filter { !it.isView }.sortedWith(compareBy({ it.schema.orEmpty() }, { it.name }))

        /** In diagram order, since a view may use another view. */
        override val views = diagram.tables.filter { it.isView }
        private val tablesById = diagram.tables.filter { !it.isView }.associateBy { it.id }
        override val relationships = diagram.relationships.filter { foreignKey(it) != null }
            .sortedWith(compareBy({ tablesById.getValue(it.childTableId).name }, { it.name.orEmpty() }))
        private val out = StringBuilder()

        fun write(): String {
            val schemas = (tables + views).mapNotNull { it.schema?.takeIf(String::isNotBlank) }.distinct()
            if (schemas.isNotEmpty()) section(Txt.common.schemasSection) {
                line(Txt.oracleDdlGenerator.oracleSchemaUserTheseUsers)
                // a line break in a name must not end the comment
                schemas.forEach { line("-- " + quoteIdentifier(it).replace(Regex("""\s*\R\s*"""), " ")) }
            }
            if (o.dropTables) section(Txt.common.dropTables) {
                views.asReversed().forEach { line("DROP ${it.viewKind()} IF EXISTS ${it.qualifiedName()};") }
                tables.asReversed().forEach { line("DROP TABLE IF EXISTS ${it.qualifiedName()} CASCADE CONSTRAINTS PURGE;") }
            }
            ownSql(SqlPosition.BEFORE_TABLES)
            section(Txt.common.tablesSection) { tables.forEach { line(createTable(it)); line() } }

            val indexes = tables.flatMap { t -> t.indexes.mapNotNull { createIndex(t, it) } }
            if (o.indexes && indexes.isNotEmpty()) section(Txt.common.indexes) { indexes.forEach(::line) }
            if (o.foreignKeys && relationships.isNotEmpty()) section(Txt.common.foreignKeys) {
                relationships.forEach { line(foreignKey(it)!!); line() }
            }
            ownSql(SqlPosition.BEFORE_VIEWS)
            if (views.isNotEmpty()) section(Txt.common.viewsSection) { views.forEach { line(createView(it)); line() } }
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

        override fun createTable(t: Table): String {
            val items = t.columns.map { c -> definition(c) + (if (c.unique) " " + constraintPrefix(c.uniqueName) + "UNIQUE" else "") + constraint(c) }.toMutableList()
            if (t.primaryKey.isNotEmpty()) items += primaryKey(t)
            t.uniqueConstraints.filter { u -> u.columnIds.any { t.column(it) != null } }.forEach { items += unique(t, it) }
            t.checkConstraints.filter { it.expression.isNotBlank() }.forEach { items += check(it) }
            items += t.rawConstraints.map { it.trim() }.filter { it.isNotEmpty() }
            return "CREATE TABLE ${t.qualifiedName()}\n(\n" + items.joinToString(",\n") { "\t$it" } + "\n)" + t.rawOptions.trim().let { if (it.isEmpty()) "" else " $it" } + ";"
        }

        private fun definition(c: Column): String {
            val parts = mutableListOf(quoteIdentifier(c.name), c.type.trim())
            // Oracle refuses a default next to an identity (the model check reports it)
            c.identity?.let { parts += it.sql } ?: c.default?.let { parts += "DEFAULT ${defaultSql(it)}" }
            if (c.notNull) parts += "NOT NULL"
            return parts.joinToString(" ")
        }

        private fun constraint(c: Column) = c.rawConstraint.trim().let { if (it.isEmpty()) "" else " $it" }

        override fun column(c: Column) = definition(c) + constraint(c)

        override fun primaryKey(t: Table) = constraintPrefix(t.primaryKeyName) + "PRIMARY KEY (${t.primaryKey.joinToString(", ") { quoteIdentifier(it.name) }})"

        override fun unique(t: Table, u: UniqueConstraint) = constraintPrefix(u.name) + "UNIQUE (" + u.columnIds.mapNotNull { t.column(it)?.name }.joinToString(", ") { quoteIdentifier(it) } + ")" +
            if (u.deferrable) " DEFERRABLE" + (if (u.initiallyDeferred) " INITIALLY DEFERRED" else "") else ""

        override fun check(c: CheckConstraint) = constraintPrefix(c.name) + "CHECK (${c.expression.trim()})"

        // ------------------------------------------------------------ Views

        private fun Table.viewKind() = if (view!!.materialized) "MATERIALIZED VIEW" else "VIEW"

        override fun createView(v: Table): String {
            val sql = v.view!!.sql.trim().removeSuffix(";").trimEnd()
            return if (sql.isEmpty()) Txt.common.viewNoQuerySkipped(qualifiedName = v.qualifiedName()) else "CREATE ${v.viewKind()} ${v.qualifiedName()} AS\n$sql;"
        }

        // ------------------------------------------------------------ Foreign keys, indexes, comments

        override fun foreignKey(r: Relationship): String? {
            val child = tablesById[r.childTableId] ?: return null
            val parent = tablesById[r.parentTableId] ?: return null
            val pairs = r.columns.mapNotNull { p ->
                val c = child.column(p.childColumnId) ?: return@mapNotNull null
                val pc = parent.column(p.parentColumnId) ?: return@mapNotNull null
                c to pc
            }
            if (pairs.isEmpty()) return null
            return buildString {
                // a foreign key into another schema (user) needs the right to reference the parent there
                val childSchema = child.schema?.ifBlank { null }
                if (childSchema != null && !childSchema.equals(parent.schema?.ifBlank { null }, ignoreCase = true)) {
                    append("GRANT REFERENCES ON ").append(parent.qualifiedName()).append(" TO ").append(quoteIdentifier(childSchema)).append(";\n")
                }
                append("ALTER TABLE ").append(child.qualifiedName()).append('\n')
                append("\tADD ").append(constraintPrefix(r.name))
                append("FOREIGN KEY (").append(pairs.joinToString(", ") { quoteIdentifier(it.first.name) }).append(")\n")
                append("\tREFERENCES ").append(parent.qualifiedName())
                append(" (").append(pairs.joinToString(", ") { quoteIdentifier(it.second.name) }).append(")\n")
                // NO ACTION is Oracle's behavior without a clause, which is the only way to write it
                r.onDelete?.takeIf { it == ReferentialAction.CASCADE || it == ReferentialAction.SET_NULL }?.let { append("\tON DELETE ").append(it.sql).append('\n') }
                append(';')
            }
        }

        override fun createIndex(t: Table, i: Index): String? {
            val elements = i.columns.mapNotNull { ic ->
                val target = ic.expression?.trim()?.takeIf { it.isNotEmpty() }
                    ?: ic.columnId?.let { t.column(it) }?.let { quoteIdentifier(it.name) }
                    ?: return@mapNotNull null
                target + if (ic.descending) " DESC" else ""
            }
            if (elements.isEmpty()) return null
            val bitmap = i.method?.trim().equals("bitmap", ignoreCase = true)
            return buildString {
                if (o.comments && i.comment.isNotBlank()) i.comment.lines().forEach { append("-- ").append(it).append('\n') }
                append("CREATE ").append(if (bitmap) "BITMAP " else if (i.unique) "UNIQUE " else "").append("INDEX ")
                // the index goes into the table's schema only when it is qualified as well
                append(qualify(t.schema, i.name)).append(" ON ").append(t.qualifiedName())
                append(" (").append(elements.joinToString(", ")).append(");")
            }
        }

        override fun comments(t: Table): List<String> = buildList {
            val kind = if (t.isView && t.view!!.materialized) "MATERIALIZED VIEW" else "TABLE"
            if (t.comment.isNotBlank()) add("COMMENT ON $kind ${t.qualifiedName()} IS ${literal(t.comment)};")
            t.columns.filter { it.comment.isNotBlank() }.forEach {
                add("COMMENT ON COLUMN ${t.qualifiedName()}.${quoteIdentifier(it.name)} IS ${literal(it.comment)};")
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

    /** SQL string; Oracle knows no backslash escapes. */
    fun literal(text: String): String = config.naming.literal(text)

    /** Quotes identifiers only when needed: for upper-case letters, special characters and reserved words. */
    fun quoteIdentifier(name: String): String = config.naming.quote(name)
}

/** Oracle: configuration `oracle.json` and [OracleDdlGenerator]. */
object OracleDialect : Dialect {
    override val config: DialectConfig = DialectConfig.of(Database.ORACLE)
    override fun generate(diagram: Diagram, options: DdlOptions): String = OracleDdlGenerator.generate(diagram, options)
}
