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
 * Reads the schema of an Oracle database (23ai or later) from the data dictionary (`ALL_*` views) into a model for
 * Oracle. A schema is a user: without a choice the current schema of the session is read, and its tables get no
 * schema in the model; tables of other schemas are qualified with the user's name.
 *
 * Taken over: tables, views and materialized views with columns (types in the spelling of the configuration, defaults,
 * identity, virtual columns as free text, comments), primary keys, unique and check constraints (deferrable ones too),
 * foreign keys with ON DELETE, indexes (bitmap, DESC, expressions). Unquoted names come back in lower case, also inside
 * the SQL of views, checks and defaults (see [UpperCaseNames]). Names Oracle chose itself (`SYS_C…`), the `NOT NULL`
 * checks and the indexes of keys stay out of the model. Sequences, triggers, synonyms, routines, types, partitioning
 * and storage clauses are reported or left out.
 */
object OracleImporter {

    const val DEFAULT_PORT = 1521

    /** URL of a database (pluggable database or service) on an Oracle server. */
    fun url(c: ServerConnection): String = "jdbc:oracle:thin:@//${c.urlHost}:${c.port}/${c.database.trim()}"

    /** Reads the database of an Oracle server with [driver] (10 s to connect); [schemas] empty: the user's own. */
    fun import(connection: ServerConnection, driver: Driver, schemas: List<String> = emptyList()): DbImportResult {
        val properties = Properties().apply {
            setProperty("user", connection.user)
            setProperty("password", connection.password)
            setProperty("oracle.net.CONNECT_TIMEOUT", "10000")
        }
        val jdbc = driver.connect(url(connection), properties) ?: error("${driver.javaClass.name}: no Oracle driver")
        return jdbc.use { import(it, schemas) }
    }

    /** Reads [schemas] (empty: the current schema of the session) of an open connection. */
    fun import(connection: Connection, schemas: List<String> = emptyList()): DbImportResult {
        val readOnly = connection.isReadOnly
        connection.isReadOnly = true
        try {
            return Reader(connection, schemas.map { it.trim() }.filter { it.isNotEmpty() }).read()
        } finally {
            connection.isReadOnly = readOnly
        }
    }

    private val config = DialectConfig.of(Database.ORACLE)
    internal val names = UpperCaseNames(config)

    private fun modelName(name: String) = names.modelName(name)
    private fun modelSql(sql: String) = names.modelSql(sql)

    /** Names Oracle gives constraints and indexes itself. */
    private val GENERATED_NAME = Regex("SYS_C\\d+")

    /** The check Oracle stores for a column declared NOT NULL. */
    private val NOT_NULL_CHECK = Regex("\"[^\"]+\" IS NOT NULL")

    /** The index types the model has: plain and bitmap, on columns or expressions. */
    private val INDEX_TYPES = setOf("NORMAL", "BITMAP", "FUNCTION-BASED NORMAL", "FUNCTION-BASED BITMAP")

    private class Reader(val db: Connection, val schemas: List<String>) {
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

        /** Schemas (users) read, as Oracle stores them; [current] gets no schema in the model. */
        private lateinit var read: List<String>
        private lateinit var current: String

        private fun inSchemas(column: String) = "$column IN (${read.joinToString(", ") { "?" }})"

        /** Rows of [sql] for the schemas read, grouped by `owner.table` (the first two columns). */
        private fun <T> perTable(sql: String, row: (ResultSet) -> T): Map<Pair<String, String>, List<T>> =
            query(sql, *read.toTypedArray()) { (it.getString(1) to it.getString(2)) to row(it) }.groupBy({ it.first }, { it.second })

        private fun qualified(owner: String, name: String) = listOfNotNull(schemaOf(owner), modelName(name)).joinToString(".")

        fun read(): DbImportResult {
            val version = db.metaData.databaseMajorVersion
            require(version >= 23) { tr("Oracle $version wird nicht unterstützt (ab 23ai).", "Oracle $version is not supported (23ai or later).") }

            current = query("SELECT SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') FROM dual") { it.getString(1) }.single()
            read = if (schemas.isEmpty()) listOf(current) else {
                val users = query("SELECT username FROM all_users") { it.getString(1) }.toSet()
                val chosen = schemas.map { wanted -> users.firstOrNull { it == wanted || modelName(it) == wanted } ?: wanted }
                (chosen - users).takeIf { it.isNotEmpty() }?.let {
                    warn("Schema nicht gefunden: ${it.joinToString(", ")}", "Schema not found: ${it.joinToString(", ")}")
                }
                chosen.filter { it in users }
            }
            if (read.isEmpty()) return DbImportResult(Diagram(database = Database.ORACLE), warnings)

            val materialized = query("SELECT owner, mview_name, query FROM all_mviews WHERE ${inSchemas("owner")}", *read.toTypedArray()) {
                (it.getString(1) to it.getString(2)) to it.getString(3)
            }.toMap()
            val logs = query("SELECT log_owner, log_table FROM all_mview_logs WHERE ${inSchemas("log_owner")}", *read.toTypedArray()) {
                it.getString(1) to it.getString(2)
            }.toSet()
            val tableRows = query(
                """
                SELECT owner, table_name FROM all_tables
                WHERE ${inSchemas("owner")} AND dropped = 'NO' AND nested = 'NO' AND secondary = 'N' AND (iot_type IS NULL OR iot_type = 'IOT')
                ORDER BY 1, 2
                """.trimIndent(),
                *read.toTypedArray(),
            ) { it.getString(1) to it.getString(2) }
            // the storage of a materialized view is a table of the same name; logs of materialized views are Oracle's own
            val relations = tableRows.filter { it !in materialized && it !in logs }.map { Relation(it.first, it.second, Kind.TABLE) } +
                query("SELECT owner, view_name, text FROM all_views WHERE ${inSchemas("owner")} ORDER BY 1, 2", *read.toTypedArray()) {
                    Relation(it.getString(1), it.getString(2), Kind.VIEW, it.getString(3))
                } +
                materialized.map { (key, sql) -> Relation(key.first, key.second, Kind.MATERIALIZED, sql) }
            if (logs.isNotEmpty()) warn(
                "${logs.size} Protokoll(e) materialisierter Views nicht übernommen: ${logs.joinToString(", ") { qualified(it.first, it.second) }}",
                "${logs.size} materialized view log(s) not taken over: ${logs.joinToString(", ") { qualified(it.first, it.second) }}",
            )

            val comments = query(
                "SELECT owner, table_name, comments FROM all_tab_comments WHERE ${inSchemas("owner")} AND comments IS NOT NULL",
                *read.toTypedArray(),
            ) { (it.getString(1) to it.getString(2)) to it.getString(3) }.toMap() + query(
                "SELECT owner, mview_name, comments FROM all_mview_comments WHERE ${inSchemas("owner")} AND comments IS NOT NULL",
                *read.toTypedArray(),
            ) { (it.getString(1) to it.getString(2)) to it.getString(3) }.toMap()
            val columnComments = query(
                "SELECT owner, table_name, column_name, comments FROM all_col_comments WHERE ${inSchemas("owner")} AND comments IS NOT NULL",
                *read.toTypedArray(),
            ) { Triple(it.getString(1), it.getString(2), it.getString(3)) to it.getString(4) }.toMap()
            val identities = query(
                "SELECT owner, table_name, column_name, generation_type FROM all_tab_identity_cols WHERE ${inSchemas("owner")}",
                *read.toTypedArray(),
            ) { Triple(it.getString(1), it.getString(2), it.getString(3)) to it.getString(4) }.toMap()

            val defaultOnNull = mutableListOf<String>()
            val columns = perTable(
                """
                SELECT owner, table_name, column_name, data_type, data_type_owner, data_length, data_precision, data_scale, char_length,
                       char_used, nullable, virtual_column, default_on_null, vector_info, data_default_vc
                FROM all_tab_cols
                WHERE ${inSchemas("owner")} AND hidden_column = 'NO' AND user_generated = 'YES'
                ORDER BY owner, table_name, column_id
                """.trimIndent(),
            ) { rs ->
                val key = Triple(rs.getString(1), rs.getString(2), rs.getString(3))
                val identity = identities[key]?.let { if (it == "ALWAYS") Identity.ALWAYS else Identity.BY_DEFAULT }
                val virtual = rs.getString(12) == "YES"
                val default = rs.getString(15)?.trim()?.takeIf { it.isNotEmpty() && identity == null }
                if (rs.getString(13) == "YES") defaultOnNull += qualified(key.first, key.second) + "." + modelName(key.third)
                Column(
                    id = id("c"), name = modelName(key.third), type = spell(rs), notNull = rs.getString(11) == "N",
                    default = default?.takeIf { !virtual }?.let { defaultOf(it) },
                    rawConstraint = default?.takeIf { virtual }?.let { "GENERATED ALWAYS AS (${modelSql(it)}) VIRTUAL" }.orEmpty(),
                    comment = columnComments[key].orEmpty(), identity = identity,
                ) to key.third
            }
            if (defaultOnNull.isNotEmpty()) warn(
                "DEFAULT ON NULL bei ${defaultOnNull.joinToString(", ")} als normaler Default übernommen.",
                "DEFAULT ON NULL of ${defaultOnNull.joinToString(", ")} taken over as a plain default.",
            )

            val constraints = perTable(
                """
                SELECT owner, table_name, constraint_name, constraint_type, generated, deferrable, deferred, delete_rule, r_owner,
                       r_constraint_name, search_condition_vc
                FROM all_constraints WHERE ${inSchemas("owner")} AND constraint_type IN ('P', 'U', 'C', 'R') ORDER BY constraint_name
                """.trimIndent(),
            ) {
                ConstraintRow(
                    it.getString(3), it.getString(4), it.getString(5) == "GENERATED NAME", it.getString(6) == "DEFERRABLE",
                    it.getString(7) == "DEFERRED", it.getString(8), it.getString(9)?.let { o -> o to it.getString(10) }, it.getString(11),
                )
            }
            // the columns of every constraint read and of the keys foreign keys reference (also in other schemas)
            val keyColumns = query(
                """
                SELECT owner, constraint_name, column_name FROM all_cons_columns
                WHERE ${inSchemas("owner")} OR (owner, constraint_name) IN (SELECT r_owner, r_constraint_name FROM all_constraints WHERE ${inSchemas("owner")} AND constraint_type = 'R')
                ORDER BY owner, constraint_name, position
                """.trimIndent(),
                *(read + read).toTypedArray(),
            ) { (it.getString(1) to it.getString(2)) to it.getString(3) }.groupBy({ it.first }, { it.second })
            val keyOwners = query(
                "SELECT owner, constraint_name, table_name FROM all_constraints WHERE constraint_type IN ('P', 'U') AND (${inSchemas("owner")} OR (owner, constraint_name) IN (SELECT r_owner, r_constraint_name FROM all_constraints WHERE ${inSchemas("owner")}))",
                *(read + read).toTypedArray(),
            ) { (it.getString(1) to it.getString(2)) to (it.getString(1) to it.getString(3)) }.toMap()
            val keyIndexes = query(
                "SELECT index_owner, index_name FROM all_constraints WHERE ${inSchemas("owner")} AND constraint_type IN ('P', 'U') AND index_name IS NOT NULL",
                *read.toTypedArray(),
            ) { it.getString(1) to it.getString(2) }.toSet()

            val indexRows = perTable(
                """
                SELECT table_owner, table_name, owner, index_name, index_type, uniqueness FROM all_indexes
                WHERE ${inSchemas("table_owner")} AND table_type = 'TABLE' ORDER BY index_name
                """.trimIndent(),
            ) { IndexRow(it.getString(3), it.getString(4), it.getString(5), it.getString(6) == "UNIQUE") }
            val indexColumns = query(
                """
                SELECT c.index_owner, c.index_name, c.column_name, c.descend, e.column_expression
                FROM all_ind_columns c LEFT JOIN all_ind_expressions e
                     ON e.index_owner = c.index_owner AND e.index_name = c.index_name AND e.column_position = c.column_position
                WHERE ${inSchemas("c.table_owner")} ORDER BY c.index_owner, c.index_name, c.column_position
                """.trimIndent(),
                *read.toTypedArray(),
            ) { (it.getString(1) to it.getString(2)) to IndexColumnRow(it.getString(3), it.getString(4) == "DESC", it.getString(5)) }
                .groupBy({ it.first }, { it.second })

            val otherIndexes = mutableListOf<String>()
            val readTables = relations.map { r ->
                val key = r.owner to r.name
                val cols = columns[key].orEmpty()
                val byStored = cols.associate { it.second to it.first }
                fun column(stored: String) = byStored.getValue(stored)
                if (r.kind != Kind.TABLE) {
                    val table = Table(
                        id = id("t"), name = modelName(r.name), bounds = Bounds(0, 0), schema = schemaOf(r.owner), comment = comments[key].orEmpty(),
                        columns = cols.map { it.first.copy(notNull = false, default = null, identity = null, rawConstraint = "") },
                        view = ViewDefinition(modelSql(r.query.orEmpty().trim()), materialized = r.kind == Kind.MATERIALIZED),
                    )
                    return@map ReadTable(r, table, emptyList(), emptyList(), byStored)
                }
                var tableColumns = cols.map { it.first }
                var primaryKeyName: String? = null
                val uniques = mutableListOf<UniqueConstraint>()
                val tableChecks = mutableListOf<CheckConstraint>()
                val uniqueSets = mutableListOf<Set<String>>()
                val foreignKeys = mutableListOf<ConstraintRow>()
                for (c in constraints[key].orEmpty()) {
                    val name = modelName(c.name).takeUnless { c.generated || GENERATED_NAME.matches(c.name) }
                    val members = keyColumns[r.owner to c.name].orEmpty().map { column(it) }
                    when (c.type) {
                        "P" -> {
                            val pk = members.map { it.id }.toSet()
                            tableColumns = tableColumns.map { if (it.id in pk) it.copy(primaryKey = true) else it }
                            primaryKeyName = name
                            uniqueSets += pk
                        }
                        "U" -> {
                            val single = members.singleOrNull()
                            if (single != null && !c.deferrable && tableColumns.none { it.id == single.id && it.unique }) {
                                tableColumns = tableColumns.map { if (it.id == single.id) it.copy(unique = true, uniqueName = name) else it }
                            } else {
                                uniques += UniqueConstraint(id("u"), name, members.map { it.id }, deferrable = c.deferrable, initiallyDeferred = c.deferred)
                            }
                            uniqueSets += members.map { it.id }.toSet()
                        }
                        "C" -> {
                            val condition = c.condition?.trim().orEmpty()
                            if (!(c.generated && NOT_NULL_CHECK.matches(condition))) tableChecks += CheckConstraint(id("k"), name, modelSql(condition))
                        }
                        "R" -> foreignKeys += c
                    }
                }
                val tableIndexes = indexRows[key].orEmpty().filter { i -> (i.owner to i.name) !in keyIndexes }.mapNotNull { i ->
                    if (i.type !in INDEX_TYPES) {
                        if (i.type != "LOB" && !i.type.startsWith("IOT")) otherIndexes += "${qualified(i.owner, i.name)} (${i.type})"
                        return@mapNotNull null
                    }
                    Index(
                        id = id("i"), name = modelName(i.name), unique = i.unique, method = if (i.type.endsWith("BITMAP")) "bitmap" else null,
                        columns = indexColumns[i.owner to i.name].orEmpty().map { ic -> indexColumn(ic, byStored) },
                    )
                }
                val table = Table(
                    id = id("t"), name = modelName(r.name), bounds = Bounds(0, 0), schema = schemaOf(r.owner), comment = comments[key].orEmpty(),
                    columns = tableColumns, primaryKeyName = primaryKeyName, indexes = tableIndexes, uniqueConstraints = uniques, checkConstraints = tableChecks,
                )
                ReadTable(r, table, foreignKeys, uniqueSets, byStored)
            }
            if (otherIndexes.isNotEmpty()) warn(
                "${otherIndexes.size} Index(e) anderer Art nicht übernommen: ${otherIndexes.joinToString(", ")}",
                "${otherIndexes.size} index(es) of another kind not taken over: ${otherIndexes.joinToString(", ")}",
            )
            val relationships = foreignKeys(readTables, keyColumns, keyOwners)
            reportLowerCaseNames(relations.map { it.name } + columns.filterKeys { k -> relations.any { it.owner to it.name == k } }
                .flatMap { (k, cs) -> cs.map { "${k.second}.${it.second}" } })
            reportOtherObjects()
            return DbImportResult(Diagram(tables = readTables.map { it.table }, relationships = relationships, database = Database.ORACLE), warnings)
        }

        /** The current schema of the session stays unset. */
        private fun schemaOf(owner: String) = if (owner == current) null else modelName(owner)

        /**
         * A column of an index; Oracle stores a descending column as an expression of a hidden column (`"CREATED"`),
         * which becomes the column again.
         */
        private fun indexColumn(ic: IndexColumnRow, columns: Map<String, Column>): IndexColumn {
            val expression = ic.expression?.trim() ?: return IndexColumn(columns.getValue(ic.column).id, ic.descending)
            val column = indexedColumn(expression)?.let { columns[it] }
            return if (column != null) IndexColumn(column.id, ic.descending) else IndexColumn(null, ic.descending, modelSql(expression))
        }

        // ------------------------------------------------------------ Foreign keys

        private fun foreignKeys(
            tables: List<ReadTable>, keyColumns: Map<Pair<String, String>, List<String>>, keyOwners: Map<Pair<String, String>, Pair<String, String>>,
        ): List<Relationship> {
            val byRelation = tables.associateBy { it.relation.owner to it.relation.name }
            return tables.flatMap { child ->
                child.foreignKeys.mapNotNull { fk ->
                    val referenced = fk.referenced ?: return@mapNotNull null
                    val childName = qualified(child.relation.owner, child.relation.name)
                    val parent = keyOwners[referenced]?.let { byRelation[it] }
                    if (parent == null) {
                        warn("Fremdschlüssel „${modelName(fk.name)}“ von „$childName“ nicht übernommen: Die referenzierte Tabelle wird nicht importiert (anderes Schema?).",
                            "Foreign key “${modelName(fk.name)}” of “$childName” not taken over: the referenced table is not imported (other schema?).")
                        return@mapNotNull null
                    }
                    val pairs = keyColumns[child.relation.owner to fk.name].orEmpty().zip(keyColumns[referenced].orEmpty())
                        .map { (c, p) -> child.columns.getValue(c) to parent.columns.getValue(p) }
                    val childIds = pairs.map { it.first.id }
                    // the columns as the table holds them (with the primary key flag)
                    val childColumns = child.table.columns.filter { it.id in childIds }
                    Relationship(
                        id = id("r"),
                        name = modelName(fk.name).takeUnless { fk.generated || GENERATED_NAME.matches(fk.name) },
                        parentTableId = parent.table.id,
                        childTableId = child.table.id,
                        columns = pairs.map { (c, p) -> ColumnPair(c.id, p.id) },
                        onDelete = when (fk.deleteRule) {
                            "CASCADE" -> ReferentialAction.CASCADE
                            "SET NULL" -> ReferentialAction.SET_NULL
                            else -> null
                        },
                        parentCardinality = if (childColumns.all { it.notNull || it.primaryKey }) Cardinality.ONE else Cardinality.ZERO_OR_ONE,
                        childCardinality = if (childIds.toSet() in child.uniqueSets) Cardinality.ZERO_OR_ONE else Cardinality.ZERO_OR_MANY,
                    )
                }
            }
        }

        // ------------------------------------------------------------ Names and other objects

        private fun reportLowerCaseNames(stored: List<String>) {
            val found = stored.filter { names.keptLowerCase(it.substringAfterLast('.')) }
            if (found.isNotEmpty()) warn(
                "${found.size} Name(n) in Kleinbuchstaben angelegt: ${found.joinToString(", ")}. Der Export schreibt sie ohne Anführungszeichen; Oracle legt sie dann in Großbuchstaben an.",
                "${found.size} name(s) created in lower case: ${found.joinToString(", ")}. The export writes them unquoted; Oracle then creates them in upper case.",
            )
        }

        private fun reportOtherObjects() {
            fun names(sql: String) = query(sql, *read.toTypedArray()) { qualified(it.getString(1), it.getString(2)) + (it.getString(3)?.let { t -> " (${modelName(t)})" } ?: "") }
            fun report(found: List<String>, de: String, en: String) {
                if (found.isNotEmpty()) warn("${found.size} $de nicht übernommen: ${found.joinToString(", ")}", "${found.size} $en not taken over: ${found.joinToString(", ")}")
            }
            report(names("SELECT sequence_owner, sequence_name, NULL FROM all_sequences WHERE ${inSchemas("sequence_owner")} AND sequence_name NOT LIKE 'ISEQ$$%' ORDER BY 1, 2"),
                "Sequenz(en)", "sequence(s)")
            report(names("SELECT owner, trigger_name, table_name FROM all_triggers WHERE ${inSchemas("owner")} ORDER BY 1, 2"), "Trigger", "trigger(s)")
            report(names("SELECT owner, object_name, NULL FROM all_objects WHERE ${inSchemas("owner")} AND object_type IN ('FUNCTION', 'PROCEDURE', 'PACKAGE') ORDER BY 1, 2"),
                "Funktion(en)/Prozedur(en)/Paket(e)", "function(s)/procedure(s)/package(s)")
            report(names("SELECT owner, type_name, NULL FROM all_types WHERE ${inSchemas("owner")} ORDER BY 1, 2"),
                "eigene(r) Typ(en) (Spalten behalten den Typnamen)", "own type(s) (columns keep the type name)")
            report(names("SELECT owner, synonym_name, NULL FROM all_synonyms WHERE ${inSchemas("owner")} ORDER BY 1, 2"), "Synonym(e)", "synonym(s)")
            report(names("SELECT owner, table_name, NULL FROM all_part_tables WHERE ${inSchemas("owner")} ORDER BY 1, 2"),
                "Partitionierung(en) (nur die Tabelle)", "partitioning(s) (only the table)")
        }
    }

    /** The type as the configuration spells it, from a row of `all_tab_cols` (columns 4 to 14). */
    private fun spell(rs: ResultSet): String {
        val type = rs.getString(4)
        fun int(i: Int) = (rs.getObject(i) as Number?)?.toInt()
        val length = int(6)
        val precision = int(7)
        val scale = int(8)
        val chars = int(9)
        val written = when (type) {
            "NUMBER" -> when {
                precision == null && scale == null -> "number"
                precision == null -> "number(*,$scale)"
                else -> "number($precision,${scale ?: 0})"
            }
            "FLOAT" -> "float(${precision ?: 126})"
            "VARCHAR2", "CHAR" -> "$type($chars${if (rs.getString(10) == "C") " char" else ""})"
            "NVARCHAR2", "NCHAR" -> "$type($chars)"
            "RAW", "UROWID" -> "$type($length)"
            "VECTOR" -> rs.getString(14) ?: "vector"
            else -> if (rs.getString(5) != null && rs.getString(5) != "SYS") modelName(type) else type
        }
        return typeOf(written)
    }

    /**
     * A type as written in SQL (by the export, `DBMS_METADATA` or by hand) in the spelling of the catalog import: lower
     * case, defaults left out (`number(19,0)` → `number(19)`, `timestamp(6)` → `timestamp`, `varchar2(10 byte)` →
     * `varchar2(10)`), `number(*,0)` as `integer`, vectors as `vector(3, float32)`.
     */
    fun typeOf(written: String): String {
        val text = StringBuilder()
        for (t in SqlTokens.tokenize(written).filter { !it.isComment }) {
            val piece = if (t.kind == Token.Kind.QUOTED) t.name else t.text.lowercase()
            val glue = text.isNotEmpty() && t.kind != Token.Kind.SYMBOL && text.last() !in "(,"
            if (glue) text.append(' ')
            text.append(piece)
        }
        var type = text.toString()
        VECTOR.matchEntire(type)?.let { m ->
            val args = m.groupValues[1].split(',').map { it.trim() }.toMutableList()
            if (args.lastOrNull() == "dense") args.removeAt(args.size - 1)
            while (args.lastOrNull() == "*") args.removeAt(args.size - 1)
            return if (args.isEmpty()) "vector" else "vector(${args.joinToString(", ")})"
        }
        for ((pattern, replacement) in SPELLING) type = pattern.replace(type, replacement)
        return type
    }

    /**
     * The column behind an index expression Oracle writes itself: `"CREATED"` for a descending column,
     * `SYS_EXTRACT_UTC("CREATED")` for a column with time zone in a unique index; `null` for other expressions.
     */
    internal fun indexedColumn(expression: String): String? =
        (INDEXED_COLUMN.matchEntire(expression.trim()) ?: UTC_COLUMN.matchEntire(expression.trim()))?.groupValues?.get(1)

    private val INDEXED_COLUMN = Regex("\"([^\"]+)\"")
    private val UTC_COLUMN = Regex("(?i)SYS_EXTRACT_UTC\\(\\s*\"([^\"]+)\"\\s*\\)")

    private val VECTOR = Regex("""vector\((.*)\)""")

    private val SPELLING = listOf(
        Regex("""^number\(\*,0\)$""") to "integer",
        Regex("""^number\(\*\)$""") to "number",
        Regex("""^number\((\d+),0\)$""") to "number($1)",
        Regex("""^float\(126\)$""") to "float",
        Regex("""\((\d+) byte\)""") to "($1)",
        Regex("""^timestamp\(6\)""") to "timestamp",
        Regex("""^interval year\(2\)""") to "interval year",
        Regex("""^interval day\(2\)""") to "interval day",
        Regex("""to second\(6\)$""") to "to second",
        Regex("""^urowid\(4000\)$""") to "urowid",
    )

    /** `'text'` becomes a value, anything else an expression (names folded back as in [UpperCaseNames.modelSql]). */
    internal fun defaultOf(sql: String): ColumnDefault {
        val tokens = SqlTokens.tokenize(sql).filter { !it.isComment }
        val single = tokens.singleOrNull()
        return if (single?.kind == Token.Kind.STRING && single.text.startsWith("'")) ColumnDefault.Literal(single.name) else ColumnDefault.Expression(modelSql(sql))
    }

    private enum class Kind { TABLE, VIEW, MATERIALIZED }

    private data class Relation(val owner: String, val name: String, val kind: Kind, val query: String? = null)

    private data class ConstraintRow(
        val name: String, val type: String, val generated: Boolean, val deferrable: Boolean, val deferred: Boolean, val deleteRule: String?,
        val referenced: Pair<String, String>?, val condition: String?,
    )

    private data class IndexRow(val owner: String, val name: String, val type: String, val unique: Boolean)

    private data class IndexColumnRow(val column: String, val descending: Boolean, val expression: String?)

    /** A table read so far, with what its foreign keys need; [columns] by the name Oracle stores. */
    private class ReadTable(
        val relation: Relation, val table: Table, val foreignKeys: List<ConstraintRow>, val uniqueSets: List<Set<String>>, val columns: Map<String, Column>,
    )
}
