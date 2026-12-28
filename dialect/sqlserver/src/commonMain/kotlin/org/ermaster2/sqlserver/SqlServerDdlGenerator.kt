package org.ermaster2.sqlserver

import org.ermaster2.dialect.Dialect
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.OwnSql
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

/**
 * Generates DDL for SQL Server 2019 and newer (and Azure SQL), as a script for SQL Server Management Studio or `sqlcmd`:
 * statements end with `;`, `GO` separates the batches where SQL Server needs one (a view starts a batch of its own).
 *
 * Structure as for PostgreSQL: schemas (created when missing), tables (with primary keys, unique and check
 * constraints), indexes, foreign keys via `ALTER TABLE` (so that the order of the tables does not matter), views and
 * comments as extended properties (`MS_Description`, as SSMS shows them; indexes too). Names are quoted with double
 * quotes, so the script switches `QUOTED_IDENTIFIER` on (sqlcmd has it off). The drop section first drops every foreign
 * key that references a table of the model, since SQL Server has no `DROP TABLE … CASCADE`. Key generation is
 * `IDENTITY(1,1)`; a table with a clustered index gets a nonclustered primary key. NULLS NOT DISTINCT is how SQL
 * Server's unique constraints behave anyway, so it is not written. What SQL Server lacks (materialized views,
 * expressions in indexes, deferrable constraints, RESTRICT) is left out; the model check reports it. References to
 * missing columns or tables are skipped.
 */
object SqlServerDdlGenerator {

    fun generate(diagram: Diagram, options: DdlOptions = diagram.exportOptions): String = Writer(diagram.withSchemasResolved(), options).write()

    private val config = DialectConfig.of(Database.SQLSERVER)

    private class Writer(val diagram: Diagram, val o: DdlOptions) {
        private val tables = diagram.tables.filter { !it.isView }.sortedWith(compareBy({ it.schema.orEmpty() }, { it.name }))

        /** In diagram order, since a view may use another view. */
        private val views = diagram.tables.filter { it.isView && !it.view!!.sql.isBlank() }
        private val emptyViews = diagram.tables.filter { it.isView && it.view!!.sql.isBlank() }
        private val tablesById = diagram.tables.filter { !it.isView }.associateBy { it.id }
        private val out = StringBuilder()

        fun write(): String {
            line("SET ANSI_NULLS ON;")
            line("SET QUOTED_IDENTIFIER ON;")
            line("GO")
            line()
            val schemas = config.schemasToCreate(tables + views)
            if (o.createSchemas && schemas.isNotEmpty()) section(Txt.common.schemasSection) {
                schemas.forEach { line("IF SCHEMA_ID(${unicode(it)}) IS NULL EXEC(${unicode("CREATE SCHEMA ${quoteIdentifier(it)}")});") }
            }
            if (o.dropTables && (tables.isNotEmpty() || views.isNotEmpty())) section(Txt.common.dropTables) {
                if (tables.isNotEmpty()) {
                    // SQL Server has no DROP TABLE … CASCADE: the foreign keys that reference the tables go first
                    line("DECLARE @drop nvarchar(max) = N'';")
                    line("SELECT @drop += N'ALTER TABLE ' + QUOTENAME(OBJECT_SCHEMA_NAME(parent_object_id)) + N'.' + QUOTENAME(OBJECT_NAME(parent_object_id)) + N' DROP CONSTRAINT ' + QUOTENAME(name) + N';'")
                    line("FROM sys.foreign_keys WHERE referenced_object_id IN (${tables.joinToString(", ") { "OBJECT_ID(${unicode(it.qualifiedName())})" }});")
                    line("EXEC sp_executesql @drop;")
                }
                views.asReversed().forEach { line("DROP VIEW IF EXISTS ${it.qualifiedName()};") }
                tables.asReversed().forEach { line("DROP TABLE IF EXISTS ${it.qualifiedName()};") }
            }
            ownSql(SqlPosition.BEFORE_TABLES)
            section(Txt.common.tablesSection) { tables.forEach { createTable(it); line() } }

            val indexes = tables.flatMap { t -> t.indexes.mapNotNull { createIndex(t, it) } }
            if (o.indexes && indexes.isNotEmpty()) section(Txt.common.indexes) { indexes.forEach(::line) }
            val relationships = diagram.relationships.mapNotNull { r -> foreignKey(r)?.let { r to it } }
                .sortedWith(compareBy({ tablesById.getValue(it.first.childTableId).let { t -> t.schema.orEmpty() + "." + t.name } }, { it.first.name.orEmpty() }))
            if (o.foreignKeys && relationships.isNotEmpty()) section(Txt.common.foreignKeys) {
                relationships.forEach { (_, sql) -> out.append(sql).append("\n\n") }
            }
            ownSql(SqlPosition.BEFORE_VIEWS)
            if (views.isNotEmpty() || emptyViews.isNotEmpty()) section(Txt.common.viewsSection) {
                emptyViews.forEach { line(Txt.common.viewNoQuerySkipped(qualifiedName = it.qualifiedName())) }
                views.forEach(::createView)
            }
            if (o.comments) {
                val comments = tables.flatMap(::comments) + views.flatMap(::comments)
                if (comments.isNotEmpty()) section(Txt.common.comments) {
                    // the schema of the tables without one: the user's default schema
                    line("DECLARE @schema sysname = SCHEMA_NAME();")
                    comments.forEach(::line)
                    line("GO")
                }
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
                c.collation?.trim()?.takeIf { it.isNotEmpty() }?.let { parts += "COLLATE $it" }
                // SQL Server refuses a default next to an identity (the model check reports it)
                if (c.identity in config.keyGeneration) parts += "IDENTITY(1,1)" else c.default?.let { parts += "DEFAULT ${defaultSql(it)}" }
                if (c.notNull || c.primaryKey) parts += "NOT NULL" else if (config.typeSystem.notNullByDefault(c.type)) parts += "NULL"
                if (c.unique) parts += constraintPrefix(c.uniqueName) + "UNIQUE"
                c.rawConstraint.trim().takeIf { it.isNotEmpty() }?.let { parts += it }
                items += parts.joinToString(" ")
            }
            if (t.primaryKey.isNotEmpty()) {
                // the clustered index is the table's order: a table with another clustered index has a nonclustered key
                val clustered = t.indexes.any { it.method?.trim().equals("clustered", ignoreCase = true) }
                items += constraintPrefix(t.primaryKeyName) + "PRIMARY KEY " + (if (clustered) "NONCLUSTERED " else "") +
                    "(${t.primaryKey.joinToString(", ") { quoteIdentifier(it.name) }})"
            }
            for (u in t.uniqueConstraints) {
                val cols = u.columnIds.mapNotNull { t.column(it)?.name }
                if (cols.isEmpty()) continue
                items += constraintPrefix(u.name) + "UNIQUE (" + cols.joinToString(", ") { quoteIdentifier(it) } + ")"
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
            // CREATE VIEW has to be the first statement of a batch
            line("GO")
            line("CREATE VIEW ${v.qualifiedName()} AS")
            line("$sql;")
            line("GO")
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
                append("\tREFERENCES ").append(parent.qualifiedName())
                append(" (").append(pairs.joinToString(", ") { quoteIdentifier(it.second.name) }).append(")\n")
                // NO ACTION is SQL Server's behavior without a clause; RESTRICT does not exist (the model check reports it)
                fun written(a: ReferentialAction?) = a?.takeIf { it != ReferentialAction.NO_ACTION && it in config.features.referentialActions }
                written(r.onDelete)?.let { append("\tON DELETE ").append(it.sql).append('\n') }
                written(r.onUpdate)?.let { append("\tON UPDATE ").append(it.sql).append('\n') }
                append(';')
            }
        }

        private fun createIndex(t: Table, i: Index): String? {
            // SQL Server indexes columns only, not expressions (the model check reports them)
            val elements = i.columns.mapNotNull { ic ->
                if (!ic.expression.isNullOrBlank()) return@mapNotNull null
                val column = ic.columnId?.let { t.column(it) } ?: return@mapNotNull null
                quoteIdentifier(column.name) + if (ic.descending) " DESC" else ""
            }
            if (elements.isEmpty()) return null
            val include = i.includeColumnIds.mapNotNull { t.column(it)?.name }
            val clustered = i.method?.trim().equals("clustered", ignoreCase = true)
            return buildString {
                append("CREATE ").append(if (i.unique) "UNIQUE " else "").append(if (clustered) "CLUSTERED " else "").append("INDEX ")
                append(quoteIdentifier(i.name)).append(" ON ").append(t.qualifiedName())
                append(" (").append(elements.joinToString(", ")).append(")")
                if (include.isNotEmpty()) append(" INCLUDE (").append(include.joinToString(", ") { quoteIdentifier(it) }).append(")")
                i.where?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" WHERE ").append(it) }
                i.options.trim().takeIf { it.isNotEmpty() }?.let { append(" WITH (").append(it).append(")") }
                append(';')
            }
        }

        /** `EXEC sp_addextendedproperty` for the comments of a table or view, its columns and its indexes. */
        private fun comments(t: Table): List<String> = buildList {
            val kind = if (t.isView) "VIEW" else "TABLE"
            val schema = t.schema?.takeIf { it.isNotBlank() }?.let { unicode(it) } ?: "@schema"
            fun property(text: String, level2: Pair<String, String>? = null) = buildString {
                append("EXEC sp_addextendedproperty @name = N'MS_Description', @value = ").append(unicode(text))
                append(", @level0type = N'SCHEMA', @level0name = ").append(schema)
                append(", @level1type = N'").append(kind).append("', @level1name = ").append(unicode(t.name))
                level2?.let { (type, name) -> append(", @level2type = N'").append(type).append("', @level2name = ").append(unicode(name)) }
                append(';')
            }
            if (t.comment.isNotBlank()) add(property(t.comment))
            t.columns.filter { it.comment.isNotBlank() }.forEach { add(property(it.comment, "COLUMN" to it.name)) }
            if (o.indexes && !t.isView) t.indexes.filter { it.comment.isNotBlank() && createIndex(t, it) != null }.forEach { add(property(it.comment, "INDEX" to it.name)) }
        }

        private fun Table.qualifiedName() = qualify(schema, name)
    }

    private fun constraintPrefix(name: String?) = name?.takeIf { it.isNotBlank() }?.let { "CONSTRAINT ${quoteIdentifier(it)} " } ?: ""

    private fun qualify(schema: String?, name: String) = config.naming.qualify(schema, name)

    fun defaultSql(d: ColumnDefault): String = when (d) {
        is ColumnDefault.Literal -> literal(d.value)
        is ColumnDefault.Expression -> d.sql
    }

    /** SQL string, with `N` where it holds characters beyond ASCII. */
    fun literal(text: String): String = config.naming.literal(text)

    /** Unicode string `N'…'`, for names and comments passed to SQL Server's functions and procedures. */
    fun unicode(text: String): String = "N'" + text.replace("'", "''") + "'"

    /** Quotes identifiers only when needed: for special characters and reserved words. */
    fun quoteIdentifier(name: String): String = config.naming.quote(name)
}

/** SQL Server: configuration `sqlserver.json` and [SqlServerDdlGenerator]. */
object SqlServerDialect : Dialect {
    override val config: DialectConfig = DialectConfig.of(Database.SQLSERVER)
    override fun generate(diagram: Diagram, options: DdlOptions): String = SqlServerDdlGenerator.generate(diagram, options)
}
