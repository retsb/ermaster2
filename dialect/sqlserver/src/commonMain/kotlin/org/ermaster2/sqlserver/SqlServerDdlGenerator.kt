package org.ermaster2.sqlserver

import org.ermaster2.dialect.Dialect
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.OwnSql
import org.ermaster2.edit.SchemaStatements
import org.ermaster2.edit.SqlWords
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
    private val words = SqlWords(Database.SQLSERVER)
    private val PERSISTED = Regex("""\bPERSISTED\b""", RegexOption.IGNORE_CASE)
    private val NOT_NULL = Regex("""\s+NOT\s+NULL\b""", RegexOption.IGNORE_CASE)

    /** Where the free text of a computed column says `PERSISTED`: in parentheses it is a name. */
    internal fun persisted(computed: String): IntRange? {
        val code = words.keywords(computed)
        return PERSISTED.findAll(code).map { it.range }.lastOrNull { r -> code.take(r.first).let { before -> before.count { it == '(' } == before.count { it == ')' } } }
    }

    /** Also gives single statements, for a migration. */
    internal class Writer(val diagram: Diagram, val o: DdlOptions) : SchemaStatements {
        override val tables = diagram.tables.filter { !it.isView }.sortedWith(compareBy({ it.schema.orEmpty() }, { it.name }))

        /** In diagram order, since a view may use another view. */
        override val views = diagram.tables.filter { it.isView && !it.view!!.sql.isBlank() }
        private val emptyViews = diagram.tables.filter { it.isView && it.view!!.sql.isBlank() }
        private val tablesById = diagram.tables.filter { !it.isView }.associateBy { it.id }
        override val relationships = diagram.relationships.filter { foreignKey(it) != null }
            .sortedWith(compareBy({ tablesById.getValue(it.childTableId).let { t -> t.schema.orEmpty() + "." + t.name } }, { it.name.orEmpty() }))
        private val out = StringBuilder()

        fun write(): String {
            line("SET ANSI_NULLS ON;")
            line("SET QUOTED_IDENTIFIER ON;")
            line("GO")
            line()
            val schemas = config.schemasToCreate(tables + views)
            if (o.createSchemas && schemas.isNotEmpty()) section(Txt.common.schemasSection) {
                schemas.forEach { line(createSchema(it)) }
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
            section(Txt.common.tablesSection) { tables.forEach { line(createTable(it)); line() } }

            val indexes = tables.flatMap { t -> t.indexes.mapNotNull { createIndex(t, it) } }
            if (o.indexes && indexes.isNotEmpty()) section(Txt.common.indexes) { indexes.forEach(::line) }
            if (o.foreignKeys && relationships.isNotEmpty()) section(Txt.common.foreignKeys) {
                relationships.forEach { line(foreignKey(it)!!); line() }
            }
            ownSql(SqlPosition.BEFORE_VIEWS)
            if (views.isNotEmpty() || emptyViews.isNotEmpty()) section(Txt.common.viewsSection) {
                emptyViews.forEach { line(Txt.common.viewNoQuerySkipped(qualifiedName = it.qualifiedName())) }
                views.forEach { line(createView(it)); line() }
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

        override fun createTable(t: Table): String {
            val items = t.columns.map { c -> definition(c) + (if (c.unique) " " + constraintPrefix(c.uniqueName) + "UNIQUE" else "") + constraint(c) }.toMutableList()
            if (t.primaryKey.isNotEmpty()) items += primaryKey(t)
            t.uniqueConstraints.filter { u -> u.columnIds.any { t.column(it) != null } }.forEach { items += unique(t, it) }
            t.checkConstraints.filter { it.expression.isNotBlank() }.forEach { items += check(it) }
            items += t.rawConstraints.map { it.trim() }.filter { it.isNotEmpty() }
            return "CREATE TABLE ${t.qualifiedName()}\n(\n" + items.joinToString(",\n") { "\t$it" } + "\n)" + t.rawOptions.trim().let { if (it.isEmpty()) "" else " $it" } + ";"
        }

        private fun definition(c: Column): String {
            if (config.isComputed(c)) return quoteIdentifier(c.name) + " " + computed(c)
            val parts = mutableListOf(quoteIdentifier(c.name), c.type.trim())
            collation(c)?.let { parts += it }
            // SQL Server refuses a default next to an identity (the model check reports it)
            if (c.identity in config.keyGeneration) parts += "IDENTITY(1,1)" else c.default?.let { parts += "DEFAULT ${defaultSql(it)}" }
            if (c.notNull || c.primaryKey) parts += "NOT NULL" else if (config.typeSystem.notNullByDefault(c.type)) parts += "NULL"
            return parts.joinToString(" ")
        }

        /** A computed column has neither type nor default; NOT NULL belongs behind `PERSISTED`, and only there. */
        private fun computed(c: Column): String {
            val sql = c.rawConstraint.trim()
            val persisted = if (c.notNull || c.primaryKey) persisted(sql) else null
            return if (persisted == null || NOT_NULL.matchesAt(sql, persisted.last + 1)) sql else sql.replaceRange(persisted, sql.substring(persisted) + " NOT NULL")
        }

        private fun constraint(c: Column) = c.rawConstraint.trim().let { if (it.isEmpty() || config.isComputed(c)) "" else " $it" }

        fun collation(c: Column) = c.collation?.trim()?.takeIf { it.isNotEmpty() }?.let { "COLLATE $it" }

        override fun column(c: Column) = definition(c) + constraint(c)

        override fun primaryKey(t: Table): String {
            // the clustered index is the table's order: a table with another clustered index has a nonclustered key
            val clustered = t.indexes.any { it.method?.trim().equals("clustered", ignoreCase = true) }
            return constraintPrefix(t.primaryKeyName) + "PRIMARY KEY " + (if (clustered) "NONCLUSTERED " else "") + "(${t.primaryKey.joinToString(", ") { quoteIdentifier(it.name) }})"
        }

        override fun unique(t: Table, u: UniqueConstraint) = constraintPrefix(u.name) + "UNIQUE (" + u.columnIds.mapNotNull { t.column(it)?.name }.joinToString(", ") { quoteIdentifier(it) } + ")"

        override fun check(c: CheckConstraint) = constraintPrefix(c.name) + "CHECK (${c.expression.trim()})"

        // ------------------------------------------------------------ Views

        /** In a batch of its own, as `CREATE VIEW` has to be the first statement of one. */
        override fun createView(v: Table): String = "GO\nCREATE VIEW ${v.qualifiedName()} AS\n${v.view!!.sql.trim().removeSuffix(";").trimEnd()};\nGO"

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

        override fun createIndex(t: Table, i: Index): String? {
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
        override fun comments(t: Table): List<String> = buildList {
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

    fun createSchema(name: String) = "IF SCHEMA_ID(${unicode(name)}) IS NULL EXEC(${unicode("CREATE SCHEMA ${quoteIdentifier(name)}")});"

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
