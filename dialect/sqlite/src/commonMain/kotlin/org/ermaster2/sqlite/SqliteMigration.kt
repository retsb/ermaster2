package org.ermaster2.sqlite

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.OwnSql
import org.ermaster2.edit.MigrationGenerator
import org.ermaster2.edit.MigrationScript
import org.ermaster2.edit.MigrationScript.Companion.Rename
import org.ermaster2.edit.MigrationScript.Companion.comment
import org.ermaster2.edit.MigrationScript.Companion.inOrder
import org.ermaster2.edit.MigrationScript.Companion.oneLine
import org.ermaster2.edit.MigrationVersions
import org.ermaster2.edit.SchemaDiff
import org.ermaster2.edit.SqlWords
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Relationship
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.Txt

/**
 * The migration from one version of a model to another for SQLite (#204).
 *
 * `ALTER TABLE` renames, adds simple columns and drops those nothing uses. For everything else the table is created anew, as
 * SQLite's documentation describes it, but the old table gives way before the copy: only inside the transaction is there a
 * `migration_old_…` to drop, so that a tool that goes on after an error cannot drop the rows. The savepoint begins one even where
 * `BEGIN` fails because the database is locked. Before the first `DROP TABLE` the
 * script checks that every row has arrived, that the old table had no columns the model does not know and that foreign keys are off
 * (they would delete the rows of other tables); otherwise it rolls everything back.
 *
 * Nothing is lost: a removed column stays, without its constraints, and one whose values change is kept a second time under another
 * name. The `DROP` for both stands in the script as a comment.
 */
object SqliteMigration : MigrationGenerator {
    override fun generate(before: Diagram, after: Diagram): String = Migration(before, after).write()
}

/** Which columns keep their values as they are. */
object SqliteTypes {
    private val types = DialectConfig.of(Database.SQLITE).typeSystem

    /** `ANY` converts nothing in a `STRICT` table and is a number elsewhere. */
    private fun affinity(type: String, strict: Boolean) = if (strict && type.trim().equals("ANY", ignoreCase = true)) "BLOB" else types.affinity(type)

    /** Whether a value goes unchanged from a column of type [from] to one of type [to]: `'007'` becomes 7 in one for numbers,
     * and a number in an `INTEGER` column need not be whole: older versions lose digits when it becomes text. A `STRICT` table may refuse a value. */
    fun keepsValues(from: String, fromStrict: Boolean, to: String, toStrict: Boolean): Boolean {
        val (a, b) = affinity(from, fromStrict) to affinity(to, toStrict)
        val numbers = setOf("INTEGER", "NUMERIC")
        return a == b || b == "BLOB" || (a in numbers && b in numbers) || (a == "INTEGER" && b == "TEXT" && fromStrict)
    }
}

private class Migration(givenBefore: Diagram, givenAfter: Diagram) {
    private val naming = DialectConfig.of(Database.SQLITE).naming
    private val words = SqlWords(Database.SQLITE)
    private val versions = MigrationVersions(givenBefore, givenAfter)
    private val options = givenAfter.exportOptions
    private val oldOptions = givenBefore.exportOptions
    private val before = versions.before
    private val after = versions.after
    private val diff = SchemaDiff.of(before, after).matches
    private val script = MigrationScript()

    private fun q(name: String) = naming.quote(name)
    private fun hint(text: String) = comment(text)
    private fun isGenerated(c: Column) = GENERATED.containsMatchIn(words.keywords(words.withoutChecks(c)))
    private fun statements(d: Diagram) = SqliteDdlGenerator.Writer(d, DdlOptions())

    /** Without a column whose values stay a table is another one. */
    private val kept = diff.tables.filter { m -> m.isKept && (m.change == null || m.columns.any { it.isKept && !isGenerated(it.new!!) }) }
    private val keptOld = kept.mapTo(HashSet()) { it.old!!.id }
    private val keptNew = kept.mapTo(HashSet()) { it.new!!.id }
    private val removed = before.tables.filter { !it.isView && it.id !in keptOld }
    private val added = after.tables.filter { !it.isView && it.id !in keptNew }

    /** Removed tables whose name is needed give way: the `DROP` is only a comment. */
    private val parkedTables: Map<String, String> = after.tables.mapTo(HashSet()) { it.name.lowercase() }.let { needed ->
        removed.filter { it.name.lowercase() in needed }.associate { it.id to "migration_old_${it.name}_${(it.toString() + after.tables).hashCode().toUInt().toString(16)}" }
    }

    /** The names of the removed columns of every table, and of the copies of those whose values change. */
    private class Spare(val removed: Map<String, String>, val copies: Map<String, String>)

    private val spare = kept.associate { m ->
        val taken = (m.new!!.columns + m.old!!.columns).mapTo(HashSet()) { it.name.lowercase() }
        val needed = m.new!!.columns.mapTo(HashSet()) { it.name.lowercase() }
        fun free(name: String) = generateSequence(1) { it + 1 }.map { if (it == 1) "migration_old_$name" else "migration_old_${name}_$it" }.first { taken.add(it.lowercase()) }
        val gone = m.columns.filter { it.new == null && !isGenerated(it.old!!) }.associate { c -> c.old!!.id to if (c.old!!.name.lowercase() in needed) free(c.old!!.name) else c.old!!.name }
        val changed = m.columns.filter { c ->
            c.isKept && !isGenerated(c.old!!) && (isGenerated(c.new!!) || !SqliteTypes.keepsValues(c.old!!.type, m.old!!.strict, c.new!!.type, m.new!!.strict))
        }
        m.new!!.id to Spare(gone, changed.associate { c -> c.new!!.id to free(c.new!!.name) })
    }

    private val tableNames = kept.filter { it.old!!.name != it.new!!.name }.associate { it.old!!.name.lowercase() to q(it.new!!.name) } +
        removed.mapNotNull { t -> parkedTables[t.id]?.let { t.name.lowercase() to q(it) } }

    private val byOld = kept.associateBy { it.old!!.id }

    /** The old model with the names of the new one. */
    private val renamed = before.copy(
        tables = before.tables.map { t ->
            val m = byOld[t.id] ?: return@map t.copy(name = parkedTables[t.id] ?: t.name)
            val names = m.columns.filter { it.isKept }.associate { it.old!!.id to it.new!!.name } + spare.getValue(m.new!!.id).removed
            // as SQLite does it with the text it keeps
            val renames = t.columns.mapNotNull { c -> names[c.id]?.takeIf { it != c.name }?.let { c.name.lowercase() to q(it) } }.toMap()
            fun adapted(sql: String) = REFERENCES.find(words.keywords(sql).takeIf { "REFERENCES" in it.uppercase() }.orEmpty())?.let { r ->
                val target = words.code(sql).substring(r.range.last + 1).let { PARENT.find(it)!!.value }
                val at = r.range.last + 1
                words.rename(sql.substring(0, at), renames) + (tableNames[words.unquote(target).lowercase()] ?: target) + sql.substring(at + target.length)
            } ?: words.rename(sql, renames)
            t.copy(
                name = m.new!!.name,
                columns = t.columns.map { it.copy(name = names[it.id] ?: it.name, rawConstraint = adapted(it.rawConstraint)) },
                checkConstraints = t.checkConstraints.map { it.copy(expression = adapted(it.expression)) },
                rawConstraints = t.rawConstraints.map(::adapted),
                indexes = t.indexes.map { i -> i.copy(where = i.where?.let(::adapted), columns = i.columns.map { it.copy(expression = it.expression?.let(::adapted)) }) },
            )
        },
    )
    private val afterById = after.tables.associateBy { it.id }
    private val renamedById = renamed.tables.associateBy { it.id }
    private val old = statements(renamed)
    private val new = statements(after)

    /** A temporary one, always with `temp.`: a table of the user's with that name must neither stop the guard nor be dropped. */
    private val checkTable = "temp.migration_check"
    private val checkColumns = "migration_check (ok integer CONSTRAINT ${q(Txt.migration.sqliteGuard)} CHECK (ok), keys integer CONSTRAINT ${q(Txt.migration.sqliteKeyGuard)} CHECK (keys))"

    private inner class KeptTable(val match: SchemaDiff.TableMatch, number: Int) {
        val new = match.new!!
        val old = renamedById.getValue(match.old!!.id)
        val name = q(new.name)

        /** Another one for each migration: a table that happens to have this name must not be dropped. */
        val waiting = "migration_old_${number}_${(match.old.toString() + match.new).hashCode().toUInt().toString(16)}"
        val spare = this@Migration.spare.getValue(new.id)
        private val gone = match.columns.filter { it.new == null }.map { it.old!! }
        val comes = match.columns.filter { it.old == null }.mapTo(HashSet()) { it.new!!.id }

        /** Removed columns that stay for now, with their new names. */
        val left = old.columns.filter { it.id in spare.removed }
        val renames = old.columns.zip(match.old!!.columns).filter { (n, o) -> n.name != o.name }.map { (n, o) -> o.name to n.name }

        private fun items(s: SqliteDdlGenerator.Writer, t: Table, without: Set<String>) = t.columns.filter { it.id !in without }.map { s.column(t, it) }

        /** Whether `ALTER TABLE` cannot do it. */
        val isRebuilt = items(this@Migration.old, old, gone.mapTo(HashSet()) { it.id }) != items(this@Migration.new, new, comes) ||
            this@Migration.old.constraints(old).sorted() != this@Migration.new.constraints(new).sorted() || this@Migration.old.options(old) != this@Migration.new.options(new) ||
            new.columns.dropWhile { it.id !in comes }.any { it.id !in comes } || new.columns.filter { it.id in comes }.withIndex().any { (i, c) -> !canBeAdded(c, new.columns.filter { it.id in comes }.drop(i + 1)) } || !gone.all(::canBeDropped) || spare.copies.isNotEmpty()

        private fun canBeDropped(c: Column) = !c.primaryKey && !c.unique && words.withoutChecks(c).isBlank()

        /** [later]: new columns behind it, which its expression cannot use yet. */
        private fun canBeAdded(c: Column, later: List<Column>): Boolean {
            val constant = when (val d = c.default) {
                null -> !c.notNull
                is ColumnDefault.Literal -> true
                is ColumnDefault.Expression -> CONSTANT.matches(d.sql.trim())
            }
            val rest = words.keywords(words.withoutChecks(c))
            // up to 3.45 a STRICT table takes no fraction as the default of existing rows
            val refused = new.strict && c.notNull && DialectConfig.of(Database.SQLITE).typeSystem.affinity(c.type).let { it == "REAL" || it == "NUMERIC" }
            return !refused && !c.primaryKey && !c.unique && constant && !words.mentions(c.rawConstraint, later.mapTo(HashSet()) { it.name.lowercase() }) && (rest.isBlank() || (VIRTUAL.matches(rest) && !c.notNull))
        }

        val indexes = match.indexes.map { m -> m.old?.let { o -> this@Migration.old.createIndex(old, old.indexes.first { it.id == o.id }.copy(comment = "")) } to m.new?.let { this@Migration.new.createIndex(new, it.copy(comment = "")) } }
        val isTouched = match.old!!.name != new.name || renames.isNotEmpty() || gone.isNotEmpty()

        /** In a `STRICT` table only `ANY` takes every value as it is. */
        fun spareType(c: Column) = (if (new.strict) "ANY" else if (match.old!!.strict && c.type.trim().equals("ANY", ignoreCase = true)) "" else c.type).trim()
        private fun spareColumn(name: String, c: Column) = "${q(name)} ${spareType(c)}".trim()
        fun oldOf(newId: String) = match.columns.first { it.new?.id == newId }.old!!.let { o -> old.columns.first { it.id == o.id } }

        fun create() = this@Migration.new.createTable(new, left.map { spareColumn(it.name, it) } + new.columns.filter { it.id in spare.copies }.map { spareColumn(spare.copies.getValue(it.id), oldOf(it.id)) })

        /** The column that is the number of the row. */
        val key = numberOf(new)
        val oldKey = numberOf(old)
        private fun numberOf(t: Table) = t.primaryKey.singleOrNull()?.takeIf { !t.withoutRowid && it.type.trim().equals("integer", ignoreCase = true) }

        /** Full-text indexes and others may refer to the hidden number of a row. */
        private val rowid = listOf("rowid").filter { !old.withoutRowid && !new.withoutRowid && key == null && oldKey == null && (old.columns + new.columns).none { it.name.lowercase() in ROWID } }

        /** From and to of every column whose values are copied. */
        val copied = rowid.map { it to it } + new.columns.filter { it.id !in comes && !isGenerated(it) }.map { oldOf(it.id).name to it.name } + left.map { it.name to it.name } +
            new.columns.filter { it.id in spare.copies }.map { oldOf(it.id).name to spare.copies.getValue(it.id) }
    }

    private val tables = kept.mapIndexed { i, m -> KeptTable(m, i + 1) }
    private val rebuilt = tables.filter { it.isRebuilt }

    /** Views that are gone, changed or use something that is; one may use another. */
    private val changedViews: Set<SchemaDiff.Match<Table>> = run {
        val names = (tables.filter { it.isTouched }.map { it.match.old!!.name } + removed.map { it.name }).mapTo(HashSet()) { it.lowercase() }
        val changed = HashSet<SchemaDiff.Match<Table>>()
        do {
            val size = changed.size
            diff.views.filter { m -> m.old == null || m.new == null || m.change != null || words.mentions(m.old!!.view!!.sql, names) }.forEach { if (changed.add(it)) it.old?.let { o -> names += o.name.lowercase() } }
        } while (changed.size > size)
        changed
    }

    fun write(): String {
        section(Txt.migration.dropDependents) {
            val gone = changedViews.mapNotNullTo(HashSet()) { it.old?.id }
            before.tables.filter { it.isView && it.id in gone && it.view!!.sql.isNotBlank() }.asReversed().forEach { add("DROP VIEW ${q(it.name)};") }
            tables.filter { !it.isRebuilt }.forEach { t -> t.match.indexes.zip(t.indexes).forEach { (m, sql) -> if (sql.first != null && sql.first != sql.second) add("DROP INDEX ${q(m.old!!.name)};") } }
            val needed = after.tables.flatMapTo(HashSet()) { t -> t.indexes.map { it.name.lowercase() } }
            removed.forEach { t -> t.indexes.filter { it.name.lowercase() in needed && old.createIndex(t, it) != null }.forEach { add("DROP INDEX ${q(it.name)};") } }
        }
        if (rebuilt.isNotEmpty()) script.append("DROP TABLE IF EXISTS $checkTable;\nCREATE TEMP TABLE $checkColumns;\n\n")
        section(Txt.migration.renamesOnly) { renames() }
        ownSql(SqlPosition.BEFORE_TABLES)
        section(Txt.common.tablesSection) { new.tables.filter { it.id !in keptNew }.forEach { add(new.createTable(it)) } }
        // before the new tables, so that a rollback there takes them back too
        section(Txt.migration.columns) {
            tables.filter { !it.isRebuilt }.forEach { t ->
                t.new.columns.filter { it.id in t.comes }.forEach { c ->
                    if (words.checks(c).isNotEmpty()) add(hint(Txt.migration.dataMayViolate))
                    add("ALTER TABLE ${t.name} ADD COLUMN ${new.column(t.new, c)};")
                }
            }
        }
        if (rebuilt.isNotEmpty()) section(Txt.migration.rebuild, Txt.migration.rebuildNote) { rebuild() }
        section(Txt.common.indexes, Txt.migration.dataMayViolate.takeIf { after.tables.any { t -> t.indexes.any { it.unique } } }) {
            tables.forEach { t -> t.match.indexes.zip(t.indexes).forEach { (m, sql) -> if (sql.second != null && (t.isRebuilt || sql.first != sql.second)) add(new.createIndex(t.new, m.new!!)!!) } }
            added.forEach { t -> t.indexes.forEach { i -> new.createIndex(t, i)?.let(::add) } }
        }
        section(Txt.migration.removed) { removed() }
        ownSql(SqlPosition.BEFORE_VIEWS)
        section(Txt.common.viewsSection) {
            val create = changedViews.mapNotNullTo(HashSet()) { it.new?.id }
            after.tables.filter { it.isView && it.id in create }.forEach { add(new.createView(it)) }
        }
        ownSql(SqlPosition.AT_END)
        if (rebuilt.isNotEmpty()) section(Txt.migration.sqliteCheck) { check() }
        section(Txt.migration.byHand) { byHand() }
        if (script.isEmpty) return "/* " + Txt.migration.nothing + " */\n"
        val foreignKeys = after.relationships.any { new.foreignKey(it) != null }
        return "/* " + Txt.migration.sqliteHeader + "\n   " + Txt.migration.sqliteShell + " */\n" + (if (versions.comparison.byNameOnly) hint(Txt.migration.byNameOnly) + "\n" else "") + "\n" +
            hint(Txt.migration.sqliteForeignKeys) + "\nPRAGMA foreign_keys = OFF;\nBEGIN IMMEDIATE;\nSAVEPOINT migration;\n\n" + script +
            "COMMIT;\n" + (if (foreignKeys) "PRAGMA foreign_keys = ON;\n" else "")
    }

    private fun section(title: String, note: String? = null, body: MutableList<String>.() -> Unit) = script.section(title, note, body)

    /** A table that happens to have a temporary name must not pass for one of the script. */
    private val hash = (before.tables.toString() + after.tables).hashCode().toUInt().toString(16)

    /** How many temporary names the renames need, each with its row in the table of the guard. */
    private var swaps = 0

    private fun MutableList<String>.renames() {
        // the usual kind adapts foreign keys, checks, indexes and triggers, and refuses a schema in which one of them means something missing
        if (parkedTables.isNotEmpty() || tables.any { it.isTouched }) add("PRAGMA legacy_alter_table = OFF;")
        removed.forEach { t -> parkedTables[t.id]?.let { add("ALTER TABLE ${q(t.name)} RENAME TO ${q(it)};") } }
        fun rename(names: List<Pair<String, String>>, there: (String) -> String, write: (String, String) -> Unit) {
            // SQLite takes no new name that differs in upper and lower case only
            val first = names.filter { (a, b) -> a != b && a.equals(b, ignoreCase = true) }.mapIndexed { i, (a, b) -> Triple(a, "migration_case_$i", b) }
            first.forEach { write(it.first, it.second) }
            val left = names.filter { (a, b) -> !a.equals(b, ignoreCase = true) } + first.map { it.second to it.third }
            inOrder(left.map { Rename("", it.first, it.second, Unit) }, { _, n -> "$BETWEEN${n}_$hash" }, { a, b -> a.equals(b, ignoreCase = true) }) {
                write(it.from, it.to)
                // if names cannot change places, both are still there, and the copy would mix them up without an error
                if (it.to.startsWith(BETWEEN) && rebuilt.isNotEmpty()) {
                    swaps++
                    add("INSERT INTO $checkTable (ok) SELECT 1 FROM ${there(it.to)};")
                }
            }
        }
        rename(tables.map { it.match.old!!.name to it.new.name }, { "sqlite_schema WHERE type = 'table' AND name = '$it'" }) { a, b -> add("ALTER TABLE ${q(a)} RENAME TO ${q(b)};") }
        tables.forEach { t -> rename(t.renames, { "pragma_table_xinfo(${naming.literal(t.new.name)}) WHERE name = '$it'" }) { a, b -> add("ALTER TABLE ${t.name} RENAME COLUMN ${q(a)} TO ${q(b)};") } }
    }

    private fun MutableList<String>.rebuild() {
        // begins a transaction where own SQL has ended the one of the script
        add("SAVEPOINT migration_rebuild;")
        // own SQL may have rolled back what was there; without this table no guard would stop the DROP
        add("CREATE TEMP TABLE IF NOT EXISTS $checkColumns;")
        // foreign keys, triggers and views of others go on meaning the name
        add("PRAGMA legacy_alter_table = ON;")
        rebuilt.forEach { add("ALTER TABLE ${it.name} RENAME TO ${it.waiting};") }
        add("PRAGMA legacy_alter_table = OFF;")
        rebuilt.forEach { t ->
            add("")
            val (o, n) = t.old to t.new
            val key = t.key
            if (key != null && key.id !in t.comes && t.oldOf(key.id).let { it != t.oldKey && !it.notNull }) add(hint(Txt.migration.sqliteNumbered(column = "${t.name}.${q(key.name)}")))
            n.columns.filter { it.notNull && it != key && !isGenerated(it) }.forEach { c ->
                if (c.id in t.comes) { if (c.default == null) add(hint(Txt.migration.addRequired(column = "${t.name}.${q(c.name)}"))) } else if (!t.oldOf(c.id).notNull) add(hint(Txt.migration.setRequired(column = "${t.name}.${q(c.name)}")))
            }
            t.spare.copies.forEach { (id, name) -> add(hint(Txt.migration.sqliteKept(column = "${t.name}.${q(n.column(id)!!.name)}", copy = q(name)))) }
            // without the table in front, SQLite takes the name of a missing column in quotes for a string
            add(t.create())
            add("INSERT INTO ${t.name} (${t.copied.joinToString(", ") { q(it.second) }}) SELECT ${t.copied.joinToString(", ") { "${t.waiting}.${q(it.first)}" }} FROM ${t.waiting};")
            if (listOf(o, n).all { x -> x.primaryKey.singleOrNull()?.identity == Identity.AUTOINCREMENT }) {
                add("DELETE FROM sqlite_sequence WHERE name = ${naming.literal(n.name)};")
                add("INSERT INTO sqlite_sequence (name, seq) SELECT ${naming.literal(n.name)}, seq FROM sqlite_sequence WHERE name = '${t.waiting}';")
            }
            add(
                "INSERT OR ROLLBACK INTO $checkTable (ok) SELECT (SELECT count(*) FROM ${t.name}) = (SELECT count(*) FROM ${t.waiting})\n" +
                    "\tAND (SELECT count(*) FROM pragma_table_xinfo('${t.waiting}')) = ${o.columns.size} AND (SELECT foreign_keys FROM pragma_foreign_keys) = 0;",
            )
        }
        add("")
        add("INSERT OR ROLLBACK INTO $checkTable (ok) SELECT count(*) = ${rebuilt.size + swaps} FROM $checkTable;")
        rebuilt.forEach { add("DROP TABLE ${it.waiting};") }
    }

    /** Children of a foreign key to columns without a key of their own, as far as the model knows them: the check of SQLite would be an error. */
    private val unchecked: List<Table> by lazy { related.filter { t -> after.relationships.any { it.childTableId == t.id && !hasKey(it) } || (t.columns.map { it.rawConstraint } + t.rawConstraints).any { REFERENCES.containsMatchIn(words.keywords(it) + " ") } } }

    /** Tables with a foreign key that are new themselves or refer to a new one. The others may have older violations, which are not the matter of this script. */
    private val related: List<Table> by lazy {
        val anew = rebuilt.mapTo(HashSet()) { it.new.id }
        val children = after.relationships.filter { new.foreignKey(it) != null && it.childTableId in keptNew && (it.childTableId in anew || it.parentTableId in anew) }.mapTo(HashSet()) { it.childTableId }
        new.tables.filter { it.id in children }
    }

    private fun hasKey(r: Relationship): Boolean {
        val parent = after.tables.firstOrNull { it.id == r.parentTableId } ?: return true
        val columns = r.columns.mapTo(HashSet()) { it.parentColumnId }
        return parent.primaryKey.mapTo(HashSet()) { it.id } == columns || parent.uniqueConstraints.any { it.columnIds.toSet() == columns } || (columns.size == 1 && parent.column(columns.first())?.let { it.unique || UNIQUE.containsMatchIn(words.keywords(it.rawConstraint)) } == true) ||
            parent.indexes.any { i -> i.unique && i.where.isNullOrBlank() && i.columns.mapTo(HashSet()) { it.columnId } == columns }
    }

    /** Child, parent and pairs of columns: what makes a foreign key another one. */
    private fun refersTo(d: Diagram, r: Relationship): Triple<String, String, List<Pair<String, String>>> {
        val byId = if (d === after) afterById else renamedById
        val (child, parent) = byId[r.childTableId] to byId[r.parentTableId]
        return Triple(child?.name.orEmpty(), parent?.name.orEmpty(), r.columns.map { child?.column(it.childColumnId)?.name.orEmpty() to parent?.column(it.parentColumnId)?.name.orEmpty() })
    }

    /** A new foreign key fails if existing data violates it, as in other databases; for one that was there the rows are only named. */
    private fun MutableList<String>.check() {
        val there = renamed.relationships.mapTo(HashSet()) { refersTo(renamed, it) }
        val related = related - unchecked.toSet()
        val ids = related.mapTo(HashSet()) { it.id }
        val (same, added) = after.relationships.filter { it.childTableId in ids && new.foreignKey(it) != null }.partition { refersTo(after, it) in there }
        if (added.isNotEmpty()) add(hint(Txt.migration.dataMayViolate))
        added.map { refersTo(after, it) }.distinct().forEach { (child, parent, columns) ->
            fun text(name: String) = naming.literal(name)
            add(
                "INSERT OR ROLLBACK INTO $checkTable (keys) SELECT count(*) = 0 FROM pragma_foreign_key_check(${text(child)}) WHERE fkid IN\n" +
                    "\t(SELECT id FROM pragma_foreign_key_list(${text(child)}) WHERE seq = 0 AND \"table\" = ${text(parent)} AND \"from\" = ${text(columns.first().first)} AND \"to\" = ${text(columns.first().second)});",
            )
        }
        if (same.isNotEmpty()) add(hint(Txt.migration.sqliteCheckNote))
        val listed = same.mapTo(HashSet()) { it.childTableId }
        related.filter { it.id in listed }.forEach { add("PRAGMA foreign_key_check(${q(it.name)});") }
        add("DROP TABLE $checkTable;")
    }

    private fun MutableList<String>.removed() {
        tables.forEach { t ->
            t.left.forEach { c ->
                add(comment("ALTER TABLE ${t.name} DROP COLUMN ${q(c.name)};"))
                if (!t.isRebuilt && c.notNull && c.default == null) add(hint(Txt.migration.stillRequired(column = q(c.name))))
            }
            t.spare.copies.values.forEach { add(comment("ALTER TABLE ${t.name} DROP COLUMN ${q(it)};")) }
        }
        removed.forEach { add(comment("DROP TABLE ${q(parkedTables[it.id] ?: it.name)};")) }
    }

    private fun MutableList<String>.byHand() {
        unchecked.forEach { add(hint(Txt.migration.sqliteNoKey(table = q(it.name)))) }
        removed.forEach { t -> parkedTables[t.id]?.let { add(hint(Txt.migration.sqliteParked(table = q(t.name), parked = q(it)))) } }
        rebuilt.forEach { add(hint(Txt.migration.sqliteTriggers(table = it.name))) }
        if (!options.ownSql) return
        val names = (rebuilt.flatMap { listOf(it.new.name, it.match.old!!.name) } + changedViews.filter { it.isKept }.map { it.new!!.name }).mapTo(HashSet()) { it.lowercase() }
        val parked = removed.filter { it.id in parkedTables }.mapTo(HashSet()) { it.name.lowercase() }
        if (oldOptions.ownSql) {
            diff.sqlBlocks.filter { m -> m.isKept && m.change == null && TRIGGER.findAll(words.code(m.new!!.sql)).toList().let { found -> found.any { words.unquote(it.groupValues[1]).lowercase() in names } || (found.isNotEmpty() && words.mentions(m.new!!.sql, parked)) } }
                .forEach { add(hint(Txt.migration.sqliteOwnTrigger(name = oneLine(it.new!!.name)))) }
            diff.sqlBlocks.filter { it.new == null }.forEach { add(hint(Txt.migration.ownSqlRemoved(name = oneLine(it.old!!.name)))) }
        }
    }

    /** New blocks as in the export; what became of a changed one only its author knows. */
    private fun ownSql(position: SqlPosition) {
        if (!options.ownSql) return
        if (oldOptions.ownSql) section(Txt.migration.byHand) {
            diff.sqlBlocks.filter { it.isKept && it.change != null && it.new!!.position == position }.forEach { add(hint(Txt.migration.ownSqlChanged(name = oneLine(it.new!!.name)))) }
        }
        val blocks = diff.sqlBlocks.filter { it.old == null || !oldOptions.ownSql }.map { it.new }
        section(Txt.migration.byHand) {
            after.sqlBlocks.filter { it in blocks && it.position == position && TRANSACTION.containsMatchIn(words.keywords(it.sql)) }.forEach { add(hint(Txt.migration.sqliteOwnTransaction(name = oneLine(it.name)))) }
        }
        script.append(OwnSql.section(after.copy(sqlBlocks = after.sqlBlocks.filter { it in blocks }), position))
    }

    private companion object {
        val GENERATED = Regex("""\bAS\s*\(""", RegexOption.IGNORE_CASE)
        val VIRTUAL = Regex("""\s*(GENERATED\s+ALWAYS\s+)?AS\s*\((?:(?!\b(STORED|UNIQUE|REFERENCES|NOT)\b)[\s\S])*""", RegexOption.IGNORE_CASE)
        val CONSTANT = Regex("""[+-]?[0-9]+(\.[0-9]+)?|'(?:[^']|'')*+'""")
        val UNIQUE = Regex("""\b(UNIQUE|PRIMARY\s+KEY)\b""", RegexOption.IGNORE_CASE)
        const val BETWEEN = "migration_tmp_"
        val TRANSACTION = Regex("""(?:^|;)\s*(?:BEGIN|COMMIT|ROLLBACK)\b""", RegexOption.IGNORE_CASE)
        val ROWID = setOf("rowid", "_rowid_", "oid")
        val REFERENCES = Regex("""\bREFERENCES\s+""", RegexOption.IGNORE_CASE)
        val PARENT = Regex("""^(?:"(?:[^"]|"")++"|[^\s"(]+)""")
        val TRIGGER = Regex("""\bCREATE\s+(?:TEMP\s+|TEMPORARY\s+)?TRIGGER\b[\s\S]*?\bON\s+("(?:[^"]|"")++"|[^\s"(;]+)""", RegexOption.IGNORE_CASE)
    }
}
