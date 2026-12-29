package org.ermaster2.postgres

import org.ermaster2.dialect.Dialect
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.OwnSql
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.Policy
import org.ermaster2.model.PolicyCommand
import org.ermaster2.model.Relationship
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import org.ermaster2.model.UniqueConstraint

/**
 * Generates PostgreSQL DDL from the model.
 *
 * Structure as in ERMaster: tables (with primary keys and unique constraints), then
 * foreign keys via `ALTER TABLE` (so that the order of the tables does not matter),
 * indexes and comments. Extensions the model uses (pgvector …) are created first.
 * References to missing columns or tables are skipped.
 */
object PostgresDdlGenerator {

    fun generate(diagram: Diagram, options: DdlOptions = diagram.exportOptions): String = Writer(diagram.withSchemasResolved(), options).write()

    private val config = DialectConfig.of(Database.POSTGRESQL)

    private val INHERITS = Regex("""\bINHERITS\s*\(([^)]*)\)""", RegexOption.IGNORE_CASE)

    /** In the roles of a policy: who runs the statement, not a role of that name. */
    private val ROLE_KEYWORDS = setOf("public", "current_user", "session_user", "current_role")

    /** Writes the script for [diagram], whose schemas are resolved, or single statements of it ([statements], for the migration). */
    internal class Writer(val diagram: Diagram, val o: DdlOptions) {
        val tables = parentsFirst(diagram.tables.filter { !it.isView }.sortedWith(compareBy({ it.schema.orEmpty() }, { it.name })))

        /** A table with the option `INHERITS (parent, …)` stands behind its parents; otherwise the order stays. */
        private fun parentsFirst(sorted: List<Table>): List<Table> {
            val result = LinkedHashSet<Table>()
            val visiting = HashSet<String>()
            fun add(t: Table) {
                if (t in result || !visiting.add(t.id)) return
                val parents = INHERITS.find(t.rawOptions)?.groupValues?.get(1)?.split(',').orEmpty()
                    .map { name -> name.split('.').map { part -> part.trim().let { if (it.startsWith("\"")) it.removeSurrounding("\"") else it.lowercase() } } }
                for (name in parents) sorted.firstOrNull { it.name == name.last() && (name.size == 1 || (it.schema ?: "public") == name[name.size - 2]) }?.let(::add)
                result += t
            }
            sorted.forEach(::add)
            return result.toList()
        }

        /** In diagram order, since a view may use another view. */
        val views = diagram.tables.filter { it.isView }
        private val tablesById = diagram.tables.filter { !it.isView }.associateBy { it.id }
        private val out = StringBuilder()

        /** Foreign keys with their statements, in the order of the script. */
        val relationships: List<Pair<Relationship, String>> = diagram.relationships.mapNotNull { r -> foreignKey(r)?.let { r to it } }
            .sortedWith(compareBy({ tablesById.getValue(it.first.childTableId).name }, { it.first.name.orEmpty() }))

        /** What [body] writes, by itself. */
        fun statements(body: Writer.() -> Unit): String {
            out.clear()
            body()
            return out.toString().trim().also { out.clear() }
        }

        fun write(): String {
            if (o.dropTables) section(Txt.common.dropTables) {
                views.asReversed().forEach { line("DROP ${it.viewKind()} IF EXISTS ${it.qualifiedName()} CASCADE;") }
                tables.asReversed().forEach { line("DROP TABLE IF EXISTS ${it.qualifiedName()} CASCADE;") }
            }
            val extensions = config.extensionsUsed(diagram)
            if (o.extensions && extensions.isNotEmpty()) section(Txt.postgresDdlGenerator.extensions) {
                extensions.forEach { line(createExtension(it.name)) }
            }
            val schemas = config.schemasToCreate(tables + views)
            if (o.createSchemas && schemas.isNotEmpty()) section(Txt.common.schemasSection) {
                schemas.forEach { line("CREATE SCHEMA IF NOT EXISTS ${quoteIdentifier(it)};") }
            }
            ownSql(SqlPosition.BEFORE_TABLES)
            section(Txt.common.tablesSection) { tables.forEach { createTable(it); line() } }

            // indexes first: a foreign key may reference a unique index
            val indexes = tables.flatMap { t -> t.indexes.mapNotNull { createIndex(t, it) } }
            if (o.indexes && indexes.isNotEmpty()) section(Txt.common.indexes) { indexes.forEach(::line) }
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
            // behind everything else: policies may call functions and read views that the own SQL creates
            val secured = tables.filter { it.rowSecurity != RowSecurity() }
            if (secured.isNotEmpty()) section(Txt.common.rowSecurity) { secured.forEach(::rowSecurity) }
            return out.toString()
        }

        fun createExtension(name: String): String {
            // one the configuration does not know may need others (earthdistance: cube)
            val cascade = if (config.extensions.any { it.name == name }) "" else " CASCADE"
            return "CREATE EXTENSION IF NOT EXISTS ${quoteIdentifier(name)}$cascade;"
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

        /** The column as in `CREATE TABLE`, without the primary key and with `UNIQUE` only if [unique]. */
        fun column(c: Column, unique: Boolean = true): String {
            val parts = mutableListOf(quoteIdentifier(c.name), c.identity?.let { "${c.type} ${it.sql}" } ?: columnType(c.type))
            c.collation?.takeIf { it.isNotBlank() }?.let { parts += "COLLATE ${quoteIdentifier(it)}" }
            c.default?.let { parts += "DEFAULT ${defaultSql(it)}" }
            if (c.notNull) parts += "NOT NULL"
            if (unique && c.unique) parts += (c.uniqueName?.let { "CONSTRAINT ${quoteIdentifier(it)} " } ?: "") + "UNIQUE"
            c.rawConstraint.trim().takeIf { it.isNotEmpty() }?.let { parts += it }
            return parts.joinToString(" ")
        }

        fun primaryKey(t: Table): String? = t.primaryKey.ifEmpty { null }?.let { pk -> constraintPrefix(t.primaryKeyName) + "PRIMARY KEY (${pk.joinToString(", ") { quoteIdentifier(it.name) }})" }

        fun unique(t: Table, u: UniqueConstraint): String? {
            val cols = u.columnIds.mapNotNull { t.column(it)?.name }
            if (cols.isEmpty()) return null
            return buildString {
                append(constraintPrefix(u.name)).append("UNIQUE ")
                if (u.nullsNotDistinct) append("NULLS NOT DISTINCT ")
                append("(").append(cols.joinToString(", ") { quoteIdentifier(it) }).append(")")
                if (u.deferrable) append(" DEFERRABLE").append(if (u.initiallyDeferred) " INITIALLY DEFERRED" else "")
            }
        }

        fun check(c: CheckConstraint): String? = if (c.expression.isBlank()) null else constraintPrefix(c.name) + "CHECK (${c.expression.trim()})"

        fun createTable(t: Table) {
            val items = (t.columns.map { column(it) } + primaryKey(t) + t.uniqueConstraints.map { unique(t, it) } + t.checkConstraints.map(::check)).filterNotNull().toMutableList()
            items += t.rawConstraints.map { it.trim() }.filter { it.isNotEmpty() }

            line("CREATE TABLE ${t.qualifiedName()}")
            line("(")
            items.forEachIndexed { i, item -> line("\t" + item + if (i < items.lastIndex) "," else "") }
            line(")" + t.rawOptions.trim().let { if (it.isEmpty()) "" else " $it" } + ";")
        }

        private fun columnType(type: String): String {
            if (!o.serialAsIdentity) return type
            val base = config.types.autoIncrement[config.types.aliases[type.trim().lowercase()] ?: type.trim().lowercase()] ?: return type
            return "$base GENERATED BY DEFAULT AS IDENTITY"
        }

        // ------------------------------------------------------------ Row-level security

        fun policy(t: Table, p: Policy) {
            val table = t.qualifiedName()
            val head = "CREATE POLICY ${quoteIdentifier(p.name)} ON $table" + (if (p.restrictive) " AS RESTRICTIVE" else "") +
                (if (p.command != PolicyCommand.ALL) " FOR ${p.command.name}" else "") +
                if (p.roles.isEmpty()) "" else " TO " + p.roles.joinToString(", ") { if (it.lowercase() in ROLE_KEYWORDS) it.uppercase() else quoteIdentifier(it) }
            val conditions = listOf("USING" to p.using, "WITH CHECK" to p.check).filter { it.second.isNotBlank() }.map { (word, sql) -> "\n\t$word (${sql.trim()})" }
            line(head + conditions.joinToString("") + ";")
            if (o.comments && p.comment.isNotBlank()) line("COMMENT ON POLICY ${quoteIdentifier(p.name)} ON $table IS ${literal(p.comment)};")
        }

        fun rowSecurity(t: Table) {
            val table = t.qualifiedName()
            // the policies first: from ENABLE on, only they give access
            t.rowSecurity.policies.forEach { policy(t, it) }
            if (t.rowSecurity.enabled) line("ALTER TABLE $table ENABLE ROW LEVEL SECURITY;")
            if (t.rowSecurity.forced) line("ALTER TABLE $table FORCE ROW LEVEL SECURITY;")
            line()
        }

        // ------------------------------------------------------------ Views

        fun Table.viewKind() = if (view!!.materialized) "MATERIALIZED VIEW" else "VIEW"

        fun createView(v: Table) {
            val sql = v.view!!.sql.trim().removeSuffix(";").trimEnd()
            if (sql.isEmpty()) {
                line(Txt.common.viewNoQuerySkipped(qualifiedName = v.qualifiedName()))
            } else {
                val options = if (v.view!!.securityInvoker && !v.view!!.materialized) " WITH (security_invoker = true)" else ""
                line("CREATE ${v.viewKind()} ${v.qualifiedName()}$options AS")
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
                append("\tREFERENCES ").append(parent.qualifiedName())
                append(" (").append(pairs.joinToString(", ") { quoteIdentifier(it.second.name) }).append(")\n")
                r.onUpdate?.let { append("\tON UPDATE ").append(it.sql).append('\n') }
                r.onDelete?.let { append("\tON DELETE ").append(it.sql).append('\n') }
                append(';')
            }
        }

        fun createIndex(t: Table, i: Index): String? {
            val elements = i.columns.mapNotNull { ic ->
                val target = ic.expression?.trim()?.takeIf { it.isNotEmpty() }?.let { "($it)" }
                    ?: ic.columnId?.let { t.column(it) }?.let { quoteIdentifier(it.name) }
                    ?: return@mapNotNull null
                target + (ic.operatorClass?.trim()?.takeIf { it.isNotEmpty() }?.let { " $it" } ?: "") + if (ic.descending) " DESC" else ""
            }
            if (elements.isEmpty()) return null
            val include = i.includeColumnIds.mapNotNull { t.column(it)?.name }
            return buildString {
                append("CREATE ").append(if (i.unique) "UNIQUE " else "").append("INDEX ")
                // The index name lives in the table's schema and is therefore not qualified.
                append(quoteIdentifier(i.name)).append(" ON ").append(t.qualifiedName())
                i.method?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "btree" }?.let { append(" USING ").append(it) }
                append(" (").append(elements.joinToString(", ")).append(")")
                if (include.isNotEmpty()) append(" INCLUDE (").append(include.joinToString(", ") { quoteIdentifier(it) }).append(")")
                if (i.unique && i.nullsNotDistinct) append(" NULLS NOT DISTINCT")
                i.options.trim().takeIf { it.isNotEmpty() }?.let { append(" WITH (").append(it).append(")") }
                i.where?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" WHERE ").append(it) }
                append(";")
            }
        }

        fun comments(t: Table): List<String> = buildList {
            val kind = if (t.isView) t.viewKind() else "TABLE"
            if (t.comment.isNotBlank()) add("COMMENT ON $kind ${t.qualifiedName()} IS ${literal(t.comment)};")
            t.columns.filter { it.comment.isNotBlank() }.forEach {
                add("COMMENT ON COLUMN ${t.qualifiedName()}.${quoteIdentifier(it.name)} IS ${literal(it.comment)};")
            }
            t.indexes.filter { it.comment.isNotBlank() }.forEach {
                add("COMMENT ON INDEX ${qualify(t.schema, it.name)} IS ${literal(it.comment)};")
            }
        }

        private fun Table.qualifiedName() = qualify(schema, name)
    }

    private fun constraintPrefix(name: String?) = name?.takeIf { it.isNotBlank() }?.let { "CONSTRAINT ${quoteIdentifier(it)} " } ?: ""

    internal fun qualify(schema: String?, name: String) = config.naming.qualify(schema, name)

    fun defaultSql(d: ColumnDefault): String = when (d) {
        is ColumnDefault.Literal -> literal(d.value)
        is ColumnDefault.Expression -> d.sql
    }

    /** SQL string (standard_conforming_strings, default since PostgreSQL 9.1). */
    fun literal(text: String): String = config.naming.literal(text)

    /** Quotes identifiers only when needed: for upper-case letters, special characters and reserved words. */
    fun quoteIdentifier(name: String): String = config.naming.quote(name)
}

/** PostgreSQL: configuration `postgresql.json` and [PostgresDdlGenerator]. */
object PostgresDialect : Dialect {
    override val config: DialectConfig = DialectConfig.of(Database.POSTGRESQL)
    override fun generate(diagram: Diagram, options: DdlOptions): String = PostgresDdlGenerator.generate(diagram, options)
}
