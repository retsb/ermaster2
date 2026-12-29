package org.ermaster2.postgres

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.OwnSql
import org.ermaster2.dialect.SqlText
import org.ermaster2.edit.MigrationGenerator
import org.ermaster2.edit.SchemaDiff
import org.ermaster2.edit.SchemaProperty
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Relationship
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.postgres.PostgresDdlGenerator.literal
import org.ermaster2.postgres.PostgresDdlGenerator.qualify
import org.ermaster2.postgres.PostgresDdlGenerator.quoteIdentifier

/**
 * The migration from one version of a model to another (#178).
 *
 * Order: what depends on a changed column is dropped under its old name, then come the renames, and from there on everything has
 * its new name: new tables, columns, keys, indexes, foreign keys, views. What loses data stands in the script as a comment, at the
 * place where it works once the comment signs are removed.
 */
object PostgresMigration : MigrationGenerator {
    override fun generate(before: Diagram, after: Diagram): String = Migration(before.withSchemasResolved(), after.withSchemasResolved()).write()
}

private val config = DialectConfig.of(Database.POSTGRESQL)

private class Migration(before: Diagram, private val after: Diagram) {
    private val options = after.exportOptions.copy(dropTables = false)
    private val oldOptions = before.exportOptions
    private val old = PostgresDdlGenerator.Writer(before, oldOptions)
    private val new = PostgresDdlGenerator.Writer(after, options)
    private val comparison = SchemaDiff.of(before, after)
    private val diff = comparison.matches
    private val oldNames = ConstraintNames(old)
    private val newNames = ConstraintNames(new)
    private val out = StringBuilder()
    private val byHand = mutableListOf<String>()

    private val kept = diff.tables.filter { it.isKept }.map(::KeptTable)
    private val added = diff.tables.filter { it.old == null }.map { it.new!! }
    private val removed = diff.tables.filter { it.new == null }.map { it.old!! }

    /** Names of tables and views a statement on which fails while a view or policy uses them, in lower case. */
    private val touched: Set<String>
    private val views: List<ViewStep>

    init {
        val names = (removed.map { it.name } + kept.filter { it.isTouched }.map { it.old.name }).mapTo(HashSet()) { it.lowercase() }
        views = diff.views.map { m ->
            ViewStep(m, exists = m.old?.view?.sql?.isNotBlank() == true, wanted = m.new?.view?.sql?.isNotBlank() == true, changed = m.differs(SchemaProperty.COMMENT))
        }
        // unchanged SQL that means another table now, as the name went over to it
        names += kept.filter { t -> t.oldName != t.newName && after.tables.any { it.id != t.new.id && it.name == t.old.name } }.map { it.old.name.lowercase() }
        // PostgreSQL resolves * and NATURAL JOIN when the view is created
        val extended = kept.filter { it.isExtended }.mapTo(HashSet()) { it.old.name.lowercase() }
        fun stale(sql: String) = mentions(sql, names) || (mentions(sql, extended) && ('*' in code(sql) || mentions(sql, setOf("natural"))))
        // a view may use another one
        do {
            val before = names.size
            views.filter { it.exists && (it.changed || it.match.new == null || stale(it.match.old!!.view!!.sql)) }.forEach {
                it.changed = true
                names += it.match.old!!.name.lowercase()
            }
        } while (names.size > before)
        touched = names
    }

    /** What exists follows from the export options of the old version; what exists already stays, also if the new one no longer exports it. */
    private val foreignKeys = run {
        val oldKeys = if (oldOptions.foreignKeys) old.relationships.mapTo(HashSet()) { it.first.id } else emptySet()
        val newKeys = new.relationships.mapTo(HashSet()) { it.first.id }
        diff.relationships.map { m ->
            val existing = m.old?.takeIf { it.id in oldKeys }
            ForeignKeyStep(m, existing, m.new?.takeIf { it.id in newKeys && (options.foreignKeys || existing != null) })
        }
    }

    // ------------------------------------------------------------ What happens to the elements

    private class ViewStep(val match: SchemaDiff.Match<Table>, val exists: Boolean, val wanted: Boolean, var changed: Boolean) {
        val drop get() = exists && (changed || !wanted)
        val create get() = wanted && (changed || !exists)
    }

    private inner class ForeignKeyStep(match: SchemaDiff.Match<Relationship>, val old: Relationship?, val new: Relationship?) {
        val again = old != null && new != null && (match.differs(SchemaProperty.NAME) || dependsOnChange(old))
        val drop = old != null && (new == null || again)
        val create = new != null && (old == null || again)

        private fun dependsOnChange(r: Relationship): Boolean {
            val child = kept.firstOrNull { it.old.id == r.childTableId }
            val parent = kept.firstOrNull { it.old.id == r.parentTableId }
            return r.columns.any { child?.isTouched(it.childColumnId) == true || parent?.isTouched(it.parentColumnId) == true } ||
                parent?.droppedKeys.orEmpty().any { key -> key == r.columns.mapTo(HashSet()) { it.parentColumnId } }
        }
    }

    private inner class KeptTable(val match: SchemaDiff.TableMatch) {
        val old = match.old!!
        val new = match.new!!
        val oldName = qualify(old.schema, old.name)
        val newName = qualify(new.schema, new.name)

        /** Other type or collation, IDs of the old version. */
        private val retyped = match.columns.filter { m -> m.isKept && (m.has(SchemaProperty.COLLATION) || !sameType(baseType(m.old!!.type), baseType(m.new!!.type))) }.mapTo(HashSet()) { it.old!!.id }
        private val gone = match.columns.filter { it.new == null }.mapTo(HashSet()) { it.old!!.id }

        /** Old names that belong to another column now: unchanged SQL with such a name means something else. */
        private val reused = match.columns.filter { m -> m.old != null && m.old!!.name != m.new?.name && new.columns.any { it.name == m.old!!.name } }.mapTo(HashSet()) { it.old!!.name.lowercase() }

        /** Whether `*` stands for other columns or names than before. */
        val isExtended = match.columns.any { it.old == null || it.has(SchemaProperty.NAME) }

        /** Generated columns that are dropped and added again: their values are computed anyway. */
        val rebuilt: Set<String> = match.columns.filter { m ->
            m.isKept && isGenerated(m.old!!) && isGenerated(m.new!!) &&
                (m.has(SchemaProperty.CONSTRAINT) || m.old!!.id in retyped || mentions(m.old!!.rawConstraint, names(retyped + gone) + reused))
        }.mapTo(HashSet()) { it.old!!.id }

        /** Between ordinary and generated there is no way but a new column (only a stored one can become ordinary). */
        val replaced: Set<String> = match.columns.filter { m ->
            m.isKept && isGenerated(m.old!!) != isGenerated(m.new!!) && !(isGenerated(m.old!!) && STORED.containsMatchIn(m.old!!.rawConstraint))
        }.mapTo(HashSet()) { it.old!!.id }

        private val primaryKeyDropped = match.primaryKey.old != null && (match.primaryKey.new == null || again(match.primaryKey, old.primaryKey.map { it.id }))
        val isTouched get() = retyped.isNotEmpty() || gone.isNotEmpty() || rebuilt.isNotEmpty() || replaced.isNotEmpty() || reused.isNotEmpty() || primaryKeyDropped

        fun isTouched(column: String) = column in retyped || column in rebuilt || column in replaced
        private fun names(ids: Set<String>) = old.columns.filter { it.id in ids }.mapTo(HashSet()) { it.name.lowercase() }
        private fun mentionsTouched(sql: String?) = sql != null && mentions(sql, names(retyped + rebuilt + replaced) + reused)

        /** Whether a constraint or index over [columns] has to be dropped and created again; a new type alone PostgreSQL handles itself. */
        private fun again(m: SchemaDiff.Match<Any>, columns: List<String>, sql: List<String?> = emptyList(), vararg except: SchemaProperty) =
            m.differs(SchemaProperty.NAME, *except) || columns.any { it in rebuilt || it in replaced } || sql.any(::mentionsTouched)

        /** A step for each constraint: its name before, its name after and how it is added. */
        val constraints: List<ConstraintStep> = buildList {
            val pk = match.primaryKey
            if (pk.old != null || pk.new != null) {
                add(ConstraintStep(pk.old?.let { oldNames.primaryKey(it) }, pk.new?.let { newNames.primaryKey(it) }, pk.new?.let { this@Migration.new.primaryKey(it.copy(primaryKeyName = newNames.givenPrimaryKey(it))) }, primaryKeyDropped, indexed = true))
            }
            match.uniques.forEach { m ->
                val sql = m.new?.let { this@Migration.new.unique(new, it.copy(name = newNames.givenUnique(new, it))) }
                add(ConstraintStep(m.old?.let { oldNames.unique(old, it) }, m.new?.let { newNames.unique(new, it) }, sql, m.isKept && again(m, m.old!!.columnIds), indexed = true))
            }
            match.checks.forEach { m ->
                add(ConstraintStep(m.old?.let { oldNames.check(old, it) }, m.new?.let { newNames.check(new, it) }, m.new?.let(this@Migration.new::check), m.isKept && again(m, emptyList(), listOf(m.old!!.expression))))
            }
            match.columns.filter { m -> m.isKept && m.old!!.id !in rebuilt && m.old!!.id !in replaced && !isRawByHand(m) }.forEach { m ->
                val left = rawChecks(m.new!!).toMutableList()
                fun sql(c: Pair<CheckConstraint, IntRange>) = m.new!!.rawConstraint.substring(c.second)
                rawChecks(m.old!!).forEach { (o, _) ->
                    val same = left.firstOrNull { (n, _) -> n.name == o.name && n.expression.trim() == o.expression.trim() }?.also(left::remove)
                    add(ConstraintStep(oldNames.check(old, o), same?.let { newNames.check(new, it.first) }, same?.let(::sql), mentionsTouched(o.expression)))
                }
                left.forEach { add(ConstraintStep(null, newNames.check(new, it.first), sql(it), false)) }
            }
            // the old version of one without a name may still be there
            val nameless = match.constraints.any { it.new == null && !CONSTRAINT_NAME.containsMatchIn(it.old!!) }
            match.constraints.forEach { m ->
                // the same text in both versions; a constraint without a name can only be hinted at
                val name = (m.old ?: m.new)?.let { CONSTRAINT_NAME.find(it) }?.let { unquote(it.groupValues[1]) }
                val again = m.isKept && mentions(m.old!!, names(rebuilt + replaced) + reused)
                if (name != null && ((m.new ?: m.old)!!.let(ADDABLE::containsMatchIn))) add(ConstraintStep(name.takeIf { m.old != null }, name.takeIf { m.new != null }, m.new, again))
                else if (m.old == null && ADDABLE.containsMatchIn(m.new!!)) add(ConstraintStep(null, "", m.new, false, held = nameless && !CONSTRAINT_NAME.containsMatchIn(m.new!!)))
                else if (!m.isKept || again) byHand += hint(Txt.postgresMigration.constraintByHand(table = newName, constraint = oneLine(m.new ?: m.old!!)))
            }
        }

        val indexes = match.indexes.map { m ->
            val existed = oldOptions.indexes && m.old?.let { this@Migration.old.createIndex(old, it) } != null
            val sql = m.new?.takeIf { options.indexes || existed }?.let { this@Migration.new.createIndex(new, it) }
            val again = m.isKept && again(m, m.old!!.columns.mapNotNull { it.columnId } + m.old!!.includeColumnIds, m.old!!.columns.map { it.expression } + m.old!!.where, SchemaProperty.COMMENT)
            IndexStep(m.old.takeIf { existed }?.name, m.new.takeIf { sql != null }?.name, sql, again, m.new?.unique == true, m.new?.comment.orEmpty(), m.has(SchemaProperty.COMMENT))
        }

        /** Column sets a foreign key may lean on whose constraint or index is dropped. */
        val droppedKeys: List<Set<String>> = buildList {
            if (primaryKeyDropped) add(old.primaryKey.mapTo(HashSet()) { it.id })
            match.uniques.filter { m -> m.old?.let { oldNames.unique(old, it) } != null && (m.new?.let { newNames.unique(new, it) } == null || again(m, m.old!!.columnIds)) }.forEach { add(it.old!!.columnIds.toSet()) }
            match.indexes.zip(indexes).filter { (m, step) -> m.old?.unique == true && step.drop }.forEach { (m, _) -> add(m.old!!.columns.mapNotNullTo(HashSet()) { it.columnId }) }
        }

        /** Foreign keys as free text on such a table are in the way. */
        val isKeyTouched get() = droppedKeys.isNotEmpty() || retyped.isNotEmpty()

        /** Whether the columns end up in another order than in the model: added ones come last. */
        val isOrderDifferent: Boolean get() {
            val (stay, come) = match.columns.filter { it.new != null }.partition { it.old != null && it.old!!.id !in rebuilt }
            val order = stay.sortedBy { m -> old.columns.indexOfFirst { it.id == m.old!!.id } } + come.sortedBy { isGenerated(it.new!!) }
            return match.change != null && order.map { it.new!!.id } != new.columns.map { it.id }
        }

        fun dropsPolicy(m: SchemaDiff.Match<org.ermaster2.model.Policy>): Boolean {
            val p = m.old ?: return false
            return m.new == null || m.differs(SchemaProperty.COMMENT) || listOf(p.using, p.check).any { mentions(it, touched) || mentions(it, names(retyped + rebuilt + replaced + gone) + reused) }
        }
    }

    /** [indexed]: an index of the same name comes with it; [held]: only as a comment, as something has to be done by hand before. */
    private class ConstraintStep(val oldName: String?, val newName: String?, val sql: String?, again: Boolean, val indexed: Boolean = false, val held: Boolean = false) {
        val drop = oldName != null && (newName == null || again)
        val create = newName != null && (oldName == null || again)
    }

    private class IndexStep(val oldName: String?, val newName: String?, val sql: String?, again: Boolean, val unique: Boolean, val comment: String, val commentChanged: Boolean) {
        val drop = oldName != null && (newName == null || again)
        val create = newName != null && (oldName == null || again)
    }

    // ------------------------------------------------------------ The script

    fun write(): String {
        section(Txt.postgresMigration.dropDependents) { dropDependents() }
        section(Txt.postgresMigration.removed) { removed() }
        section(Txt.postgresMigration.renames) { renames() }
        val extensions = diff.extensions.filter { it.old == null || !oldOptions.extensions }.map { it.new }
        if (options.extensions) section(Txt.postgresDdlGenerator.extensions) { config.extensionsUsed(after).filter { it.name in extensions }.forEach { add(new.createExtension(it.name)) } }
        ownSql(SqlPosition.BEFORE_TABLES)
        section(Txt.common.tablesSection) { new.tables.filter { it in added }.forEach { add(new.statements { createTable(it) }) } }
        section(Txt.postgresMigration.columns) {
            kept.forEach { t ->
                // a generated column can only use what is there already, with its final type
                val (generated, ordinary) = t.match.columns.partition { m -> m.new?.let(::isGenerated) == true }
                (ordinary + generated).forEach { column(t, it) }
            }
        }
        section(Txt.postgresMigration.constraints, Txt.postgresMigration.dataMayViolate) {
            kept.forEach { t -> t.constraints.filter { it.create }.forEach { add("ALTER TABLE ${t.newName} ADD ${it.sql};".let { sql -> if (it.held) comment(sql) else sql }) } }
        }
        val unique = kept.any { t -> t.indexes.any { it.create && it.unique } }
        section(Txt.common.indexes, Txt.postgresMigration.dataMayViolate.takeIf { unique }) {
            kept.forEach { t -> t.indexes.filter { it.create }.forEach { add(it.sql!!) } }
            if (options.indexes) new.tables.filter { it in added }.forEach { t -> t.indexes.forEach { i -> new.createIndex(t, i)?.let(::add) } }
        }
        section(Txt.common.foreignKeys, Txt.postgresMigration.dataMayViolate) {
            val create = foreignKeys.filter { it.create }.mapTo(HashSet()) { it.new!!.id }
            new.relationships.filter { it.first.id in create }.forEach { add(it.second) }
        }
        ownSql(SqlPosition.BEFORE_VIEWS)
        section(Txt.common.viewsSection) {
            val create = views.filter { it.create }.mapTo(HashSet()) { it.match.new!!.id }
            new.views.filter { it.id in create }.forEach { v -> add(new.statements { createView(v) }) }
        }
        if (options.comments) section(Txt.common.comments) { comments() }
        ownSql(SqlPosition.AT_END)
        section(Txt.common.rowSecurity) { rowSecurity() }
        // behind the columns whose types come from it, and the tables that move
        section(Txt.postgresMigration.unused) {
            if (options.extensions) diff.extensions.filter { it.new == null }.forEach { add(comment("DROP EXTENSION ${quoteIdentifier(it.old!!)};")) }
            if (options.createSchemas) (config.schemasToCreate(old.diagram.tables) - config.schemasToCreate(after.tables).toSet()).forEach { add(comment("DROP SCHEMA ${quoteIdentifier(it)};")) }
        }
        section(Txt.postgresMigration.byHand) {
            kept.forEach { t ->
                if (t.match.has(SchemaProperty.OPTIONS)) add(hint(Txt.postgresMigration.tableOptions(table = t.newName, before = oneLine(t.old.rawOptions), after = oneLine(t.new.rawOptions))))
                if (t.isOrderDifferent) add(hint(Txt.postgresMigration.columnOrder(table = t.newName)))
                if (t.match.change != null && (INHERITS.containsMatchIn(t.old.rawOptions) || INHERITS.containsMatchIn(t.new.rawOptions))) add(hint(Txt.postgresMigration.inherits(table = t.newName)))
            }
            addAll(byHand)
            // behind everything that may still have used it
            if (options.ownSql && oldOptions.ownSql) diff.sqlBlocks.filter { it.new == null }.forEach { add(hint(Txt.postgresMigration.ownSqlRemoved(name = oneLine(it.old!!.name)))) }
        }
        val head = "/* " + Txt.postgresMigration.header + " */\n" + (if (comparison.byNameOnly) hint(Txt.postgresMigration.byNameOnly) + "\n" else "") + "\n"
        if (out.isEmpty()) return "/* " + Txt.postgresMigration.nothing + " */\n"
        return head + "BEGIN;\n\n" + out + "COMMIT;\n"
    }

    /** Statements under a heading, with a [note] if there are any. */
    private fun section(title: String, note: String? = null, body: MutableList<String>.() -> Unit) {
        val statements = buildList(body).filter { it.isNotBlank() }
        if (statements.isEmpty()) return
        out.append("/* ").append(title).append(" */\n\n")
        note?.let { out.append(hint(it)).append('\n') }
        statements.forEach { out.append(it).append('\n') }
        out.append('\n')
    }

    private fun hint(text: String) = comment(text)

    /** [text] as a comment, a statement to be activated by hand too. */
    private fun comment(text: String) = text.lines().joinToString("\n") { "-- $it" }

    private fun oneLine(text: String) = text.trim().replace(Regex("""\s+"""), " ")

    private fun MutableList<String>.dropDependents() {
        val inTheWay = kept.filter { it.isKeyTouched }.map { it.old }
        old.tables.forEach { t ->
            (t.columns.map { it.rawConstraint } + t.rawConstraints).forEach { raw ->
                val parent = REFERENCES.find(code(raw))?.let { unquote(it.groupValues[1]) }
                if (inTheWay.any { it.name == parent }) add(hint(Txt.postgresMigration.rawForeignKey(table = qualify(t.schema, t.name), constraint = oneLine(raw))))
            }
        }
        kept.forEach { t -> t.match.policies.filter(t::dropsPolicy).forEach { add("DROP POLICY ${quoteIdentifier(it.old!!.name)} ON ${t.oldName};") } }
        old.views.asReversed().filter { v -> views.any { it.drop && it.match.old!!.id == v.id } }.forEach { v -> add("DROP ${with(old) { v.viewKind() }} ${qualify(v.schema, v.name)};") }
        foreignKeys.filter { it.drop }.forEach { fk ->
            val child = old.diagram.tables.first { it.id == fk.old!!.childTableId }
            add("ALTER TABLE ${qualify(child.schema, child.name)} DROP CONSTRAINT ${quoteIdentifier(oldNames.foreignKey(fk.old!!))};")
        }
        kept.forEach { t ->
            t.indexes.filter { it.drop }.forEach { add("DROP INDEX ${qualify(t.old.schema, it.oldName!!)};") }
            t.constraints.filter { it.drop }.forEach { add("ALTER TABLE ${t.oldName} DROP CONSTRAINT ${quoteIdentifier(it.oldName!!)};") }
            t.match.columns.filter { it.old?.id in t.rebuilt }.forEach { add("ALTER TABLE ${t.oldName} DROP COLUMN ${quoteIdentifier(it.old!!.name)};") }
            t.match.columns.filter { it.isKept && isGenerated(it.old!!) && !isGenerated(it.new!!) && it.old!!.id !in t.replaced }
                .forEach { add("ALTER TABLE ${t.oldName} ALTER COLUMN ${quoteIdentifier(it.old!!.name)} DROP EXPRESSION;") }
        }
    }

    private fun MutableList<String>.removed() {
        val names = after.tables.mapTo(HashSet()) { schema(it) to it.name }
        old.tables.asReversed().filter { it in removed }.forEach { t ->
            val name = qualify(t.schema, t.name)
            if (schema(t) to t.name in names) add(hint(Txt.postgresMigration.nameNeeded(name = name)))
            else oldNames.relations(t).filter { it in newNames.relations(schema(t)) }.forEach { add(hint(Txt.postgresMigration.nameNeeded(name = qualify(t.schema, it)))) }
            add(comment("DROP TABLE $name;"))
        }
        kept.forEach { t ->
            t.match.columns.filter { it.new == null }.forEach { m ->
                val c = m.old!!
                if (t.new.columns.any { it.name == c.name }) add(hint(Txt.postgresMigration.nameNeeded(name = "${t.oldName}.${quoteIdentifier(c.name)}")))
                val sql = "ALTER TABLE ${t.oldName} DROP COLUMN ${quoteIdentifier(c.name)};"
                // nothing is lost with a computed value
                add(if (isGenerated(c)) sql else comment(sql))
                if (!isGenerated(c) && required(c) && c.default == null && generation(c, oldOptions) == Generation.NONE) add(hint(Txt.postgresMigration.stillRequired(column = quoteIdentifier(c.name))))
            }
        }
    }

    // ------------------------------------------------------------ Renames

    /** Names in the same [scope] exclude each other. */
    private data class Rename<T>(val scope: String, val from: T, val to: T, val what: Relation? = null)

    /** The renames in an order in which every name is free when it is needed; names that change places go through a temporary one. */
    private fun <T> inOrder(renames: List<Rename<T>>, temporary: (T, Int) -> T, write: (Rename<T>) -> Unit) {
        val left = renames.filterTo(mutableListOf()) { it.from != it.to }
        var n = 0
        while (left.isNotEmpty()) {
            val free = left.indexOfFirst { r -> left.none { it !== r && it.scope == r.scope && it.from == r.to } }
            if (free >= 0) write(left.removeAt(free))
            else left[0] = left[0].let { r -> temporary(r.from, ++n).let { t -> write(r.copy(to = t)); r.copy(from = t) } }
        }
    }

    private fun MutableList<String>.renames() {
        if (options.createSchemas) {
            val before = config.schemasToCreate(old.diagram.tables)
            (config.schemasToCreate(after.tables) - before.toSet()).forEach { add("CREATE SCHEMA IF NOT EXISTS ${quoteIdentifier(it)};") }
        }
        val relations = relations()
        val occupied = old.diagram.tables.mapTo(HashSet()) { schema(it) to it.name }
        inOrder(kept.map { Rename("", schema(it.old) to it.old.name, schema(it.new) to it.new.name) }, { (s, _), n -> s to "migration_tmp_$n" }) { r ->
            val (schema, name) = r.from
            fun rename(s: String) = add("ALTER TABLE ${table(s, name)} RENAME TO ${quoteIdentifier(r.to.second)};")
            fun move(n: String) = add("ALTER TABLE ${table(schema, n)} SET SCHEMA ${quoteIdentifier(r.to.first)};")
            when {
                schema == r.to.first -> rename(schema)
                name == r.to.second -> move(name)
                r.to.first to name in occupied -> { rename(schema); move(r.to.second) }
                else -> { move(name); rename(r.to.first) }
            }
        }
        val tmp = { _: String, n: Int -> "migration_tmp_$n" }
        kept.forEach { t ->
            inOrder(t.match.columns.filter { it.isKept && it.old!!.id !in t.rebuilt }.map { Rename("", it.old!!.name, it.new!!.name) }, tmp) {
                add("ALTER TABLE ${t.newName} RENAME COLUMN ${quoteIdentifier(it.from)} TO ${quoteIdentifier(it.to)};")
            }
        }
        // the names PostgreSQL gave follow the table and its columns, so that the next migration finds them
        val steps = kept.flatMap { t -> t.constraints.filter { it.oldName != null && it.newName != null && !it.drop }.map { t to it } }
        val constraints = steps.filter { !it.second.indexed }.map { (t, c) -> Rename(t.newName, c.oldName!!, c.newName!!) } +
            foreignKeys.filter { it.old != null && it.new != null && !it.drop }.map { fk ->
                val child = after.tables.first { it.id == fk.new!!.childTableId }
                Rename(qualify(child.schema, child.name), oldNames.foreignKey(fk.old!!), newNames.foreignKey(fk.new!!))
            }
        inOrder(constraints, tmp) { add("ALTER TABLE ${it.scope} RENAME CONSTRAINT ${quoteIdentifier(it.from)} TO ${quoteIdentifier(it.to)};") }
        inOrder(relations.map { Rename(schema(it.table.new), it.from, it.to, it) }, tmp) { add(it.what!!.rename(it.what.table.new, it.from, it.to)) }
    }

    /** A key, index or sequence of a table: they share the names of the schema with the tables. */
    private inner class Relation(val table: KeptTable, val kind: String, val from: String, val to: String) {
        fun rename(t: Table, from: String, to: String): String =
            if (kind == CONSTRAINT) "ALTER TABLE ${table(schema(t), t.name)} RENAME CONSTRAINT ${quoteIdentifier(from)} TO ${quoteIdentifier(to)};"
            else "ALTER $kind ${table(schema(t), from)} RENAME TO ${quoteIdentifier(to)};"
    }

    /** What is left to rename behind the tables; writes the renames to a temporary name for what would be in their way. */
    private fun MutableList<String>.relations(): List<Relation> {
        val all = kept.flatMap { t ->
            t.constraints.filter { it.indexed && it.oldName != null && it.newName != null && !it.drop }.map { Relation(t, CONSTRAINT, it.oldName!!, it.newName!!) } +
                t.match.columns.filter { it.isKept && generation(it.old!!, oldOptions) != Generation.NONE }.map { Relation(t, "SEQUENCE", sequence(t.old, it.old!!), sequence(t.new, it.new!!)) } +
                t.indexes.filter { it.oldName != null && it.newName != null && !it.drop }.map { Relation(t, "INDEX", it.oldName!!, it.newName!!) }
        }
        val newTables = after.tables.mapTo(HashSet()) { schema(it) to it.name }
        var n = 0
        return all.map { r ->
            val (from, to) = schema(r.table.old) to schema(r.table.new)
            val taken = from != to && (r.from in oldNames.relations(to) || r.from in newNames.relations(to))
            if (!taken && from to r.from !in newTables && to to r.from !in newTables) r
            else Relation(r.table, r.kind, "migration_tmp_name_${++n}", r.to).also { add(r.rename(r.table.old, r.from, it.from)) }
        }
    }

    private fun schema(t: Table) = t.schema?.ifBlank { null } ?: "public"

    /** [name] in [schema], which stands there only if a model names it. */
    private fun table(schema: String, name: String) = qualify(schema.takeIf { s -> s != "public" || (old.diagram.tables + after.tables).any { it.schema == s } }, name)

    // ------------------------------------------------------------ Columns

    private enum class Generation(val sql: String) { NONE(""), SERIAL(""), ALWAYS("ALWAYS"), BY_DEFAULT("BY DEFAULT") }

    private fun generation(c: Column, o: DdlOptions) = when {
        c.identity == Identity.ALWAYS -> Generation.ALWAYS
        c.identity != null -> Generation.BY_DEFAULT
        baseType(c.type) == c.type.trim() -> Generation.NONE
        else -> if (o.serialAsIdentity) Generation.BY_DEFAULT else Generation.SERIAL
    }

    private fun required(c: Column) = c.notNull || c.primaryKey || c.identity != null || baseType(c.type) != c.type.trim()

    private fun sequence(t: Table, c: Column) = objectName(t.name, c.name, "seq")

    private fun MutableList<String>.column(t: KeptTable, m: SchemaDiff.Match<Column>) {
        val n = m.new ?: return
        val o = m.old
        val definition = "ALTER TABLE ${t.newName} ADD COLUMN ${new.column(n, unique = false)};"
        when {
            o == null -> {
                if (required(n) && n.default == null && generation(n, options) == Generation.NONE && !isGenerated(n)) add(hint(Txt.postgresMigration.addRequired(column = quoteIdentifier(n.name))))
                add(definition)
            }
            o.id in t.rebuilt -> add(definition)
            o.id in t.replaced -> {
                add(hint(Txt.postgresMigration.replaced(column = quoteIdentifier(n.name))))
                add(comment("ALTER TABLE ${t.newName} DROP COLUMN ${quoteIdentifier(n.name)};"))
                add(comment(definition))
                if (options.comments && n.comment.isNotBlank()) add(comment("COMMENT ON COLUMN ${t.newName}.${quoteIdentifier(n.name)} IS ${literal(n.comment)};"))
            }
            else -> column(t, m, o, n)
        }
    }

    private fun MutableList<String>.column(t: KeptTable, m: SchemaDiff.Match<Column>, o: Column, n: Column) {
        val alter = "ALTER TABLE ${t.newName} ALTER COLUMN ${quoteIdentifier(n.name)}"
        val oldType = baseType(o.type)
        val newType = baseType(n.type)
        val typeChanged = !sameType(oldType, newType)
        val oldGeneration = generation(o, oldOptions)
        val newGeneration = generation(n, options)
        val sequence = qualify(t.new.schema, sequence(t.new, n))
        val oldSequence = qualify(t.new.schema, OLD_SEQUENCE)
        val identities = setOf(Generation.ALWAYS, Generation.BY_DEFAULT)
        val generationChanged = oldGeneration != newGeneration
        val onlyMode = oldGeneration in identities && newGeneration in identities

        if (isRawByHand(m)) {
            byHand += hint(Txt.postgresMigration.columnConstraint(column = "${t.newName}.${quoteIdentifier(n.name)}", before = oneLine(o.rawConstraint), after = oneLine(n.rawConstraint)))
        }

        val statements = mutableListOf<String>()
        if (generationChanged && !onlyMode) when (oldGeneration) {
            Generation.SERIAL -> {
                statements += "$alter DROP DEFAULT;"
                if (newGeneration == Generation.NONE) statements += "DROP SEQUENCE $sequence;"
                else {
                    // it still knows which numbers were given out
                    statements += "ALTER SEQUENCE $sequence OWNED BY NONE;"
                    statements += "ALTER SEQUENCE $sequence RENAME TO $OLD_SEQUENCE;"
                }
            }
            Generation.ALWAYS, Generation.BY_DEFAULT -> {
                if (newGeneration == Generation.SERIAL) {
                    statements += "CREATE SEQUENCE $oldSequence AS $newType;"
                    statements += "SELECT setval(${literal(oldSequence)}, last_value, is_called) FROM $sequence;"
                }
                statements += "$alter DROP IDENTITY;"
            }
            Generation.NONE -> {}
        }
        val dropDefault = o.default != null && (typeChanged || n.default == null)
        if (dropDefault) statements += "$alter DROP DEFAULT;"
        if (typeChanged || m.has(SchemaProperty.COLLATION)) {
            val collation = n.collation?.ifBlank { null }?.let { " COLLATE ${quoteIdentifier(it)}" } ?: ""
            val using = if (typeName(oldType) == typeName(newType)) "" else " USING ${quoteIdentifier(n.name)}::$newType"
            statements += "$alter TYPE $newType$collation$using;"
            if (typeChanged && oldGeneration == Generation.SERIAL && newGeneration == Generation.SERIAL) statements += "ALTER SEQUENCE $sequence AS $newType;"
        }
        if (n.default != null && (m.has(SchemaProperty.DEFAULT) || dropDefault)) statements += "$alter SET DEFAULT ${PostgresDdlGenerator.defaultSql(n.default!!)};"

        val nullability = mutableListOf<String>()
        if (!required(o) && required(n)) {
            nullability += hint(Txt.postgresMigration.setRequired(column = quoteIdentifier(n.name)))
            (n.default?.let(PostgresDdlGenerator::defaultSql) ?: "DEFAULT".takeIf { newGeneration == Generation.SERIAL })
                ?.let { nullability += comment("UPDATE ${t.newName} SET ${quoteIdentifier(n.name)} = $it WHERE ${quoteIdentifier(n.name)} IS NULL;") }
            nullability += "$alter SET NOT NULL;"
        } else if (required(o) && !required(n)) nullability += "$alter DROP NOT NULL;"

        if (generationChanged) {
            if (newGeneration != Generation.SERIAL) statements += nullability
            val next = "greatest(max(${quoteIdentifier(n.name)}), 0) + 1, false) FROM ${t.newName};"
            when {
                onlyMode -> statements += "$alter SET GENERATED ${newGeneration.sql};"
                newGeneration == Generation.SERIAL -> {
                    val owner = "OWNED BY ${t.newName}.${quoteIdentifier(n.name)};"
                    if (oldGeneration == Generation.NONE) {
                        statements += "CREATE SEQUENCE $sequence AS $newType $owner"
                        statements += "SELECT setval(${literal(sequence)}, $next"
                    } else {
                        statements += "ALTER SEQUENCE $oldSequence RENAME TO ${quoteIdentifier(sequence(t.new, n))};"
                        statements += "ALTER SEQUENCE $sequence $owner"
                    }
                    statements += "$alter SET DEFAULT nextval(${literal(sequence)});"
                    statements += nullability
                }
                newGeneration != Generation.NONE -> {
                    statements += "$alter ADD GENERATED ${newGeneration.sql} AS IDENTITY;"
                    val position = "SELECT setval(pg_get_serial_sequence(${literal(t.newName)}, ${literal(n.name)}), "
                    if (oldGeneration == Generation.NONE) statements += position + next
                    else {
                        statements += position + "last_value, is_called) FROM $oldSequence;"
                        statements += "DROP SEQUENCE $oldSequence;"
                    }
                }
            }
        }
        if (typeChanged && !widens(oldType, newType)) {
            add(hint(Txt.postgresMigration.narrower(column = quoteIdentifier(n.name), before = oldType, after = newType)))
            addAll(statements.map { if (it.startsWith("-- ")) it else comment(it) })
        } else addAll(statements)
        if (!generationChanged) addAll(nullability)
    }

    // ------------------------------------------------------------ Comments, row-level security, own SQL

    private fun MutableList<String>.comments() {
        // none are there yet if the old version left them out
        fun differs(m: SchemaDiff.Match<Any>, text: String) = if (oldOptions.comments) m.has(SchemaProperty.COMMENT) else text.isNotBlank()
        fun set(target: String, text: String) = add("COMMENT ON $target IS ${if (text.isBlank()) "NULL" else literal(text)};")
        new.tables.filter { it in added }.forEach { addAll(new.comments(it)) }
        kept.forEach { t ->
            if (differs(t.match, t.new.comment)) set("TABLE ${t.newName}", t.new.comment)
            t.match.columns.forEach { m ->
                val n = m.new ?: return@forEach
                if (differs(m, n.comment) || ((m.old == null || m.old!!.id in t.rebuilt) && n.comment.isNotBlank())) set("COLUMN ${t.newName}.${quoteIdentifier(n.name)}", n.comment)
            }
            t.indexes.filter { it.newName != null && if (it.create || !oldOptions.comments) it.comment.isNotBlank() else it.commentChanged }.forEach { set("INDEX ${qualify(t.new.schema, it.newName!!)}", it.comment) }
        }
        views.forEach { v ->
            val n = v.match.new ?: return@forEach
            if (v.create || (v.wanted && !oldOptions.comments)) addAll(new.comments(n))
            else if (v.wanted && v.match.change != null) {
                val name = qualify(n.schema, n.name)
                if (v.match.has(SchemaProperty.COMMENT)) set("${with(new) { n.viewKind() }} $name", n.comment)
                n.columns.forEach { c -> if (c.comment.trim() != v.match.old!!.columns.firstOrNull { it.name == c.name }?.comment.orEmpty().trim()) set("COLUMN $name.${quoteIdentifier(c.name)}", c.comment) }
            }
        }
    }

    private fun MutableList<String>.rowSecurity() {
        kept.forEach { t ->
            t.match.policies.forEach { m ->
                val p = m.new ?: return@forEach
                if (m.old == null || t.dropsPolicy(m)) add(new.statements { policy(t.new, p) })
                else if (options.comments && (if (oldOptions.comments) m.has(SchemaProperty.COMMENT) else p.comment.isNotBlank())) add("COMMENT ON POLICY ${quoteIdentifier(p.name)} ON ${t.newName} IS ${if (p.comment.isBlank()) "NULL" else literal(p.comment)};")
            }
            if (t.match.has(SchemaProperty.ROW_SECURITY)) add("ALTER TABLE ${t.newName} ${if (t.new.rowSecurity.enabled) "ENABLE" else "DISABLE"} ROW LEVEL SECURITY;")
            if (t.match.has(SchemaProperty.ROW_SECURITY_FORCED)) add("ALTER TABLE ${t.newName} ${if (t.new.rowSecurity.forced) "FORCE" else "NO FORCE"} ROW LEVEL SECURITY;")
        }
        new.tables.filter { it in added && it.rowSecurity != RowSecurity() }.forEach { add(new.statements { rowSecurity(it) }) }
    }

    /** New blocks as in the export; what became of a changed one only its author knows. */
    private fun ownSql(position: SqlPosition) {
        if (!options.ownSql) return
        // here, as what follows may need the change
        if (oldOptions.ownSql) section(Txt.postgresMigration.byHand) {
            diff.sqlBlocks.filter { it.isKept && it.change != null && it.new!!.position == position }.forEach { add(hint(Txt.postgresMigration.ownSqlChanged(name = oneLine(it.new!!.name)))) }
        }
        val blocks = diff.sqlBlocks.filter { it.old == null || !oldOptions.ownSql }.map { it.new }
        out.append(OwnSql.section(after.copy(sqlBlocks = after.sqlBlocks.filter { it in blocks }), position))
    }

    private companion object {
        const val OLD_SEQUENCE = "migration_tmp_sequence"
        const val CONSTRAINT = "CONSTRAINT"
        val REFERENCES = Regex("""\bREFERENCES\s+(?:(?:"(?:[^"]|"")+"|[^\s".(]+)\s*\.\s*)?("(?:[^"]|"")+"|[^\s".(]+)""", RegexOption.IGNORE_CASE)
        val STORED = Regex("""\bSTORED\s*$""", RegexOption.IGNORE_CASE)
        val INHERITS = Regex("""\bINHERITS\s*\(""", RegexOption.IGNORE_CASE)

        /** Table constraints `ALTER TABLE … ADD` takes, unlike `LIKE`. */
        val ADDABLE = Regex("""^\s*(CONSTRAINT|CHECK|UNIQUE|PRIMARY|FOREIGN|EXCLUDE)\b""", RegexOption.IGNORE_CASE)
        val CONSTRAINT_NAME = Regex("""^\s*CONSTRAINT\s+("(?:[^"]|"")+"|[^\s"(]+)""", RegexOption.IGNORE_CASE)
    }
}

// ------------------------------------------------------------ Reading SQL fragments

private val FREE_FOREIGN_KEY = Regex("""^(?![\s\S]*\bCONSTRAINT\b)[\s\S]*\bREFERENCES\b""", RegexOption.IGNORE_CASE)
private val WORD = Regex(""""(?:[^"]|"")+"|[\p{L}_][\p{L}\p{N}_$]*""")
private val GENERATED = Regex("""\bGENERATED\s+ALWAYS\s+AS\s*\(""", RegexOption.IGNORE_CASE)
private val CHECK = Regex("""(?:\bCONSTRAINT\s+("(?:[^"]|"")+"|[^\s"(]+)\s+)?\bCHECK\s*\(""", RegexOption.IGNORE_CASE)

/** [sql] with blanks for its comments and strings. */
private fun code(sql: String) = SqlText.scan(sql, Database.POSTGRESQL, strings = true, script = false).text

private fun unquote(name: String) = if (name.startsWith('"')) name.substring(1, name.length - 1).replace("\"\"", "\"") else name.lowercase()

private fun words(sql: String) = WORD.findAll(code(sql)).map { unquote(it.value) }

/** Whether [sql] names one of [names] (lower case) as a word: rather once too often than an object that is in the way. */
private fun mentions(sql: String, names: Set<String>) = names.isNotEmpty() && words(sql).any { it.lowercase() in names }

private fun isGenerated(c: Column) = GENERATED.containsMatchIn(c.rawConstraint)

/** Every `CHECK` in the free-text constraint of a column, and where it stands. */
private fun rawChecks(c: Column): List<Pair<CheckConstraint, IntRange>> {
    val sql = c.rawConstraint
    val code = code(sql)
    val found = mutableListOf<Pair<CheckConstraint, IntRange>>()
    var from = 0
    while (true) {
        val m = CHECK.find(code, from) ?: return found
        var depth = 1
        var end = m.range.last + 1
        while (end < code.length && depth > 0) when (code[end++]) { '(' -> depth++; ')' -> depth-- }
        found += CheckConstraint("column ${c.id} ${found.size}", m.groupValues[1].ifEmpty { null }?.let(::unquote), sql.substring(m.range.last + 1, maxOf(m.range.last + 1, end - 1))) to (m.range.first until end)
        from = end
    }
}

/** Whether the free-text constraint changed and is more than some `CHECK`s, so that the script cannot tell what to do. */
private fun isRawByHand(m: SchemaDiff.Match<Column>): Boolean {
    fun onlyChecks(c: Column) = rawChecks(c).fold(c.rawConstraint) { sql, (_, range) -> sql.replaceRange(range, " ".repeat(range.last - range.first + 1)) }.isBlank()
    return m.has(SchemaProperty.CONSTRAINT) && isGenerated(m.old!!) == isGenerated(m.new!!) && !(onlyChecks(m.old!!) && onlyChecks(m.new!!))
}

/** The only column of [t] in an expression, as PostgreSQL names the constraint after it: no functions, types or `extract(year FROM …)`. */
private fun onlyColumn(t: Table, expression: String): String? {
    val code = NO_COLUMN.replace(code(expression)) { " ".repeat(it.value.length) }

    // a word before a string is a type: date '2000-01-01'
    fun isColumn(end: Int) = !CALL.matchesAt(code, end) && !LITERAL.matchesAt(expression, end)
    return WORD.findAll(code).filter { isColumn(it.range.last + 1) }.map { unquote(it.value) }.filter { w -> t.columns.any { it.name == w } }.toSet().singleOrNull()
}

private val CALL = Regex("""\s*\(""")
private val LITERAL = Regex("""\s*'""")
private val NO_COLUMN = Regex("""::\s*[\p{L}_][\p{L}\p{N}_]*|\bEXTRACT\s*\(\s*[\p{L}_]+(?=\s+FROM\b)|\bAS\s+[\p{L}_][\p{L}\p{N}_]*""", RegexOption.IGNORE_CASE)

// ------------------------------------------------------------ Types

/** The type a column really has: `integer` for `serial`. */
private fun baseType(type: String): String = type.trim().let { t -> config.types.autoIncrement[t.lowercase().let { config.types.aliases[it] ?: it }] ?: t }

private fun sameType(a: String, b: String) = a == b || (listOf(a, b).none { '"' in it || '\'' in it } && config.typeSystem.normalize(a) == config.typeSystem.normalize(b))

private val TYPE = Regex("""^([a-z][a-z0-9_ ]*?)(?:\(([0-9]+)(?:,([0-9]+))?\))?((?:\[[0-9]*])*)$""")

private fun typeName(type: String) = TYPE.find(config.typeSystem.normalize(type))?.let { it.groupValues[1] + it.groupValues[4] } ?: type

private val INTEGER_DIGITS = mapOf("smallint" to 5, "integer" to 10, "bigint" to 19)
private val AS_TEXT = INTEGER_DIGITS.keys + setOf("numeric", "real", "double precision", "boolean", "uuid", "date", "varchar", "char", "text", "json", "jsonb", "cidr", "macaddr")

/** Whether every value of type [from] fits into [to] unchanged; `false` when in doubt. */
private fun widens(from: String, to: String): Boolean {
    val a = TYPE.find(config.typeSystem.normalize(from))?.groupValues ?: return false
    val b = TYPE.find(config.typeSystem.normalize(to))?.groupValues ?: return false
    if ((a[4].isEmpty()) != (b[4].isEmpty())) return false
    val (n, m) = a[2].toIntOrNull() to b[2].toIntOrNull()
    val (s, u) = (a[3].toIntOrNull() ?: 0) to (b[3].toIntOrNull() ?: 0)
    val textual = setOf("varchar", "char", "text")
    return when (b[1]) {
        "text" -> a[1] in AS_TEXT
        "varchar" -> if (m == null) a[1] in AS_TEXT else a[1] in textual && a[1] != "text" && (n ?: if (a[1] == "char") 1 else Int.MAX_VALUE) <= m
        "char" -> a[1] == "char" && (n ?: 1) <= (m ?: 1)
        "integer", "bigint" -> a[1] in INTEGER_DIGITS && INTEGER_DIGITS.getValue(a[1]) <= INTEGER_DIGITS.getValue(b[1])
        "numeric" -> when {
            m == null -> a[1] == "numeric" || a[1] in INTEGER_DIGITS
            a[1] == "numeric" -> n != null && s <= u && n - s <= m - u
            else -> INTEGER_DIGITS[a[1]]?.let { it <= m - u } == true
        }
        "real" -> a[1] == "smallint"
        "double precision" -> a[1] in setOf("real", "smallint", "integer")
        "timestamp" -> a[1] == "date" || (a[1] == "timestamp" && (n ?: 6) <= (m ?: 6))
        "timestamptz", "time", "timetz" -> a[1] == b[1] && (n ?: 6) <= (m ?: 6)
        "varbit" -> a[1] in setOf("varbit", "bit") && (m == null || (n ?: if (a[1] == "bit") 1 else Int.MAX_VALUE) <= m)
        "inet" -> a[1] == "cidr"
        else -> false
    }
}

// ------------------------------------------------------------ Names

/** `makeObjectName` of PostgreSQL: `name1_name2_label` in at most 63 bytes, the longer name shortened first. */
internal fun objectName(name1: String, name2: String?, label: String): String {
    val available = 63 - (label.length + 1) - if (name2 == null) 0 else 1
    var a = name1.encodeToByteArray().size
    var b = name2?.encodeToByteArray()?.size ?: 0
    while (a + b > available) if (a > b) a-- else b--
    fun clip(name: String, bytes: Int): String {
        var size = 0
        val end = name.indices.firstOrNull { i ->
            // a surrogate pair counts four bytes, at its first half
            size += if (name[i].isLowSurrogate()) 0 else if (name[i].isHighSurrogate()) 4 else name[i].toString().encodeToByteArray().size
            size > bytes
        } ?: name.length
        return name.substring(0, end)
    }
    return listOfNotNull(clip(name1, a), name2?.let { clip(it, b) }, label).joinToString("_")
}

/** The names of all constraints in the database, for those without one the name PostgreSQL gives when the script of the model runs. */
private class ConstraintNames(writer: PostgresDdlGenerator.Writer) {
    private val names = HashMap<String, String>()
    private val givenNames = HashMap<String, String?>()
    private val used = HashMap<String, HashSet<String>>()
    private val relations = HashMap<String, List<String>>()
    private val relationsOf = HashMap<String, HashSet<String>>()

    init {
        for (t in writer.tables) {
            val taken = taken(t)
            taken += t.name
            // PostgreSQL's order: checks, primary key, unique constraints
            (t.columns.flatMap { c -> rawChecks(c).map { it.first } } + t.checkConstraints.filter { it.expression.isNotBlank() }).forEach { c ->
                names[key(t, c)] = name(c.name, t.name, onlyColumn(t, c.expression), "check", taken)
            }
            // of several over the same columns it creates only the first, which takes over a name it lacks
            val uniques = (t.columns.filter { it.unique }.map { UniqueConstraint(it.id, it.uniqueName, listOf(it.id)) } + t.uniqueConstraints).filter { it.columnIds.isNotEmpty() }
                .groupBy { it.copy(id = "", name = null) }.values.toMutableList()
            if (t.primaryKey.isNotEmpty()) {
                val same = uniques.firstOrNull { it.first().copy(id = "", name = null) == UniqueConstraint("", null, t.primaryKey.map { c -> c.id }) }
                uniques.remove(same)
                val given = t.primaryKeyName?.ifBlank { null } ?: same?.firstNotNullOfOrNull { it.name?.ifBlank { null } }
                givenNames["${t.id} pk"] = given
                names["${t.id} pk"] = name(given, t.name, null, "pkey", taken)
            }
            uniques.forEach { group ->
                val u = group.first()
                val given = group.firstNotNullOfOrNull { it.name?.ifBlank { null } }
                givenNames[key(t, u)] = given
                names[key(t, u)] = name(given, t.name, u.columnIds.mapNotNull { t.column(it)?.name }.joinToString("_"), "key", taken)
            }
        }
        writer.tables.forEach { t ->
            taken(t) += t.indexes.map { it.name }
            relations[t.id] = names.filterKeys { it == "${t.id} pk" || it.startsWith("${t.id} unique ") }.values + t.indexes.map { it.name } +
                t.columns.filter { it.identity != null || baseType(it.type) != it.type.trim() }.map { objectName(t.name, it.name, "seq") }
            relationsOf.getOrPut(schema(t)) { HashSet() } += relations.getValue(t.id) + t.name
            // foreign keys as free text take their names in CREATE TABLE
            t.columns.filter { FREE_FOREIGN_KEY.containsMatchIn(code(it.rawConstraint)) }.forEach { taken(t) += objectName(t.name, it.name, "fkey") }
        }
        val tables = writer.tables.associateBy { it.id }
        for ((r, _) in writer.relationships) {
            val child = tables.getValue(r.childTableId)
            names["fk ${r.id}"] = name(r.name, child.name, r.columns.mapNotNull { child.column(it.childColumnId)?.name }.joinToString("_"), "fkey", taken(child))
        }
    }

    private fun schema(t: Table) = t.schema?.ifBlank { null } ?: "public"
    private fun taken(t: Table) = used.getOrPut(schema(t)) { HashSet() }

    /** Names of the keys and indexes of [t], which nothing else in its schema may have. */
    fun relations(t: Table): List<String> = relations.getValue(t.id)
    fun relations(schema: String): Set<String> = relationsOf[schema].orEmpty()

    private fun name(given: String?, table: String, columns: String?, label: String, taken: MutableSet<String>): String {
        val name = given?.ifBlank { null } ?: generateSequence(0) { it + 1 }.map { objectName(table, columns, if (it == 0) label else "$label$it") }.first { it !in taken }
        taken += name
        return name
    }

    private fun key(t: Table, c: CheckConstraint) = "${t.id} check ${c.id} ${c.expression}"
    private fun key(t: Table, u: UniqueConstraint) = "${t.id} unique ${u.id} ${u.columnIds}"

    fun primaryKey(t: Table) = names.getValue("${t.id} pk")
    fun givenPrimaryKey(t: Table) = givenNames["${t.id} pk"]

    /** `null` for one PostgreSQL does not create, as another key has the same columns. */
    fun unique(t: Table, u: UniqueConstraint) = names[key(t, u)]
    fun givenUnique(t: Table, u: UniqueConstraint) = givenNames[key(t, u)]
    fun check(t: Table, c: CheckConstraint) = names.getValue(key(t, c))
    fun foreignKey(r: Relationship) = names.getValue("fk ${r.id}")
}
