package org.ermaster2.mysql

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.OwnSql
import org.ermaster2.edit.MigrationGenerator
import org.ermaster2.edit.MigrationScript
import org.ermaster2.edit.MigrationScript.Companion.Rename
import org.ermaster2.edit.MigrationScript.Companion.comment
import org.ermaster2.edit.MigrationScript.Companion.inOrder
import org.ermaster2.edit.MigrationScript.Companion.oneLine
import org.ermaster2.edit.SchemaDiff
import org.ermaster2.edit.SchemaProperty
import org.ermaster2.edit.SqlWords
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Relationship
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.Txt

/**
 * The migration from one version of a model for MySQL or MariaDB to another (#200).
 *
 * Neither rolls DDL back, so each table changes in as few statements as possible: what is in the way is dropped under its old
 * name, then come the renames, and one `ALTER TABLE` per table adds and changes the rest. The names the server gave to
 * constraints without one differ between the versions of the servers; the script looks them up when it runs.
 * What loses data stands in it as a comment, at the place where it works once the comment signs are removed.
 */
object MysqlMigration : MigrationGenerator {
    override fun generate(before: Diagram, after: Diagram): String = Migration(before, after).write()
}

private class Migration(givenBefore: Diagram, givenAfter: Diagram) {
    private val config = DialectConfig.of(givenAfter.database)
    private val isMysql = givenAfter.database == Database.MYSQL
    private val words = SqlWords(givenAfter.database)
    private val options = givenAfter.exportOptions
    private val oldOptions = givenBefore.exportOptions
    private val comparison = SchemaDiff.of(givenBefore, givenAfter)
    private val before = existing(givenBefore)
    private val after = wanted(givenAfter)
    private val diff = SchemaDiff.of(before, after).matches
    private val new = writer(after)
    private val script = MigrationScript()
    private val byHand get() = script.byHand

    private val kept = diff.tables.filter { it.isKept }.map(::KeptTable)
    private val added = diff.tables.filter { it.old == null }.map { it.new!! }
    private val removed = diff.tables.filter { it.new == null }.map { it.old!! }

    /** The old version with the new names of what is kept: what it writes differently has changed. */
    private val moved = kept.associate { it.old.id to it.moved }.let { tables -> writer(before.copy(tables = before.tables.map { tables[it.id] ?: it })) }
    private val keptById = kept.associateBy { it.old.id }
    private val foreignKeys = diff.relationships.map(::ForeignKeyStep)
    private val foreignKeysOf = foreignKeys.groupBy { it.old?.childTableId }
    private val views = viewSteps()

    private fun writer(d: Diagram) = MysqlDdlGenerator.Writer(d, d.exportOptions.copy(dropTables = false, comments = true, indexes = true, foreignKeys = true))
    private fun q(name: String) = config.naming.quote(name)
    private fun literal(text: String) = config.naming.literal(text)
    private fun section(title: String, note: String? = null, body: MutableList<String>.() -> Unit) = script.section(title, note, body)
    private fun hint(text: String) = comment(text)
    private fun String?.given() = this?.ifBlank { null }

    // ------------------------------------------------------------ What the export options leave out

    /** What is in the database: without what the export left out. */
    private fun existing(d: Diagram) = d.copy(
        tables = d.tables.map { t ->
            fun text(comment: String) = if (oldOptions.comments) comment else ""
            t.copy(comment = text(t.comment), columns = t.columns.map { it.copy(comment = text(it.comment)) }, indexes = if (oldOptions.indexes) t.indexes.map { it.copy(comment = text(it.comment)) } else emptyList())
        },
        relationships = if (oldOptions.foreignKeys) d.relationships else emptyList(),
    )

    /** What the new version leaves out stays as it is if it exists, and is not added otherwise. */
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

    // ------------------------------------------------------------ What happens to the elements

    /** [name]: `null` for one the server gave. [sql]: how the new one is added. */
    private class Step(val exists: Boolean, val name: String?, val sql: String?, val newName: String?, again: Boolean, val columns: List<String> = emptyList(), val dropAs: String = "CONSTRAINT") {
        val drop = exists && (sql == null || again)
        val create = sql != null && (!exists || again)
        val rename = exists && !drop && name != null && newName != null && name != newName
    }

    private inner class KeptTable(val match: SchemaDiff.TableMatch) {
        val old = match.old!!
        val new = match.new!!
        val oldName = q(old.name)
        val newName = q(new.name)
        private val newColumn = match.columns.filter { it.isKept }.associate { it.old!!.id to it.new!! }

        /** The old table with its new names; the ones of what is gone fit nothing. */
        val moved = old.copy(name = new.name, columns = old.columns.map { c -> c.copy(name = newColumn[c.id]?.name ?: "\u0000${c.name}") })

        private fun ids(which: (SchemaDiff.Match<Column>) -> Boolean) = match.columns.filter { it.old != null && which(it) }.mapTo(HashSet()) { it.old!!.id }
        private fun names(ids: Set<String>) = old.columns.filter { it.id in ids }.mapTo(HashSet()) { it.name.lowercase() }
        val retyped = ids { it.has(SchemaProperty.TYPE) || it.has(SchemaProperty.COLLATION) }
        val gone = ids { it.new == null }
        private val goneGenerated = ids { it.new == null && isGenerated(it.old!!) }
        private val renamed = ids { it.has(SchemaProperty.NAME) }

        /** Between ordinary and generated there is no way but a new column (only a stored one can become ordinary). */
        val replaced = ids { m -> m.isKept && isGenerated(m.old!!) != isGenerated(m.new!!) && !(isGenerated(m.old!!) && STORED.containsMatchIn(words.code(m.old!!.rawConstraint))) }

        /** Generated columns that are dropped and added again: their values are computed anyway. */
        val rebuilt = HashSet<String>().apply {
            do {
                val size = size
                addAll(ids { m -> m.isKept && isGenerated(m.old!!) && isGenerated(m.new!!) && (m.differs(SchemaProperty.NAME, SchemaProperty.COMMENT) || words.mentions(m.old!!.rawConstraint, names(gone + renamed + replaced + this))) })
            } while (this.size > size)
        }

        /** Old names of columns that cannot be renamed or dropped while an expression uses them. */
        private val blocked = names(gone + renamed + replaced + rebuilt)
        private fun isBlocked(sql: String?) = words.mentions(sql, blocked)
        private fun isLost(columns: List<String>) = columns.any { it in gone || it in replaced || it in rebuilt }

        /** MySQL changes nothing about `AUTO_INCREMENT` while a foreign key uses the column. */
        private val renumbered = ids { it.has(SchemaProperty.IDENTITY) }
        fun isTouched(column: String) = column in retyped || column in renumbered || column in replaced || column in rebuilt

        val hasOtherColumns = match.columns.any { !it.isKept || it.old!!.id in renamed } || match.has(SchemaProperty.COLUMN_ORDER)

        private val oldWriter = writer(before.copy(tables = listOf(moved)))

        val primaryKey = Step(
            exists = old.primaryKey.isNotEmpty(), name = "PRIMARY", newName = "PRIMARY", sql = if (new.primaryKey.isEmpty()) null else this@Migration.new.primaryKey(new),
            again = isLost(old.primaryKey.map { it.id }) || moved.primaryKey.map { it.name } != new.primaryKey.map { it.name }, columns = old.primaryKey.map { it.id },
        )

        val uniques = match.uniques.map { m ->
            val sql = m.new?.let { this@Migration.new.unique(new, it) }
            val again = m.isKept && (isLost(m.old!!.columnIds) || m.old!!.name.given() == null != (m.new!!.name.given() == null) || oldWriter.unique(moved, m.old!!.copy(name = null)) != this@Migration.new.unique(new, m.new!!.copy(name = null)))
            Step(m.old != null, m.old?.name.given(), sql, m.new?.name.given(), again, m.old?.columnIds.orEmpty())
        }

        val indexes = match.indexes.map { m ->
            val existing = m.old?.takeIf { oldWriter.createIndex(moved, it) != null }
            val sql = m.new?.let { this@Migration.new.createIndex(new, it) }
            val again = existing != null && m.new != null && (oldWriter.createIndex(moved, existing.copy(name = m.new!!.name)) != sql || isLost(existing.columns.mapNotNull { it.columnId }) || existing.columns.any { isBlocked(it.expression) })
            Step(existing != null, existing?.name, sql, m.new?.name, again, existing?.columns?.map { it.columnId.orEmpty() }.orEmpty())
        }
        val addsUnique = match.indexes.zip(indexes).any { (m, step) -> step.create && m.new!!.unique }

        /** All that `ALTER TABLE` adds and drops as a constraint, without the keys of the model; those of a column too where MySQL makes them the table's. */
        val constraints: List<Step> = buildList {
            fun check(o: CheckConstraint?, n: CheckConstraint?, sql: String? = n?.let(this@Migration.new::check)) =
                Step(o != null, o?.name.given(), sql, n?.name.given(), o != null && n != null && (o.name.given() != n.name.given() || o.expression.trim() != n.expression.trim() || isBlocked(o.expression)))
            match.checks.forEach { add(check(it.old, it.new)) }
            if (isMysql) match.columns.filter { m -> m.isKept && m.old!!.id !in rebuilt && m.old!!.id !in replaced }.forEach { m ->
                val left = words.checks(m.new!!).map { it.first }.toMutableList()
                words.checks(m.old!!).forEach { (o, _) ->
                    val same = left.firstOrNull { it.name == o.name && it.expression.trim() == o.expression.trim() }?.also(left::remove)
                    add(check(o, same))
                }
                left.forEach { add(check(null, it)) }
            }
            match.constraints.forEach { m ->
                val sql = (m.new ?: m.old)!!
                val again = m.isKept && (isBlocked(sql) || (REFERENCES.containsMatchIn(words.code(sql)) && words.mentions(sql, names(retyped))))
                val name = CONSTRAINT_NAME.find(sql)?.let { words.unquote(it.groupValues[1]) }
                val key = m.old?.let { old.freeKey(it) }
                val index = KEY_NAME.find(sql)?.let { words.unquote(it.groupValues[1]) }
                val added = m.new?.let(words::withoutComments)?.trim()
                val columns = key?.columns.orEmpty().takeIf { key?.kind != FOREIGN }.orEmpty()
                when {
                    key?.kind == PRIMARY -> add(Step(true, PRIMARY, added, PRIMARY, again, columns, dropAs = PRIMARY))
                    key?.name != null && key.kind.startsWith("UNIQUE") -> add(Step(true, key.name, added, key.name, again, columns, dropAs = "INDEX"))
                    name != null -> add(Step(m.old != null, name, added, name, again, columns))
                    index != null -> add(Step(m.old != null, index, added, index, again, columns, dropAs = "INDEX"))
                    CHECK.containsMatchIn(sql) -> add(Step(m.old != null, null, added, null, again))
                    m.old == null && ADDABLE.containsMatchIn(sql) -> add(Step(false, null, added, null, false))
                    !m.isKept || again -> byHand += hint(Txt.migration.constraintByHand(table = newName, constraint = oneLine(sql)))
                }
            }
        }

        /** Which of the checks without a name is which the server does not say: if one has to go, all go and those that stay come again. */
        val namelessChecksDropped = constraints.any { it.drop && it.name == null }
        val constraintsToAdd = constraints.filter { it.sql != null && (it.create || (namelessChecksDropped && it.exists && it.name == null)) }.map { it.sql!! }

        /** The first columns of the keys and indexes that go: a foreign key may lean on them. */
        val droppedKeys = (listOf(primaryKey) + uniques + indexes + constraints).filter { it.drop }.mapNotNullTo(HashSet()) { it.columns.firstOrNull() }

        /** Whether [columns] lead a key or an index in the database, so that a foreign key needs none of its own. */
        fun isIndexed(columns: List<String>) = old.isIndexed(columns)

        /** A column with `AUTO_INCREMENT` has to be the first of a key all the time. */
        private fun hasKey(column: String) = (listOf(primaryKey) + uniques + constraints).any { it.exists && !it.drop && it.columns.firstOrNull() == column } ||
            KEYS.containsMatchIn(words.keywords(old.columns.first { it.id == column }.rawConstraint))
        val withoutNumbers = old.columns.filter { it.identity == Identity.AUTOINCREMENT && it.id !in replaced && !hasKey(it.id) && it.id in droppedKeys }
        fun needsKey(m: SchemaDiff.Match<Column>) = m.new?.identity == Identity.AUTOINCREMENT && (m.old == null || !hasKey(m.old!!.id))

        /** Defaults that use a column which is renamed or goes. */
        val withoutDefault = old.columns.filter { c -> c.identity == null && c.id !in replaced && uses((c.default as? ColumnDefault.Expression)?.sql, c) }

        /** MariaDB: checks that belong to a column that stays, but use another one that goes. */
        val withoutCheck = if (isMysql) emptyList() else old.columns.filter { c ->
            c.id !in replaced && c.id !in rebuilt && !isGenerated(c) && words.checks(c).any { words.mentions(it.first.expression, names(replaced + rebuilt + if (c.id in gone) goneGenerated else gone)) }
        }

        /** Whether [sql] of [c] is in the way; of a column that goes itself only for what happens before that. */
        private fun uses(sql: String?, c: Column) = if (c.id in gone) words.mentions(sql, names(renamed + replaced + rebuilt + goneGenerated)) else isBlocked(sql)

        // ------------------------------------------------------------ Columns

        private fun required(c: Column) = c.notNull || c.primaryKey || c.identity == Identity.AUTOINCREMENT

        /** The complete definition, which `MODIFY` needs; [keys]: with what it would add once more each time. */
        fun definition(c: Column, numbers: Boolean = true, keys: Boolean = false): String {
            val sql = this@Migration.new.column(c.copy(notNull = required(c), unique = false, identity = c.identity.takeIf { numbers }, rawConstraint = if (keys) words.withoutComments(c.rawConstraint).trim() else withoutKeys(c)))
            // on one line, so that it can be a comment
            return listOfNotNull(c.comment, (c.default as? ColumnDefault.Literal)?.value).filter { '\n' in it }.map(::literal)
                .fold(sql) { s, text -> s.replace(text, text.replace("\r", "\\r").replace("\n", "\\n")) }
        }

        private fun withoutKeys(c: Column): String {
            val raw = if (isMysql) c.copy(rawConstraint = words.withoutChecks(c)) else c
            val code = words.keywords(raw.rawConstraint)
            val sql = (KEYS.findAll(code) + listOfNotNull(COLUMN_REFERENCE.find(code))).fold(raw.rawConstraint) { s, m -> s.replaceRange(m.range, " ".repeat(m.value.length)) }
            return oneLineIfPlain(words.withoutComments(sql))
        }

        private fun keysOf(c: Column) = words.keywords(c.rawConstraint).let { code -> (KEYS.findAll(code) + listOfNotNull(COLUMN_REFERENCE.find(code))).map { oneLine(c.rawConstraint.substring(it.range)) }.toList() }

        /** Statements of the one `ALTER TABLE`; [held] stands between them as comments and splits it. */
        val first = mutableListOf<String>()
        val held = mutableListOf<String>()
        val second = mutableListOf<String>()
        val heldLast = mutableListOf<String>()
        val hints = mutableListOf<String>()

        /** After all tables are known, as the other lists are. */
        fun columns() {
            val byNew = match.columns.filter { it.new != null }.associateBy { it.new!!.id }
            val inOrder = new.columns.map { byNew.getValue(it.id) }
            val comes = inOrder.filter { it.old == null || it.old!!.id in rebuilt }.toSet()
            val position = old.columns.withIndex().associate { it.value.id to it.index }
            val moves = (inOrder - comes).let { stay -> stay.toSet() - longestRun(stay) { position.getValue(it.old!!.id) }.toSet() }
            val second = comes.filterTo(HashSet()) { isGenerated(it.new!!) || needsKey(it) } + moves.filter { needsKey(it) && (!isNarrower(it) || isNumbered(it)) }
            val held = moves.filterTo(HashSet()) { it.old!!.id in replaced }

            /** Behind the column before it, as far as those are in place; at the end nothing has to be said. */
            fun place(m: SchemaDiff.Match<Column>, missing: Set<SchemaDiff.Match<Column>>): String {
                val at = inOrder.indexOf(m)
                if (m in comes && inOrder.drop(at).all { it in comes && (m !in second || it in second) } && (at == 0 || missing.none { inOrder.indexOf(it) < at })) return ""
                return inOrder.take(at).lastOrNull { it !in missing }?.let { " AFTER ${q(it.new!!.name)}" } ?: " FIRST"
            }
            inOrder.forEach { m ->
                val n = m.new!!
                val o = m.old
                val name = q(n.name)
                when {
                    m in comes -> {
                        if (o == null && required(n) && n.default == null && n.identity == null && !isGenerated(n)) hints += hint(Txt.migration.addFilled(column = name))
                        val late = m in second
                        (if (late) this.second else first).add("ADD COLUMN ${definition(n, keys = true)}${place(m, if (late) emptySet() else second + held)}")
                    }
                    o!!.id in replaced -> {
                        this.held += hint(Txt.migration.replaced(column = name))
                        this.held += comment("ALTER TABLE $newName DROP COLUMN $name, ADD COLUMN ${definition(n, keys = true)}${place(m, second)};")
                    }
                    else -> change(m, o, n, if (m !in moves) "" else place(m, if (m in second) emptySet() else second + held))
                }
            }
        }

        private fun isNarrower(m: SchemaDiff.Match<Column>) = (m.has(SchemaProperty.TYPE) && !MysqlTypes(config).widens(m.old!!.type, m.new!!.type)) || losesCharacters(m)

        /** A collation belongs to a character set; only utf8mb4 holds every character. */
        private fun losesCharacters(m: SchemaDiff.Match<Column>): Boolean {
            fun characters(c: Column?) = c?.collation.given()?.substringBefore('_')?.lowercase()
            if (!m.has(SchemaProperty.COLLATION)) return false
            // without one the character set of the table holds
            val set = characters(m.new) ?: return CHARACTERS.containsMatchIn(new.rawOptions)
            return set != "utf8mb4" && set != characters(m.old)
        }

        private fun typeOf(c: Column) = c.type.trim() + c.collation.given()?.let { " COLLATE $it" }.orEmpty()
        private fun isNumbered(m: SchemaDiff.Match<Column>) = m.old!!.identity != null && m.new!!.identity != null

        private fun change(m: SchemaDiff.Match<Column>, o: Column, n: Column, place: String) {
            val name = q(n.name)
            if (keysOf(o) != keysOf(n)) byHand += hint(Txt.migration.columnConstraint(column = "$newName.$name", before = oneLine(o.rawConstraint), after = oneLine(n.rawConstraint)))
            val stripped = o in withoutNumbers
            val typeChanged = m.has(SchemaProperty.TYPE)
            val existing = o.copy(name = n.name, type = if (typeChanged) o.type else n.type)
            // with the names of now: the expressions of old may use names that are gone
            val ready = existing.copy(
                default = if (o in withoutDefault) n.default.takeIf { it is ColumnDefault.Expression } else o.default,
                rawConstraint = if (!isMysql && (o in withoutCheck || words.checks(o).any { isBlocked(it.first.expression) })) n.rawConstraint else o.rawConstraint,
            )
            // MariaDB checks a JSON column by its name, and that check stays with the old one if two columns change names
            val checked = !isMysql && m.has(SchemaProperty.NAME) && config.typeSystem.normalize(n.type) == "json"
            val changed = checked || definition(existing) != definition(n) || o in withoutDefault || o in withoutCheck || (stripped && n.identity != null)
            if (!changed && place.isEmpty()) return
            val late = needsKey(m)
            if (!required(o) && required(n)) {
                hints += hint(if (n.identity == null) Txt.migration.setRequired(column = name) else Txt.migration.setNumbered(column = name))
                n.default?.let { hints += comment("UPDATE $newName SET $name = ${MysqlDdlGenerator.defaultSql(n, it, config)} WHERE $name IS NULL;") }
            }
            if (!isNarrower(m)) {
                (if (late) second else first).add("MODIFY COLUMN ${definition(n)}$place")
                return
            }
            val numbered = isNumbered(m)
            if (place.isNotEmpty() || (stripped && numbered) || o in withoutDefault || o in withoutCheck) (if (late && numbered) second else first).add("MODIFY COLUMN ${definition(ready, numbers = !stripped || numbered)}$place")
            val text = hint((if (losesCharacters(m)) typeOf(o) to typeOf(n) else o.type.trim() to n.type.trim()).let { (a, b) -> Txt.migration.narrower(column = name, before = a, after = b) })
            val whole = comment("ALTER TABLE $newName MODIFY COLUMN ${definition(n)};")
            if (!late) held += listOf(text, whole)
            else if (numbered) heldLast += listOf(text, whole)
            else {
                held += listOf(text, comment("ALTER TABLE $newName MODIFY COLUMN ${definition(n, numbers = false)};"))
                heldLast += whole
            }
        }
    }

    private fun Table.isIndexed(columns: List<String>) = (
        listOf(primaryKey.map { it.id }) + this.columns.filter { it.unique }.map { listOf(it.id) } + uniqueConstraints.map { it.columnIds } +
            freeKeys().map { it.columns } + indexes.filter { it.method?.trim()?.lowercase() !in setOf("fulltext", "spatial") }.map { i -> i.columns.map { it.columnId.orEmpty() } }
        ).any { it.take(columns.size) == columns }

    /** A key that stands in the model as free text; [name] is that of its index. */
    private class FreeKey(val kind: String, val name: String?, val columns: List<String>)

    private fun Table.freeKey(sql: String): FreeKey? = FREE_KEY.find(words.withoutComments(sql))?.let { m ->
        val names = words.words(m.groupValues[4]).map { it.first }.toList()
        FreeKey(oneLine(m.groupValues[2]).uppercase(), (m.groupValues[3].ifEmpty { null } ?: m.groupValues[1].ifEmpty { null })?.let(words::unquote), names.mapNotNull { n -> columns.firstOrNull { it.name.equals(n, ignoreCase = true) }?.id })
    }

    private fun Table.freeKeys(): List<FreeKey> = rawConstraints.mapNotNull { freeKey(it) } +
        columns.filter { KEYS.containsMatchIn(words.keywords(it.rawConstraint)) }.map { FreeKey("UNIQUE", null, listOf(it.id)) }

    private inner class ForeignKeyStep(match: SchemaDiff.Match<Relationship>) {
        val old = match.old
        val new = match.new
        val sql = new?.let(this@Migration.new::foreignKey)
        private val oldSql = old?.let(moved::foreignKey)
        val exists = oldSql != null
        private val child = keptById[old?.childTableId]
        private val again = exists && sql != null && (sql != oldSql || isTouched(child) { it.childColumnId } || isTouched(keptById[old!!.parentTableId]) { it.parentColumnId })
        val drop = exists && (sql == null || again)
        val create = sql != null && (!exists || again)
        val columns = old?.columns.orEmpty().map { it.childColumnId }

        private fun isTouched(t: KeptTable?, column: (org.ermaster2.model.ColumnPair) -> String) =
            t != null && old!!.columns.map(column).let { ids -> ids.any(t::isTouched) || ids.firstOrNull() in t.droppedKeys }

        /** The index the server made for the key stays behind when it goes, unless the new one takes it over. */
        val leavesIndex: Boolean get() {
            if (!drop || child == null || child.isIndexed(columns)) return false
            val same = create && old!!.name.given() == new!!.name.given() && child.newIds(columns) == new.columns.map { it.childColumnId } && columns.none { it in child.rebuilt || it in child.replaced }
            return !same && foreignKeysOf[old!!.childTableId].orEmpty().none { it.exists && !it.drop && it.columns.first() == columns.first() }
        }
    }

    private fun KeptTable.newIds(columns: List<String>) = columns.map { id -> match.columns.firstOrNull { it.old?.id == id }?.new?.id }

    private class ViewStep(val match: SchemaDiff.Match<Table>, val exists: Boolean, val wanted: Boolean, var changed: Boolean) {
        val drop get() = exists && (changed || !wanted)
        val create get() = wanted && (changed || !exists)
    }

    /** A view finds its tables and columns by name when it is used; only `*` and `NATURAL JOIN` are resolved when it is created. */
    private fun viewSteps(): List<ViewStep> {
        val steps = diff.views.map { m ->
            ViewStep(m, m.old?.view?.sql?.isNotBlank() == true, m.new?.view?.sql?.isNotBlank() == true, m.has(SchemaProperty.NAME) || m.has(SchemaProperty.QUERY))
        }
        val names = (added + removed + kept.filter { it.hasOtherColumns || it.match.has(SchemaProperty.NAME) }.flatMap { listOf(it.old, it.new) }).mapTo(HashSet()) { it.name.lowercase() }
        val star = setOf("natural")
        do {
            val size = names.size
            steps.filter { s -> s.match.old != null && (s.changed || !s.wanted || s.match.old!!.view!!.sql.let { sql -> words.mentions(sql, names) && ('*' in words.code(sql) || words.mentions(sql, star)) }) }.forEach {
                it.changed = true
                names += it.match.old!!.name.lowercase()
            }
        } while (names.size > size)
        return steps
    }

    // ------------------------------------------------------------ The script

    private var looksUp = false
    private val oldTables = before.tables.associateBy { it.id }
    private val namedKeys = before.relationships.groupBy({ it.childTableId }, { it.name.given() })

    fun write(): String {
        kept.forEach { it.columns() }
        val dropped = buildList { dropDependents() }
        section(Txt.migration.dropDependents, Txt.migration.nameless(database = config.name).takeIf { looksUp }) { addAll(dropped) }
        section(Txt.migration.removed) { removed() }
        section(Txt.migration.renamesOnly) { renames() }
        ownSql(SqlPosition.BEFORE_TABLES)
        section(Txt.common.tablesSection) { new.tables.filter { it in added }.forEach { add(new.statements { createTable(it) }) } }
        section(Txt.migration.columnsAndKeys, Txt.migration.dataMayViolate.takeIf { kept.any { t -> t.primaryKey.create || t.uniques.any { it.create } || t.constraintsToAdd.isNotEmpty() } }) { kept.forEach { table(it) } }
        section(Txt.common.indexes, Txt.migration.dataMayViolate.takeIf { kept.any { it.addsUnique } }) {
            kept.forEach { t -> t.indexes.filter { it.create }.forEach { add(it.sql!!) } }
            new.tables.filter { it in added }.forEach { t -> t.indexes.forEach { i -> if (options.indexes) new.createIndex(t, i)?.let(::add) } }
        }
        section(Txt.common.foreignKeys, Txt.migration.dataMayViolate) { foreignKeys.filter { it.create }.forEach { add(it.sql!!) } }
        ownSql(SqlPosition.BEFORE_VIEWS)
        section(Txt.common.viewsSection) {
            val create = views.filter { it.create }.mapTo(HashSet()) { it.match.new!!.id }
            new.views.filter { it.id in create }.forEach { v -> add(new.statements { createView(v) }) }
        }
        ownSql(SqlPosition.AT_END)
        section(Txt.migration.byHand) {
            kept.forEach { t -> if (t.match.has(SchemaProperty.OPTIONS)) add(hint(Txt.migration.tableOptions(table = t.newName, before = oneLine(t.old.rawOptions), after = oneLine(t.new.rawOptions)))) }
            addAll(byHand)
            if (options.ownSql && oldOptions.ownSql) diff.sqlBlocks.filter { it.new == null }.forEach { add(hint(Txt.migration.ownSqlRemoved(name = oneLine(it.old!!.name)))) }
        }
        if (script.isEmpty) return "/* " + Txt.migration.nothing + " */\n"
        val versioned = !isMysql && kept.any { t -> t.match.change != null && listOf(t.old, t.new).any { VERSIONED.containsMatchIn(it.rawOptions) } }
        return "/* " + Txt.migration.header + "\n   " + Txt.migration.noRollback(database = config.name) + " */\n" + (if (comparison.byNameOnly) hint(Txt.migration.byNameOnly) + "\n" else "") + "\n" +
            "SET @old_sql_mode = @@SESSION.sql_mode;\nSET SESSION sql_mode = CONCAT(@@SESSION.sql_mode, ',STRICT_ALL_TABLES,NO_AUTO_VALUE_ON_ZERO');\n" +
            (if (looksUp) "SET SESSION group_concat_max_len = 1000000;\n" else "") +
            // MariaDB refuses to change a table that keeps its history otherwise
            (if (versioned) "SET SESSION system_versioning_alter_history = KEEP;\n" else "") + "\n" + script + "SET SESSION sql_mode = @old_sql_mode;\n"
    }

    private fun alter(table: String, items: List<String>) = when (items.size) {
        0 -> ""
        1 -> "ALTER TABLE $table ${items.single()};"
        else -> "ALTER TABLE $table\n" + items.joinToString(",\n") { "\t$it" } + ";"
    }

    private fun MutableList<String>.dropDependents() {
        val inTheWay = kept.filter { it.droppedKeys.isNotEmpty() || it.retyped.isNotEmpty() }.mapTo(HashSet()) { it.old.name.lowercase() }
        before.tables.filter { !it.isView }.forEach { t ->
            (t.columns.map { it.rawConstraint } + t.rawConstraints).forEach { raw ->
                val parent = REFERENCES.find(words.code(raw))?.let { words.unquote(it.groupValues[1]) }
                if (parent?.lowercase() in inTheWay) add(hint(Txt.migration.rawForeignKey(table = q(t.name), constraint = oneLine(raw))))
            }
        }
        views.filter { it.drop }.mapTo(HashSet()) { it.match.old!!.id }.let { ids -> before.tables.asReversed().filter { it.id in ids } }.forEach { add("DROP VIEW ${q(it.name)};") }
        val keys = foreignKeys.filter { it.drop }
        keys.forEach { add(dropForeignKey(it.old!!)) }
        keys.filter { it.leavesIndex }.forEach { add(dropIndexOf(it.old!!)) }
        kept.forEach { t ->
            val uniques = t.uniques.filter { it.drop }
            // a key without its AUTO_INCREMENT column first, and generated columns last, when nothing uses them any more
            add(alter(t.oldName, buildList {
                t.withoutNumbers.forEach { add("MODIFY COLUMN ${t.definition(it, numbers = false)}") }
                t.withoutCheck.forEach { add("MODIFY COLUMN ${t.definition(it.copy(rawConstraint = words.withoutChecks(it), default = it.default.takeIf { _ -> it !in t.withoutDefault }))}") }
                (t.withoutDefault - t.withoutCheck.toSet()).forEach { add("ALTER COLUMN ${q(it.name)} DROP DEFAULT") }
                t.constraints.filter { it.drop && it.name != null }.forEach { add(if (it.dropAs == PRIMARY) "DROP $PRIMARY" else "DROP ${it.dropAs} ${q(it.name!!)}") }
                t.indexes.filter { it.drop }.forEach { add("DROP INDEX ${q(it.name!!)}") }
                uniques.filter { it.name != null }.forEach { add("DROP INDEX ${q(it.name!!)}") }
                if (t.primaryKey.drop) add("DROP PRIMARY KEY")
            }))
            uniques.filter { it.name == null }.forEach { add(dropUnique(t.old, it.columns)) }
            if (t.namelessChecksDropped) add(dropNamelessChecks(t))
            // nothing is lost with a computed value; all at once, as one may use another
            add(alter(t.oldName, t.old.columns.filter { it.id in t.rebuilt || (it.id in t.gone && isGenerated(it)) }.map { "DROP COLUMN ${q(it.name)}" }))
        }
    }

    private fun MutableList<String>.removed() {
        val names = after.tables.mapTo(HashSet()) { it.name }
        // MySQL: a check has a name of its own in the whole database
        val checks = if (config.identifiers.checkNamesPerDatabase) after.tables.flatMap(::checkNames).mapTo(HashSet()) { it.lowercase() } else emptySet()
        before.tables.asReversed().filter { it in removed }.forEach { t ->
            if (t.name in names) add(hint(Txt.migration.nameNeeded(name = q(t.name))))
            checkNames(t).filter { it.lowercase() in checks }.forEach { add(hint(Txt.migration.nameNeeded(name = q(it)))) }
            add(comment("DROP TABLE ${q(t.name)};"))
        }
        kept.forEach { t ->
            // a column before those its default or check uses
            val left = t.old.columns.filterTo(mutableListOf()) { it.id in t.gone && !isGenerated(it) }
            while (left.isNotEmpty()) {
                val c = left.firstOrNull { c -> left.none { it !== c && words.mentions(it.rawConstraint + " " + (it.default as? ColumnDefault.Expression)?.sql.orEmpty(), setOf(c.name.lowercase())) } } ?: left.first()
                left -= c
                if (t.new.columns.any { it.name.equals(c.name, ignoreCase = true) }) add(hint(Txt.migration.nameNeeded(name = "${t.oldName}.${q(c.name)}")))
                add(comment("ALTER TABLE ${t.oldName} DROP COLUMN ${q(c.name)};"))
                if ((c.default == null || c in t.withoutDefault) && (c.notNull || c.primaryKey) && (c.identity == null || c in t.withoutNumbers)) add(hint(Txt.migration.stillRequired(column = q(c.name))))
            }
        }
    }

    private fun checkNames(t: Table) = t.checkConstraints.mapNotNull { it.name.given() } + t.columns.flatMap { c -> words.checks(c).mapNotNull { it.first.name } } +
        t.rawConstraints.mapNotNull { CONSTRAINT_NAME.find(it) }.map { words.unquote(it.groupValues[1]) }

    /** Capital letters make no difference, not even to a new name of the same index. */
    private class IndexName(val name: String) {
        override fun equals(other: Any?) = other is IndexName && other.name.equals(name, ignoreCase = true)
        override fun hashCode() = name.lowercase().hashCode()
    }

    private fun MutableList<String>.renames() {
        val tmp = { _: String, n: Int -> "migration_tmp_$n" }
        inOrder(kept.map { Rename("", it.old.name, it.new.name, Unit) }, tmp) { add("ALTER TABLE ${q(it.from)} RENAME TO ${q(it.to)};") }
        kept.forEach { t ->
            // names that change places are no problem within one statement
            add(alter(t.newName, t.match.columns.filter { it.has(SchemaProperty.NAME) && it.old!!.id !in t.rebuilt }.map { "RENAME COLUMN ${q(it.old!!.name)} TO ${q(it.new!!.name)}" }))
            fun rename(from: String, to: String) = add("ALTER TABLE ${t.newName} RENAME INDEX ${q(from)} TO ${q(to)};")
            val (letters, others) = (t.uniques + t.indexes).filter { it.rename }.partition { it.name.equals(it.newName, ignoreCase = true) }
            letters.forEach { rename(it.name!!, it.newName!!) }
            inOrder(others.map { Rename("", IndexName(it.name!!), IndexName(it.newName!!), Unit) }, { _, n -> IndexName("migration_tmp_$n") }) { rename(it.from.name, it.to.name) }
        }
    }

    private fun MutableList<String>.table(t: KeptTable) {
        addAll(t.hints)
        val keys = buildList {
            addAll(t.second)
            if (t.primaryKey.create) add("ADD ${t.primaryKey.sql}")
            t.uniques.filter { it.create }.forEach { add("ADD ${it.sql}") }
            t.constraintsToAdd.forEach { add("ADD $it") }
            if (t.match.has(SchemaProperty.COMMENT)) add("COMMENT = ${literal(t.new.comment)}")
        }
        if (t.held.isEmpty()) add(alter(t.newName, t.first + keys))
        else {
            add(alter(t.newName, t.first))
            addAll(t.held)
            add(alter(t.newName, keys))
        }
        addAll(t.heldLast)
    }

    // ------------------------------------------------------------ Names the server gave

    /** Runs what [find] puts together; nothing if it finds none and need not ([optional]). */
    private fun lookUp(find: String, statement: String, optional: Boolean = false): String {
        looksUp = true
        val sql = "CONCAT($statement)"
        return "SET @name = ($find);\nSET @sql = ${if (optional) "IFNULL($sql, 'DO 0')" else sql};\nPREPARE migration FROM @sql;\nEXECUTE migration;\nDEALLOCATE PREPARE migration;"
    }

    /** Names the user's own SQL gives to constraints and indexes: they are not the server's. */
    private val ownNames by lazy { if (!oldOptions.ownSql) emptyList() else before.sqlBlocks.flatMap { b -> OWN_NAME.findAll(words.code(b.sql)).map { words.unquote(it.groupValues[1]) } } }

    private fun named(t: Table, statement: String) = "${literal("ALTER TABLE ${q(t.name)} $statement `")}, REPLACE(@name, '`', '``'), '`'"
    private fun columnList(t: Table, columns: List<String>) = literal(columns.mapNotNull { t.column(it)?.name }.joinToString(","))
    private fun noneOf(column: String, names: List<String>) = if (names.isEmpty()) "" else " AND $column NOT IN (${names.distinct().joinToString(", ", transform = ::literal)})"

    private fun dropForeignKey(r: Relationship): String {
        val child = oldTables.getValue(r.childTableId)
        r.name.given()?.let { return "ALTER TABLE ${q(child.name)} DROP FOREIGN KEY ${q(it)};" }
        val parent = oldTables.getValue(r.parentTableId)
        val others = namedKeys[child.id].orEmpty().filterNotNull()
        return lookUp(
            "SELECT CONSTRAINT_NAME FROM information_schema.KEY_COLUMN_USAGE WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ${literal(child.name)} AND REFERENCED_TABLE_NAME = ${literal(parent.name)}${noneOf("CONSTRAINT_NAME", others)}" +
                " GROUP BY CONSTRAINT_NAME HAVING GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION) = ${columnList(child, r.columns.map { it.childColumnId })}" +
                " AND GROUP_CONCAT(REFERENCED_COLUMN_NAME ORDER BY ORDINAL_POSITION) = ${columnList(parent, r.columns.map { it.parentColumnId })} LIMIT 1",
            named(child, "DROP FOREIGN KEY"),
        )
    }

    private fun indexOver(t: Table, columns: List<String>, unique: Boolean, condition: String) =
        "SELECT INDEX_NAME FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ${literal(t.name)} AND NON_UNIQUE = ${if (unique) 0 else 1}$condition" +
            " GROUP BY INDEX_NAME HAVING GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) = ${columnList(t, columns)} LIMIT 1"

    private fun keyNames(t: Table) = t.indexes.map { it.name } + t.columns.mapNotNull { it.uniqueName.given() } + t.uniqueConstraints.mapNotNull { it.name.given() } + t.freeKeys().mapNotNull { it.name } + ownNames

    /** The index the server made for a foreign key that is gone; it has the name of the key, if that had one. */
    private fun dropIndexOf(r: Relationship): String {
        val child = oldTables.getValue(r.childTableId)
        val condition = r.name.given()?.let { " AND INDEX_NAME = ${literal(it)}" } ?: noneOf("INDEX_NAME", keyNames(child))
        return lookUp(indexOver(child, r.columns.map { it.childColumnId }, false, condition), named(child, "DROP INDEX"), optional = true)
    }

    private fun dropUnique(t: Table, columns: List<String>) = lookUp(indexOver(t, columns, true, noneOf("INDEX_NAME", keyNames(t) + "PRIMARY")), named(t, "DROP INDEX"))

    private fun dropNamelessChecks(t: KeptTable): String {
        val names = checkNames(t.old) + ownNames
        val from = if (isMysql) "information_schema.TABLE_CONSTRAINTS WHERE CONSTRAINT_TYPE = 'CHECK' AND CONSTRAINT_NAME REGEXP '_chk_[0-9]+$'" else "information_schema.CHECK_CONSTRAINTS WHERE LEVEL = 'Table' AND CONSTRAINT_NAME REGEXP '^CONSTRAINT_[0-9]+$'"
        return lookUp(
            "SELECT GROUP_CONCAT('DROP CONSTRAINT `', REPLACE(CONSTRAINT_NAME, '`', '``'), '`' SEPARATOR ', ') FROM $from AND CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = ${literal(t.old.name)}${noneOf("CONSTRAINT_NAME", names)}",
            "${literal("ALTER TABLE ${t.oldName} ")}, @name",
        )
    }

    // ------------------------------------------------------------ Own SQL

    /** New blocks as in the export; what became of a changed one only its author knows. */
    private fun ownSql(position: SqlPosition) {
        if (!options.ownSql) return
        // here, as what follows may need the change
        if (oldOptions.ownSql) section(Txt.migration.byHand) {
            diff.sqlBlocks.filter { it.isKept && it.change != null && it.new!!.position == position }.forEach { add(hint(Txt.migration.ownSqlChanged(name = oneLine(it.new!!.name)))) }
        }
        val blocks = diff.sqlBlocks.filter { it.old == null || !oldOptions.ownSql }.map { it.new }
        script.append(OwnSql.section(after.copy(sqlBlocks = after.sqlBlocks.filter { it in blocks }), position))
    }

    private fun isGenerated(c: Column) = MysqlDdlGenerator.isGenerated(c.rawConstraint, after.database)

    private companion object {
        const val PRIMARY = "PRIMARY KEY"
        const val FOREIGN = "FOREIGN KEY"
        const val NAME = "(`(?:[^`]|``)+`|[^\\s`(]+)"
        val CHARACTERS = Regex("""\b(CHARSET|CHARACTER\s+SET|COLLATE)\b""", RegexOption.IGNORE_CASE)
        val VERSIONED = Regex("""\bSYSTEM\s+VERSIONING\b""", RegexOption.IGNORE_CASE)
        val STORED = Regex("""\b(STORED|PERSISTENT)\b""", RegexOption.IGNORE_CASE)
        val REFERENCES = Regex("\\bREFERENCES\\s+(?:$NAME\\s*\\.\\s*)?$NAME".replaceFirst("(`", "(?:`"), RegexOption.IGNORE_CASE)

        /** What `MODIFY` would add once more or cannot take. */
        val KEYS = Regex("""\bUNIQUE(\s+KEY)?\b|\b(PRIMARY\s+)?KEY\b""", RegexOption.IGNORE_CASE)
        val COLUMN_REFERENCE = Regex("(\\bCONSTRAINT\\s+$NAME\\s+)?\\bREFERENCES\\b[\\s\\S]*", RegexOption.IGNORE_CASE)
        val CHECK = Regex("""^\s*CHECK\b""", RegexOption.IGNORE_CASE)
        val CONSTRAINT_NAME = Regex("^\\s*CONSTRAINT\\s+$NAME(?<!CHECK)(?<!check)", RegexOption.IGNORE_CASE)
        val KEY_NAME = Regex("^\\s*(?:(?:UNIQUE|FULLTEXT|SPATIAL)\\s+)?(?:KEY|INDEX)\\s+$NAME\\s*(?:\\(|USING\\b)", RegexOption.IGNORE_CASE)

        /** Table constraints `ALTER TABLE … ADD` takes. */
        val FREE_KEY = Regex("^\\s*(?:CONSTRAINT\\s+$NAME\\s+)?(PRIMARY\\s+KEY|FOREIGN\\s+KEY|UNIQUE(?:\\s+(?:KEY|INDEX))?|KEY|INDEX)(?:\\s+$NAME)?\\s*(?:USING\\s+\\w+\\s*)?\\((?!\\s*\\()([^)]*)\\)", RegexOption.IGNORE_CASE)
        val OWN_NAME = Regex("\\b(?:CONSTRAINT|INDEX|KEY)\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?$NAME", RegexOption.IGNORE_CASE)
        val ADDABLE = Regex("""^\s*(UNIQUE|PRIMARY|FOREIGN|KEY|INDEX|FULLTEXT|SPATIAL)\b""", RegexOption.IGNORE_CASE)

        fun oneLineIfPlain(sql: String) = if ('\'' in sql || '"' in sql) sql.trim() else oneLine(sql)

        /** The longest part of [items] that is in ascending order of [position] already: it stays where it is. */
        fun <T> longestRun(items: List<T>, position: (T) -> Int): List<T> {
            val ends = mutableListOf<Int>()
            val previous = IntArray(items.size) { -1 }
            items.forEachIndexed { i, item ->
                val at = ends.binarySearch { position(items[it]).compareTo(position(item)) }.let { if (it < 0) -it - 1 else it }
                if (at > 0) previous[i] = ends[at - 1]
                if (at == ends.size) ends += i else ends[at] = i
            }
            return generateSequence(ends.lastOrNull()) { i -> previous[i].takeIf { it >= 0 } }.map { items[it] }.toList()
        }
    }
}

/** Which types hold every value of another one. */
internal class MysqlTypes(private val config: DialectConfig) {
    private class Type(val base: String, val args: String, val rest: String) {
        val length = args.substringBefore(',').trim().toIntOrNull()
        val scale = args.substringAfter(',', "").trim().toIntOrNull() ?: 0
        val unsigned = "unsigned" in rest || "zerofill" in rest
        val other = rest.replace(SIGN, "").trim()
        val values = VALUE.findAll(args).map { it.value }.toList()
    }

    private fun type(type: String): Type? {
        val m = TYPE.find(type.trim()) ?: return null
        val base = config.typeSystem.normalize(m.groupValues[1])
        return if (base == "boolean") Type("tinyint", "1", "") else Type(base, m.groupValues[2], m.groupValues[3].trim().lowercase())
    }

    /** Whether every value of type [from] fits into [to] unchanged; `false` when in doubt. */
    fun widens(from: String, to: String): Boolean {
        val a = type(from) ?: return false
        val b = type(to) ?: return false
        if (a.other != b.other) return false
        val digits = DIGITS[a.base]?.let { if (a.unsigned && a.base == "bigint") 20 else if (a.unsigned && a.base == "mediumint") 8 else it }
        val isText = a.base in TEXT || a.base == "varchar" || a.base == "char"
        // four bytes for a character of utf8mb4
        val bytes = when (a.base) {
            "varchar" -> (a.length ?: return false) * 4L
            "char" -> (a.length ?: 1) * 4L
            "varbinary", "binary" -> (a.length ?: 1).toLong()
            else -> TEXT[a.base] ?: BLOB[a.base] ?: digits?.plus(1L)
        }
        return when (b.base) {
            in SIZE -> (a.base in SIZE && (if (a.unsigned == b.unsigned) SIZE.getValue(a.base) <= SIZE.getValue(b.base) else a.unsigned && SIZE.getValue(a.base) < SIZE.getValue(b.base))) ||
                (a.base == "year" && SIZE.getValue(b.base) >= 2)
            "decimal" -> {
                val whole = (b.length ?: 10) - b.scale
                if (b.unsigned && !a.unsigned) false else if (a.base == "decimal") a.scale <= b.scale && (a.length ?: 10) - a.scale <= whole else digits != null && digits <= whole
            }
            "double" -> (!b.unsigned || a.unsigned) && b.args.isEmpty() && a.base in SIZE && a.base != "bigint"
            "float" -> (!b.unsigned || a.unsigned) && b.args.isEmpty() && a.base in setOf("tinyint", "smallint", "mediumint")
            "varchar" -> b.length != null && (((a.base == "varchar" || a.base == "char") && (a.length ?: 1) <= b.length) || (digits != null && !("zerofill" in a.rest) && digits + 1 <= b.length))
            "char" -> a.base == "char" && (a.length ?: 1) <= (b.length ?: 1)
            in TEXT -> ((isText || digits != null) && bytes != null && b.args.isEmpty() && bytes <= TEXT.getValue(b.base)) || (a.base == "json" && b.base == "longtext")
            "varbinary" -> a.base in setOf("varbinary", "binary") && (a.length ?: 1) <= (b.length ?: 0)
            in BLOB -> (a.base in BLOB || a.base == "varbinary" || a.base == "binary") && b.args.isEmpty() && bytes != null && bytes <= BLOB.getValue(b.base)
            "datetime" -> a.base == "date" || (a.base == "datetime" && (a.length ?: 0) <= (b.length ?: 0))
            "timestamp", "time" -> a.base == b.base && (a.length ?: 0) <= (b.length ?: 0)
            "bit" -> a.base == "bit" && (a.length ?: 1) <= (b.length ?: 1)
            "enum", "set" -> a.base == b.base && b.values.containsAll(a.values)
            "geometry" -> a.base in GEOMETRY
            else -> false
        }
    }

    private companion object {
        val TYPE = Regex("""^([A-Za-z][A-Za-z0-9_ ]*?)\s*(?:\((.*)\))?((?:(?:\s+|(?<=\)))(?:unsigned|signed|zerofill|character set|charset|collate|binary)\b.*)?)\s*$""", setOf(RegexOption.IGNORE_CASE))
        val SIGN = Regex("""\b(un)?signed\b|\bzerofill\b""")
        val VALUE = Regex("""'(?:[^']|'')*'""")
        val SIZE = mapOf("tinyint" to 1, "smallint" to 2, "mediumint" to 3, "int" to 4, "bigint" to 8)
        val DIGITS = mapOf("tinyint" to 3, "smallint" to 5, "mediumint" to 7, "int" to 10, "bigint" to 19)
        val TEXT = mapOf("tinytext" to 255L, "text" to 65_535L, "mediumtext" to 16_777_215L, "longtext" to 4_294_967_295L)
        val BLOB = mapOf("tinyblob" to 255L, "blob" to 65_535L, "mediumblob" to 16_777_215L, "longblob" to 4_294_967_295L)
        val GEOMETRY = setOf("point", "linestring", "polygon", "multipoint", "multilinestring", "multipolygon", "geometrycollection")
    }
}
