package org.ermaster2.dbimport

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.Bounds
import org.ermaster2.model.Cardinality
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import org.ermaster2.model.tr
import java.sql.Connection
import java.sql.Driver
import java.sql.ResultSet
import java.util.Properties

/**
 * Reads the schema of one MySQL database (version 8.0 or later) or MariaDB database (10.11 or later) from
 * `information_schema` into a model for the database the server turns out to be.
 *
 * Taken over: tables and views with columns (type as MySQL writes it, `tinyint(1)` as `boolean`, defaults,
 * `AUTO_INCREMENT`, collation where it differs from the table's, comments; generated columns and `ON UPDATE` as free
 * text), primary keys, unique keys, check constraints, foreign keys, indexes (DESC, expressions, FULLTEXT, SPATIAL,
 * comments), the storage engine and options other than the defaults. Names MySQL chose itself (`orders_ibfk_1`,
 * `orders_chk_1`, a unique key named after its column) and the indexes MySQL adds for foreign keys stay out of the
 * model, so that the export leaves them to MySQL again. MySQL does not tell a unique constraint from a unique index:
 * unique keys over plain columns become unique constraints, the others unique indexes. Expressions lose the quotes
 * and character set introducers MySQL adds where they are not needed. Triggers, routines, events and sequences are
 * reported. MariaDB differs in its catalog: defaults are SQL text (`'x'`, `NULL`, expressions), types carry display
 * widths (`int(11)`), `json` is `longtext` with a `json_valid` check, column checks are named after their column,
 * unique keys over TEXT are hash indexes. The connection is read-only.
 */
object MysqlImporter {

    const val DEFAULT_PORT = 3306

    /**
     * URL for the MariaDB driver. MySQL's `caching_sha2_password` needs either an encrypted connection or the server's
     * public key; the driver refuses to send a password to a server it cannot verify otherwise, so the connection is
     * encrypted without checking the server certificate (`sslMode=trust`, as the MySQL client does by default).
     */
    fun url(c: ServerConnection): String = "jdbc:mariadb://${c.urlHost}:${c.port}/${c.database}"

    /**
     * Connects with [driver] (10 s timeout), reads the database of [connection] and disconnects. A server without TLS
     * (MariaDB's default) gets an unencrypted connection, as the MySQL and MariaDB clients do by default. [expected]:
     * the database the user chose; another server is read all the same, with a note.
     */
    fun import(connection: ServerConnection, driver: Driver, expected: Database? = null): DbImportResult {
        fun connect(ssl: String) = driver.connect(url(connection), Properties().apply {
            setProperty("user", connection.user)
            setProperty("password", connection.password)
            setProperty("connectTimeout", "10000")
            setProperty("sslMode", ssl)
        }) ?: error("${driver.javaClass.name}: no MariaDB/MySQL driver")
        val jdbc = try {
            connect("trust")
        } catch (e: java.sql.SQLException) {
            if (e.message.orEmpty().contains("ssl not enabled", ignoreCase = true)) connect("disable") else throw e
        }
        return jdbc.use { import(it, connection.database, expected) }
    }

    /** Reads [database] (empty: the connection's current database). */
    fun import(connection: Connection, database: String = "", expected: Database? = null): DbImportResult {
        val readOnly = connection.isReadOnly
        connection.isReadOnly = true
        try {
            val schema = database.ifBlank { connection.catalog.orEmpty() }
            require(schema.isNotBlank()) { tr("Keine Datenbank angegeben.", "No database given.") }
            return Reader(connection, schema, expected).read()
        } finally {
            connection.isReadOnly = readOnly
        }
    }

    private class Reader(val db: Connection, val schema: String, val expected: Database?) {
        private var mariadb = false
        private val database get() = if (mariadb) Database.MARIADB else Database.MYSQL
        private val config get() = DialectConfig.of(database)
        private val warnings = mutableListOf<String>()
        private var nextId = 0
        private fun id(prefix: String) = prefix + ++nextId
        private fun warn(de: String, en: String) {
            warnings += tr(de, en)
        }

        private fun <T> query(sql: String, vararg args: Any?, row: (ResultSet) -> T): List<T> =
            db.prepareStatement(sql).use { st ->
                args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
                st.executeQuery().use { rs -> buildList { while (rs.next()) add(row(rs)) } }
            }

        private fun <K> grouped(sql: String, key: (ResultSet) -> K): Map<String, List<K>> =
            query(sql, schema) { it.getString(1) to key(it) }.groupBy({ it.first }, { it.second })

        fun read(): DbImportResult {
            val version = query("SELECT VERSION()") { it.getString(1) }.single()
            val (major, minor) = version.split('.').let { (it.getOrNull(0)?.toIntOrNull() ?: 0) to (it.getOrNull(1)?.toIntOrNull() ?: 0) }
            mariadb = "mariadb" in version.lowercase()
            if (mariadb) require(major > 10 || major == 10 && minor >= 11) {
                tr("MariaDB $version wird nicht unterstützt (ab Version 10.11).", "MariaDB $version is not supported (version 10.11 or later).")
            } else require(major >= 8) { tr("MySQL $version wird nicht unterstützt (ab Version 8.0).", "MySQL $version is not supported (version 8.0 or later).") }
            if (expected != null && expected != database) warn(
                "Der Server ist ${config.name} ($version); das Modell ist deshalb für ${config.name}.",
                "The server is ${config.name} ($version); the model is for ${config.name} therefore.",
            )
            val schemaCollation = query("SELECT DEFAULT_COLLATION_NAME FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = ?", schema) { it.getString(1) }
                .singleOrNull() ?: throw IllegalArgumentException(tr("Datenbank „$schema“ nicht gefunden.", "Database “$schema” not found."))

            val relations = query(
                """
                SELECT TABLE_NAME, TABLE_TYPE, TABLE_COMMENT, ENGINE, CREATE_OPTIONS, TABLE_COLLATION
                FROM information_schema.TABLES WHERE TABLE_SCHEMA = ? ORDER BY TABLE_NAME
                """.trimIndent(),
                schema,
            ) { Relation(it.getString(1), it.getString(2), it.getString(3).orEmpty(), it.getString(4), it.getString(5).orEmpty(), it.getString(6)) }
            val columns = grouped(
                """
                SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, EXTRA, COLUMN_COMMENT, COLLATION_NAME,
                       GENERATION_EXPRESSION, DATA_TYPE
                FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? ORDER BY TABLE_NAME, ORDINAL_POSITION
                """.trimIndent(),
            ) {
                ColumnRow(it.getString(2), it.getString(3), it.getString(4) == "YES", it.getString(5), it.getString(6).orEmpty(),
                    it.getString(7).orEmpty(), it.getString(8), it.getString(9).orEmpty(), it.getString(10))
            }
            val keys = grouped(
                """
                SELECT TABLE_NAME, INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME, COLLATION, SUB_PART, INDEX_TYPE, INDEX_COMMENT,
                       ${if (mariadb) "NULL" else "EXPRESSION"}
                FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = ? ORDER BY TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX
                """.trimIndent(),
            ) {
                KeyRow(it.getString(2), it.getInt(3) == 0, it.getString(5), it.getString(6) == "D", it.getObject(7) != null,
                    it.getString(8), it.getString(9).orEmpty(), it.getString(10))
            }
            val checks = if (mariadb) grouped(
                // MariaDB: no ENFORCED; LEVEL tells column checks (named after their column) from table checks
                """
                SELECT TABLE_NAME, CONSTRAINT_NAME, CHECK_CLAUSE, LEVEL
                FROM information_schema.CHECK_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = ? ORDER BY TABLE_NAME, CONSTRAINT_NAME
                """.trimIndent(),
            ) { CheckRow(it.getString(2), it.getString(3), true, it.getString(4) == "Column") }
            else grouped(
                """
                SELECT tc.TABLE_NAME, tc.CONSTRAINT_NAME, cc.CHECK_CLAUSE, tc.ENFORCED
                FROM information_schema.TABLE_CONSTRAINTS tc JOIN information_schema.CHECK_CONSTRAINTS cc
                  ON cc.CONSTRAINT_SCHEMA = tc.CONSTRAINT_SCHEMA AND cc.CONSTRAINT_NAME = tc.CONSTRAINT_NAME
                WHERE tc.TABLE_SCHEMA = ? AND tc.CONSTRAINT_TYPE = 'CHECK' ORDER BY tc.TABLE_NAME, tc.CONSTRAINT_NAME
                """.trimIndent(),
            ) { CheckRow(it.getString(2), it.getString(3), it.getString(4) != "NO") }
            val foreignKeys = grouped(
                """
                SELECT k.TABLE_NAME, k.CONSTRAINT_NAME, k.COLUMN_NAME, k.REFERENCED_TABLE_SCHEMA, k.REFERENCED_TABLE_NAME,
                       k.REFERENCED_COLUMN_NAME, r.UPDATE_RULE, r.DELETE_RULE
                FROM information_schema.KEY_COLUMN_USAGE k JOIN information_schema.REFERENTIAL_CONSTRAINTS r
                  ON r.CONSTRAINT_SCHEMA = k.CONSTRAINT_SCHEMA AND r.CONSTRAINT_NAME = k.CONSTRAINT_NAME AND r.TABLE_NAME = k.TABLE_NAME
                WHERE k.TABLE_SCHEMA = ? AND k.REFERENCED_TABLE_NAME IS NOT NULL
                ORDER BY k.TABLE_NAME, k.CONSTRAINT_NAME, k.ORDINAL_POSITION
                """.trimIndent(),
            ) { ForeignKeyRow(it.getString(2), it.getString(3), it.getString(4), it.getString(5), it.getString(6), it.getString(7), it.getString(8)) }
            val views = query("SELECT TABLE_NAME, VIEW_DEFINITION FROM information_schema.VIEWS WHERE TABLE_SCHEMA = ?", schema) {
                it.getString(1) to it.getString(2).orEmpty()
            }.toMap()

            // MariaDB lists its sequences among the tables
            val read = relations.filter { it.type != "SEQUENCE" }.map { r ->
                if (r.type == "VIEW") ReadTable(view(r, columns[r.name].orEmpty(), views[r.name].orEmpty()))
                else table(r, columns[r.name].orEmpty(), keys[r.name].orEmpty(), checks[r.name].orEmpty(), foreignKeys[r.name].orEmpty(), schemaCollation)
            }
            val byName = read.associateBy { it.table.name }
            val relationships = read.flatMap { foreignKeys(it, byName) }
            reportOtherObjects()
            relations.filter { it.type == "SEQUENCE" }.map { it.name }.takeIf { it.isNotEmpty() }?.let {
                warn("${it.size} Sequenz(en) nicht übernommen: ${it.joinToString(", ")}", "${it.size} sequence(s) not taken over: ${it.joinToString(", ")}")
            }
            return DbImportResult(Diagram(tables = read.map { it.table }, relationships = relationships, database = database), warnings)
        }

        // ------------------------------------------------------------ Tables

        private fun column(r: Relation, c: ColumnRow, tableCollation: String?, checks: List<CheckRow>): Column {
            val extra = c.extra.lowercase()
            val raw = mutableListOf<String>()
            var default: ColumnDefault? = null
            when {
                c.generation.isNotBlank() -> raw += "GENERATED ALWAYS AS (${expression(unescape(c.generation))}) " + if ("stored" in extra) "STORED" else "VIRTUAL"
                // MariaDB: the default as SQL ('x', NULL, an expression); NULL is no default
                mariadb -> default = c.default?.takeIf { !it.equals("NULL", ignoreCase = true) }?.let { generatedDefault(expression(it)) }
                c.default != null && "default_generated" in extra -> default = generatedDefault(expression(unescape(c.default)))
                c.default != null -> default = if (c.dataType.lowercase() in NUMERIC) ColumnDefault.Expression(c.default) else ColumnDefault.Literal(c.default)
            }
            // MariaDB: column checks are named after their column; json is longtext with a json_valid check
            var type = type(c.type, mariadb)
            for (check in checks.filter { it.columnLevel && it.name.equals(c.name, ignoreCase = true) }) {
                val clause = expression(check.clause)
                if (type.equals("longtext", ignoreCase = true) && Regex("""(?i)json_valid\(\s*`?${Regex.escape(c.name)}`?\s*\)""").matches(clause)) type = "json"
                else raw += "CHECK (${SqliteImporter.stripParentheses(clause)})"
            }
            Regex("""on update (current_timestamp(\(\d*\))?)""").find(extra)?.let { raw += "ON UPDATE ${it.groupValues[1].uppercase()}" }
            if ("invisible" in extra) raw += "INVISIBLE"
            return Column(
                id = id("c"), name = c.name, type = type, notNull = !c.nullable,
                default = default, rawConstraint = raw.joinToString(" "),
                collation = c.collation?.takeIf { it != tableCollation && type != "json" },
                comment = c.comment,
                identity = Identity.AUTOINCREMENT.takeIf { "auto_increment" in extra },
            )
        }

        private fun table(
            r: Relation, columnRows: List<ColumnRow>, keyRows: List<KeyRow>, checkRows: List<CheckRow>, fkRows: List<ForeignKeyRow>, schemaCollation: String,
        ): ReadTable {
            var columns = columnRows.map { column(r, it, r.collation, checkRows) }
            fun columnId(name: String?) = columns.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
            val fks = fkRows.groupBy { it.name }.map { (name, rows) -> ForeignKey(name, rows) }

            val uniqueConstraints = mutableListOf<UniqueConstraint>()
            val indexes = mutableListOf<Index>()
            val uniqueSets = mutableListOf<Set<String>>()
            for ((name, parts) in keyRows.groupBy { it.index }) {
                // MariaDB indexes TEXT and BLOB over a prefix of its own choice
                val ownPrefix = mariadb && parts.all { p -> !p.prefix || columns.any { it.name.equals(p.column, ignoreCase = true) && config.typeSystem.notInKeys(it.type) } }
                val plain = parts.all { it.column != null && !it.descending && (!it.prefix || ownPrefix) }
                if (parts.any { it.prefix } && !ownPrefix) warn(
                    "„${r.name}“: Index „$name“ hat eine Präfixlänge; sie wird nicht übernommen.",
                    "“${r.name}”: index “$name” has a prefix length; it is not taken over.",
                )
                when {
                    name == "PRIMARY" -> {
                        val pk = parts.mapNotNull { columnId(it.column) }.toSet()
                        columns = columns.map { if (it.id in pk) it.copy(primaryKey = true) else it }
                        uniqueSets += pk
                        val order = columns.filter { it.primaryKey }.map { it.id }
                        if (order != parts.mapNotNull { columnId(it.column) }) warn(
                            "„${r.name}“: Der Primärschlüssel hat eine andere Spaltenreihenfolge als die Tabelle; übernommen wird die der Tabelle.",
                            "“${r.name}”: the primary key has another column order than the table; the table's order is used.",
                        )
                    }
                    // MariaDB keeps a unique key over TEXT as a hash
                    parts.first().unique && plain && (parts.first().type == "BTREE" || mariadb && parts.first().type == "HASH") && parts.first().comment.isEmpty() -> {
                        val ids = parts.mapNotNull { columnId(it.column) }
                        val constraintName = name.takeUnless { generatedKeyName(it, parts.first().column!!) }
                        val single = ids.singleOrNull()?.let { id -> columns.first { it.id == id } }
                        if (single != null && !single.unique) {
                            columns = columns.map { if (it.id == single.id) it.copy(unique = true, uniqueName = constraintName) else it }
                        } else {
                            uniqueConstraints += UniqueConstraint(id("u"), constraintName, ids)
                        }
                        uniqueSets += ids.toSet()
                    }
                    // the index MySQL adds for a foreign key without one: named after the constraint, or after its first column
                    !parts.first().unique && plain && fks.any { fk ->
                        fk.columns.map { it.lowercase() } == parts.map { it.column!!.lowercase() } &&
                            (name == fk.name || generatedKeyName(name, fk.columns.first()))
                    } -> Unit
                    else -> {
                        val method = when (parts.first().type) {
                            "FULLTEXT" -> "fulltext"
                            "SPATIAL" -> "spatial"
                            else -> null
                        }
                        indexes += Index(
                            id = id("i"), name = name, unique = parts.first().unique, method = method,
                            columns = parts.map { p ->
                                if (p.column != null) IndexColumn(columnId(p.column), p.descending)
                                else IndexColumn(null, p.descending, expression = expression(unescape(p.expression.orEmpty())))
                            },
                            comment = parts.first().comment,
                        )
                        if (parts.first().unique && plain) uniqueSets += parts.mapNotNull { columnId(it.column) }.toSet()
                    }
                }
            }
            val checks = mutableListOf<CheckConstraint>()
            val raw = mutableListOf<String>()
            for (c in checkRows.filter { !it.columnLevel }) {
                val clause = SqliteImporter.stripParentheses(expression(unescape(c.clause)))
                val name = c.name.takeUnless { Regex("${Regex.escape(r.name)}_chk_\\d+").matches(it) || mariadb && Regex("CONSTRAINT_\\d+").matches(it) }
                if (c.enforced) checks += CheckConstraint(id("k"), name, clause)
                else raw += "CONSTRAINT ${config.naming.quote(c.name)} CHECK ($clause) NOT ENFORCED"
            }
            val options = mutableListOf<String>().apply {
                r.engine?.takeIf { !it.equals("InnoDB", ignoreCase = true) }?.let { add("ENGINE = $it") }
                r.collation?.takeIf { it != schemaCollation }?.let { add("COLLATE = $it") }
                r.createOptions.split(' ').filter { it.isNotBlank() && it != "partitioned" }.forEach { add(it.replace("=", " = ").uppercase()) }
            }
            if (r.type == "SYSTEM VERSIONED") options.add("WITH SYSTEM VERSIONING")
            if ("partitioned" in r.createOptions) warn("Tabelle „${r.name}“ ist partitioniert; die Partitionierung wird nicht übernommen.",
                "Table “${r.name}” is partitioned; the partitioning is not taken over.")
            val table = Table(
                id = id("t"), name = r.name, bounds = Bounds(0, 0), comment = r.comment, columns = columns,
                indexes = indexes, uniqueConstraints = uniqueConstraints, checkConstraints = checks, rawConstraints = raw,
                rawOptions = options.joinToString(" "),
            )
            return ReadTable(table, fks, uniqueSets)
        }


        /** A default given as expression: a string alone (`_utf8mb4'x'`) is a value. */
        private fun generatedDefault(sql: String): ColumnDefault {
            val tokens = SqlTokens.tokenize(sql, mysql = true).filter { !it.isComment }
            return tokens.singleOrNull()?.takeIf { it.kind == Token.Kind.STRING }?.let { ColumnDefault.Literal(it.name) } ?: ColumnDefault.Expression(sql)
        }

        // ------------------------------------------------------------ Views

        private fun view(r: Relation, columnRows: List<ColumnRow>, definition: String): Table = Table(
            id = id("t"), name = r.name, bounds = Bounds(0, 0),
            columns = columnRows.map { Column(id("c"), it.name, type(it.type, mariadb)) },
            view = ViewDefinition(expression(definition)),
        )

        private fun expression(sql: String) = cleanExpression(sql, schema, database)

        /** MySQL writes some expressions as if inside a string a second time; MariaDB does not. */
        private fun unescape(text: String) = if (mariadb) text else MysqlImporter.unescape(text)

        // ------------------------------------------------------------ Foreign keys

        private fun foreignKeys(child: ReadTable, tables: Map<String, ReadTable>): List<Relationship> = child.foreignKeys.mapNotNull { fk ->
            val first = fk.rows.first()
            val parent = tables[first.parentTable]?.takeIf { first.parentSchema == schema && !it.table.isView }
            if (parent == null) {
                warn("Fremdschlüssel „${fk.name}“ von „${child.table.name}“ nicht übernommen: Die referenzierte Tabelle ${first.parentSchema}.${first.parentTable} wird nicht importiert.",
                    "Foreign key “${fk.name}” of “${child.table.name}” not taken over: the referenced table ${first.parentSchema}.${first.parentTable} is not imported.")
                return@mapNotNull null
            }
            fun Table.col(name: String) = columns.first { it.name.equals(name, ignoreCase = true) }
            val childColumns = fk.rows.map { child.table.col(it.column) }
            val parentColumns = fk.rows.map { parent.table.col(it.parentColumn) }
            Relationship(
                id = id("r"),
                // MySQL and MariaDB 10.11 call them <table>_ibfk_1 …, newer MariaDB 1, 2 …
                name = fk.name.takeUnless { Regex("${Regex.escape(child.table.name)}_ibfk_\\d+").matches(it) || mariadb && Regex("\\d+").matches(it) },
                parentTableId = parent.table.id,
                childTableId = child.table.id,
                columns = childColumns.zip(parentColumns) { c, p -> ColumnPair(c.id, p.id) },
                onUpdate = action(first.onUpdate, mariadb),
                onDelete = action(first.onDelete, mariadb),
                parentCardinality = if (childColumns.all { it.notNull }) Cardinality.ONE else Cardinality.ZERO_OR_ONE,
                childCardinality = if (childColumns.map { it.id }.toSet() in child.uniqueSets) Cardinality.ZERO_OR_ONE else Cardinality.ZERO_OR_MANY,
            )
        }

        // ------------------------------------------------------------ What is not taken over

        private fun reportOtherObjects() {
            fun report(sql: String, de: String, en: String) {
                val found = query(sql, schema) { it.getString(1) }
                if (found.isNotEmpty()) warn("${found.size} $de nicht übernommen: ${found.joinToString(", ")}", "${found.size} $en not taken over: ${found.joinToString(", ")}")
            }
            report("SELECT CONCAT(TRIGGER_NAME, ' (', EVENT_OBJECT_TABLE, ')') FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA = ? ORDER BY 1", "Trigger", "trigger(s)")
            report("SELECT ROUTINE_NAME FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = ? ORDER BY 1", "Funktion(en)/Prozedur(en)", "function(s)/procedure(s)")
            report("SELECT EVENT_NAME FROM information_schema.EVENTS WHERE EVENT_SCHEMA = ? ORDER BY 1", "Event(s)", "event(s)")
        }
    }

    /**
     * MySQL's text of an expression, as people write it: without the quotes it puts around every name (where the
     * name needs none), without character set introducers (`_utf8mb4'x'`) and without the database in front of names.
     */
    internal fun cleanExpression(sql: String, schema: String?, database: Database = Database.MYSQL): String {
        val naming = DialectConfig.of(database).naming
        val tokens = SqlTokens.tokenize(sql, mysql = true)
        val out = StringBuilder()
        var at = 0
        var k = 0
        while (k < tokens.size) {
            val t = tokens[k]
            val next = tokens.getOrNull(k + 1)
            when {
                // `db`.`table`.`column` → table.column
                t.kind == Token.Kind.QUOTED && t.name == schema && next?.isSymbol(".") == true && tokens.getOrNull(k + 2)?.kind == Token.Kind.QUOTED -> {
                    out.append(sql, at, t.start)
                    at = next.end
                    k += 2
                    continue
                }
                t.kind == Token.Kind.WORD && INTRODUCER.matches(t.text) && next?.kind == Token.Kind.STRING && next.start == t.end -> {
                    out.append(sql, at, t.start)
                    at = t.end
                }
                t.kind == Token.Kind.QUOTED && t.text.startsWith("`") -> {
                    out.append(sql, at, t.start).append(naming.quote(t.name))
                    at = t.end
                }
            }
            k++
        }
        return out.append(sql, at, sql.length).toString().trim()
    }

    /**
     * `information_schema` writes defaults, check clauses, generation and index expressions as if inside a string
     * (`_utf8mb4\'x\'`); view definitions it does not.
     */
    internal fun unescape(text: String) = text.replace(Regex("""\\(.)"""), "$1")

    /**
     * The default stays unset: `NO ACTION` in MySQL, `RESTRICT` in MariaDB (which reports a missing action as
     * `RESTRICT` and leaves it out of the dump; InnoDB treats both alike).
     */
    private fun action(rule: String?, mariadb: Boolean) = ReferentialAction.parse(rule.orEmpty())
        ?.takeIf { it != (if (mariadb) ReferentialAction.RESTRICT else ReferentialAction.NO_ACTION) }

    /** Name MySQL gives a unique key or the index of a foreign key without a name: its first column, possibly with `_2` … */
    internal fun generatedKeyName(name: String, firstColumn: String) = Regex("${Regex.escape(firstColumn)}(_\\d+)?", RegexOption.IGNORE_CASE).matches(name)

    /**
     * `tinyint(1)` is what MySQL and MariaDB make of `boolean`. MariaDB writes display widths; the default ones
     * (`int(11)`, `bigint(20) unsigned` …) go, as the type means the same without them.
     */
    internal fun type(columnType: String, mariadb: Boolean = false): String {
        if (columnType.equals("tinyint(1)", ignoreCase = true)) return "boolean"
        if (!mariadb) return columnType
        val m = Regex("""(?i)(tinyint|smallint|mediumint|int|bigint)\((\d+)\)( unsigned)?""").matchEntire(columnType) ?: return columnType
        val (base, width, unsigned) = m.destructured
        val default = (if (unsigned.isEmpty()) DISPLAY_WIDTH else UNSIGNED_DISPLAY_WIDTH)[base.lowercase()]
        return if (width.toInt() == default) base + unsigned else columnType
    }

    private val DISPLAY_WIDTH = mapOf("tinyint" to 4, "smallint" to 6, "mediumint" to 9, "int" to 11, "bigint" to 20)
    private val UNSIGNED_DISPLAY_WIDTH = mapOf("tinyint" to 3, "smallint" to 5, "mediumint" to 8, "int" to 10, "bigint" to 20)

    /** A default value of a numeric column is a number, not a string (MySQL reports `'0.00'` for `DEFAULT 0`). */
    internal fun numeric(type: String) = (DialectConfig.of(Database.MYSQL).typeSystem.classify(type) as? org.ermaster2.dialect.TypeCheck.Known)?.base in NUMERIC + "boolean"

    private val INTRODUCER = Regex("_[A-Za-z0-9]+")
    private val NUMERIC = setOf("tinyint", "smallint", "mediumint", "int", "bigint", "decimal", "float", "double", "bit")

    private data class Relation(val name: String, val type: String, val comment: String, val engine: String?, val createOptions: String, val collation: String?)

    private data class ColumnRow(
        val name: String, val type: String, val nullable: Boolean, val default: String?, val extra: String, val comment: String,
        val collation: String?, val generation: String, val dataType: String,
    )

    private data class KeyRow(
        val index: String, val unique: Boolean, val column: String?, val descending: Boolean, val prefix: Boolean, val type: String,
        val comment: String, val expression: String?,
    )

    /** [columnLevel]: MariaDB column check, named after its column. */
    private data class CheckRow(val name: String, val clause: String, val enforced: Boolean, val columnLevel: Boolean = false)

    private data class ForeignKeyRow(
        val name: String, val column: String, val parentSchema: String, val parentTable: String, val parentColumn: String,
        val onUpdate: String?, val onDelete: String?,
    )

    private class ForeignKey(val name: String, val rows: List<ForeignKeyRow>) {
        val columns get() = rows.map { it.column }
    }

    /** A table read so far, with what its foreign keys need. */
    private class ReadTable(val table: Table, val foreignKeys: List<ForeignKey> = emptyList(), val uniqueSets: List<Set<String>> = emptyList())
}
