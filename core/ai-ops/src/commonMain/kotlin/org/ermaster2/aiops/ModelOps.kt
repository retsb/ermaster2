package org.ermaster2.aiops

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialects.Dialects
import org.ermaster2.edit.CategoryEdits
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.ExistingColumnsRelationship
import org.ermaster2.edit.ForeignKeyIndexes
import org.ermaster2.edit.SchemaDiff
import org.ermaster2.edit.SchemaElement
import org.ermaster2.edit.SchemaProperty
import org.ermaster2.model.AutoPlacement
import org.ermaster2.model.Bounds
import org.ermaster2.model.Category
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Language
import org.ermaster2.model.Point
import org.ermaster2.model.Policy
import org.ermaster2.model.PolicyCommand
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.Texts
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition

/** A request the model cannot carry out; [message] tells the AI what is wrong and what exists. */
open class AiOpException(message: String) : Exception(message)

/** Result of a changing operation: the new state and a short report for the AI. */
data class OpResult(val diagram: Diagram, val message: String)

/**
 * A column as the AI describes it. [default] is SQL (e.g. `'open'`, `0`, `now()`); [identity] is one of
 * `always`, `by_default`, `autoincrement` (what the database supports).
 */
data class ColumnSpec(
    val name: String,
    val type: String,
    val notNull: Boolean = false,
    val primaryKey: Boolean = false,
    val unique: Boolean = false,
    val default: String? = null,
    val identity: String? = null,
    val comment: String = "",
)

/** Where an element goes: [element] is a table or view name, or `note <n>` (numbered as get_layout lists them). */
data class Position(val element: String, val x: Int, val y: Int)

/** Changes to a column; `null` leaves a property as it is. An empty [default] or [identity] `none` removes it. */
data class ColumnChange(
    val newName: String? = null,
    val type: String? = null,
    val notNull: Boolean? = null,
    val primaryKey: Boolean? = null,
    val unique: Boolean? = null,
    val default: String? = null,
    val identity: String? = null,
    val comment: String? = null,
)

/**
 * Operations on a model for an AI (MCP tools): tables, columns and relationships are named, not referenced by ID,
 * and every failure explains itself. Pure functions on [Diagram]; messages are English (they are read by the AI).
 */
object ModelOps {

    // ------------------------------------------------------------ Reading

    /** The stored export options that differ from the default and that the database offers, named as the arguments of the DDL tools. */
    private fun exportOptions(d: Diagram): List<String> {
        val o = DialectConfig.of(d.database).export.offered(d.exportOptions)
        val default = DdlOptions()
        return listOf<Pair<String, (DdlOptions) -> Boolean>>(
            "drop_tables" to { it.dropTables }, "create_schemas" to { it.createSchemas }, "extensions" to { it.extensions },
            "foreign_keys" to { it.foreignKeys }, "indexes" to { it.indexes }, "comments" to { it.comments },
            "serial_as_identity" to { it.serialAsIdentity }, "own_sql" to { it.ownSql },
        ).filter { (_, value) -> value(o) != value(default) }.map { (name, value) -> "$name ${if (value(o)) "on" else "off"}" }
    }

    /** Compact overview: database, tables and views with their columns, relationships, categories, notes. */
    fun summary(d: Diagram): String = buildString {
        val config = DialectConfig.of(d.database)
        appendLine("Database: ${config.name}")
        if (config.features.schemas) {
            appendLine("Default schema: " + (d.defaultSchema?.ifBlank { null }?.let { "$it (of tables and views without a schema)" } ?: "none (tables without a schema go into the connection's current schema)"))
        }
        config.extensionsUsed(d).ifEmpty { null }?.let { used ->
            appendLine("Extensions the DDL creates: " + used.joinToString(", ") { if (it.name in d.extensions) it.name else "${it.name} (found by its use)" })
        }
        exportOptions(d).ifEmpty { null }?.let { appendLine("SQL export options stored in the model: " + it.joinToString(", ")) }
        val tables = d.tables.filter { !it.isView }
        val views = d.tables.filter { it.isView }
        appendLine("Tables (${tables.size}):")
        tables.forEach { t -> appendLine("- ${qualified(t)}: " + t.columns.joinToString(", ") { columnLine(it) } + (if (t.rowSecurity.enabled) " [row-level security]" else "") + comment(t.comment)) }
        if (views.isNotEmpty()) {
            appendLine("Views (${views.size}):")
            views.forEach { v -> appendLine("- ${qualified(v)}${if (v.view?.materialized == true) " (materialized)" else ""}: " + v.columns.joinToString(", ") { "${it.name} ${it.type}" }) }
        }
        appendLine("Relationships (${d.relationships.size}):")
        d.relationships.forEach { appendLine("- " + relationshipLine(d, it)) }
        if (d.categories.isNotEmpty()) {
            appendLine("Categories (${d.categories.size}):")
            d.categories.forEach { c -> appendLine("- ${c.name}: " + c.nodeIds.mapNotNull { id -> d.table(id)?.name ?: d.notes.firstOrNull { it.id == id }?.let { "note" } }.joinToString(", ")) }
        }
        if (d.sqlBlocks.isNotEmpty()) {
            appendLine("Own SQL, in the order of the DDL (get_own_sql shows the text):")
            SqlPosition.entries.forEach { p -> d.sqlBlocks.filter { it.position == p }.forEach { appendLine("- ${it.name} (${p.name.lowercase()})") } }
        }
        if (d.notes.isEmpty()) append("Notes: none")
        else {
            appendLine("Notes (${d.notes.size}):")
            append(d.notes.withIndex().joinToString("\n") { (i, n) -> "- note ${i + 1}: " + noteText(n.text) })
        }
    }

    /** Everything about one table or view: columns, keys, indexes, constraints, relationships. */
    fun describeTable(d: Diagram, name: String): String {
        val t = d.findTable(name)
        return buildString {
            appendLine((if (t.isView) "View " else "Table ") + qualified(t) + comment(t.comment))
            t.view?.let { appendLine("Query${if (it.materialized) " (materialized)" else ""}${if (it.securityInvoker) " (security_invoker)" else ""}: ${it.sql}") }
            appendLine("Columns:")
            t.columns.forEach { c -> appendLine("- " + columnLine(c) + comment(c.comment)) }
            if (t.indexes.isNotEmpty()) {
                appendLine("Indexes:")
                t.indexes.forEach { i ->
                    val cols = i.columns.joinToString(", ") { ic -> (ic.expression ?: t.column(ic.columnId ?: "")?.name ?: "?") + if (ic.descending) " DESC" else "" }
                    appendLine("- ${i.name}${if (i.unique) " UNIQUE" else ""}${i.method?.let { " USING $it" } ?: ""} ($cols)${i.where?.let { " WHERE $it" } ?: ""}")
                }
            }
            t.uniqueConstraints.forEach { u -> appendLine("Unique${u.name?.let { " $it" } ?: ""}: (" + u.columnIds.mapNotNull { t.column(it)?.name }.joinToString(", ") + ")") }
            t.checkConstraints.forEach { appendLine("Check${it.name?.let { n -> " $n" } ?: ""}: ${it.expression}") }
            t.rawConstraints.forEach { appendLine("Constraint (SQL): $it") }
            if (t.rawOptions.isNotBlank()) appendLine("Table options (SQL): ${t.rawOptions}")
            val security = t.rowSecurity
            if (security != RowSecurity()) {
                appendLine("Row-level security: " + (if (security.enabled) "enabled" else "not enabled, so its policies have no effect") + if (security.forced) ", forced for the owner" else "")
                security.policies.forEach { p ->
                    appendLine(
                        "- policy ${p.name}: ${if (p.restrictive) "restrictive" else "permissive"}, for ${p.command.name}, to ${p.roles.joinToString(", ").ifEmpty { "everyone (PUBLIC)" }}" +
                            (if (p.using.isBlank()) "" else ", USING (${p.using})") + (if (p.check.isBlank()) "" else ", WITH CHECK (${p.check})") + comment(p.comment),
                    )
                }
            }
            val related = d.relationships.filter { it.parentTableId == t.id || it.childTableId == t.id }
            if (related.isNotEmpty()) {
                appendLine("Relationships:")
                related.forEach { appendLine("- " + relationshipLine(d, it)) }
            }
        }.trimEnd()
    }

    /**
     * Findings of the model check for the model's database and foreign keys without an index (as the app shows them),
     * one per line; "No problems found." if there are none.
     */
    fun validate(d: Diagram): String {
        val issues = english {
            ModelCheck.check(d).map { (if (it.isError) "error: " else "warning: ") + it.message } +
                ForeignKeyIndexes.missing(d).map { "hint: " + ForeignKeyIndexes.message(d, it) + " (add_foreign_key_indexes adds them)" }
        }
        return if (issues.isEmpty()) "No problems found." else issues.joinToString("\n")
    }

    /** DDL of the whole model for its database. */
    fun ddl(d: Diagram, options: DdlOptions = d.exportOptions): String = english { Dialects.of(d.database).generate(d, options) }

    /** Answer of [compare] when nothing differs. */
    const val NO_DIFFERENCES = "No differences in the schema."

    /** What changed in the schema from [old], an older version of the model, to [d]: one line per element, `+` added, `-` removed, `~` changed. */
    fun compare(old: Diagram, d: Diagram): String {
        checkSameDatabase(old, d)
        val diff = SchemaDiff.of(old, d)
        val note = if (diff.byNameOnly) "Imported tables and columns have other IDs in the two files (e.g. imported anew), so these were matched by name: a renamed one counts as removed and added.\n" else ""
        if (diff.isEmpty) return note + NO_DIFFERENCES
        return note + "${diff.count} difference(s):\n" + diff.changes.joinToString("\n") { change(it, "") }
    }

    /** The script that changes a database from [old], an older version of the model, to [d]; a draft to review. */
    fun migration(old: Diagram, d: Diagram): String {
        checkSameDatabase(old, d)
        return english { Dialects.migration(d.database).generate(old, d) }
    }

    private fun checkSameDatabase(old: Diagram, d: Diagram) {
        if (old.database != d.database) {
            fail("The other model is for ${DialectConfig.of(old.database).name}, this one for ${DialectConfig.of(d.database).name}; only models for the same database can be compared.")
        }
    }

    private fun change(c: SchemaDiff.Change, indent: String): String {
        val sign = when (c.kind) {
            SchemaDiff.Kind.ADDED -> "+"
            SchemaDiff.Kind.REMOVED -> "-"
            SchemaDiff.Kind.CHANGED -> "~"
        }
        fun words(name: String) = name.lowercase().replace('_', ' ')
        val details = c.details.mapNotNull { x ->
            val what = words(x.property.name)
            when {
                // long texts, and the own order of statements, are for looking up
                x.property in LONG_TEXTS -> if (c.kind == SchemaDiff.Kind.CHANGED) "$what changed" else null
                c.kind == SchemaDiff.Kind.CHANGED -> when {
                    x.property == SchemaProperty.NAME && x.before.isNotEmpty() && x.after.isNotEmpty() -> "renamed from ${x.before}"
                    x.property.flag -> "$what ${x.before.ifEmpty { "no" }} → ${x.after.ifEmpty { "no" }}"
                    else -> "$what ${oneLine(x.before)} → ${oneLine(x.after)}"
                }
                // the line names it already; what has no name is called after its content
                x.property == SchemaProperty.NAME || x.property == SchemaProperty.SCHEMA -> null
                (x.property == SchemaProperty.COLUMNS || x.property == SchemaProperty.EXPRESSION) && (x.before + x.after) == c.name && c.details.none { it.property == SchemaProperty.NAME } -> null
                x.property.flag -> what
                else -> "$what ${oneLine(x.before + x.after)}"
            }
        }
        val name = if (c.name.isEmpty()) "" else " " + oneLine(c.name)
        val line = indent + sign + " " + words(c.element.name) + name + if (details.isEmpty()) "" else ": " + details.joinToString("; ")
        return (listOf(line) + c.children.map { change(it, "$indent  ") }).joinToString("\n")
    }

    /** A value within a line of [compare]; `none` if there is none. */
    private fun oneLine(text: String): String = text.ifEmpty { "none" }.replace(Regex("""\s*\n\s*"""), " ").let { if (it.length > 120) it.take(117) + "…" else it }

    private val LONG_TEXTS = setOf(SchemaProperty.QUERY, SchemaProperty.SQL)

    // ------------------------------------------------------------ Tables

    fun addTable(d: Diagram, name: String, columns: List<ColumnSpec>, comment: String = "", schema: String? = null): OpResult {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "The table name is empty." }
        val schemaName = d.ownSchema(schema)
        if (d.tables.any { it.name.equals(clean, ignoreCase = true) && d.schemaOf(it) == (schemaName ?: d.defaultSchema) }) {
            fail("A table or view named \"$clean\" exists already.")
        }
        checkColumnNames(columns.map { it.name }, emptyList(), clean)
        val table = Table(DiagramEdits.newId("t"), clean, Bounds(0, 0), schema = schemaName, comment = comment, columns = columns.map { column(d, it) })
        val result = AutoPlacement.place(d.copy(tables = d.tables + table), setOf(table.id))
        return OpResult(result, "Created table ${qualified(table)} with ${columns.size} column(s).")
    }

    /** Renames a table or view, changes its comment or schema (an empty schema means the default one). */
    fun updateTable(d: Diagram, name: String, newName: String? = null, comment: String? = null, schema: String? = null): OpResult {
        val t = d.findTable(name)
        val target = newName?.trim()
        if (target != null) require(target.isNotEmpty()) { "The new name is empty." }
        val newSchema = if (schema != null) d.ownSchema(schema) else t.schema
        if ((target != null || schema != null) && d.tables.any { it.id != t.id && it.name.equals(target ?: t.name, ignoreCase = true) && d.schemaOf(it) == (newSchema ?: d.defaultSchema) }) {
            fail("A table or view named \"${target ?: t.name}\" exists already.")
        }
        val result = DiagramEdits.updateTable(d, t.id) {
            it.copy(name = target ?: it.name, comment = comment ?: it.comment, schema = newSchema)
        }
        return OpResult(result, "Updated ${qualified(result.table(t.id)!!)}.")
    }

    /**
     * Sets the diagram's default schema (empty = none). Tables and views without a schema of their own move along;
     * those that name the new default lose their own schema.
     */
    fun setDefaultSchema(d: Diagram, schema: String): OpResult {
        val config = DialectConfig.of(d.database)
        if (!config.features.schemas) fail("${config.name} has no schemas.")
        val name = schema.trim().ifEmpty { null }
        val moved = d.tables.count { it.schema.isNullOrBlank() }
        val (moving, fixed) = d.tables.partition { it.schema.isNullOrBlank() }
        val clashes = moving.filter { t -> fixed.any { it.schema == name && it.name.equals(t.name, ignoreCase = true) } }
        if (clashes.isNotEmpty()) fail("These names exist in $name already: " + clashes.joinToString(", ") { it.name } + ". Rename or move one of each first.")
        val result = d.copy(defaultSchema = name, tables = d.tables.map { if (name != null && it.schema == name) it.copy(schema = null) else it })
        return OpResult(result, (if (name == null) "The model has no default schema now" else "The default schema is $name") + "; it holds for $moved table(s) and view(s) without a schema of their own.")
    }

    /** Sets the extensions the model lists itself (all of them, empty = none); those its tables use are found without it. */
    fun setExtensions(d: Diagram, names: List<String>): OpResult {
        val config = DialectConfig.of(d.database)
        if (!config.hasExtensions) fail("${config.name} has no extensions a script creates.")
        val result = d.copy(extensions = names.map(config::extensionName).filter { it.isNotEmpty() }.distinct())
        val created = config.extensionsUsed(result)
        return OpResult(result, if (created.isEmpty()) "The DDL creates no extensions." else "The DDL creates these extensions: " + created.joinToString(", ") { it.name } + ".")
    }

    /** The text of the model's own SQL: the block [name], or all of them. */
    fun ownSql(d: Diagram, name: String? = null): String {
        val blocks = if (name == null) SqlPosition.entries.flatMap { p -> d.sqlBlocks.filter { it.position == p } } else listOf(d.findSqlBlock(name))
        if (blocks.isEmpty()) return "The model has no SQL of its own."
        return blocks.joinToString("\n\n") { "-- ${it.name} (${it.position.name.lowercase()})\n${it.sql.trim()}" }
    }

    /**
     * Creates the block [name] of the model's own SQL or changes it; what is `null` stays. [before]: the block of the same
     * position it stands in front of (a new one otherwise stands behind the others).
     */
    fun setOwnSql(d: Diagram, name: String, sql: String? = null, position: String? = null, newName: String? = null, before: String? = null): OpResult {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "The name is empty." }
        val place = position?.let { p ->
            SqlPosition.entries.firstOrNull { it.name.equals(p.trim(), ignoreCase = true) } ?: fail("Unknown position \"$p\"; there are: " + SqlPosition.entries.joinToString(", ") { it.name.lowercase() } + ".")
        }
        val exists = d.sqlBlocks.any { it.name.equals(clean, ignoreCase = true) }
        if (!exists && sql.isNullOrBlank()) fail("There is no own SQL named \"$clean\"; a new one needs its text (sql).")
        val old = if (exists) d.findSqlBlock(clean) else SqlBlock(DiagramEdits.newId("s"), clean)
        val target = newName?.trim() ?: old.name
        require(target.isNotEmpty()) { "The new name is empty." }
        if (d.sqlBlocks.any { it.id != old.id && it.name.equals(target, ignoreCase = true) }) fail("Own SQL named \"$target\" exists already.")
        val block = old.copy(name = target, position = place ?: old.position, sql = sql ?: old.sql)
        val follower = before?.let { d.findSqlBlock(it) }
        if (follower != null && follower.id == old.id) fail("A block cannot stand before itself.")
        if (follower != null && follower.position != block.position) fail("\"${follower.name}\" is at another position (${follower.position.name.lowercase()}).")
        val blocks = when {
            follower != null -> d.sqlBlocks.filter { it.id != old.id }.flatMap { if (it.id == follower.id) listOf(block, it) else listOf(it) }
            exists -> d.sqlBlocks.map { if (it.id == old.id) block else it }
            else -> d.sqlBlocks + block
        }
        return OpResult(d.copy(sqlBlocks = blocks), (if (exists) "Changed" else "Added") + " own SQL ${block.name} (${block.position.name.lowercase()}).")
    }

    /** Deletes blocks of the model's own SQL. */
    fun deleteOwnSql(d: Diagram, names: List<String>): OpResult {
        val blocks = names.map { d.findSqlBlock(it) }
        return OpResult(DiagramEdits.delete(d, blocks.map { it.id }.toSet()), "Deleted own SQL " + blocks.joinToString(", ") { it.name } + ".")
    }

    private fun Diagram.findSqlBlock(name: String): SqlBlock {
        val found = sqlBlocks.filter { it.name.equals(name.trim(), ignoreCase = true) }
        if (found.size > 1) fail("Several blocks of own SQL are named \"${name.trim()}\"; rename them in the app first.")
        return found.singleOrNull() ?: fail("There is no own SQL named \"${name.trim()}\"; " + (if (sqlBlocks.isEmpty()) "the model has none." else "there are: " + sqlBlocks.joinToString(", ") { it.name } + "."))
    }

    /** Deletes tables and views with their relationships (FK columns the relationships created go along). */
    fun dropTables(d: Diagram, names: List<String>): OpResult {
        val tables = names.map { d.findTable(it) }
        return OpResult(DiagramEdits.delete(d, tables.map { it.id }.toSet()), "Deleted " + tables.joinToString(", ") { qualified(it) } + ".")
    }

    // ------------------------------------------------------------ Views

    /** View with its query; the app derives its columns from the query. */
    fun addView(d: Diagram, name: String, query: String, materialized: Boolean = false, comment: String = "", schema: String? = null, securityInvoker: Boolean = false): OpResult {
        checkSecurityInvoker(d, securityInvoker, materialized)
        val clean = name.trim()
        require(clean.isNotEmpty()) { "The view name is empty." }
        if (query.isBlank()) fail("The query of view $clean is empty.")
        val schemaName = d.ownSchema(schema)
        if (d.tables.any { it.name.equals(clean, ignoreCase = true) && d.schemaOf(it) == (schemaName ?: d.defaultSchema) }) fail("A table or view named \"$clean\" exists already.")
        val view = Table(DiagramEdits.newId("t"), clean, Bounds(0, 0), schema = schemaName, comment = comment, view = ViewDefinition(query.trim(), materialized, securityInvoker))
        val result = AutoPlacement.place(d.copy(tables = d.tables + view), setOf(view.id))
        return OpResult(result, "Created ${if (materialized) "materialized " else ""}view ${qualified(view)}; its columns follow from the query (describe_table shows them).")
    }

    private fun checkSecurityInvoker(d: Diagram, securityInvoker: Boolean, materialized: Boolean) {
        val config = DialectConfig.of(d.database)
        if (securityInvoker && !config.features.securityInvokerViews) fail("${config.name} has no security_invoker views.")
        if (securityInvoker && materialized) fail("A materialized view has no security_invoker.")
    }

    /** Changes the query, the materialized or the security_invoker flag of a view (name, comment and schema: [updateTable]). */
    fun updateView(d: Diagram, name: String, query: String? = null, materialized: Boolean? = null, securityInvoker: Boolean? = null): OpResult {
        val v = d.findTable(name)
        val old = v.view ?: fail("${v.name} is a table, not a view.")
        if (query != null && query.isBlank()) fail("The query of view ${v.name} is empty.")
        val new = ViewDefinition(query?.trim() ?: old.sql, materialized ?: old.materialized, securityInvoker ?: old.securityInvoker)
        checkSecurityInvoker(d, securityInvoker == true || (new.securityInvoker && materialized == true), new.materialized)
        val result = DiagramEdits.updateTable(d, v.id) { it.copy(view = new) }
        return OpResult(result, "Updated view ${qualified(v)}.")
    }

    // ------------------------------------------------------------ Columns

    fun addColumns(d: Diagram, tableName: String, columns: List<ColumnSpec>): OpResult {
        val t = d.findTable(tableName)
        if (t.isView) fail("${t.name} is a view; its columns follow from its query.")
        checkColumnNames(columns.map { it.name }, t.columns.map { it.name }, t.name)
        val result = DiagramEdits.updateTable(d, t.id) { it.copy(columns = it.columns + columns.map { c -> column(d, c) }) }
        return OpResult(result, "Added ${columns.size} column(s) to ${t.name}: " + columns.joinToString(", ") { it.name.trim() } + ".")
    }

    fun updateColumn(d: Diagram, tableName: String, columnName: String, change: ColumnChange): OpResult {
        val t = d.findTable(tableName)
        if (t.isView && change != ColumnChange(type = change.type, comment = change.comment)) {
            fail("${t.name} is a view; its columns follow from its query. Only the comment can be changed, and the type where the query does not reveal it.")
        }
        val c = t.findColumn(columnName)
        val newName = change.newName?.trim()
        if (newName != null) {
            require(newName.isNotEmpty()) { "The new column name is empty." }
            if (t.columns.any { it.id != c.id && it.name.equals(newName, ignoreCase = true) }) fail("${t.name} has a column named \"$newName\" already.")
        }
        val result = DiagramEdits.updateColumn(d, t.id, c.id) { old ->
            val primaryKey = change.primaryKey ?: old.primaryKey
            old.copy(
                name = newName ?: old.name,
                type = change.type?.trim() ?: old.type,
                primaryKey = primaryKey,
                notNull = (change.notNull ?: old.notNull) || primaryKey,
                unique = change.unique ?: old.unique,
                default = if (change.default != null) change.default.trim().ifEmpty { null }?.let { ColumnDefault.Expression(it) } else old.default,
                identity = if (change.identity != null) identity(d, change.identity) else old.identity,
                comment = change.comment ?: old.comment,
            )
        }
        return OpResult(result, "Updated column ${t.name}.${newName ?: c.name}: " + columnLine(result.table(t.id)!!.column(c.id)!!) + ".")
    }

    /** Deletes columns; indexes, constraints and foreign keys that used them are cleaned up. */
    fun dropColumns(d: Diagram, tableName: String, columnNames: List<String>): OpResult {
        val t = d.findTable(tableName)
        if (t.isView) fail("${t.name} is a view; its columns follow from its query.")
        val columns = columnNames.map { t.findColumn(it) }
        return OpResult(DiagramEdits.deleteColumns(d, t.id, columns.map { it.id }.toSet()), "Deleted from ${t.name}: " + columns.joinToString(", ") { it.name } + ".")
    }

    // ------------------------------------------------------------ Relationships

    /**
     * Foreign key from [childName] to [parentName]. Without [columns], an FK column is created in the child table for
     * each primary key column of the parent (name `<parent>_<column>`). With [columns] (child column → parent column),
     * existing columns are used. [onDelete]/[onUpdate] are SQL actions such as `CASCADE` or `SET NULL`.
     */
    fun addRelationship(
        d: Diagram,
        parentName: String,
        childName: String,
        columns: List<Pair<String, String>>? = null,
        onDelete: String? = null,
        onUpdate: String? = null,
    ): OpResult {
        val parent = d.findTable(parentName)
        val child = d.findTable(childName)
        if (parent.isView || child.isView) fail("Views cannot take part in relationships.")
        val deleteAction = action(onDelete)
        val updateAction = action(onUpdate)
        val (added, id) = if (columns.isNullOrEmpty()) {
            if (parent.primaryKey.isEmpty()) fail("${parent.name} has no primary key; give the columns to reference, or add a primary key first.")
            DiagramEdits.addRelationship(d, parent.id, child.id) ?: fail("Cannot create the relationship from ${parent.name} to ${child.name}.")
        } else {
            val pairs = columns.map { (childColumn, parentColumn) -> ColumnPair(child.findColumn(childColumn).id, parent.findColumn(parentColumn).id) }
            ExistingColumnsRelationship.problem(d, parent.id, child.id, pairs)?.let { fail("Cannot create the relationship: ${it.name.lowercase().replace('_', ' ')}.") }
            ExistingColumnsRelationship.add(d, parent.id, child.id, pairs) ?: fail("Cannot create the relationship from ${parent.name} to ${child.name}.")
        }
        val result = DiagramEdits.updateRelationship(added, id) { it.copy(onDelete = deleteAction, onUpdate = updateAction) }
        return OpResult(result, "Created " + relationshipLine(result, result.relationships.single { it.id == id }) + ".")
    }

    /** Deletes the relationship from [parentName] to [childName]; with several, [childColumns] picks one by its FK columns. */
    fun dropRelationship(d: Diagram, parentName: String, childName: String, childColumns: List<String>? = null): OpResult {
        val parent = d.findTable(parentName)
        val child = d.findTable(childName)
        var candidates = d.relationships.filter { it.parentTableId == parent.id && it.childTableId == child.id }
        if (!childColumns.isNullOrEmpty()) {
            val ids = childColumns.map { child.findColumn(it).id }.toSet()
            candidates = candidates.filter { r -> r.columns.map { it.childColumnId }.toSet() == ids }
        }
        val r = when (candidates.size) {
            0 -> fail("There is no relationship from ${parent.name} to ${child.name}" + if (childColumns.isNullOrEmpty()) "." else " over these columns.")
            1 -> candidates.single()
            else -> fail("There are ${candidates.size} relationships from ${parent.name} to ${child.name}; give the FK columns: " +
                candidates.joinToString("; ") { relationshipLine(d, it) })
        }
        return OpResult(DiagramEdits.deleteRelationship(d, r.id), "Deleted " + relationshipLine(d, r) + ".")
    }

    // ------------------------------------------------------------ Indexes, notes, categories

    /** Index on columns of a table; the name is made unique when taken or left out. */
    fun addIndex(d: Diagram, tableName: String, columnNames: List<String>, unique: Boolean = false, name: String? = null, method: String? = null, where: String? = null): OpResult {
        val t = d.findTable(tableName)
        if (t.isView) fail("${t.name} is a view; views have no indexes here.")
        if (columnNames.isEmpty()) fail("Give at least one column for the index.")
        val columns = columnNames.map { t.findColumn(it) }
        val baseName = name?.trim()?.ifEmpty { null } ?: (t.name + "_" + columns.joinToString("_") { it.name } + "_idx")
        val (added, id) = DiagramEdits.addIndex(d, t.id, columns.map { it.id }, baseName)
        val result = DiagramEdits.updateIndex(added, t.id, id) {
            it.copy(unique = unique, method = method?.trim()?.ifEmpty { null }, where = where?.trim()?.ifEmpty { null }, columns = columns.map { c -> IndexColumn(c.id) })
        }
        val index = result.table(t.id)!!.indexes.single { it.id == id }
        return OpResult(result, "Created index ${index.name} on ${t.name} (" + columns.joinToString(", ") { it.name } + ").")
    }

    /** Deletes an index of a table by its name. */
    fun dropIndex(d: Diagram, tableName: String, indexName: String): OpResult {
        val t = d.findTable(tableName)
        val wanted = indexName.trim()
        val index = t.indexes.firstOrNull { it.name == wanted } ?: t.indexes.firstOrNull { it.name.equals(wanted, ignoreCase = true) }
            ?: fail("${t.name} has no index named \"$wanted\". Indexes: " + t.indexes.joinToString(", ") { it.name }.ifEmpty { "none" } + ".")
        return OpResult(DiagramEdits.deleteTableItem(d, t.id, index.id), "Deleted index ${index.name} on ${t.name}.")
    }

    // ------------------------------------------------------------ Constraints

    /** Unique constraint over columns of a table; without [name] the database names it. */
    fun addUniqueConstraint(d: Diagram, tableName: String, columnNames: List<String>, name: String? = null): OpResult {
        val t = d.findTable(tableName)
        if (t.isView) fail("${t.name} is a view; views have no constraints.")
        if (columnNames.isEmpty()) fail("Give at least one column for the unique constraint.")
        val columns = columnNames.map { t.findColumn(it) }
        if (columns.map { it.id }.toSet().size != columns.size) fail("A column is given twice.")
        if (t.uniqueConstraints.any { it.columnIds.toSet() == columns.map { c -> c.id }.toSet() }) {
            fail("${t.name} has a unique constraint over (" + columns.joinToString(", ") { it.name } + ") already.")
        }
        val constraint = UniqueConstraint(DiagramEdits.newId("u"), name?.trim()?.ifEmpty { null }, columns.map { it.id })
        val result = DiagramEdits.updateTable(d, t.id) { it.copy(uniqueConstraints = it.uniqueConstraints + constraint) }
        return OpResult(result, "Created unique constraint${constraint.name?.let { " $it" } ?: ""} on ${t.name} (" + columns.joinToString(", ") { it.name } + ").")
    }

    /** Check constraint with a condition as SQL; without [name] the database names it. */
    fun addCheckConstraint(d: Diagram, tableName: String, expression: String, name: String? = null): OpResult {
        val t = d.findTable(tableName)
        if (t.isView) fail("${t.name} is a view; views have no constraints.")
        val condition = withoutParentheses(expression).ifEmpty { fail("The condition is empty.") }
        val constraint = CheckConstraint(DiagramEdits.newId("k"), name?.trim()?.ifEmpty { null }, condition)
        val result = DiagramEdits.updateTable(d, t.id) { it.copy(checkConstraints = it.checkConstraints + constraint) }
        return OpResult(result, "Created check constraint${constraint.name?.let { " $it" } ?: ""} on ${t.name}: $condition.")
    }

    /**
     * Deletes a unique or check constraint: by its [name], or an unnamed one by its [columns] (unique) or its
     * [expression] (check), as describe_table lists them.
     */
    fun dropConstraint(d: Diagram, tableName: String, name: String? = null, columns: List<String>? = null, expression: String? = null): OpResult {
        val t = d.findTable(tableName)
        val wanted = name?.trim()?.ifEmpty { null }
        val columnIds = columns?.takeIf { it.isNotEmpty() }?.map { t.findColumn(it).id }?.toSet()
        val condition = expression?.let(::withoutParentheses)?.ifEmpty { null }
        val unique = t.uniqueConstraints.filter { u ->
            (wanted != null && u.name.equals(wanted, ignoreCase = true)) || (wanted == null && columnIds != null && u.columnIds.toSet() == columnIds)
        }
        val check = t.checkConstraints.filter { k ->
            (wanted != null && k.name.equals(wanted, ignoreCase = true)) || (wanted == null && condition != null && withoutParentheses(k.expression) == condition)
        }
        val ids = unique.map { it.id } + check.map { it.id }
        if (ids.size != 1) {
            val existing = t.uniqueConstraints.map { u -> "unique " + (u.name?.let { "$it " } ?: "") + "(" + u.columnIds.mapNotNull { t.column(it)?.name }.joinToString(", ") + ")" } +
                t.checkConstraints.map { k -> "check " + (k.name?.let { "$it " } ?: "") + k.expression }
            val problem = when {
                wanted == null && columnIds == null && condition == null -> "Give the constraint's name, or the columns or expression of an unnamed one."
                ids.isEmpty() -> "${t.name} has no such constraint."
                else -> "Several constraints of ${t.name} match; give the name."
            }
            fail("$problem Constraints: " + existing.joinToString("; ").ifEmpty { "none" } + ".")
        }
        return OpResult(DiagramEdits.deleteTableItem(d, t.id, ids.single()), "Deleted the constraint from ${t.name}.")
    }

    // ------------------------------------------------------------ Row-level security

    private fun Diagram.findSecuredTable(name: String): Table {
        val config = DialectConfig.of(database)
        if (!config.features.rowSecurity) fail("${config.name} has no row-level security in the model.")
        return findTable(name).also { if (it.isView) fail("${it.name} is a view; row-level security belongs to its tables (security_invoker makes the view respect it).") }
    }

    /** Turns row-level security of a table on or off; what is `null` stays. */
    fun setRowSecurity(d: Diagram, tableName: String, enabled: Boolean? = null, forced: Boolean? = null): OpResult {
        val t = d.findSecuredTable(tableName)
        if (enabled == null && forced == null) fail("Give enabled or forced.")
        val security = t.rowSecurity.copy(enabled = enabled ?: t.rowSecurity.enabled, forced = forced ?: t.rowSecurity.forced)
        val result = DiagramEdits.updateTable(d, t.id) { it.copy(rowSecurity = security) }
        return OpResult(result, "Row-level security of ${t.name}: ${if (security.enabled) "enabled" else "not enabled"}${if (security.forced) ", forced for the owner" else ""}; ${security.policies.size} policies.")
    }

    /**
     * Creates the policy [name] of a table or changes it; what is `null` stays, an empty text or list removes it. The first
     * policy of a table turns row-level security on.
     */
    fun setPolicy(
        d: Diagram, tableName: String, name: String, command: String? = null, roles: List<String>? = null, restrictive: Boolean? = null,
        using: String? = null, check: String? = null, comment: String? = null, newName: String? = null,
    ): OpResult {
        val t = d.findSecuredTable(tableName)
        val clean = name.trim().ifEmpty { fail("The name of the policy is empty.") }
        val old = t.rowSecurity.policies.firstOrNull { it.name == clean }
        val target = newName?.trim()?.ifEmpty { fail("The new name is empty.") } ?: clean
        if (t.rowSecurity.policies.any { it !== old && it.name == target }) fail("${t.name} has a policy \"$target\" already.")
        val forCommand = command?.let { c ->
            PolicyCommand.entries.firstOrNull { it.name.equals(c.trim(), ignoreCase = true) } ?: fail("Unknown command \"$c\"; there are: " + PolicyCommand.entries.joinToString(", ") { it.name.lowercase() } + ".")
        }
        val base = old ?: Policy(DiagramEdits.newId("p"), clean)
        val policy = base.copy(
            name = target, command = forCommand ?: base.command, restrictive = restrictive ?: base.restrictive, comment = comment ?: base.comment,
            roles = roles?.map { it.trim() }?.filter { it.isNotEmpty() }?.let { r -> if (r.any { it.equals("public", ignoreCase = true) }) emptyList() else r.distinct() } ?: base.roles,
            using = using?.let(::withoutParentheses) ?: base.using, check = check?.let(::withoutParentheses) ?: base.check,
        )
        if (policy.using.isNotEmpty() && !policy.command.using) fail("A policy for ${policy.command.name} has no USING, only WITH CHECK (check).")
        if (policy.check.isNotEmpty() && !policy.command.check) fail("A policy for ${policy.command.name} has no WITH CHECK, only USING (using).")
        if (policy.using.isEmpty() && policy.check.isEmpty()) fail("The policy has no condition; give using or check, e.g. using \"true\".")
        val turnsOn = !t.rowSecurity.enabled && t.rowSecurity.policies.isEmpty()
        val result = DiagramEdits.updateTable(d, t.id) {
            val policies = if (old == null) it.rowSecurity.policies + policy else it.rowSecurity.policies.map { p -> if (p.id == old.id) policy else p }
            it.copy(rowSecurity = it.rowSecurity.copy(enabled = it.rowSecurity.enabled || turnsOn, policies = policies))
        }
        return OpResult(result, (if (old == null) "Created" else "Changed") + " policy ${policy.name} on ${t.name}." + if (turnsOn) " Row-level security of ${t.name} is enabled now." else "")
    }

    /** [sql] without parentheses around the whole of it; those of `(a) OR (b)` stay. */
    private fun withoutParentheses(sql: String): String = sql.trim().let { if (it.startsWith("(") && closes(it)) withoutParentheses(it.substring(1, it.length - 1)) else it }

    /** Whether the parenthesis [sql] starts with is closed by its last character. */
    private fun closes(sql: String): Boolean {
        var depth = 0
        var quote: Char? = null
        sql.forEachIndexed { i, c ->
            when {
                quote != null -> if (c == quote) quote = null
                c == '\'' || c == '"' -> quote = c
                c == '(' -> depth++
                c == ')' -> if (--depth == 0) return i == sql.lastIndex
            }
        }
        return false
    }

    /** Deletes a policy; row-level security stays on, so that no access opens unnoticed. */
    fun dropPolicy(d: Diagram, tableName: String, name: String): OpResult {
        val t = d.findSecuredTable(tableName)
        val policies = t.rowSecurity.policies
        val policy = policies.firstOrNull { it.name == name.trim() }
            ?: fail("${t.name} has no policy \"${name.trim()}\"; " + if (policies.isEmpty()) "it has none." else "there are: " + policies.joinToString(", ") { it.name } + ".")
        return OpResult(DiagramEdits.deleteTableItem(d, t.id, policy.id), "Deleted policy ${policy.name} from ${t.name}." + if (t.rowSecurity.enabled) " Row-level security stays enabled." else "")
    }

    // ------------------------------------------------------------ Positions

    /**
     * Puts tables, views and notes at the given positions (top left corner, model coordinates). Bendpoints of a line
     * move along when both of its tables move by the same distance; otherwise a line with bendpoints is routed anew.
     */
    fun moveElements(d: Diagram, positions: List<Position>): OpResult {
        if (positions.isEmpty()) fail("Give at least one element to move.")
        val moves = positions.associate { p ->
            val node = d.findNode(p.element)
            val bounds = d.table(node)?.bounds ?: d.notes.first { it.id == node }.bounds
            node to Point(p.x - bounds.x, p.y - bounds.y)
        }
        fun Bounds.moved(id: String) = moves[id]?.let { copy(x = x + it.x, y = y + it.y) } ?: this
        val result = d.copy(
            tables = d.tables.map { it.copy(bounds = it.bounds.moved(it.id)) },
            notes = d.notes.map { it.copy(bounds = it.bounds.moved(it.id)) },
            relationships = d.relationships.map { r ->
                val parent = moves[r.parentTableId]
                val child = moves[r.childTableId]
                when {
                    parent == null && child == null -> r
                    parent == child -> r.copy(bendpoints = r.bendpoints.map { Point(it.x + parent!!.x, it.y + parent.y) })
                    r.bendpoints.isEmpty() && r.parentAnchor == null && r.childAnchor == null -> r
                    else -> r.copy(bendpoints = emptyList(), parentAnchor = null, childAnchor = null)
                }
            },
        )
        return OpResult(result, "Moved " + positions.joinToString(", ") { "${it.element.trim()} to (${it.x}, ${it.y})" } + ".")
    }

    // ------------------------------------------------------------ DDL import

    /**
     * Adds what a DDL script describes ([imported], read for the model's database with the model's tables as existing
     * ones) to the model: tables and views get new IDs and are placed below the content; relationships may reference
     * existing tables. [warnings] are passed on to the AI.
     */
    fun addImported(d: Diagram, imported: Diagram, warnings: List<String>): OpResult {
        val existing = d.tables.map { it.id }.toSet()
        val added = imported.tables.filter { it.id !in existing }
        val notes = if (warnings.isEmpty()) "" else "\nWarnings:\n" + warnings.joinToString("\n") { "- $it" }
        if (added.isEmpty() && imported.relationships.isEmpty() && (imported.extensions - d.extensions.toSet()).isEmpty() && imported.sqlBlocks.isEmpty()) fail("The script creates no tables or views.$notes")
        val tableIds = added.associate { it.id to DiagramEdits.newId("t") }
        val columnIds = added.associate { t -> t.id to t.columns.associate { it.id to DiagramEdits.newId("c") } }
        fun column(tableId: String, columnId: String) = columnIds[tableId]?.get(columnId) ?: columnId
        val tables = added.map { t ->
            val ids = columnIds.getValue(t.id)
            t.copy(
                id = tableIds.getValue(t.id),
                columns = t.columns.map { it.copy(id = ids.getValue(it.id)) },
                indexes = t.indexes.map { i ->
                    i.copy(
                        id = DiagramEdits.newId("i"),
                        columns = i.columns.map { it.copy(columnId = it.columnId?.let(ids::getValue)) },
                        includeColumnIds = i.includeColumnIds.map(ids::getValue),
                    )
                },
                uniqueConstraints = t.uniqueConstraints.map { u -> u.copy(id = DiagramEdits.newId("u"), columnIds = u.columnIds.map(ids::getValue)) },
                checkConstraints = t.checkConstraints.map { it.copy(id = DiagramEdits.newId("k")) },
                rowSecurity = t.rowSecurity.copy(policies = t.rowSecurity.policies.map { it.copy(id = DiagramEdits.newId("p")) }),
            )
        }
        val relationships = imported.relationships.map { r ->
            r.copy(
                id = DiagramEdits.newId("r"),
                parentTableId = tableIds[r.parentTableId] ?: r.parentTableId,
                childTableId = tableIds[r.childTableId] ?: r.childTableId,
                columns = r.columns.map { ColumnPair(column(r.childTableId, it.childColumnId), column(r.parentTableId, it.parentColumnId)) },
            )
        }
        // the first tables of a model bring its default schema along
        val defaultSchema = d.defaultSchema ?: imported.defaultSchema.takeIf { d.tables.isEmpty() }
        val (sqlBlocks, kept) = addedBlocks(d, imported.sqlBlocks)
        val result = AutoPlacement.place(d.copy(tables = d.tables + tables, relationships = d.relationships + relationships, defaultSchema = defaultSchema, extensions = (d.extensions + imported.extensions).distinct(), sqlBlocks = d.sqlBlocks + sqlBlocks), tables.map { it.id }.toSet())
        val names = tables.joinToString(", ") { qualified(it) }.ifEmpty { "no tables" }
        val extensions = (imported.extensions - d.extensions.toSet()).ifEmpty { null }?.let { " Extensions: " + it.joinToString(", ") + "." }.orEmpty()
        val ownSql = if (sqlBlocks.isEmpty()) "" else " Own SQL: " + sqlBlocks.joinToString(", ") { it.name } + "."
        val existingSql = if (kept.isEmpty()) "" else " Own SQL that exists already and was not changed (use set_own_sql): " + kept.joinToString(", ") + "."
        return OpResult(result, "Added $names and ${relationships.size} relationship(s).$extensions$ownSql$existingSql$notes")
    }

    /** The blocks of a script that are new, and the names of those that exist already, as tables do; grants always come along, in a block of their own. */
    private fun addedBlocks(d: Diagram, imported: List<SqlBlock>): Pair<List<SqlBlock>, List<String>> {
        val taken = d.sqlBlocks.map { it.name }.toMutableSet()
        val (existing, new) = imported.filter { b -> d.sqlBlocks.none { it.name == b.name && it.sql == b.sql } }.partition { it.name in taken && !RIGHTS.containsMatchIn(it.sql) }
        val added = new.map { b ->
            val name = generateSequence(1) { it + 1 }.map { if (it == 1) b.name else "${b.name} $it" }.first { taken.add(it) }
            b.copy(id = DiagramEdits.newId("s"), name = name)
        }
        return added to existing.map { it.name }
    }

    private val RIGHTS = Regex("""^\s*(?:SET\s+[^;]*;\s*)?(?:GRANT|REVOKE|DENY|ALTER\s+DEFAULT\s+PRIVILEGES)\b""", RegexOption.IGNORE_CASE)

    /** Indexes on the FK columns of every relationship that has none (databases that do not create them themselves). */
    fun addForeignKeyIndexes(d: Diagram): OpResult {
        val missing = ForeignKeyIndexes.missing(d)
        if (missing.isEmpty()) return OpResult(d, "Every foreign key has an index already.")
        val result = ForeignKeyIndexes.addAll(d)
        val created = result.tables.flatMap { t -> t.indexes.map { t.name to it.name } } - d.tables.flatMap { t -> t.indexes.map { t.name to it.name } }.toSet()
        return OpResult(result, "Created " + created.joinToString(", ") { (table, index) -> "$index on $table" } + ".")
    }

    /** Note below the content, connected to the given tables. */
    fun addNote(d: Diagram, text: String, attachTo: List<String> = emptyList()): OpResult {
        if (text.isBlank()) fail("The note text is empty.")
        val targets = attachTo.map { d.findTable(it) }
        val (added, id) = DiagramEdits.addNote(d, 0, 0, text)
        var result = AutoPlacement.place(added, setOf(id))
        targets.forEach { t -> result = DiagramEdits.addNoteConnection(result, id, t.id)?.first ?: result }
        return OpResult(result, "Created a note" + if (targets.isEmpty()) "." else " connected to " + targets.joinToString(", ") { it.name } + ".")
    }

    /** Adds tables to a category, creating it when it does not exist; [remove] takes them out instead. */
    fun setCategory(d: Diagram, category: String, tableNames: List<String>, remove: Boolean = false): OpResult {
        val name = category.trim()
        if (name.isEmpty()) fail("The category name is empty.")
        val tables = tableNames.map { d.findTable(it) }
        val existing = d.categories.firstOrNull { it.name == name } ?: d.categories.firstOrNull { it.name.equals(name, ignoreCase = true) }
        if (existing == null) {
            if (remove) fail("There is no category named \"$name\". Existing: " + d.categories.joinToString(", ") { it.name }.ifEmpty { "none" } + ".")
            val created = Category(DiagramEdits.newId("g"), name, tables.map { it.id }.distinct())
            return OpResult(d.copy(categories = d.categories + created), "Created category $name with " + tables.joinToString(", ") { it.name } + ".")
        }
        val result = CategoryEdits.setMembership(d, existing.id, tables.map { it.id }, member = !remove)
        return OpResult(result, (if (remove) "Removed from" else "Added to") + " category ${existing.name}: " + tables.joinToString(", ") { it.name } + ".")
    }

    // ------------------------------------------------------------ Helpers

    private fun fail(message: String): Nothing = throw AiOpException(message)

    private inline fun require(condition: Boolean, message: () -> String) {
        if (!condition) fail(message())
    }

    /** Evaluates [block] with English texts (model check findings, SQL headings) without switching the UI. */
    private fun <T> english(block: () -> T): T = Texts.inLanguage(Language.ENGLISH, block)

    /** [schema] as a table keeps it: `null` for the diagram's default. */
    private fun Diagram.ownSchema(schema: String?): String? = schema?.trim()?.ifEmpty { null }?.takeIf { it != defaultSchema }

    private fun Diagram.findTable(name: String): Table {
        val wanted = name.trim()
        val (schema, plain) = if ('.' in wanted) wanted.substringBefore('.') to wanted.substringAfter('.') else null to wanted
        fun find(ignoreCase: Boolean) = DialectConfig.of(database).let { config ->
            val named = tables.filter { it.name.equals(plain, ignoreCase) }
            if (config.features.schemas) config.inSchema(this, named, schema, ignoreCase) else named.filter { schema == null || it.schema.equals(schema, ignoreCase) }
        }
        val found = find(false).ifEmpty { find(true) }
        return when (found.size) {
            1 -> found.single()
            0 -> fail("There is no table or view named \"$wanted\". Existing: " + tables.joinToString(", ") { qualified(it) }.ifEmpty { "none" } + ".")
            else -> fail("\"$wanted\" is ambiguous; write it with the schema: " + found.joinToString(", ") { t -> listOfNotNull(schemaOf(t), t.name).joinToString(".") } + ".")
        }
    }

    /** ID of a table or view by name, or of a note written `note <n>` (1-based, in the model's order). */
    private fun Diagram.findNode(name: String): String {
        val wanted = name.trim()
        Regex("""note\s*#?\s*(\d+)""", RegexOption.IGNORE_CASE).matchEntire(wanted)?.let { m ->
            val n = m.groupValues[1].toInt()
            return notes.getOrNull(n - 1)?.id ?: fail("There is no note $n; the model has ${notes.size} note(s).")
        }
        return findTable(wanted).id
    }

    private fun Table.findColumn(name: String): Column {
        val wanted = name.trim()
        return columns.firstOrNull { it.name == wanted } ?: columns.firstOrNull { it.name.equals(wanted, ignoreCase = true) }
            ?: fail("${this.name} has no column named \"$wanted\". Columns: " + columns.joinToString(", ") { it.name }.ifEmpty { "none" } + ".")
    }

    private fun checkColumnNames(names: List<String>, existing: List<String>, table: String) {
        val clean = names.map { it.trim() }
        if (clean.any { it.isEmpty() }) fail("A column name is empty.")
        val taken = existing.map { it.lowercase() }.toSet()
        clean.firstOrNull { it.lowercase() in taken }?.let { fail("$table has a column named \"$it\" already.") }
        clean.groupBy { it.lowercase() }.values.firstOrNull { it.size > 1 }?.let { fail("The column \"${it.first()}\" is given twice.") }
    }

    private fun column(d: Diagram, spec: ColumnSpec): Column {
        if (spec.type.isBlank()) fail("Column ${spec.name.trim()}: the type is missing.")
        return Column(
            id = DiagramEdits.newId("c"),
            name = spec.name.trim(),
            type = spec.type.trim(),
            notNull = spec.notNull || spec.primaryKey,
            primaryKey = spec.primaryKey,
            unique = spec.unique,
            default = spec.default?.trim()?.ifEmpty { null }?.let { ColumnDefault.Expression(it) },
            identity = spec.identity?.let { identity(d, it) },
            comment = spec.comment,
        )
    }

    private fun identity(d: Diagram, value: String): Identity? {
        val v = value.trim().lowercase().replace(' ', '_').replace('-', '_')
        if (v.isEmpty() || v == "none") return null
        val kind = when (v) {
            "always" -> Identity.ALWAYS
            "by_default", "default" -> Identity.BY_DEFAULT
            "autoincrement", "auto_increment" -> Identity.AUTOINCREMENT
            else -> fail("Unknown identity \"$value\"; use always, by_default, autoincrement or none.")
        }
        val offered = DialectConfig.of(d.database).keyGeneration
        if (kind !in offered) {
            fail("${DialectConfig.of(d.database).name} does not offer identity \"$v\"; it offers: " +
                offered.joinToString(", ") { it.name.lowercase() }.ifEmpty { "none" } + ".")
        }
        return kind
    }

    private fun action(sql: String?): ReferentialAction? {
        val v = sql?.trim()?.ifEmpty { null } ?: return null
        return ReferentialAction.parse(v.replace('_', ' '))
            ?: fail("Unknown referential action \"$v\"; use one of " + ReferentialAction.entries.joinToString(", ") { it.sql } + ".")
    }

    /** First line of a note, shortened, for listings. */
    fun noteText(text: String): String = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.let { if (it.length > 60) it.take(60) + " …" else it } ?: ""

    private fun qualified(t: Table) = if (t.schema != null) "${t.schema}.${t.name}" else t.name

    private fun comment(text: String) = if (text.isBlank()) "" else " -- " + text.lines().joinToString(" ")

    private fun columnLine(c: Column): String = buildString {
        append(c.name)
        if (c.type.isNotBlank()) append(' ').append(c.type)
        if (c.primaryKey) append(" PK")
        if (c.notNull && !c.primaryKey) append(" NOT NULL")
        if (c.unique) append(" UNIQUE")
        c.identity?.let { append(" ").append(it.name.lowercase().replace('_', ' ')).append(" identity") }
        when (val def = c.default) {
            is ColumnDefault.Expression -> append(" DEFAULT ").append(def.sql)
            is ColumnDefault.Literal -> append(" DEFAULT '").append(def.value).append("'")
            null -> {}
        }
        if (c.rawConstraint.isNotBlank()) append(' ').append(c.rawConstraint.trim().replace(Regex("\\s+"), " "))
    }

    private fun relationshipLine(d: Diagram, r: Relationship): String {
        val parent = d.table(r.parentTableId)
        val child = d.table(r.childTableId)
        val pairs = r.columns.joinToString(", ") { p -> "${child?.column(p.childColumnId)?.name} -> ${parent?.column(p.parentColumnId)?.name}" }
        val actions = listOfNotNull(r.onDelete?.let { "ON DELETE ${it.sql}" }, r.onUpdate?.let { "ON UPDATE ${it.sql}" }).joinToString(" ")
        return "${child?.name} -> ${parent?.name} ($pairs)" + if (actions.isEmpty()) "" else " $actions"
    }
}
