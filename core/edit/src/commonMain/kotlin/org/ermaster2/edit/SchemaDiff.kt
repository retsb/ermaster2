package org.ermaster2.edit

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.Policy
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint

/** Kinds of elements a [SchemaDiff] names. */
enum class SchemaElement { MODEL, TABLE, VIEW, COLUMN, PRIMARY_KEY, UNIQUE, CHECK, CONSTRAINT, INDEX, POLICY, RELATIONSHIP, EXTENSION, OWN_SQL }

/** What can differ about an element; a [flag] is set (`yes`) or not (empty). */
enum class SchemaProperty(val flag: Boolean = false) {
    NAME,
    SCHEMA,
    TYPE,
    NOT_NULL(flag = true),
    DEFAULT,
    IDENTITY,
    COLLATION,
    CONSTRAINT,
    COLUMNS,
    COLUMN_ORDER,
    INCLUDE,
    METHOD,
    UNIQUE(flag = true),
    WHERE,
    OPTIONS,
    NULLS_NOT_DISTINCT(flag = true),
    DEFERRABLE(flag = true),
    INITIALLY_DEFERRED(flag = true),
    EXPRESSION,
    STRICT(flag = true),
    WITHOUT_ROWID(flag = true),
    ROW_SECURITY(flag = true),
    ROW_SECURITY_FORCED(flag = true),
    COMMAND,
    ROLES,
    RESTRICTIVE(flag = true),
    USING,
    WITH_CHECK,
    CHILD_TABLE,
    PARENT_TABLE,
    ON_UPDATE,
    ON_DELETE,
    QUERY,
    MATERIALIZED(flag = true),
    SECURITY_INVOKER(flag = true),
    SQL,
    POSITION,
    DEFAULT_SCHEMA,
    OWN_SQL_ORDER,
    COMMENT,
}

/**
 * How the schema of a model differs from an older version of it (#178): what reaches the database, unlike [DiagramDiff],
 * which says for the editor which elements were touched at all. Positions, colors, notes, categories, cardinalities and
 * the options of the export do not count.
 *
 * Elements belong together by their ID, so that a renamed one is recognized, and otherwise by their name (deleted and
 * created again, or a model imported anew). An import counts its IDs (`t1`, `c2` …), so those of two imports say
 * nothing about each other, unlike the ones the app gives: they count for tables and columns only, and not when they
 * contradict the names ([byNameOnly]).
 */
class SchemaDiff(val changes: List<Change>, val byNameOnly: Boolean, val matches: Matches) {
    enum class Kind { ADDED, REMOVED, CHANGED }

    /** [before] and [after] as text, empty for "none". */
    data class Detail(val property: SchemaProperty, val before: String, val after: String)

    data class Change(
        val kind: Kind,
        val element: SchemaElement,
        /** The name in the new version, or of what was removed; for one without a name what it consists of. */
        val name: String,
        /** ID in the new version, or of what was removed (for `UNIQUE` at a column that of the column); `null` for what has none. */
        val id: String?,
        /** What differs; for an added or removed element all it has. */
        val details: List<Detail> = emptyList(),
        /** Changes within a table or view; one that was added or removed as a whole has none. */
        val children: List<Change> = emptyList(),
    ) {
        /** The former name of a renamed element. */
        val oldName: String? get() = details.firstOrNull { kind == Kind.CHANGED && it.property == SchemaProperty.NAME }?.before

        /** A table counts itself only if more than its contents differ. */
        val count: Int get() = (if (kind != Kind.CHANGED || details.isNotEmpty()) 1 else 0) + children.sumOf { it.count }
    }

    /** The same element in both versions, or what only one of them has; [change] is `null` if it is as before. */
    open class Match<out T : Any>(val old: T?, val new: T?, val change: Change?) {
        val isKept: Boolean get() = old != null && new != null

        /** Kept, but different in more than [except]. */
        fun differs(vararg except: SchemaProperty): Boolean = isKept && change?.details.orEmpty().any { it.property !in except }

        fun has(property: SchemaProperty): Boolean = isKept && change?.details.orEmpty().any { it.property == property }
    }

    /** A table with what belongs together in it; the lists are empty for one that was added or removed. */
    class TableMatch(
        old: Table?, new: Table?, change: Change?,
        val columns: List<Match<Column>> = emptyList(),
        /** The table itself stands for its key. */
        val primaryKey: Match<Table> = Match(null, null, null),
        /** Also `UNIQUE` at a column, with the ID of the column. */
        val uniques: List<Match<UniqueConstraint>> = emptyList(),
        val checks: List<Match<CheckConstraint>> = emptyList(),
        val constraints: List<Match<String>> = emptyList(),
        val indexes: List<Match<Index>> = emptyList(),
        val policies: List<Match<Policy>> = emptyList(),
    ) : Match<Table>(old, new, change)

    /** All elements of both versions, for a migration, which also needs what stayed as it was. */
    class Matches(
        val tables: List<TableMatch>,
        val views: List<Match<Table>>,
        val relationships: List<Match<Relationship>>,
        val extensions: List<Match<String>>,
        val sqlBlocks: List<Match<SqlBlock>>,
    )

    val isEmpty: Boolean get() = changes.isEmpty()
    val count: Int get() = changes.sumOf { it.count }

    companion object {
        /** The changes from [before] to [after], two models for the same database. */
        fun of(before: Diagram, after: Diagram): SchemaDiff {
            require(before.database == after.database) { "The models are for different databases." }
            return SchemaComparison(before, after).run()
        }
    }
}

/** A property of an element: [text] for reading, [key] for comparing (references by what they refer to, not by name). */
private class Property(val property: SchemaProperty, val text: String, val key: String = text)

/** An element in one of the two versions; [item] is what it stands for in the model. */
private class Element(val kind: SchemaElement, val label: String, val id: String?, val properties: List<Property>, val item: Any? = null) {
    infix fun of(item: Any) = Element(kind, label, id, properties, item)
}

private class SchemaComparison(private val old: Diagram, private val new: Diagram) {
    private val config = DialectConfig.of(new.database)
    private val trustIds = !renumbered()

    private val tables = pairs(old.tables.filter { !it.isView }, new.tables.filter { !it.isView }, { it.id }, tableKeys(old), tableKeys(new), ::sameTable)
    private val views = pairs(old.tables.filter { it.isView }, new.tables.filter { it.isView }, { it.id }, tableKeys(old), tableKeys(new), ::sameTable)
    private val columns = tables.filter { it.first != null && it.second != null }.associate { (o, n) ->
        n!!.id to pairs(o!!.columns, n.columns, { it.id }, listOf { it.name }, listOf { it.name }) { _, _ -> true }
    }

    private val before = Side(
        old,
        (tables + views).mapNotNull { (o, n) -> if (o != null && n != null) o.id to n.id else null }.toMap(),
        tables.flatMap { (o, n) -> if (o == null || n == null) emptyList() else columns.getValue(n.id).mapNotNull { (a, b) -> if (a != null && b != null) (o.id to a.id) to b.id else null } }.toMap(),
    )
    private val after = Side(new, new.tables.associate { it.id to it.id }, new.tables.flatMap { t -> t.columns.map { (t.id to it.id) to it.id } }.toMap())

    fun run(): SchemaDiff {
        val extensions = matches<String>(byLabel(extensions(old), extensions(new)))
        val tables = tables.map { (o, n) -> table(o, n) }
        val views = views.map { (o, n) -> SchemaDiff.Match(o, n, view(o, n)) }
        val relationships = pairs(
            old.relationships.filter { it.columns.isNotEmpty() }, new.relationships.filter { it.columns.isNotEmpty() }, { it.id },
            listOf({ r -> r.name?.ifBlank { null }?.let { "$it of ${before.table(r.childTableId)}" } }, before::relationshipKey),
            listOf({ r -> r.name?.ifBlank { null }?.let { "$it of ${after.table(r.childTableId)}" } }, after::relationshipKey),
        ).map { (o, n) -> SchemaDiff.Match(o, n, change(o?.let(before::relationship), n?.let(after::relationship))) }
        val blocks = ownSql.map { (o, n) -> SchemaDiff.Match(o, n, change(o?.let(::block), n?.let(::block))) }
        return SchemaDiff(
            listOfNotNull(model()) + (extensions + tables + views + relationships + blocks).mapNotNull { it.change },
            byNameOnly = !trustIds,
            SchemaDiff.Matches(tables, views, relationships, extensions, blocks),
        )
    }

    // ------------------------------------------------------------ What belongs together

    /**
     * Whether the counted IDs were given anew: a table or column kept its name, but has another counted ID, or one that belonged
     * to another element. Editing on in the app does that only where an imported element takes the name of another one; then
     * renamed ones with counted IDs are not recognized, which is better than making up renames between two imports.
     */
    private fun renumbered(): Boolean {
        /** Of [name] in both versions; one of several with the same name is enough to agree. */
        fun <T> contradicts(o: List<T>, n: List<T>, oldName: (T) -> String?, newName: (T) -> String?, id: (T) -> String): Boolean {
            val oldIds = o.mapTo(HashSet(), id)
            val newByName = n.groupBy(newName, id)
            return o.groupBy(oldName, id).any { (name, a) ->
                val b = newByName[name].orEmpty()
                b.isNotEmpty() && a.none { it in b } && b.any { x -> COUNTED.matches(x) && (x in oldIds || a.any(COUNTED::matches)) }
            }
        }
        val oldName = tableKeys(old).first()
        val newName = tableKeys(new).first()
        if (contradicts(old.tables, new.tables, oldName, newName) { it.id }) return true
        val newTables = new.tables.filter { !it.isView }.associateBy(newName)
        // the app derives the columns of a view anew
        return old.tables.filter { !it.isView }.any { o -> newTables[oldName(o)]?.let { n -> contradicts(o.columns, n.columns, { it.name }, { it.name }) { it.id } } == true }
    }

    /** Two tables with the same counted ID: under another name only if they share a column, as different ones of two imports may have the same number. */
    private fun sameTable(o: Table, n: Table) = o.name == n.name || (o.columns.isEmpty() && n.columns.isEmpty()) || o.columns.any { c -> n.columns.any { it.name == c.name && it.id == c.id } }

    /** The name with the schema a table is in, then as the table itself says it (the default schema may differ). */
    private fun tableKeys(d: Diagram): List<(Table) -> String?> = listOf({ "${d.schemaOf(it).orEmpty()}.${it.name}" }, { "${it.schema.orEmpty()}.${it.name}" })

    /**
     * Pairs of the same element in both versions, in the order of the new one, then what was removed: by ID, the rest by the
     * first key that is equal ([oldKeys] and [newKeys] correspond). A counted ID says something only as far as [counted] allows.
     */
    private fun <T : Any> pairs(old: List<T>, new: List<T>, id: (T) -> String?, oldKeys: List<(T) -> String?>, newKeys: List<(T) -> String?>, counted: (T, T) -> Boolean = { _, _ -> false }): List<Pair<T?, T?>> {
        val oldLeft = old.toMutableList()
        val found = arrayOfNulls<Any>(new.size)

        fun pass(oldKey: (T) -> String?, newKey: (T) -> String?) {
            val byKey = HashMap<String, ArrayDeque<T>>()
            oldLeft.forEach { o -> oldKey(o)?.let { byKey.getOrPut(it) { ArrayDeque() }.add(o) } }
            val used = HashSet<T>()
            new.forEachIndexed { i, n ->
                if (found[i] == null) newKey(n)?.let { byKey[it]?.removeFirstOrNull() }?.let { found[i] = it; used += it }
            }
            oldLeft.removeAll(used)
        }
        val own = { x: T -> id(x)?.takeIf { !COUNTED.matches(it) } }
        pass(own, own)
        if (trustIds) {
            val oldById = oldLeft.associateBy(id)
            val related = new.filterTo(HashSet()) { n -> id(n)?.let(oldById::get)?.let { counted(it, n) } == true }
            pass(id) { n -> if (n in related) id(n) else null }
        }
        oldKeys.zip(newKeys).forEach { (o, n) -> pass(o, n) }
        @Suppress("UNCHECKED_CAST")
        return new.mapIndexed { i, n -> found[i] as T? to n } + oldLeft.map { it to null }
    }

    private val ownSql = pairs(old.sqlBlocks.filter { it.sql.isNotBlank() }, new.sqlBlocks.filter { it.sql.isNotBlank() }, { it.id }, listOf({ it.name }, { it.sql.trim() }), listOf({ it.name }, { it.sql.trim() }))

    // ------------------------------------------------------------ Differences

    private fun change(o: Element?, n: Element?, children: List<SchemaDiff.Change> = emptyList()): SchemaDiff.Change? {
        val element = n ?: o ?: return null
        val a = o?.properties.orEmpty().associateBy { it.property }
        val b = n?.properties.orEmpty().associateBy { it.property }
        val details = SchemaProperty.entries.filter { a[it]?.key.orEmpty() != b[it]?.key.orEmpty() }.map { SchemaDiff.Detail(it, a[it]?.text.orEmpty(), b[it]?.text.orEmpty()) }
        val kind = if (o == null) SchemaDiff.Kind.ADDED else if (n == null) SchemaDiff.Kind.REMOVED else SchemaDiff.Kind.CHANGED
        if (kind == SchemaDiff.Kind.CHANGED && details.isEmpty() && children.isEmpty()) return null
        return SchemaDiff.Change(kind, element.kind, element.label, element.id, details, children)
    }

    /** Elements without an ID of their own, the same if their labels are. */
    private fun byLabel(o: List<Element>, n: List<Element>) = pairs(o, n, { null }, listOf { it.label }, listOf { it.label })

    /** [T]: what the elements stand for ([Element.item]). */
    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> matches(pairs: List<Pair<Element?, Element?>>): List<SchemaDiff.Match<T>> =
        pairs.map { (a, b) -> SchemaDiff.Match(a?.item as T?, b?.item as T?, change(a, b)) }

    private fun model(): SchemaDiff.Change? {
        // the order of the statements within a position; blocks that came, went or moved to another one say so themselves
        val kept = ownSql.mapNotNull { (o, n) -> if (o != null && n != null && o.position == n.position) o to n else null }
        val oldOrder = kept.sortedBy { (o, _) -> old.sqlBlocks.indexOf(o) }
        val moved = SqlPosition.entries.filter { p -> kept.filter { it.second.position == p } != oldOrder.filter { it.second.position == p } }

        fun names(order: List<String>) = order.joinToString(", ")
        return change(
            element(SchemaElement.MODEL, "", null, text(SchemaProperty.DEFAULT_SCHEMA, old.defaultSchema), Property(SchemaProperty.OWN_SQL_ORDER, names(oldOrder.filter { it.first.position in moved }.map { it.first.name }), "old".takeIf { moved.isNotEmpty() }.orEmpty())),
            element(SchemaElement.MODEL, "", null, text(SchemaProperty.DEFAULT_SCHEMA, new.defaultSchema), Property(SchemaProperty.OWN_SQL_ORDER, names(kept.filter { it.second.position in moved }.map { it.second.name }), "new".takeIf { moved.isNotEmpty() }.orEmpty())),
        )
    }

    private fun extensions(d: Diagram) = config.extensionsUsed(d).map { element(SchemaElement.EXTENSION, it.name, null) of it.name }

    private fun block(b: SqlBlock) =
        element(SchemaElement.OWN_SQL, b.name, b.id, text(SchemaProperty.POSITION, b.position.name.lowercase()), text(SchemaProperty.SQL, b.sql))

    /** Whether two tables are in the same schema; that the default one is another says the model itself. */
    private fun sameSchema(o: Table?, n: Table?) =
        o != null && n != null && (old.schemaOf(o) == new.schemaOf(n) || (o.schema.isNullOrBlank() && n.schema.isNullOrBlank()))

    private fun table(o: Table?, n: Table?): SchemaDiff.TableMatch {
        if (o == null || n == null) return SchemaDiff.TableMatch(o, n, change(o?.let { before.table(it) }, n?.let { after.table(it) }))
        val pairs = columns.getValue(n.id)
        val kept = pairs.mapNotNull { (a, b) -> if (a != null && b != null) a to b else null }
        val oldOrder = kept.sortedBy { (a, _) -> o.columns.indexOf(a) }
        val moved = oldOrder != kept
        val columns = pairs.map { (a, b) ->
            SchemaDiff.Match(a, b, change(
                // the type of a computed column follows from its expression, and only a database knows it
                a?.let { before.column(if (b != null && config.isComputed(a) && config.isComputed(b)) a.copy(type = b.type) else a) }, b?.let { after.column(it) },
            ))
        }
        val primaryKey = SchemaDiff.Match(o.takeIf { it.primaryKey.isNotEmpty() }, n.takeIf { it.primaryKey.isNotEmpty() }, change(before.primaryKey(o), after.primaryKey(n)))
        val uniques = matches<UniqueConstraint>(compare(before.uniques(o), after.uniques(n)))
        val checks = matches<CheckConstraint>(compare(before.checks(o), after.checks(n)))
        val constraints = matches<String>(byLabel(before.constraints(o), after.constraints(n)))
        val indexes = matches<Index>(compare(before.indexes(o), after.indexes(n)))
        val policies = matches<Policy>(compare(o.rowSecurity.policies.map(before::policy), n.rowSecurity.policies.map(after::policy)))
        val change = change(
            before.table(o, sameSchema(o, n), Property(SchemaProperty.COLUMN_ORDER, oldOrder.joinToString(", ") { it.first.name }, if (moved) "old" else "")),
            after.table(n, sameSchema(o, n), Property(SchemaProperty.COLUMN_ORDER, kept.joinToString(", ") { it.second.name }, if (moved) "new" else "")),
            (columns + primaryKey + uniques + checks + constraints + indexes + policies).mapNotNull { it.change },
        )
        return SchemaDiff.TableMatch(o, n, change, columns, primaryKey, uniques, checks, constraints, indexes, policies)
    }

    private fun view(o: Table?, n: Table?): SchemaDiff.Change? {
        if (o == null || n == null) return change(o?.let { before.view(it) }, n?.let { after.view(it) })
        // the columns follow from the query; only their comments are part of the DDL
        val comments = pairs(o.columns, n.columns, { null }, listOf { it.name }, listOf { it.name }).mapNotNull { (a, b) ->
            fun comment(c: Column?) = element(SchemaElement.COLUMN, (b ?: a)!!.name, (b ?: a)!!.id, text(SchemaProperty.COMMENT, c?.comment))
            change(comment(a), comment(b))
        }
        return change(before.view(o, sameSchema(o, n)), after.view(n, sameSchema(o, n)), comments)
    }

    /** Constraints, indexes and policies: by ID, name, or what they consist of. */
    private fun compare(o: List<Element>, n: List<Element>): List<Pair<Element?, Element?>> {
        fun name(e: Element) = e.properties.first { it.property == SchemaProperty.NAME }.text.ifEmpty { null }
        fun content(e: Element) = e.properties.filter { it.property in CONTENT }.joinToString("\u0000") { it.key }.ifEmpty { null }
        return pairs(o, n, { it.id }, listOf(::name, ::content), listOf(::name, ::content))
    }

    /** One of the versions; [tableKeys] and [columnKeys] lead from its IDs to those of the new version. */
    private inner class Side(val d: Diagram, private val tableKeys: Map<String, String>, private val columnKeys: Map<Pair<String, String>, String>) {
        /** Key of a table or column, the same in both versions; what the new one lacks has a key of its own. */
        fun table(id: String) = tableKeys[id] ?: "removed $id"
        private fun column(table: String, id: String) = columnKeys[table to id] ?: "removed $table $id"
        private fun columnName(table: Table?, id: String) = table?.column(id)?.name ?: "?"

        private fun columnList(property: SchemaProperty, t: Table, ids: List<String>) =
            Property(property, ids.joinToString(", ") { columnName(t, it) }, ids.joinToString(",") { column(t.id, it) })

        fun table(t: Table, sameSchema: Boolean = false, order: Property? = null) = element(
            SchemaElement.TABLE, d.displayName(t), t.id,
            text(SchemaProperty.NAME, t.name), schema(t, sameSchema), order,
            // the columns of a table in both versions are compared one by one
            Property(SchemaProperty.COLUMNS, t.columns.joinToString(", ") { it.name }, if (order == null) "all" else ""),
            text(SchemaProperty.OPTIONS, t.rawOptions), flag(SchemaProperty.STRICT, t.strict), flag(SchemaProperty.WITHOUT_ROWID, t.withoutRowid),
            flag(SchemaProperty.ROW_SECURITY, t.rowSecurity.enabled), flag(SchemaProperty.ROW_SECURITY_FORCED, t.rowSecurity.forced),
            text(SchemaProperty.COMMENT, t.comment),
        )

        fun view(t: Table, sameSchema: Boolean = false) = element(
            SchemaElement.VIEW, d.displayName(t), t.id,
            text(SchemaProperty.NAME, t.name), schema(t, sameSchema), text(SchemaProperty.QUERY, t.view!!.sql.trimEnd { it == ';' || it.isWhitespace() }),
            flag(SchemaProperty.MATERIALIZED, t.view!!.materialized), flag(SchemaProperty.SECURITY_INVOKER, t.view!!.securityInvoker && !t.view!!.materialized),
            text(SchemaProperty.COMMENT, t.comment),
        )

        private fun schema(t: Table, same: Boolean) = Property(SchemaProperty.SCHEMA, d.schemaOf(t).orEmpty(), if (same) "" else d.schemaOf(t).orEmpty())

        fun column(c: Column) = element(
            SchemaElement.COLUMN, c.name, c.id,
            text(SchemaProperty.NAME, c.name), Property(SchemaProperty.TYPE, c.type.trim(), typeKey(c.type)), flag(SchemaProperty.NOT_NULL, c.notNull),
            text(SchemaProperty.DEFAULT, when (val v = c.default) {
                null -> null
                is ColumnDefault.Literal -> "'${v.value.replace("'", "''")}'"
                is ColumnDefault.Expression -> v.sql
            }),
            text(SchemaProperty.IDENTITY, c.identity?.sql), text(SchemaProperty.COLLATION, c.collation), text(SchemaProperty.CONSTRAINT, c.rawConstraint),
            text(SchemaProperty.COMMENT, c.comment),
        )

        fun primaryKey(t: Table) = t.primaryKey.ifEmpty { null }?.let { pk ->
            element(SchemaElement.PRIMARY_KEY, t.primaryKeyName?.takeIf { it.isNotBlank() && config.features.namedPrimaryKey } ?: pk.joinToString(", ") { it.name }, null, text(SchemaProperty.NAME, t.primaryKeyName.takeIf { config.features.namedPrimaryKey }), columnList(SchemaProperty.COLUMNS, t, pk.map { it.id }))
        }

        /** `UNIQUE` at a column is the same constraint as one of the table over this column alone. */
        fun uniques(t: Table) = t.columns.filter { it.unique }.map { c ->
            element(SchemaElement.UNIQUE, c.uniqueName?.ifBlank { null } ?: c.name, c.id, text(SchemaProperty.NAME, c.uniqueName), columnList(SchemaProperty.COLUMNS, t, listOf(c.id))) of UniqueConstraint(c.id, c.uniqueName, listOf(c.id))
        } + t.uniqueConstraints.filter { it.columnIds.isNotEmpty() }.map { u ->
            element(
                SchemaElement.UNIQUE, u.name?.ifBlank { null } ?: u.columnIds.joinToString(", ") { columnName(t, it) }, u.id,
                text(SchemaProperty.NAME, u.name), columnList(SchemaProperty.COLUMNS, t, u.columnIds), flag(SchemaProperty.NULLS_NOT_DISTINCT, u.nullsNotDistinct),
                flag(SchemaProperty.DEFERRABLE, u.deferrable), flag(SchemaProperty.INITIALLY_DEFERRED, u.deferrable && u.initiallyDeferred),
            ) of u
        }

        fun checks(t: Table) = t.checkConstraints.filter { it.expression.isNotBlank() }.map { element(SchemaElement.CHECK, it.name?.ifBlank { null } ?: it.expression.trim(), it.id, text(SchemaProperty.NAME, it.name), text(SchemaProperty.EXPRESSION, it.expression)) of it }

        fun constraints(t: Table) = t.rawConstraints.map { it.trim() }.filter { it.isNotEmpty() }.map { element(SchemaElement.CONSTRAINT, it, null) of it }

        /** The export leaves out an index without columns, as other drafts. */
        fun indexes(t: Table) = t.indexes.filter { it.columns.isNotEmpty() }.map { index(t, it) }

        private fun index(t: Table, i: Index) = element(
            SchemaElement.INDEX, i.name, i.id,
            text(SchemaProperty.NAME, i.name),
            Property(
                SchemaProperty.COLUMNS,
                i.columns.joinToString(", ") { c -> (c.columnId?.let { columnName(t, it) } ?: c.expression.orEmpty()) + c.operatorClass?.let { " $it" }.orEmpty() + if (c.descending) " DESC" else "" },
                i.columns.joinToString("\u0000") { c -> (c.columnId?.let { column(t.id, it) } ?: "expression ${c.expression?.trim()}") + "\u0001${c.operatorClass.orEmpty()}\u0001${c.descending}" },
            ),
            columnList(SchemaProperty.INCLUDE, t, i.includeColumnIds), Property(SchemaProperty.METHOD, i.method.orEmpty().trim(), i.method.orEmpty().trim().lowercase().takeIf { it != config.indexMethods.default }.orEmpty()), flag(SchemaProperty.UNIQUE, i.unique), text(SchemaProperty.WHERE, i.where),
            text(SchemaProperty.OPTIONS, i.options), flag(SchemaProperty.NULLS_NOT_DISTINCT, i.unique && i.nullsNotDistinct), text(SchemaProperty.COMMENT, i.comment),
        ) of i

        fun policy(p: Policy) = element(
            SchemaElement.POLICY, p.name, p.id,
            text(SchemaProperty.NAME, p.name), text(SchemaProperty.COMMAND, p.command.name), Property(SchemaProperty.ROLES, p.roles.joinToString(", "), p.roles.sorted().joinToString()),
            flag(SchemaProperty.RESTRICTIVE, p.restrictive), text(SchemaProperty.USING, p.using), text(SchemaProperty.WITH_CHECK, p.check), text(SchemaProperty.COMMENT, p.comment),
        ) of p

        fun relationshipKey(r: Relationship) = table(r.childTableId) + " " + table(r.parentTableId) + " " + columnPairs(r)

        private fun columnPairs(r: Relationship) = r.columns.map { column(r.childTableId, it.childColumnId) + "=" + column(r.parentTableId, it.parentColumnId) }.sorted().joinToString()

        fun relationship(r: Relationship): Element {
            val child = d.table(r.childTableId)
            val parent = d.table(r.parentTableId)
            fun name(t: Table?) = t?.let(d::displayName) ?: "?"

            // NO ACTION is what holds without one
            fun action(a: ReferentialAction?) = a?.takeIf { it != ReferentialAction.NO_ACTION }?.sql
            return element(
                SchemaElement.RELATIONSHIP, r.name?.ifBlank { null } ?: "${name(child)} → ${name(parent)}", r.id,
                text(SchemaProperty.NAME, r.name), Property(SchemaProperty.CHILD_TABLE, name(child), table(r.childTableId)), Property(SchemaProperty.PARENT_TABLE, name(parent), table(r.parentTableId)),
                Property(SchemaProperty.COLUMNS, r.columns.joinToString(", ") { "${columnName(child, it.childColumnId)}=${columnName(parent, it.parentColumnId)}" }, columnPairs(r)),
                text(SchemaProperty.ON_UPDATE, action(r.onUpdate)), text(SchemaProperty.ON_DELETE, action(r.onDelete)),
            )
        }
    }

    private fun element(kind: SchemaElement, label: String, id: String?, vararg properties: Property?) = Element(kind, label, id, properties.filterNotNull())

    /** The type independent of its spelling; what stands in quotes (the values of an `enum`, a name) counts as it is. */
    private fun typeKey(type: String): String {
        val quoted = QUOTED.findAll(type).map { it.value }.toList()
        if (quoted.isEmpty()) return config.typeSystem.normalize(type)
        return config.typeSystem.normalize(QUOTED.replace(type, "?")) + quoted
    }

    /** Line ends and blanks around a text make no difference. */
    private fun text(property: SchemaProperty, value: String?) = Property(property, value.orEmpty().replace("\r\n", "\n").trim())

    private fun flag(property: SchemaProperty, set: Boolean) = Property(property, if (set) "yes" else "")

    private companion object {
        /** IDs as the imports count them (`t1`, from `.erm` also `t3.i0`, `c5@t3`); those the app gives (12 hexadecimal digits, which may look the same) are longer. */
        val COUNTED = Regex("[a-z]{1,3}[0-9]{1,7}([.@][a-z]{1,3}[0-9]{1,7})*+")

        val QUOTED = Regex("""'(?:[^']|'')*+'|"[^"]*"|`[^`]*`""")

        /** What makes a constraint or an index the same without its name. */
        val CONTENT = setOf(SchemaProperty.COLUMNS, SchemaProperty.EXPRESSION)
    }
}
