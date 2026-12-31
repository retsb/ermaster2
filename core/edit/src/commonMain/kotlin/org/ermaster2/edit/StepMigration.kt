package org.ermaster2.edit

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.OwnSql
import org.ermaster2.edit.MigrationScript.Companion.Rename
import org.ermaster2.edit.MigrationScript.Companion.comment
import org.ermaster2.edit.MigrationScript.Companion.inOrder
import org.ermaster2.edit.MigrationScript.Companion.oneLine
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.Relationship
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import org.ermaster2.model.UniqueConstraint

/**
 * Two versions of a model as their exports leave them in the database: without what the old one did not export; what the new one
 * leaves out stays as it is if it exists, and is not added otherwise.
 */
class MigrationVersions(givenBefore: Diagram, givenAfter: Diagram) {
    private val oldOptions = givenBefore.exportOptions
    private val options = givenAfter.exportOptions
    val comparison = SchemaDiff.of(givenBefore, givenAfter)
    val before = existing(givenBefore)
    val after = wanted(givenAfter)

    private fun existing(d: Diagram) = d.copy(
        tables = d.tables.map { t ->
            fun text(comment: String) = if (oldOptions.comments) comment else ""
            t.copy(comment = text(t.comment), columns = t.columns.map { it.copy(comment = text(it.comment)) }, indexes = if (oldOptions.indexes) t.indexes.map { it.copy(comment = text(it.comment)) } else emptyList())
        },
        relationships = if (oldOptions.foreignKeys) d.relationships else emptyList(),
    )

    private fun wanted(d: Diagram): Diagram {
        val matches = comparison.matches.tables.filter { it.new != null }.associateBy { it.new!!.id }
        fun text(new: String, old: String?) = if (options.comments) new else old.orEmpty().takeIf { oldOptions.comments }.orEmpty()
        return d.copy(
            tables = d.tables.map { t ->
                val m = matches[t.id] ?: return@map t
                val columns = m.columns.filter { it.new != null }.associate { it.new!!.id to it.old }
                val indexes = m.indexes.filter { it.new != null }.associate { it.new!!.id to it.old }
                t.copy(
                    comment = text(t.comment, m.old?.comment),
                    columns = t.columns.map { it.copy(comment = text(it.comment, columns[it.id]?.comment)) },
                    indexes = t.indexes.filter { options.indexes || (oldOptions.indexes && indexes[it.id] != null) }.map { it.copy(comment = text(it.comment, indexes[it.id]?.comment)) },
                )
            },
            relationships = if (options.foreignKeys) d.relationships
            else comparison.matches.relationships.filter { it.isKept && oldOptions.foreignKeys }.mapTo(HashSet()) { it.new!!.id }.let { ids -> d.relationships.filter { it.id in ids } },
        )
    }
}

/** The single statements of a DDL generator, as far as a migration needs them. */
interface SchemaStatements {
    /** In the order of the export, without views. */
    val tables: List<Table>
    val views: List<Table>

    /** Those that can be written, in the order of the export. */
    val relationships: List<Relationship>
    fun createTable(t: Table): String

    /** The definition of a column, without `UNIQUE`. */
    fun column(c: Column): String

    /** The constraint as it stands behind `ADD`. */
    fun primaryKey(t: Table): String
    fun unique(t: Table, u: UniqueConstraint): String
    fun check(c: CheckConstraint): String
    fun createIndex(t: Table, i: Index): String?
    fun foreignKey(r: Relationship): String?
    fun createView(v: Table): String
    fun comments(t: Table): List<String>
}

/**
 * The migration for databases that change a table step by step with `ALTER TABLE` and give names to constraints without one that
 * cannot be known: the script looks them up when it runs. What a database does its own way it says in the abstract functions.
 *
 * Order: what depends on a change is dropped under its old name, then come the renames, and from there on everything has its new
 * name: new tables, columns, keys, indexes, foreign keys, views. What loses data stands in the script as a comment, at the place
 * where it works once the comment signs are removed.
 */
abstract class StepMigration(givenBefore: Diagram, givenAfter: Diagram) {
    enum class Key(val sql: String) { PRIMARY("PRIMARY KEY"), UNIQUE("UNIQUE"), CHECK("CHECK"), FOREIGN("FOREIGN KEY") }

    protected val config = DialectConfig.of(givenAfter.database)
    protected val words = SqlWords(givenAfter.database)
    protected val options = givenAfter.exportOptions
    protected val oldOptions = givenBefore.exportOptions
    private val versions = MigrationVersions(givenBefore.withSchemasResolved(), givenAfter.withSchemasResolved())
    protected val before = versions.before
    protected val after = versions.after
    private val diff = SchemaDiff.of(before, after).matches
    protected val script = MigrationScript()

    protected val new: SchemaStatements by lazy { statements(after) }
    private val old: SchemaStatements by lazy { statements(before) }
    private val oldRelationships by lazy { old.relationships.mapTo(HashSet()) { it.id } }
    private val newRelationships by lazy { new.relationships.mapTo(HashSet()) { it.id } }
    private val oldTables = before.tables.associateBy { it.id }

    // ------------------------------------------------------------ What the database does its own way

    protected abstract fun statements(d: Diagram): SchemaStatements

    /** The script with what stands at its beginning and end. */
    protected open fun frame(script: String): String = script

    /** What ends a batch, where statements must not use what others of the same batch have only just created. */
    protected open val batchEnd: String? = null

    /** Own SQL as it goes into the script. */
    protected open fun ownSql(sql: String) = sql

    /** Whether a script that fails leaves everything as it was. */
    protected open val rollsBack = false

    protected abstract fun renameTable(from: Table, to: String): String
    protected abstract fun renameColumn(table: Table, from: String, to: String): String
    protected abstract fun renameConstraint(table: Table, from: String, to: String, key: Key): String
    protected abstract fun renameIndex(table: Table, from: String, to: String): String

    /** Moves [table] to another schema; `null` where there is only a new table with a copy of the rows. */
    protected open fun moveTable(table: Table, schema: String): String? = null

    /** What is lost when [table] moves. */
    protected open fun moveHint(table: Table): String? = null
    protected open fun createSchema(name: String): String? = "CREATE SCHEMA IF NOT EXISTS ${q(name)};"
    protected open fun dropSchema(name: String): String? = "DROP SCHEMA ${q(name)};"
    protected open fun dropTable(table: Table) = "DROP TABLE ${name(table)};"
    protected open fun dropView(view: Table) = "DROP VIEW ${name(view)};"
    protected open fun dropColumn(table: Table, column: Column) = "ALTER TABLE ${name(table)} DROP COLUMN ${q(column.name)};"
    protected abstract fun dropIndex(table: Table, name: String): String

    /** Drops a constraint the database has named itself, by what it consists of; [parent]: the table a foreign key refers to. */
    protected abstract fun dropNameless(table: Table, key: Key, columns: List<Column>, parent: Table?, parentColumns: List<Column>): String

    /** Drops all checks of [table] without a name of their own, as nobody can say which is which: [count] of the model and at most [others] of own SQL. */
    protected abstract fun dropNamelessChecks(table: Table, count: Int, others: Int): List<String>

    /** Copies the rows of a table that got a new one, with the names of both. */
    protected abstract fun copyRows(from: Table, to: Table, columns: List<Pair<Column, Column>>): List<String>

    /** What to say about the values of [columns] before the rows are copied into the new [table]. */
    protected open fun copyHints(table: Table, columns: List<SchemaDiff.Match<Column>>): List<String> = emptyList()

    /** [after]: the column in front of it; [before]: the one behind it if there is none in front; both `null` for the last place. */
    protected open fun addColumn(table: KeptTable, column: Column, after: Column?, before: Column?): String = "ALTER TABLE ${table.newName} ADD ${new.column(column)};"

    /** The statements from [o] to [n]: type, default, identity, `NOT NULL`. Names, comments and constraints are not its matter. */
    protected abstract fun alterColumn(table: KeptTable, m: SchemaDiff.Match<Column>, o: Column, n: Column): ColumnChange

    /** An empty [text] removes the comment; [index] is one of [table]. */
    protected abstract fun setComment(table: Table, column: Column?, index: Index?, text: String, before: String): String

    /** Whether new columns can stand anywhere. */
    protected open val addsInPlace = false

    /** Whether constraints and indexes over a column are in the way of its new type. */
    protected open val typeBlocksKeys = false

    /** Whether keys and foreign keys use an index that is there already, which then cannot be dropped. */
    protected open val keysShareIndexes = false

    /** Whether a key also uses an index that has further columns behind those of the key. */
    protected open val keysUseLongerIndexes = false

    /** Whether a descending index over a column is in the way of its new name. */
    protected open val descendingBlocksRename = false

    /** Whether the table has to be created anew, with a copy of its rows. */
    protected open fun needsNewTable(m: SchemaDiff.TableMatch) = false

    /** A name as the database keeps it, if it writes those without quotes its own way. */
    protected open fun stored(name: String) = name

    protected open fun isRetyped(m: SchemaDiff.Match<Column>) = m.has(SchemaProperty.TYPE)

    /** Whether only a new column leads from the old to the new version, and the values are lost. */
    protected open fun needsNewColumn(m: SchemaDiff.Match<Column>) = !isGenerated(m.old!!) && isGenerated(m.new!!)

    /** Makes a generated column an ordinary one with its values; `null` where it needs a new column. */
    protected open fun dropExpression(table: Table, column: Column): String? = null

    /** Whether [dropExpression] puts a new column in the place of the old one: last in the table, without comment, keys and indexes. */
    protected open val dropsExpressionAnew = false

    /** [inDoubt]: may fail or change values, so only a comment, with a hint; [hints] stand before the statements in any case. */
    protected class ColumnChange(val inDoubt: Boolean, val statements: List<String>, val hints: List<String> = emptyList(), val always: List<String> = emptyList(), val losesComment: Boolean = false)

    // ------------------------------------------------------------ Names

    protected fun q(name: String) = config.naming.quote(name)
    protected fun literal(text: String) = config.naming.literal(text)
    protected fun name(t: Table) = config.naming.qualify(t.schema, t.name)
    protected fun hint(text: String) = comment(text)
    protected fun String?.given() = this?.ifBlank { null }
    protected fun schema(t: Table) = t.schema.given() ?: config.identifiers.defaultSchema.orEmpty()
    protected fun required(c: Column) = c.notNull || c.primaryKey || c.identity != null
    protected open fun isGenerated(c: Column) = GENERATED.containsMatchIn(words.keywords(words.withoutChecks(c)))

    /** As [stored], for a name as it stands in SQL. */
    private fun storedAsWritten(name: String): String = words.unquote(name).let { if (it != name) it else if (q(name.lowercase()) == name.lowercase()) stored(name.lowercase()) else stored(name) }
    private fun same(a: String, b: String) = stored(a).equals(stored(b), ignoreCase = config.identifiers.caseInsensitive)

    /** A stored name for a hint. */
    private fun shown(name: String) = name.lowercase().let { if (stored(it) == name) q(it) else if (stored(name) == name) q(name) else "\"${name.replace("\"", "\"\"")}\"" }

    private val ownSql = if (oldOptions.ownSql) before.sqlBlocks.map { words.code(it.sql) } else emptyList()

    /** Names of constraints in the user's own SQL: they are not the database's. */
    private val ownNames by lazy { ownSql.flatMap { sql -> OWN_NAME.findAll(sql).map { storedAsWritten(it.groupValues[1]) } } }
    private fun namelessOwnChecks(t: Table) = ownSql.filter { words.mentions(it, setOf(t.name.lowercase())) }.sumOf { sql -> words.checks(Column("", "", "", rawConstraint = sql)).count { it.first.name == null } }

    /** The names the model has for the constraints of [t], without foreign keys, as the database keeps them. */
    private fun constraintNames(t: Table): List<String> = (
        t.checkConstraints.mapNotNull { it.name.given() } + t.columns.mapNotNull { it.uniqueName.given() } + t.uniqueConstraints.mapNotNull { it.name.given() } + listOfNotNull(t.primaryKeyName.given())
        ).map(::stored) + t.columns.flatMap { c -> COLUMN_CONSTRAINT.findAll(words.code(c.rawConstraint)).map { storedAsWritten(it.groupValues[1]) } } +
        t.rawConstraints.mapNotNull { CONSTRAINT_NAME.find(it) }.map { storedAsWritten(it.groupValues[1]) }

    /** All names of constraints of [t] the database has not given itself, as it keeps them. */
    protected fun givenNames(t: Table): List<String> = constraintNames(t) + relationshipNames(before, t) + ownNames
    private fun relationshipNames(d: Diagram, t: Table) = d.relationships.filter { it.childTableId == t.id }.mapNotNull { it.name.given() }.map(::stored)

    // ------------------------------------------------------------ What happens to the elements

    /** A constraint or index; [name]: `null` for one the database gave, [written]: as it stands in SQL. [sql]: how the new one is added. */
    protected inner class Step(val key: Key?, val exists: Boolean, val name: String?, val sql: String?, val newName: String?, again: Boolean, val columns: List<String> = emptyList(), val index: Index? = null, val written: String? = name?.let(::q)) {
        val drop = exists && (sql == null || again)
        val create = sql != null && (!exists || again)
        val rename = exists && !drop && name != null && newName != null && stored(name) != stored(newName)
    }

    /** Without a column that stays a table is another one: none can lose its last column. */
    private val keptOrOther = diff.tables.filter { it.isKept }.partition { t -> t.change == null || t.old!!.columns.isEmpty() || t.columns.any { it.isKept && !isGenerated(it.old!!) && !isGenerated(it.new!!) && !needsNewColumn(it) } }
    private val sameTables = keptOrOther.first
    private val otherTables = keptOrOther.second

    /** Tables that are created anew with a copy of their rows. */
    private val moved by lazy { sameTables.filter { m -> needsNewTable(m) || (!same(schema(m.old!!), schema(m.new!!)) && moveTable(m.old!!, schema(m.new!!)) == null) } }
    private val movedIds by lazy { moved.mapTo(HashSet()) { it.old!!.id } }
    private val movedNewIds by lazy { moved.mapTo(HashSet()) { it.new!!.id } }

    /** Under what name the old table waits for the copy, if its own is needed; another one for each migration, as the one before may have left its table there. */
    private val movedNow by lazy {
        val names = after.tables.mapTo(HashSet()) { place(it) }
        moved.withIndex().associate { (i, m) -> m.old!!.id to m.old!!.let { o -> if (place(o) in names) o.copy(name = "migration_old_${i + 1}_${(o.toString() + m.new).hashCode().toUInt().toString(16)}") else o } }
    }
    private fun place(schema: String, name: String) = stored(schema).lowercase() to stored(name).lowercase()
    private fun place(t: Table) = place(schema(t), t.name)
    private val kept by lazy { (sameTables - moved.toSet()).map(::KeptTable) }
    private val keptById by lazy { kept.associateBy { it.old.id } }
    private val oldByNewId by lazy { kept.associate { it.new.id to it.old } }

    /** The old version of the new table [id] if the script changes that table itself, so that it keeps its rights. */
    protected fun sameTableBefore(id: String): Table? = oldByNewId[id]
    private val added by lazy { diff.tables.filter { it.old == null }.mapTo(HashSet()) { it.new!!.id } + movedNewIds + otherTables.map { it.new!!.id } }
    private val removed = (diff.tables.filter { it.new == null } + otherTables).mapTo(HashSet()) { it.old!!.id }

    protected inner class KeptTable(val match: SchemaDiff.TableMatch) {
        val old = match.old!!
        val new = match.new!!
        val oldName = name(old)
        val newName = name(new)
        private val newColumn = match.columns.filter { it.isKept }.associate { it.old!!.id to it.new!! }

        /** The old table with its new names; the ones of what is gone fit nothing. */
        private val moved = old.copy(name = new.name, schema = new.schema, columns = old.columns.map { c -> c.copy(name = newColumn[c.id]?.name ?: "\u0000${c.name}") })
        private val oldStatements = statements(before.copy(tables = listOf(moved), relationships = emptyList()))

        private fun ids(which: (SchemaDiff.Match<Column>) -> Boolean) = match.columns.filter { it.old != null && which(it) }.mapTo(HashSet()) { it.old!!.id }
        private fun names(ids: Set<String>) = old.columns.filter { it.id in ids }.mapTo(HashSet()) { it.name.lowercase() }
        val retyped = ids { it.isKept && isRetyped(it) }
        val gone = ids { it.new == null }
        private val renamed = ids { it.has(SchemaProperty.NAME) }
        val replaced = ids { m -> m.isKept && (needsNewColumn(m) || (isGenerated(m.old!!) && !isGenerated(m.new!!) && dropExpression(old, m.old!!) == null)) }

        /** Generated columns that become ordinary ones by a new column. */
        val converted = if (dropsExpressionAnew) ids { m -> m.isKept && isGenerated(m.old!!) && !isGenerated(m.new!!) } - replaced else emptySet()

        /** Generated columns that are dropped and added again: their values are computed anyway. */
        val rebuilt = HashSet<String>().apply {
            do {
                val size = size
                addAll(ids { m -> m.isKept && m.old!!.id !in replaced && isGenerated(m.old!!) && isGenerated(m.new!!) && (m.differs(SchemaProperty.NAME, SchemaProperty.COMMENT) || words.mentions(m.old!!.rawConstraint, names(gone + renamed + replaced + retyped + this))) })
            } while (this.size > size)
        }

        /** Old names an expression must not use when it stays. */
        private val blocked = names(gone + renamed + replaced + rebuilt + converted + if (typeBlocksKeys) retyped else emptySet())
        private fun isBlocked(sql: String?) = words.mentions(sql, blocked)

        /** Its keys and checks move along, where their names may be taken: they are dropped before and added after. */
        private val changesSchema = !same(schema(old), schema(new))
        private fun isLost(columns: List<String>) = columns.any { it in gone || it in replaced || it in rebuilt || it in converted || (typeBlocksKeys && it in retyped) }
        fun isTouched(column: String) = column in retyped || column in replaced || column in rebuilt || column in converted

        /** Whether a view over the table has to be created again. */
        val isTouched = (retyped + gone + renamed + replaced + rebuilt).isNotEmpty() || old.name != new.name || schema(old) != schema(new)
        val isExtended = match.columns.any { it.old == null || it.has(SchemaProperty.NAME) }

        val indexes = match.indexes.map { m ->
            val existing = m.old?.takeIf { oldStatements.createIndex(moved, it) != null }
            val sql = m.new?.let { this@StepMigration.new.createIndex(new, it) }
            val again = existing != null && m.new != null && (oldStatements.createIndex(moved, existing.copy(name = m.new!!.name)) != sql || isLost(existing.columns.mapNotNull { it.columnId } + existing.includeColumnIds) || existing.columns.any { isBlocked(it.expression) || (descendingBlocksRename && it.descending && it.columnId in renamed) } || isBlocked(existing.where))
            Step(null, existing != null, existing?.name, sql, m.new?.name, again, existing?.columns?.map { it.columnId.orEmpty() }.orEmpty(), m.new)
        }

        /** Whether a key over [columns] may have taken over an index that goes. */
        private fun sharesDropped(columns: List<String>) = keysShareIndexes && indexes.any { it.drop && (it.columns.toSet() == columns.toSet() || (keysUseLongerIndexes && it.columns.take(columns.size).toSet() == columns.toSet())) }

        private val primaryKey = match.primaryKey.let { pk ->
            Step(
                Key.PRIMARY, pk.old != null, old.primaryKeyName.given(), if (pk.new == null) null else this@StepMigration.new.primaryKey(new), new.primaryKeyName.given(),
                again = changesSchema || isLost(old.primaryKey.map { it.id }) || (pk.isKept && oldStatements.primaryKey(moved.copy(primaryKeyName = null)) != this@StepMigration.new.primaryKey(new.copy(primaryKeyName = null))) || sharesDropped(old.primaryKey.map { it.id }) || (old.primaryKeyName.given() == null) != (new.primaryKeyName.given() == null), columns = old.primaryKey.map { it.id },
            )
        }

        /** The foreign keys in the free text that the script drops itself. */
        val droppedForeign = HashSet<String>()

        val constraints: List<Step> = buildList {
            add(primaryKey)
            match.uniques.forEach { m ->
                val sql = m.new?.let { this@StepMigration.new.unique(new, it) }
                val again = m.isKept && (changesSchema || isLost(m.old!!.columnIds) || sharesDropped(m.old!!.columnIds) || (keysShareIndexes && primaryKey.drop && old.primaryKey.mapTo(HashSet()) { it.id } == m.old!!.columnIds.toSet()) || (m.old!!.name.given() == null) != (m.new!!.name.given() == null) || oldStatements.unique(moved, m.old!!.copy(name = null)) != this@StepMigration.new.unique(new, m.new!!.copy(name = null)))
                add(Step(Key.UNIQUE, m.old != null, m.old?.name.given(), sql, m.new?.name.given(), again, m.old?.columnIds.orEmpty()))
            }
            // also over a column with another type: the database may have converted the literals
            fun check(o: CheckConstraint?, n: CheckConstraint?, written: String? = o?.name.given()?.let(::q), sql: String? = n?.let(this@StepMigration.new::check)) = Step(
                Key.CHECK, o != null, o?.name.given(), sql, n?.name.given(),
                o != null && n != null && (changesSchema || (o.name.given() == null) != (n.name.given() == null) || o.expression.trim() != n.expression.trim() || isBlocked(o.expression) || words.mentions(o.expression, names(retyped))),
                written = written,
            )
            match.checks.forEach { add(check(it.old, it.new)) }
            match.columns.filter { m -> m.isKept && m.old!!.id !in rebuilt && m.old!!.id !in replaced }.forEach { m ->
                val left = words.checks(m.new!!).toMutableList()

                // as it stands there, for the way its name is written
                fun sql(c: Pair<CheckConstraint, IntRange>?) = c?.let { words.withoutComments(m.new!!.rawConstraint).substring(it.second) }
                words.checks(m.old!!).forEach { (o, _) ->
                    val same = left.firstOrNull { (n, _) -> n.name == o.name && n.expression.trim() == o.expression.trim() }?.also(left::remove)
                    add(check(o, same?.first, writtenName(m.old!!, o), sql(same)))
                }
                left.forEach { add(check(null, it.first, sql = sql(it))) }
            }
            // those of a column that goes or comes again go and come with it, if nothing else keeps them
            match.columns.filter { m -> m.old != null && (m.new == null || m.old!!.id in replaced || m.old!!.id in rebuilt) }.forEach { m -> words.checks(m.old!!).forEach { add(check(it.first, null, writtenName(m.old!!, it.first))) } }
            match.constraints.forEach { m ->
                val sql = (m.new ?: m.old)!!
                val free = FREE_KEY.find(words.withoutComments(sql))
                val key = free?.let { f -> Key.entries.first { it.sql == oneLine(f.groupValues[2]).uppercase() } }
                val again = m.isKept && (changesSchema || isBlocked(sql) || (key == Key.FOREIGN && words.mentions(sql, names(retyped))))
                if (key == null) {
                    if (!m.isKept || again) script.byHand += hint(Txt.migration.constraintByHand(table = newName, constraint = oneLine(sql)))
                    return@forEach
                }
                val columns = if (key == Key.CHECK) emptyList() else free.groupValues[3].let(words::words).mapNotNull { (n, _) -> old.columns.firstOrNull { it.name.equals(n, ignoreCase = true) }?.id }.toList()
                val given = free.groupValues[1].ifEmpty { null }
                val shares = m.isKept && (key == Key.PRIMARY || key == Key.UNIQUE) && sharesDropped(columns)
                val step = Step(key, m.old != null, given, m.new?.let(words::withoutComments)?.trim(), given, again || shares, columns, written = given)
                add(step)
                if (key == Key.FOREIGN && step.drop) droppedForeign += m.old!!
            }
        }

        /** The name of the check [k] as it stands in the free text of [c]. */
        private fun writtenName(c: Column, k: CheckConstraint) = k.name?.let { name -> CHECK_NAME.findAll(words.code(c.rawConstraint)).map { it.groupValues[1] }.firstOrNull { words.unquote(it) == name } ?: q(name) }

        /** If one of the checks without a name has to go, all go and those that stay come again. */
        val namelessChecks = constraints.filter { it.key == Key.CHECK && it.exists && it.name == null }
        val dropsNamelessChecks = namelessChecks.any { it.drop }
        val constraintsToAdd = constraints.filter { it.create || (dropsNamelessChecks && it in namelessChecks && it.sql != null) }.map { it.sql!! }

        /** The columns of the keys and indexes that go: a foreign key may lean on them. */
        val droppedKeys = (constraints.filter { it.key == Key.PRIMARY || it.key == Key.UNIQUE } + indexes).filter { it.drop }.map { it.columns }

        /** The columns in their final order as far as the script can bring them there. */
        val finalOrder: List<Column> by lazy {
            val comes = match.columns.filter { it.new != null && (it.old == null || it.old!!.id in rebuilt || it.old!!.id in converted || (!addsInPlace && it.old!!.id in replaced)) }.mapTo(HashSet()) { it.new!!.id }
            val byOld = match.columns.filter { it.isKept }.associate { it.old!!.id to it.new!! }
            val order = old.columns.mapNotNull { byOld[it.id] }.filterTo(mutableListOf()) { it.id !in comes }
            val (generated, ordinary) = new.columns.filter { it.id in comes }.partition(::isGenerated)
            (ordinary + generated).forEach { c -> if (addsInPlace) order.add(before(c, order)?.let { p -> order.indexOfFirst { it.id == p.id } + 1 } ?: 0, c) else order += c }
            order
        }
        val isOrderDifferent get() = finalOrder.map { it.id } != new.columns.map { it.id }

        /** The column [c] stands behind, of those in [there]. */
        fun before(c: Column, there: List<Column>): Column? = there.mapTo(HashSet()) { it.id }.let { ids -> new.columns.take(new.columns.indexOfFirst { it.id == c.id }).lastOrNull { it.id in ids } }
    }

    private class ViewStep(val match: SchemaDiff.Match<Table>, val exists: Boolean, val wanted: Boolean, var changed: Boolean) {
        val drop get() = exists && (changed || !wanted)
        val create get() = wanted && (changed || !exists)
    }

    private val views: List<ViewStep> by lazy {
        val names = (before.tables.filter { it.id in removed }.map { it.name } + moved.map { it.old!!.name } + kept.filter { it.isTouched }.map { it.old.name }).mapTo(HashSet()) { it.lowercase() }
        val steps = diff.views.map { m -> ViewStep(m, m.old?.view?.sql?.isNotBlank() == true, m.new?.view?.sql?.isNotBlank() == true, m.differs(SchemaProperty.COMMENT)) }
        // * and NATURAL JOIN mean the columns of the time when the view was created
        val extended = kept.filter { it.isExtended }.mapTo(HashSet()) { it.old.name.lowercase() }
        fun stale(sql: String) = words.mentions(sql, names) || (words.mentions(sql, extended) && ('*' in words.code(sql) || words.mentions(sql, setOf("natural"))))
        // a view may use another one
        do {
            val size = names.size
            steps.filter { it.exists && (it.changed || !it.match.isKept || stale(it.match.old!!.view!!.sql)) }.forEach {
                it.changed = true
                names += it.match.old!!.name.lowercase()
            }
        } while (names.size > size)
        steps
    }

    private inner class ForeignKeyStep(match: SchemaDiff.Match<Relationship>) {
        val old = match.old?.takeIf { it.id in oldRelationships }
        val new = match.new?.takeIf { it.id in newRelationships }
        private val again = old != null && new != null && (match.differs(SchemaProperty.NAME) || (old.name.given() == null) != (new.name.given() == null) || dependsOnChange(old))
        val drop = old != null && (new == null || again)
        val create = new != null && (old == null || again)
        val rename = old != null && new != null && !drop && old.name.given()?.let(::stored) != new.name.given()?.let(::stored)

        private fun dependsOnChange(r: Relationship): Boolean {
            if (listOf(r.childTableId, r.parentTableId).any { it in movedIds || it in removed }) return true
            val child = keptById[r.childTableId]
            val parent = keptById[r.parentTableId]
            val (childColumns, parentColumns) = r.columns.map { it.childColumnId } to r.columns.map { it.parentColumnId }
            if (child != null && !same(schema(child.old), schema(child.new))) return true
            return childColumns.any { child?.isTouched(it) == true } || parentColumns.any { parent?.isTouched(it) == true } ||
                parent?.droppedKeys.orEmpty().any { key -> key.any { it in parentColumns } } ||
                (keysShareIndexes && child?.droppedKeys.orEmpty().any { it.firstOrNull() in childColumns })
        }
    }

    private val foreignKeys by lazy { diff.relationships.map(::ForeignKeyStep) }

    // ------------------------------------------------------------ The script

    private fun section(title: String, note: String? = null, body: MutableList<String>.() -> Unit) {
        val before = script.length
        script.section(title, note, body)
        if (script.length > before) endBatch()
    }

    private fun endBatch() {
        batchEnd?.let { script.append(it + "\n\n") }
    }

    /** Comments that belong to a column whose definition was written anew. */
    private val lostComments = HashSet<String>()

    fun write(): String {
        val looksUp = foreignKeys.any { it.drop && it.old!!.name.given() == null } || kept.any { t -> t.constraints.any { it.drop && it.name == null } }
        section(Txt.migration.dropDependents, Txt.migration.nameless(database = config.name).takeIf { looksUp }) { dropDependents() }
        section(Txt.migration.removed) { removed() }
        section(Txt.migration.renames) { renames() }
        ownSql(SqlPosition.BEFORE_TABLES)
        section(Txt.common.tablesSection) { new.tables.filter { it.id in added }.forEach { add(new.createTable(it)) } }
        section(Txt.migration.copies) { moved.forEach { copy(it) } }
        // a generated column can only use what is there already, with its final type
        section(Txt.migration.columns) {
            val statements = kept.map { t -> t to columnStatements(t) }
            statements.forEach { addAll(it.second.first) }
            if (batchEnd != null && statements.any { it.second.first.isNotEmpty() } && statements.any { it.second.second.isNotEmpty() }) add(batchEnd!!)
            statements.forEach { addAll(it.second.second) }
        }
        section(Txt.migration.constraints, Txt.migration.dataMayViolate) { kept.forEach { t -> t.constraintsToAdd.forEach { add("ALTER TABLE ${t.newName} ADD $it;") } } }
        section(Txt.common.indexes, Txt.migration.dataMayViolate.takeIf { kept.any { t -> t.indexes.any { it.create && it.index?.unique == true } } }) {
            kept.forEach { t -> t.indexes.filter { it.create }.forEach { add(it.sql!!) } }
            new.tables.filter { it.id in added && (options.indexes || it.id in movedNewIds) }.forEach { t -> t.indexes.forEach { i -> new.createIndex(t, i)?.let(::add) } }
        }
        section(Txt.common.foreignKeys, Txt.migration.dataMayViolate) {
            val create = foreignKeys.filter { it.create }.mapTo(HashSet()) { it.new!!.id }
            new.relationships.filter { it.id in create }.forEach { add(new.foreignKey(it)!!) }
        }
        ownSql(SqlPosition.BEFORE_VIEWS)
        section(Txt.common.viewsSection) {
            val create = views.filter { it.create }.mapTo(HashSet()) { it.match.new!!.id }
            new.views.filter { it.id in create }.forEach { add(new.createView(it)) }
        }
        section(Txt.common.comments) { comments() }
        ownSql(SqlPosition.AT_END)
        section(Txt.migration.unusedObjects) {
            moved.forEach { add(comment(dropTable(movedNow.getValue(it.old!!.id)))) }
            if (options.createSchemas) newSchemas(after, before).forEach { s -> dropSchema(s)?.let { add(comment(it)) } }
        }
        section(Txt.migration.byHand) {
            kept.forEach { t ->
                if (t.match.has(SchemaProperty.OPTIONS)) add(hint(Txt.migration.tableOptions(table = t.newName, before = oneLine(t.old.rawOptions), after = oneLine(t.new.rawOptions))))
                if (t.isOrderDifferent) add(hint(Txt.migration.columnOrder(table = t.newName, database = config.name)))
            }
            addAll(script.byHand)
            // behind everything that may still have used it
            if (options.ownSql && oldOptions.ownSql) diff.sqlBlocks.filter { it.new == null }.forEach { add(hint(Txt.migration.ownSqlRemoved(name = oneLine(it.old!!.name)))) }
        }
        if (script.isEmpty) return "/* " + Txt.migration.nothing + " */\n"
        val head = "/* " + Txt.migration.header + (if (rollsBack) "" else "\n   " + Txt.migration.noRollback(database = config.name)) + " */\n" + (if (versions.comparison.byNameOnly) hint(Txt.migration.byNameOnly) + "\n" else "") + "\n"
        return head + frame(script.toString())
    }

    private fun MutableList<String>.dropDependents() {
        val inTheWay = (kept.filter { it.droppedKeys.isNotEmpty() || it.retyped.isNotEmpty() }.map { it.old } + moved.map { it.old!! }).mapTo(HashSet()) { it.name.lowercase() }
        val droppedForeign = kept.associate { it.old.id to it.droppedForeign }
        if (inTheWay.isNotEmpty()) old.tables.forEach { t ->
            (t.columns.map { it.rawConstraint } + t.rawConstraints).forEach { raw ->
                val parent = REFERENCES.find(words.code(raw))?.let { words.unquote(it.groupValues[1]) }
                if (parent != null && parent.lowercase() in inTheWay && raw.trim() !in droppedForeign[t.id].orEmpty()) add(hint(Txt.migration.rawForeignKey(table = name(t), constraint = oneLine(raw))))
            }
        }
        val dropped = views.filter { it.drop }.mapTo(HashSet()) { it.match.old!!.id }
        old.views.asReversed().filter { it.id in dropped }.forEach { add(dropView(it)) }
        foreignKeys.filter { it.drop }.forEach { fk ->
            val r = fk.old!!
            val child = oldTables.getValue(r.childTableId)
            val parent = oldTables[r.parentTableId]
            add(r.name.given()?.let { dropConstraint(child, q(it)) } ?: dropNameless(child, Key.FOREIGN, r.columns.mapNotNull { child.column(it.childColumnId) }, parent, r.columns.mapNotNull { parent?.column(it.parentColumnId) }))
        }
        fun drop(t: KeptTable, step: Step) = add(step.written?.let { dropConstraint(t.old, it) } ?: dropNameless(t.old, step.key!!, step.columns.mapNotNull(t.old::column), null, emptyList()))
        kept.forEach { t -> t.constraints.filter { it.drop && it.key == Key.FOREIGN }.forEach { drop(t, it) } }
        moved.forEach { freeNames(it.old!!) }
        kept.forEach { t ->
            if (t.dropsNamelessChecks) {
                val others = namelessOwnChecks(t.old)
                if (others > 0) add(hint(Txt.migration.ownChecks(table = t.oldName)))
                addAll(dropNamelessChecks(t.old, t.namelessChecks.size, others))
            }
            t.constraints.filter { it.drop && it.key != Key.FOREIGN && !(it.key == Key.CHECK && it.name == null) }.forEach { drop(t, it) }
            t.indexes.filter { it.drop }.forEach { add(dropIndex(t.old, it.name!!)) }
            t.old.columns.filter { it.id in t.rebuilt || (it.id in t.gone && isGenerated(it)) }.forEach { add(dropColumn(t.old, it)) }
            t.match.columns.filter { it.isKept && isGenerated(it.old!!) && !isGenerated(it.new!!) && it.old!!.id !in t.replaced }.forEach {
                add(dropExpression(t.old, it.old!!.copy(type = it.old!!.type.ifBlank { it.new!!.type }))!!)
                if (dropsExpressionAnew) lostComments += "${t.new.id} ${it.new!!.id}"
            }
        }
    }

    /** [name]: as it stands in SQL. */
    protected open fun dropConstraint(table: Table, name: String) = "ALTER TABLE ${name(table)} DROP CONSTRAINT $name;"

    /** Whether the names of indexes exclude each other in a whole schema, not only in a table. */
    protected open val indexNamesPerSchema = true

    /** What the new model calls something in a schema. */
    private val namesNeeded by lazy { after.tables.filter { !it.isView }.flatMapTo(HashSet()) { t -> (constraintNames(t) + relationshipNames(after, t) + indexNames(t)).map { stored(schema(t)).lowercase() to it.lowercase() } } }
    private fun indexNames(t: Table) = if (indexNamesPerSchema) t.indexes.map { stored(it.name) } else emptyList()
    private fun isNeeded(t: Table, name: String) = stored(schema(t)).lowercase() to name.lowercase() in namesNeeded

    /** The old table waits for the copy of its rows; the names of its constraints and indexes are needed before. */
    private fun MutableList<String>.freeNames(t: Table) {
        constraintNames(t).filter { isNeeded(t, it) }.forEach { add(dropConstraint(t, shown(it))) }
        if (indexNamesPerSchema) t.indexes.filter { isNeeded(t, stored(it.name)) && old.createIndex(t, it) != null }.forEach { add(dropIndex(t, it.name)) }
    }

    private fun MutableList<String>.removed() {
        val names = after.tables.mapTo(HashSet()) { place(it) }
        old.tables.asReversed().filter { it.id in removed }.forEach { t ->
            if (place(t) in names) add(hint(Txt.migration.nameNeeded(name = name(t))))
            (constraintNames(t) + relationshipNames(before, t) + indexNames(t)).filter { isNeeded(t, it) }.forEach { add(hint(Txt.migration.nameNeeded(name = shown(it)))) }
            add(comment(dropTable(t)))
        }
        kept.forEach { t ->
            t.old.columns.filter { it.id in t.gone && !isGenerated(it) }.forEach { c ->
                if (t.new.columns.any { same(it.name, c.name) }) add(hint(Txt.migration.nameNeeded(name = "${t.oldName}.${q(c.name)}")))
                add(comment(dropColumn(t.old, c)))
                if (required(c) && c.default == null && c.identity == null) add(hint(Txt.migration.stillRequired(column = q(c.name))))
            }
        }
    }

    /** The schemas of [d] that [other] does not have. */
    private fun newSchemas(other: Diagram, d: Diagram) = config.schemasToCreate(d.tables).filter { s -> !same(s, config.identifiers.defaultSchema.orEmpty()) && config.schemasToCreate(other.tables).none { same(it, s) } }

    // ------------------------------------------------------------ Renames

    private fun MutableList<String>.renames() {
        if (options.createSchemas) newSchemas(before, after).forEach { s -> createSchema(s)?.let(::add) }
        val occupied = (before.tables + after.tables).mapTo(HashSet()) { place(it) }
        var through = 0
        val renames = kept.map { t -> Rename("", Place(schema(t.old), t.old.name), Place(schema(t.new), t.new.name), t.old) } +
            moved.map { m -> Rename("", Place(schema(m.old!!), m.old!!.name), Place(schema(m.old!!), movedNow.getValue(m.old!!.id).name), m.old!!) }
        inOrder(renames, { p, n -> Place(p.schema, "migration_tmp_$n") }, { a, b -> same(a.schema, b.schema) && same(a.name, b.name) }) { r ->
            fun at(p: Place) = r.what.copy(name = p.name, schema = p.schema.takeIf { s -> before.tables.any { it.schema == s } || after.tables.any { it.schema == s } })
            val (from, to) = r.from to r.to
            if (!same(from.schema, to.schema)) moveHint(r.what)?.let(::add)
            when {
                same(from.schema, to.schema) -> add(renameTable(at(from), to.name))
                stored(from.name) == stored(to.name) -> add(moveTable(at(from), to.schema)!!)
                place(to.schema, from.name) !in occupied -> { add(moveTable(at(from), to.schema)!!); add(renameTable(at(Place(to.schema, from.name)), to.name)) }
                place(from.schema, to.name) !in occupied -> { add(renameTable(at(from), to.name)); add(moveTable(at(Place(from.schema, to.name)), to.schema)!!) }
                // both names on the way belong to another table, before or after
                else -> "migration_tmp_schema_${++through}".let { t ->
                    add(renameTable(at(from), t))
                    add(moveTable(at(Place(from.schema, t)), to.schema)!!)
                    add(renameTable(at(Place(to.schema, t)), to.name))
                }
            }
        }
        val tmp = { _: Name, n: Int -> Name("migration_tmp_$n") }
        val clash = { a: Name, b: Name -> same(a.name, b.name) }
        kept.forEach { t ->
            inOrder(t.match.columns.filter { it.isKept && it.old!!.id !in t.rebuilt }.map { Rename("", Name(it.old!!.name), Name(it.new!!.name), Unit) }, tmp, clash) { add(renameColumn(t.new, it.from.name, it.to.name)) }
        }
        // the name of a key may be that of its index as well: then all names have to be free together
        fun scope(kind: String, t: Table) = if (config.identifiers.keyNamesAreIndexNames && indexNamesPerSchema) schema(t) else "$kind ${schema(t)}"
        val constraints: List<Rename<Name, Pair<Table, Key?>>> = kept.flatMap { t -> t.constraints.filter { it.rename }.map { Rename(scope("constraint", t.new), Name(it.name!!), Name(it.newName!!), t.new to it.key) } } +
            foreignKeys.filter { it.rename }.map { fk -> after.tables.first { it.id == fk.new!!.childTableId }.let { Rename(scope("constraint", it), Name(fk.old!!.name!!), Name(fk.new!!.name!!), it to Key.FOREIGN) } }
        val indexes: List<Rename<Name, Pair<Table, Key?>>> = kept.flatMap { t -> t.indexes.filter { it.rename }.map { Rename(if (indexNamesPerSchema) scope("index", t.new) else name(t.new), Name(it.name!!), Name(it.newName!!), t.new to null) } }
        inOrder(constraints + indexes, tmp, clash) { r ->
            val (table, key) = r.what
            add(if (key == null) renameIndex(table, r.from.name, r.to.name) else renameConstraint(table, r.from.name, r.to.name, key))
        }
    }

    /** Two that the database keeps in the same way are the same. */
    private inner class Name(val name: String) {
        private val key = stored(name)
        override fun equals(other: Any?) = other is StepMigration.Name && other.key == key
        override fun hashCode() = key.hashCode()
    }

    private inner class Place(val schema: String, val name: String) {
        private val key = stored(schema) to stored(name)
        override fun equals(other: Any?) = other is StepMigration.Place && other.key == key
        override fun hashCode() = key.hashCode()
    }

    private fun MutableList<String>.copy(m: SchemaDiff.TableMatch) {
        val n = m.new!!
        val from = movedNow.getValue(m.old!!.id)
        val columns = m.columns.filter { it.isKept && !isGenerated(it.new!!) && !needsNewColumn(it) }
        val inDoubt = columns.filter { isRetyped(it) && !widens(it.old!!, it.new!!) }
        inDoubt.forEach { add(hint(Txt.migration.narrower(column = "${name(n)}.${q(it.new!!.name)}", before = it.old!!.type.trim().ifEmpty { "?" }, after = it.new!!.type.trim()))) }
        m.columns.filter { (it.old == null || (it.new != null && needsNewColumn(it))) && !isGenerated(it.new!!) && required(it.new!!) && it.new!!.default == null && it.new!!.identity == null }.forEach { add(hint(Txt.migration.addRequired(column = q(it.new!!.name)))) }
        columns.filter { required(it.new!!) && !required(it.old!!) }.forEach { add(hint(Txt.migration.setRequired(column = q(it.new!!.name)))) }
        val left = m.columns.filter { it.old != null && !isGenerated(it.old!!) && (it.new == null || needsNewColumn(it)) }
        if (left.isNotEmpty()) add(hint(Txt.migration.notCopied(columns = left.joinToString(", ") { q(it.old!!.name) })))
        add(hint(Txt.migration.leavesBehind(table = name(n))))
        addAll(copyHints(n, columns))
        copyRows(from, n, columns.map { it.old!! to it.new!! }).forEach { add(if (inDoubt.isEmpty()) it else comment(it)) }
    }

    /** Whether every value of the old column fits into the new one unchanged; `false` when in doubt. */
    protected abstract fun widens(o: Column, n: Column): Boolean

    // ------------------------------------------------------------ Columns

    /** The statements for ordinary columns and those for generated ones. */
    private fun columnStatements(t: KeptTable): Pair<List<String>, List<String>> {
        val byNew = t.match.columns.filter { it.new != null }.associateBy { it.new!!.id }
        val comes = byNew.values.filter { it.old == null || it.old!!.id in t.rebuilt }.toSet()
        val there = t.new.columns.filterTo(mutableListOf()) { byNew.getValue(it.id) !in comes }
        val (generated, ordinary) = t.new.columns.partition(::isGenerated)
        fun MutableList<String>.column(n: Column) {
            val m = byNew.getValue(n.id)
            val o = m.old
            when {
                m in comes -> {
                    if (o == null && required(n) && n.default == null && n.identity == null && !isGenerated(n)) add(hint(Txt.migration.addRequired(column = q(n.name))))
                    val before = t.before(n, there)
                    val atEnd = before?.id == there.lastOrNull()?.id && t.finalOrder.last().id == n.id
                    add(addColumn(t, complete(n), before.takeIf { !atEnd }, there.firstOrNull().takeIf { !atEnd && before == null }))
                    there.add(before?.let { there.indexOf(it) + 1 } ?: 0, n)
                }
                o!!.id in t.replaced -> {
                    add(hint(if (isGenerated(o) != isGenerated(n)) Txt.migration.replaced(column = q(n.name)) else Txt.migration.noConversion(column = q(n.name), before = o.type.trim().ifEmpty { "?" }, after = n.type.trim(), database = config.name)))
                    if (required(n) && n.default == null && n.identity == null && !isGenerated(n)) add(hint(Txt.migration.addRequired(column = q(n.name))))
                    add(comment(dropColumn(t.new, o.copy(name = n.name))))
                    add(comment(t.new.columns.indexOf(n).let { i -> addColumn(t, complete(n), t.new.columns.getOrNull(i - 1).takeIf { n != t.new.columns.last() }, t.new.columns.getOrNull(1).takeIf { i == 0 }) }))
                    if (n.comment.isNotBlank()) add(comment(setComment(t.new, n, null, n.comment, "")))
                }
                else -> column(t, m, o, n)
            }
        }
        return buildList { ordinary.forEach { column(it) } } to buildList { generated.forEach { column(it) } }
    }

    /** A key added later does not make its columns `NOT NULL` everywhere. */
    private fun complete(c: Column) = if (c.primaryKey && !isGenerated(c)) c.copy(notNull = true) else c

    private fun MutableList<String>.column(t: KeptTable, m: SchemaDiff.Match<Column>, o: Column, n: Column) {
        fun rest(c: Column) = words.withoutChecks(c).let { if (isGenerated(c)) "" else it.trim() }
        if (rest(o) != rest(n)) script.byHand += hint(Txt.migration.columnConstraint(column = "${t.newName}.${q(n.name)}", before = oneLine(o.rawConstraint), after = oneLine(n.rawConstraint)))
        val change = alterColumn(t, m, o, n)
        if (change.inDoubt && change.statements.isNotEmpty()) add(hint(Txt.migration.narrower(column = q(n.name), before = o.type.trim().ifEmpty { "?" }, after = n.type.trim())))
        addAll(change.hints)
        change.statements.forEach { add(if (change.inDoubt) comment(it) else it) }
        addAll(change.always)
        if (change.losesComment && n.comment.isNotBlank()) lostComments += n.id.let { "${t.new.id} $it" }
    }

    // ------------------------------------------------------------ Comments, own SQL

    private fun MutableList<String>.comments() {
        new.tables.filter { it.id in added }.forEach { t -> if (options.comments || t.id in movedNewIds) addAll(new.comments(t)) }
        kept.forEach { t ->
            fun set(m: SchemaDiff.Match<Any>, fresh: Boolean, column: Column?, index: Index?, text: String, old: String?) {
                if (if (fresh) text.isNotBlank() else m.has(SchemaProperty.COMMENT)) add(setComment(t.new, column, index, text, if (fresh) "" else old.orEmpty()))
            }
            set(t.match, false, null, null, t.new.comment, t.old.comment)
            t.match.columns.forEach { m -> m.new?.takeIf { m.old?.id !in t.replaced }?.let { n -> set(m, m.old == null || m.old!!.id in t.rebuilt || "${t.new.id} ${n.id}" in lostComments, n, null, n.comment, m.old?.comment) } }
            t.match.indexes.zip(t.indexes).forEach { (m, step) -> if (step.sql != null) set(m, step.create, null, m.new, m.new!!.comment, m.old?.comment) }
        }
        if (options.comments) views.forEach { v ->
            val n = v.match.new ?: return@forEach
            if (v.create) addAll(new.comments(n))
            else if (v.wanted && v.match.has(SchemaProperty.COMMENT)) add(setComment(n, null, null, n.comment, v.match.old!!.comment))
        }
    }

    /** New blocks as in the export; what became of a changed one only its author knows. */
    private fun ownSql(position: SqlPosition) {
        if (!options.ownSql) return
        // here, as what follows may need the change
        if (oldOptions.ownSql) section(Txt.migration.byHand) {
            diff.sqlBlocks.filter { it.isKept && it.change != null && it.new!!.position == position }.forEach { add(hint(Txt.migration.ownSqlChanged(name = oneLine(it.new!!.name)))) }
        }
        val blocks = diff.sqlBlocks.filter { it.old == null || !oldOptions.ownSql }.map { it.new }
        val sql = OwnSql.section(after.copy(sqlBlocks = after.sqlBlocks.filter { it in blocks }), position)
        script.append(ownSql(sql))
        if (sql.isNotEmpty()) endBatch()
    }

    private companion object {
        const val ANY_NAME = """"(?:[^"]|"")++"|\[(?:[^\]]|\]\])++\]|[^\s"(.\[]+"""
        const val NAME = "($ANY_NAME)"
        val GENERATED = Regex("""\bAS\s*\(""", RegexOption.IGNORE_CASE)
        val CHECK_NAME = Regex("""\bCONSTRAINT\s+$NAME\s+CHECK\b""", RegexOption.IGNORE_CASE)
        val COLUMN_CONSTRAINT = Regex("""\bCONSTRAINT\s+$NAME\s+(?!\s|(?:NOT\s+)?NULL\b)""", RegexOption.IGNORE_CASE)
        val CONSTRAINT_NAME = Regex("""^\s*CONSTRAINT\s+$NAME""", RegexOption.IGNORE_CASE)
        val OWN_NAME = Regex("""\bCONSTRAINT\s+(?:IF\s+NOT\s+EXISTS\s+)?$NAME""", RegexOption.IGNORE_CASE)
        val FREE_KEY = Regex("""^\s*(?:CONSTRAINT\s+$NAME\s+)?(PRIMARY\s+KEY|FOREIGN\s+KEY|UNIQUE|CHECK)\b[^(]*\(([^)]*)""", RegexOption.IGNORE_CASE)
        val REFERENCES = Regex("""\bREFERENCES\s+(?:(?:$ANY_NAME)\s*\.\s*)?$NAME""", RegexOption.IGNORE_CASE)
    }
}
