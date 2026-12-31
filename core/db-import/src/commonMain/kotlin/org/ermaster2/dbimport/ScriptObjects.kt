package org.ermaster2.dbimport

import org.ermaster2.model.Database
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.SqlPosition.AT_END
import org.ermaster2.model.SqlPosition.BEFORE_TABLES
import org.ermaster2.model.SqlPosition.BEFORE_VIEWS

/**
 * What a DDL script creates besides tables, views and indexes: types, sequences, roles, functions, triggers and rights. They become the
 * model's own SQL ([blocks]), one block each and all rights together, at the position where the export has what they need and before
 * what needs them. Within a position the order of the script stays.
 */
internal class ScriptObjects(private val database: Database) {

    enum class Kind { ROLE, SCHEMA, TYPE, SEQUENCE, ROUTINE, TRIGGER }

    /** A statement as the script has it; [setting]: the `SET search_path`, `SET SCHEMA` or `SET sql_mode` it was written under, `null` = the usual one. */
    private class Part(val sql: String, val setting: String?)

    /**
     * [key]: what a second definition of the same object has too; [name]: how other statements call it, in lower case and without schema;
     * [table]: key of the table a trigger belongs to; [needsTable]: names a table the script has created before.
     */
    private inner class Item(val kind: Kind, var key: String, var name: String, var title: String, val table: String?, val needsTable: Boolean) {
        val parts = mutableListOf<Part>()
        val text by lazy { parts.joinToString("\n") { it.sql } }
        val words by lazy { words(text) }
        val names by lazy { Names(text, functionOptions = kind == Kind.TYPE || AGGREGATE.containsMatchIn(text)) }
    }

    /**
     * The names in [sql] ([all]) and those that are called like a function ([called]). Comments and strings do not count, but for the bodies
     * of functions. [functionOptions]: also `SFUNC = f`. Oracle calls functions without parentheses, too.
     */
    private inner class Names(sql: String, private val functionOptions: Boolean = false) {
        val all = mutableSetOf<String>()
        private val calls = mutableSetOf<String>()
        val called: Set<String> get() = if (database == Database.ORACLE) all else calls

        init { read(sql) }

        private fun read(sql: String) {
            val code = SqlTokens.tokenize(sql, mysql).filter { !it.isComment }
            code.forEachIndexed { k, t ->
                when (t.kind) {
                    Token.Kind.STRING -> if (t.text.startsWith("$") || (database == Database.POSTGRESQL && k > 0 && code[k - 1].isWord("AS"))) read(t.name)
                    Token.Kind.WORD, Token.Kind.QUOTED -> {
                        val name = t.name.lowercase()
                        all += name
                        var start = k
                        while (start >= 2 && code[start - 1].isSymbol(".")) start -= 2
                        if (code.getOrNull(k + 1)?.isSymbol("(") == true || (functionOptions && code.getOrNull(start - 1)?.isSymbol("=") == true)) calls += name
                    }
                    else -> Unit
                }
            }
        }
    }

    private class Right(val table: String?, val part: Part)

    private val mysql = database == Database.MYSQL || database == Database.MARIADB
    private val items = mutableListOf<Item>()
    private val rights = mutableListOf<Right>()
    private val earlyRights = mutableListOf<Part>()

    /** Names the statements of tables and indexes contain, and those of them that are called like a function. */
    private val inTables = mutableSetOf<String>()
    private val calledInTables = mutableSetOf<String>()

    fun add(kind: Kind, key: String, name: String, title: String, sql: String, setting: String?, table: String? = null, needsTable: Boolean = false) {
        items.removeAll { it.kind == kind && it.key == key }
        items += Item(kind, key, name.lowercase(), title, table, needsTable).also { it.parts += Part(sql, setting) }
    }

    /** The parameters may be written in another way (`f(a int)`, `f(integer)`). */
    private fun find(kind: Kind, key: String): Item? = items.lastOrNull { it.kind == kind && it.key == key } ?: items.lastOrNull { it.kind == kind && it.key.substringBefore('(') == key.substringBefore('(') }

    /** Adds a statement about an object of the script (`ALTER TYPE …`, `COMMENT ON FUNCTION …`); false if the script does not create it. */
    fun extend(kind: Kind, key: String, sql: String, setting: String?): Boolean {
        val item = find(kind, key) ?: return false
        item.parts += Part(sql, setting)
        return true
    }

    /** `ALTER … RENAME TO`: other statements call it by the new name from now on. */
    fun rename(kind: Kind, key: String, newKey: String, name: String, title: String) {
        val item = find(kind, key) ?: return
        // the name the export wrote before it
        item.parts[0] = item.parts[0].let { Part(it.sql.removePrefix("-- $title\n"), it.setting) }
        item.key = newKey
        item.name = name.lowercase()
        item.title = title
    }

    /** The keys of what the script creates, without the parameters of functions. */
    fun keys(kind: Kind): Set<String> = items.filter { it.kind == kind }.map { it.key.substringBefore('(') }.toSet()

    /** `DROP`: a script may create something, drop it and create it again. Of several functions with the name only the one with the same parameters. */
    fun drop(kind: Kind, key: String) {
        if (items.removeAll { it.kind == kind && it.key == key }) return
        items.filter { it.kind == kind && it.key.substringBefore('(') == key.substringBefore('(') }.singleOrNull()?.let { items -= it }
    }

    fun dropRights(target: String) {
        rights.removeAll { it.table == target }
    }

    /** The triggers and rights of a table go with it. */
    fun dropTable(table: String) {
        dropRights(table)
        items.removeAll { it.kind == Kind.TRIGGER && it.table == table }
    }

    /** [early]: rights for objects that are created later (`ALTER DEFAULT PRIVILEGES`), before the first of them. */
    fun addRight(sql: String, setting: String?, table: String?, early: Boolean = false) {
        if (early) earlyRights += Part(sql, setting) else rights += Right(table, Part(sql, setting))
    }

    /** The tokens of a `CREATE TABLE`, `ALTER TABLE` or `CREATE INDEX`: what they use has to be there before. */
    fun usedByTables(code: List<Token>) {
        code.forEachIndexed { k, t ->
            if (t.kind != Token.Kind.WORD && t.kind != Token.Kind.QUOTED) return@forEachIndexed
            val name = t.name.lowercase()
            inTables += name
            if (code.getOrNull(k + 1)?.isSymbol("(") != true) return@forEachIndexed
            var start = k
            while (start >= 2 && code[start - 1].isSymbol(".")) start -= 2
            if (code.getOrNull(start - 1)?.let { p -> NAMES_NO_FUNCTION.any { p.isWord(it) } } != true) calledInTables += name
        }
    }

    /** Whether a statement names [schema]. */
    fun names(schema: String): Boolean = schema.lowercase().let { s -> items.any { s in it.words } || rights.any { s in words(it.part.sql) } || earlyRights.any { s in words(it.sql) } }

    fun titles(kind: Kind): List<String> = items.filter { it.kind == kind }.map { it.title }
    val rightsCount get() = rights.size + earlyRights.size

    /** Leaves out what belongs to tables the model does not have (partitions), and the sequences behind `serial` columns. */
    fun removeFor(tables: Set<String>, sequences: Set<String>) {
        items.removeAll { (it.kind == Kind.TRIGGER && it.table in tables) || (it.kind == Kind.SEQUENCE && it.key in sequences) }
        rights.removeAll { it.table != null && it.table in tables }
    }

    /** [views]: the names of the views with their queries; [rightsTitle], [defaultRightsTitle]: names of the blocks with the rights. */
    fun blocks(views: List<Pair<String, String>>, rightsTitle: String, defaultRightsTitle: String, id: () -> String): List<SqlBlock> {
        val positions = positions(views)
        val taken = mutableSetOf<String>()
        fun block(title: String, position: SqlPosition, parts: List<Part>): SqlBlock {
            val name = generateSequence(1) { it + 1 }.map { if (it == 1) title else "$title $it" }.first { taken.add(it) }
            return SqlBlock(id(), name, position, script(parts))
        }
        return buildList {
            // roles and schemas first, since whatever follows may name them; rights last, since they name everything else
            for (kind in FIRST) items.filter { it.kind == kind }.forEach { add(block(it.title, SqlPosition.BEFORE_TABLES, it.parts)) }
            if (earlyRights.isNotEmpty()) add(block(defaultRightsTitle, SqlPosition.BEFORE_TABLES, earlyRights))
            SqlPosition.entries.forEach { p ->
                // triggers behind the functions they call
                items.filter { it.kind !in FIRST && positions[it] == p }.sortedBy { it.kind == Kind.TRIGGER }.forEach { add(block(it.title, p, it.parts)) }
            }
            if (rights.isNotEmpty()) add(block(rightsTitle, SqlPosition.AT_END, rights.map { it.part }))
        }
    }

    /**
     * What tables or views use has to stand before them, together with what it uses itself. Everything else stands as late as what it reads:
     * a function behind the views it names, and whatever uses that function behind it.
     */
    private fun positions(views: List<Pair<String, String>>): Map<Item, SqlPosition> {
        val viewNames = views.map { it.first.lowercase() }.toSet()
        val queries = views.map { Names(it.second) }
        val inViews = queries.flatMap { it.all }.toSet()
        val calledInViews = queries.flatMap { it.called }.toSet()
        val types = items.filter { it.kind == Kind.TYPE }.groupBy { it.name }
        val routines = items.filter { it.kind == Kind.ROUTINE }.groupBy { it.name }
        val users = items.filter { it.kind == Kind.TYPE || it.kind == Kind.ROUTINE }
        val uses = users.associateWith { u -> (u.names.all.flatMap { types[it].orEmpty() } + u.names.called.flatMap { routines[it].orEmpty() }).filter { it !== u }.distinct() }

        val latest = mutableMapOf<Item, SqlPosition>()
        users.forEach { item ->
            val type = item.kind == Kind.TYPE
            if (item.name in (if (type) inTables else calledInTables)) latest[item] = BEFORE_TABLES
            else if (item.name in (if (type) inViews else calledInViews)) latest[item] = BEFORE_VIEWS
        }
        val open = ArrayDeque(latest.keys)
        while (open.isNotEmpty()) {
            val user = open.removeFirst()
            val position = latest.getValue(user)
            uses.getValue(user).filter { used -> latest[used].let { it == null || it > position } }.forEach { latest[it] = position; open += it }
        }

        val positions = items.associateWith { item ->
            when (item.kind) {
                Kind.ROLE, Kind.SCHEMA, Kind.SEQUENCE -> BEFORE_TABLES
                Kind.TRIGGER -> AT_END
                Kind.TYPE -> latest[item] ?: if (item.needsTable) BEFORE_VIEWS else BEFORE_TABLES
                Kind.ROUTINE -> latest[item] ?: if (item.names.all.any { it in viewNames }) AT_END else BEFORE_VIEWS
            }
        }.toMutableMap()
        val usedBy = users.flatMap { user -> uses.getValue(user).map { it to user } }.groupBy({ it.first }, { it.second })
        open += users
        while (open.isNotEmpty()) {
            val used = open.removeFirst()
            usedBy[used].orEmpty().filter { it !in latest && positions.getValue(it) < positions.getValue(used) }.forEach { positions[it] = positions.getValue(used); open += it }
        }
        return positions
    }

    /** The statements one after the other, as the command line client of the database reads them, each under its [Part.setting]. */
    private fun script(parts: List<Part>): String = buildString {
        var setting: String? = null
        fun line(sql: String) {
            if (isNotEmpty()) append('\n')
            append(sql)
        }
        parts.forEachIndexed { i, p ->
            if (p.setting != setting) line(p.setting?.let { "$it;" } ?: resetSetting)
            setting = p.setting
            val routine = startsRoutine(p.sql)
            when {
                // a procedure is alone in its batch
                database == Database.SQLSERVER -> {
                    if (i > 0 && (routine || startsRoutine(parts[i - 1].sql))) line("GO")
                    line(if (routine || p.sql.endsWith(";")) p.sql else "${p.sql};")
                }
                // SQL*Plus reads PL/SQL up to a line with `/`; the export writes the last one
                database == Database.ORACLE && routine -> {
                    line(if (p.sql.endsWith(";")) p.sql else "${p.sql};")
                    if (i < parts.lastIndex) line("/")
                }
                else -> line(if (p.sql.endsWith(";")) p.sql else "${p.sql};")
            }
        }
        if (setting != null) line(resetSetting)
    }

    private val resetSetting = if (database == Database.H2) "SET SCHEMA PUBLIC;" else if (mysql) "SET sql_mode = DEFAULT;" else "RESET search_path;"

    companion object {
        private val FIRST = listOf(Kind.ROLE, Kind.SCHEMA)

        /** Behind these stands the name of a table, index or constraint, or a list of columns. */
        private val NAMES_NO_FUNCTION = setOf("TABLE", "EXISTS", "ONLY", "REFERENCES", "ON", "INDEX", "KEY", "CONSTRAINT", "INCLUDE", "USING")
        private val WORD = Regex("""[\p{L}_][\p{L}\p{N}_$#]*""")

        /** Names in brackets or quotes may consist of several words. */
        private val QUOTED = Regex("""\[([^\]\n]+)\]|"([^"\n]+)"|`([^`\n]+)`""")

        private val AGGREGATE = Regex("""\bCREATE\s+(?:OR\s+REPLACE\s+)?AGGREGATE\b""", RegexOption.IGNORE_CASE)

        /** SQL Server: statements that must be alone in their batch; Oracle: those with `;` inside. */
        private val ROUTINE_START = Regex(
            """CREATE\s+(?:OR\s+(?:REPLACE|ALTER)\s+)?(?:(?:NON)?EDITIONABLE\s+)?(?:FUNCTION|PROC|PROCEDURE|TRIGGER|PACKAGE|TYPE)\b""", RegexOption.IGNORE_CASE,
        )

        /** [ROUTINE_START] behind the comments; a loop, since a regular expression overflows the stack with a thousand of them. */
        private fun startsRoutine(sql: String): Boolean {
            var k = 0
            while (k < sql.length) {
                k = when {
                    sql[k].isWhitespace() -> k + 1
                    sql.startsWith("--", k) -> sql.indexOf('\n', k)
                    sql.startsWith("/*", k) -> sql.indexOf("*/", k + 2).let { if (it < 0) -1 else it + 2 }
                    else -> return ROUTINE_START.matchesAt(sql, k)
                }
                if (k < 0) return false
            }
            return false
        }

        private fun words(text: String): Set<String> = buildSet {
            WORD.findAll(text).mapTo(this) { it.value.lowercase() }
            QUOTED.findAll(text).mapTo(this) { m -> m.groupValues.drop(1).first { it.isNotEmpty() }.lowercase() }
        }
    }
}
