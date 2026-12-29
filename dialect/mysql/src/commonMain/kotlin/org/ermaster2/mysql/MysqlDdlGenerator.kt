package org.ermaster2.mysql

import org.ermaster2.dialect.Dialect
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.OwnSql
import org.ermaster2.dialect.SqlText
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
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
import org.ermaster2.model.UniqueConstraint

/**
 * Generates MySQL DDL (8.4 and later, InnoDB) from the model, and MariaDB DDL (10.11 and later): the configuration of the
 * model's database decides the differences (MariaDB has no indexes over expressions and takes literal defaults for TEXT).
 *
 * Structure as for PostgreSQL: tables, indexes, foreign keys via `ALTER TABLE` (so that the order of the tables does not
 * matter, and an index of the model is there before the foreign key that would otherwise create one of its own), views.
 * Comments are part of the definitions (`COMMENT '…'`); `AUTO_INCREMENT` stands on the column; a named single-column
 * unique constraint becomes a table constraint, since MySQL names it only there. What MySQL cannot do (schemas,
 * partial indexes, INCLUDE, DEFERRABLE, SET DEFAULT, a name for the primary key …) is left out; the model check reports it.
 */
object MysqlDdlGenerator {

    fun generate(diagram: Diagram, options: DdlOptions = diagram.exportOptions): String = Writer(diagram, options).write()

    /** Writes the whole script, or a single statement of it for a migration ([MysqlMigration]). */
    internal class Writer(val diagram: Diagram, val o: DdlOptions) {
        private val config = DialectConfig.of(diagram.database)
        private fun q(name: String) = config.naming.quote(name)
        private fun literal(text: String) = config.naming.literal(text)
        private fun constraintPrefix(name: String?) = name?.takeIf { it.isNotBlank() }?.let { "CONSTRAINT ${q(it)} " } ?: ""

        val tables = diagram.tables.filter { !it.isView }.sortedBy { it.name.lowercase() }

        /** In diagram order, since a view may use another view. */
        val views = diagram.tables.filter { it.isView }
        private val tablesById = tables.associateBy { it.id }
        private val out = StringBuilder()

        fun write(): String {
            if (o.dropTables) section(Txt.common.dropTables) {
                views.asReversed().forEach { line("DROP VIEW IF EXISTS ${q(it.name)};") }
                // foreign keys between the tables would decide the order otherwise, cycles included
                line("SET FOREIGN_KEY_CHECKS = 0;")
                tables.asReversed().forEach { line("DROP TABLE IF EXISTS ${q(it.name)};") }
                line("SET FOREIGN_KEY_CHECKS = 1;")
            }
            ownSql(SqlPosition.BEFORE_TABLES)
            section(Txt.common.tablesSection) { tables.forEach { createTable(it); line() } }
            // indexes first: a foreign key uses an index that is there and creates one of its own otherwise
            val indexes = tables.flatMap { t -> t.indexes.mapNotNull { createIndex(t, it) } }
            if (o.indexes && indexes.isNotEmpty()) section(Txt.common.indexes) { indexes.forEach(::line) }
            val relationships = diagram.relationships.mapNotNull { r -> foreignKey(r)?.let { r to it } }
                .sortedWith(compareBy({ tablesById.getValue(it.first.childTableId).name.lowercase() }, { it.first.name.orEmpty() }))
            if (o.foreignKeys && relationships.isNotEmpty()) section(Txt.common.foreignKeys) {
                relationships.forEach { (_, sql) -> out.append(sql).append("\n\n") }
            }
            ownSql(SqlPosition.BEFORE_VIEWS)
            if (views.isNotEmpty()) section(Txt.common.viewsSection) { views.forEach(::createView) }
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

        /** What [write] adds to the script, on its own. */
        fun statements(body: Writer.() -> Unit): String {
            val start = out.length
            body()
            return out.substring(start).trimEnd().also { out.setLength(start) }
        }

        fun createTable(t: Table) {
            val items = mutableListOf<String>()
            t.columns.mapTo(items, ::column)
            // MySQL calls the primary key PRIMARY; a name of the model would be ignored
            if (t.primaryKey.isNotEmpty()) items += primaryKey(t)
            t.columns.filter { it.unique && !it.uniqueName.isNullOrBlank() }.mapNotNullTo(items) { unique(t, UniqueConstraint(it.id, it.uniqueName, listOf(it.id))) }
            t.uniqueConstraints.mapNotNullTo(items) { unique(t, it) }
            t.checkConstraints.mapNotNullTo(items, ::check)
            items += t.rawConstraints.map { it.trim() }.filter { it.isNotEmpty() }

            line("CREATE TABLE ${q(t.name)}")
            line("(")
            items.forEachIndexed { i, item -> line("\t" + item + if (i < items.lastIndex) "," else "") }
            val options = listOfNotNull(
                t.comment.takeIf { o.comments && it.isNotBlank() }?.let { "COMMENT = ${literal(it)}" },
                t.rawOptions.trim().ifEmpty { null },
            )
            line(")" + (if (options.isEmpty()) "" else " " + options.joinToString(" ")) + ";")
        }

        fun column(c: Column): String {
            val parts = mutableListOf(q(c.name), c.type.trim())
            c.collation?.takeIf { it.isNotBlank() }?.let { parts += "COLLATE ${q(it)}" }
            // the expression of a generated column belongs to the type, before everything else
            val raw = c.rawConstraint.trim()
            val generated = isGenerated(raw, diagram.database)
            if (generated) parts += raw
            if (c.notNull) parts += "NOT NULL"
            if (c.identity == Identity.AUTOINCREMENT) parts += config.autoIncrementKeyword
            else c.default?.let { parts += "DEFAULT ${defaultSql(c, it, config)}" }
            if (c.unique && c.uniqueName.isNullOrBlank()) parts += "UNIQUE"
            if (o.comments && c.comment.isNotBlank()) parts += "COMMENT ${literal(c.comment)}"
            if (!generated && raw.isNotEmpty()) parts += raw
            return parts.joinToString(" ")
        }

        fun primaryKey(t: Table) = "PRIMARY KEY (${t.primaryKey.joinToString(", ") { q(it.name) }})"

        fun unique(t: Table, u: UniqueConstraint): String? =
            u.columnIds.mapNotNull { t.column(it)?.name }.ifEmpty { null }?.let { cols -> constraintPrefix(u.name) + "UNIQUE (${cols.joinToString(", ") { q(it) }})" }

        fun check(c: CheckConstraint): String? = c.expression.trim().ifEmpty { null }?.let { constraintPrefix(c.name) + "CHECK ($it)" }

        // ------------------------------------------------------------ Views, foreign keys, indexes

        fun createView(v: Table) {
            val sql = v.view!!.sql.trim().removeSuffix(";").trimEnd()
            if (sql.isEmpty()) {
                line(Txt.common.viewNoQuerySkipped(qualifiedName = q(v.name)))
            } else {
                line("CREATE VIEW ${q(v.name)} AS")
                line("$sql;")
            }
            line()
        }

        fun foreignKey(r: Relationship): String? {
            val child = tablesById[r.childTableId] ?: return null
            val parent = tablesById[r.parentTableId] ?: return null
            val pairs = r.columns.mapNotNull { p ->
                val c = child.column(p.childColumnId) ?: return@mapNotNull null
                val pc = parent.column(p.parentColumnId) ?: return@mapNotNull null
                c to pc
            }
            if (pairs.isEmpty()) return null
            val actions = config.features.referentialActions
            return buildString {
                append("ALTER TABLE ").append(q(child.name)).append('\n')
                append("\tADD ").append(constraintPrefix(r.name))
                append("FOREIGN KEY (").append(pairs.joinToString(", ") { q(it.first.name) }).append(")\n")
                append("\tREFERENCES ").append(q(parent.name))
                append(" (").append(pairs.joinToString(", ") { q(it.second.name) }).append(")\n")
                r.onUpdate?.takeIf { it in actions }?.let { append("\tON UPDATE ").append(it.sql).append('\n') }
                r.onDelete?.takeIf { it in actions }?.let { append("\tON DELETE ").append(it.sql).append('\n') }
                append(';')
            }
        }

        fun createIndex(t: Table, i: Index): String? {
            val elements = i.columns.mapNotNull { ic ->
                // an expression stands in parentheses of its own (functional key part); MariaDB has none
                val target = ic.expression?.trim()?.takeIf { it.isNotEmpty() }?.let { if (config.features.expressionIndexes) "($it)" else return@mapNotNull null }
                    ?: ic.columnId?.let { t.column(it) }?.let { q(it.name) }
                    ?: return@mapNotNull null
                target + if (ic.descending) " DESC" else ""
            }
            if (elements.isEmpty()) return null
            val kind = when (i.method?.trim()?.lowercase()) {
                "fulltext" -> "FULLTEXT "
                "spatial" -> "SPATIAL "
                else -> if (i.unique) "UNIQUE " else ""
            }
            return buildString {
                append("CREATE ").append(kind).append("INDEX ")
                append(q(i.name)).append(" ON ").append(q(t.name))
                append(" (").append(elements.joinToString(", ")).append(")")
                if (o.comments && i.comment.isNotBlank()) append(" COMMENT ").append(literal(i.comment))
                append(";")
            }
        }
    }

    private val GENERATED = Regex("""^\s*(GENERATED\s+ALWAYS\s+)?AS\s*\(""", RegexOption.IGNORE_CASE)

    /** Whether the free-text constraint of a column makes it a generated one. */
    internal fun isGenerated(rawConstraint: String, database: Database) = GENERATED.containsMatchIn(SqlText.scan(rawConstraint, database, strings = true, script = false).text)

    private val PLAIN_DEFAULT = Regex(
        """(?i)-?\d+(\.\d+)?([eE][-+]?\d+)?|NULL|TRUE|FALSE|'([^'\\]|''|\\.)*+'|[bx]'[0-9a-f]*'|0x[0-9a-f]+""",
    )
    private val CURRENT_TIMESTAMP = Regex("""(?i)(CURRENT_TIMESTAMP|NOW|LOCALTIME|LOCALTIMESTAMP)(\s*\(\s*\d*\s*\))?""")

    /**
     * Literals as strings; expressions as written when MySQL takes them so (numbers, `NULL`, `CURRENT_TIMESTAMP` on
     * date and time types), otherwise in parentheses (expression defaults, MySQL 8.0.13 and later). Types of
     * `types.expressionDefaultOnly` (MySQL: TEXT, BLOB, JSON, geometry) take only expressions, so a literal is put in
     * parentheses there.
     */
    fun defaultSql(c: Column, d: ColumnDefault, config: DialectConfig = DialectConfig.of(Database.MYSQL)): String {
        val base = (config.typeSystem.classify(c.type) as? TypeCheck.Known)?.base
        val expressionOnly = base in config.types.expressionDefaultOnly
        return when (d) {
            is ColumnDefault.Literal -> config.naming.literal(d.value).let { if (expressionOnly) "($it)" else it }
            is ColumnDefault.Expression -> {
                val sql = d.sql.trim()
                val plain = !expressionOnly && (PLAIN_DEFAULT.matches(sql) || (base in setOf("timestamp", "datetime") && CURRENT_TIMESTAMP.matches(sql)))
                if (plain || (sql.startsWith("(") && sql.endsWith(")") && closesAtEnd(sql))) sql else "($sql)"
            }
        }
    }

    /** The parenthesis at the start of [sql] closes at its end: `(a + b)`, not `(a) + (b)`. */
    private fun closesAtEnd(sql: String): Boolean {
        var depth = 0
        sql.forEachIndexed { i, ch ->
            if (ch == '(') depth++
            if (ch == ')' && --depth == 0) return i == sql.lastIndex
        }
        return false
    }
}

/** MySQL: configuration `mysql.json` and [MysqlDdlGenerator]. */
object MysqlDialect : Dialect {
    override val config: DialectConfig = DialectConfig.of(Database.MYSQL)
    override fun generate(diagram: Diagram, options: DdlOptions): String = MysqlDdlGenerator.generate(diagram, options)
}

/** MariaDB: configuration `mariadb.json`, DDL from [MysqlDdlGenerator] (same family). */
object MariadbDialect : Dialect {
    override val config: DialectConfig = DialectConfig.of(Database.MARIADB)
    override fun generate(diagram: Diagram, options: DdlOptions): String = MysqlDdlGenerator.generate(diagram, options)
}
