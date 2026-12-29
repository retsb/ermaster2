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
import org.ermaster2.model.Txt
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import java.sql.Connection
import java.sql.Driver
import java.sql.ResultSet
import java.util.Properties

/**
 * Reads the schemas of a SQL Server database (2019 or later, Azure SQL) from the catalog views (`sys.*`) into a model
 * for SQL Server. Without a choice every schema with tables or views is read; the user's default schema (usually
 * `dbo`) becomes the default schema of the model, tables of other schemas are qualified.
 *
 * Taken over: tables and views with columns (types in the spelling of the configuration, defaults, identity, collations
 * that differ from the database's, comments from the extended property `MS_Description`), primary keys, unique and
 * check constraints, foreign keys with ON DELETE and ON UPDATE, indexes (clustered, unique, DESC, INCLUDE, WHERE, fill
 * factor and other options, comments). SQL Server keeps defaults, checks and filters in its own spelling (`([status]='new')`,
 * `(getdate())`); brackets and the outer parentheses are taken off, `getdate()` becomes `CURRENT_TIMESTAMP` again.
 * Names SQL Server chose itself (`PK__…`, `FK__…`) stay out of the model. A unique constraint or unique index over
 * columns that may be NULL is NULLS NOT DISTINCT, as SQL Server keeps one NULL only. Sequences, triggers, routines,
 * own types, synonyms and other kinds of indexes are reported; computed columns become normal ones.
 */
object SqlServerImporter {

    const val DEFAULT_PORT = 1433

    /**
     * URL of a database on a SQL Server; the connection is encrypted, the server's certificate is not checked (a local
     * or Docker server has a self-signed one).
     */
    fun url(c: ServerConnection): String =
        "jdbc:sqlserver://${c.urlHost}:${c.port};databaseName=${c.database.trim()};encrypt=true;trustServerCertificate=true;loginTimeout=10;applicationName=ERMaster2"

    /** Reads the database of a SQL Server with [driver] (10 s to connect); [schemas] empty: all of them. */
    fun import(connection: ServerConnection, driver: Driver, schemas: List<String> = emptyList()): DbImportResult {
        require(connection.database.isNotBlank()) { Txt.mysqlImporter.noDatabaseGiven }
        val properties = Properties().apply {
            setProperty("user", connection.user)
            setProperty("password", connection.password)
        }
        val jdbc = driver.connect(url(connection), properties) ?: error("${driver.javaClass.name}: no SQL Server driver")
        return jdbc.use { import(it, schemas) }
    }

    /** Reads [schemas] (empty: every schema with tables or views) of an open connection. */
    fun import(connection: Connection, schemas: List<String> = emptyList()): DbImportResult {
        val readOnly = connection.isReadOnly
        connection.isReadOnly = true
        try {
            return Reader(connection, schemas.map { it.trim() }.filter { it.isNotEmpty() }).read()
        } finally {
            connection.isReadOnly = readOnly
        }
    }

    private val config = DialectConfig.of(Database.SQLSERVER)

    /** Names SQL Server gives constraints itself: `PK__customer__3213E83F…`, `FK__tag__parent__693CA210`. */
    private val GENERATED_NAME = Regex("(PK|UQ|FK|CK|DF)__.*__[0-9A-F]{8,}")

    /** A name SQL Server chose itself. */
    internal fun generatedName(name: String) = GENERATED_NAME.matches(name)

    /** The kinds of index the model has. */
    private val INDEX_TYPES = setOf("CLUSTERED", "NONCLUSTERED")

    private class Reader(val db: Connection, val schemas: List<String>) {
        private val warnings = mutableListOf<String>()
        private var nextId = 0
        private fun id(prefix: String) = prefix + ++nextId
        private fun warn(text: String) {
            warnings += text
        }

        private fun <T> query(sql: String, vararg args: Any?, row: (ResultSet) -> T): List<T> =
            db.prepareStatement(sql).use { st ->
                args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
                st.executeQuery().use { rs -> buildList { while (rs.next()) add(row(rs)) } }
            }

        /** Schema ids read, with their names. */
        private lateinit var read: Map<Int, String>
        private lateinit var current: String
        private lateinit var collation: String

        private fun inSchemas(column: String) = "$column IN (${read.keys.joinToString(", ")})"

        private fun qualified(schema: String, name: String) = listOfNotNull(schemaOf(schema), name).joinToString(".")

        /** Messages do not name the user's default schema. */
        private fun schemaOf(schema: String) = if (schema.equals(current, ignoreCase = true)) null else schema

        fun read(): DbImportResult {
            val version = db.metaData.databaseMajorVersion
            require(version >= 15) { Txt.sqlServerImporter.notSupported2019Later(version = db.metaData.databaseProductVersion) }
            current = query("SELECT SCHEMA_NAME()") { it.getString(1) }.single() ?: "dbo"
            collation = query("SELECT CAST(DATABASEPROPERTYEX(DB_NAME(), 'Collation') AS nvarchar(128))") { it.getString(1) }.single().orEmpty()
            val all = query(
                """
                SELECT s.schema_id, s.name FROM sys.schemas s
                WHERE EXISTS (SELECT 1 FROM sys.objects o WHERE o.schema_id = s.schema_id AND o.type IN ('U', 'V') AND o.is_ms_shipped = 0)
                    AND s.name NOT IN ('sys', 'INFORMATION_SCHEMA')
                """.trimIndent(),
            ) { it.getInt(1) to it.getString(2) }
            val allNames = query("SELECT schema_id, name FROM sys.schemas") { it.getInt(1) to it.getString(2) }
            read = if (schemas.isEmpty()) all.toMap() else {
                val chosen = schemas.map { wanted -> allNames.firstOrNull { it.second.equals(wanted, ignoreCase = true) } }
                schemas.filterIndexed { i, _ -> chosen[i] == null }.takeIf { it.isNotEmpty() }?.let { warn(Txt.common.schemaNotFound(schemas = it.joinToString(", "))) }
                chosen.filterNotNull().toMap()
            }
            if (read.isEmpty()) return DbImportResult(Diagram(database = Database.SQLSERVER), warnings)

            val objects = query(
                """
                SELECT o.object_id, o.schema_id, o.name, o.type, m.definition FROM sys.objects o LEFT JOIN sys.sql_modules m ON m.object_id = o.object_id
                WHERE ${inSchemas("o.schema_id")} AND o.type IN ('U', 'V') AND o.is_ms_shipped = 0 ORDER BY 2, 3
                """.trimIndent(),
            ) { Relation(it.getInt(1), read.getValue(it.getInt(2)), it.getString(3), it.getString(4).trim() == "V", it.getString(5)) }
            val ids = objects.joinToString(", ") { it.id.toString() }.ifEmpty { "0" }
            val inObjects = { column: String -> "$column IN ($ids)" }

            val comments = query(
                """
                SELECT class, major_id, minor_id, CAST(value AS nvarchar(max)) FROM sys.extended_properties
                WHERE name = 'MS_Description' AND class IN (1, 7) AND ${inObjects("major_id")}
                """.trimIndent(),
            ) { Triple(it.getInt(1), it.getInt(2), it.getInt(3)) to it.getString(4).orEmpty() }.toMap()
            val identities = query("SELECT object_id, column_id, CAST(seed_value AS bigint), CAST(increment_value AS bigint) FROM sys.identity_columns WHERE ${inObjects("object_id")}") {
                (it.getInt(1) to it.getInt(2)) to (it.getLong(3) to it.getLong(4))
            }.toMap()
            val computed = mutableListOf<String>()
            val ownTypes = mutableListOf<String>()
            val identitySteps = mutableListOf<String>()
            val byId = objects.associateBy { it.id }
            val columns = query(
                """
                SELECT c.object_id, c.column_id, c.name, t.name, t.is_user_defined, TYPE_NAME(c.system_type_id), c.max_length, c.precision, c.scale,
                       c.is_nullable, c.collation_name, c.is_computed, d.definition
                FROM sys.columns c JOIN sys.types t ON t.user_type_id = c.user_type_id
                LEFT JOIN sys.default_constraints d ON d.object_id = c.default_object_id
                WHERE ${inObjects("c.object_id")} ORDER BY c.object_id, c.column_id
                """.trimIndent(),
            ) { rs ->
                val relation = byId.getValue(rs.getInt(1))
                val name = rs.getString(3)
                val where = qualified(relation.schema, relation.name) + "." + name
                if (rs.getBoolean(12)) computed += where
                if (rs.getBoolean(5)) ownTypes += "$where (${rs.getString(4)})"
                val identity = identities[relation.id to rs.getInt(2)]
                if (identity != null && identity != (1L to 1L) && !relation.view) identitySteps += where
                val columnCollation = rs.getString(11)?.takeIf { !it.equals(collation, ignoreCase = true) }
                relation.id to Column(
                    id = id("c"), name = name, type = spell(rs), notNull = !rs.getBoolean(10),
                    default = rs.getString(13)?.let { defaultOf(it) }, collation = columnCollation,
                    comment = comments[Triple(1, relation.id, rs.getInt(2))].orEmpty(),
                    identity = if (identity != null) Identity.AUTOINCREMENT else null,
                ).also { columnIds[relation.id to rs.getInt(2)] = it }
            }.groupBy({ it.first }, { it.second })
            if (computed.isNotEmpty()) warn(Txt.sqlServerImporter.computedColumnsPlain(columns = computed.joinToString(", ")))
            if (identitySteps.isNotEmpty()) warn(Txt.sqlServerImporter.identityStartStepNotTaken(columns = identitySteps.joinToString(", ")))
            if (ownTypes.isNotEmpty()) warn(Txt.common.notTakenOver(count = ownTypes.size, what = Txt.common.ownTypeColumnsKeepType, names = ownTypes.joinToString(", ")))

            val keys = query(
                "SELECT parent_object_id, name, type, is_system_named, unique_index_id FROM sys.key_constraints WHERE ${inObjects("parent_object_id")} ORDER BY name",
            ) { KeyRow(it.getInt(1), it.getString(2), it.getString(3).trim(), it.getBoolean(4), it.getInt(5)) }.groupBy { it.table }
            val checks = query(
                "SELECT parent_object_id, name, definition, is_system_named FROM sys.check_constraints WHERE ${inObjects("parent_object_id")} ORDER BY name",
            ) { it.getInt(1) to CheckConstraint(id("k"), it.getString(2).takeUnless { _ -> it.getBoolean(4) }, modelSql(it.getString(3))) }.groupBy({ it.first }, { it.second })
            val indexes = query(
                """
                SELECT i.object_id, i.index_id, i.name, i.type_desc, i.is_unique, i.is_primary_key, i.is_unique_constraint, i.filter_definition,
                       i.fill_factor, i.is_padded, i.ignore_dup_key, i.allow_row_locks, i.allow_page_locks,
                       (SELECT TOP 1 p.data_compression_desc FROM sys.partitions p WHERE p.object_id = i.object_id AND p.index_id = i.index_id)
                FROM sys.indexes i WHERE ${inObjects("i.object_id")} AND i.type > 0 ORDER BY i.object_id, i.name
                """.trimIndent(),
            ) { rs ->
                IndexRow(
                    rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getString(4), rs.getBoolean(5), rs.getBoolean(6), rs.getBoolean(7),
                    rs.getString(8), options(rs),
                )
            }.groupBy { it.table }
            val indexColumns = query(
                """
                SELECT object_id, index_id, column_id, key_ordinal, is_descending_key, is_included_column FROM sys.index_columns
                WHERE ${inObjects("object_id")} ORDER BY object_id, index_id, key_ordinal, index_column_id
                """.trimIndent(),
            ) { (it.getInt(1) to it.getInt(2)) to IndexColumnRow(it.getInt(3), it.getBoolean(5), it.getBoolean(6)) }.groupBy({ it.first }, { it.second })

            val otherIndexes = mutableListOf<String>()
            val heaps = mutableListOf<String>()
            val readTables = objects.map { r ->
                val cols = columns[r.id].orEmpty()
                val tableComment = comments[Triple(1, r.id, 0)].orEmpty()
                if (r.view) {
                    val table = Table(
                        id = id("t"), name = r.name, bounds = Bounds(0, 0), schema = r.schema, comment = tableComment,
                        columns = cols.map { it.copy(notNull = false, default = null, identity = null, collation = null) },
                        view = ViewDefinition(viewQuery(r.definition.orEmpty())),
                    )
                    return@map ReadTable(r, table, emptyList())
                }
                fun column(columnId: Int) = columnIds.getValue(r.id to columnId)
                var tableColumns = cols
                var primaryKeyName: String? = null
                val uniques = mutableListOf<UniqueConstraint>()
                val uniqueSets = mutableListOf<Set<String>>()
                val keyIndexes = mutableSetOf<Int>()
                val tableIndexes = indexes[r.id].orEmpty()
                for (k in keys[r.id].orEmpty()) {
                    keyIndexes += k.indexId
                    val members = indexColumns[r.id to k.indexId].orEmpty().filter { !it.included }.map { column(it.column) }
                    val name = k.name.takeUnless { k.generated || GENERATED_NAME.matches(k.name) }
                    if (k.type == "PK") {
                        val pk = members.map { it.id }.toSet()
                        tableColumns = inKeyOrder(r.name, tableColumns, members.map { it.id }, ::warn)
                        primaryKeyName = name
                        uniqueSets += pk
                        val clustered = tableIndexes.firstOrNull { it.indexId == k.indexId }?.type == "CLUSTERED"
                        if (!clustered && tableIndexes.none { it.type == "CLUSTERED" }) heaps += qualified(r.schema, r.name)
                    } else {
                        val ids = members.map { it.id }
                        val nullable = members.any { it.isNullable() }
                        val single = members.singleOrNull()
                        if (single != null && !nullable && tableColumns.none { it.id == single.id && it.unique }) {
                            tableColumns = tableColumns.map { if (it.id == single.id) it.copy(unique = true, uniqueName = name) else it }
                        } else {
                            uniques += UniqueConstraint(id("u"), name, ids, nullsNotDistinct = nullable)
                        }
                        uniqueSets += ids.toSet()
                    }
                }
                val modelIndexes = tableIndexes.filter { it.indexId !in keyIndexes }.mapNotNull { i ->
                    if (i.type !in INDEX_TYPES) {
                        otherIndexes += "${qualified(r.schema, r.name)}.${i.name} (${i.type.lowercase()})"
                        return@mapNotNull null
                    }
                    val all = indexColumns[r.id to i.indexId].orEmpty()
                    val elements = all.filter { !it.included }.map { IndexColumn(column(it.column).id, it.descending) }
                    val where = i.filter?.let { modelSql(it) }
                    if (i.unique && where == null && all.filter { !it.included }.any { column(it.column).isNullable() }) uniqueSets += elements.mapNotNull { it.columnId }.toSet()
                    Index(
                        id = id("i"), name = i.name, unique = i.unique,
                        method = if (i.type == "CLUSTERED") "clustered" else null,
                        columns = elements,
                        includeColumnIds = all.filter { it.included }.map { column(it.column).id },
                        where = where,
                        nullsNotDistinct = i.unique && where == null && all.filter { !it.included }.any { column(it.column).isNullable() },
                        comment = comments[Triple(7, r.id, i.indexId)].orEmpty(),
                        options = i.options,
                    )
                }
                val table = Table(
                    id = id("t"), name = r.name, bounds = Bounds(0, 0), schema = r.schema, comment = tableComment,
                    columns = tableColumns, primaryKeyName = primaryKeyName, indexes = modelIndexes, uniqueConstraints = uniques,
                    checkConstraints = checks[r.id].orEmpty(),
                )
                ReadTable(r, table, uniqueSets)
            }
            if (otherIndexes.isNotEmpty()) warn(Txt.sqlServerImporter.otherIndexesNotTaken(count = otherIndexes.size, names = otherIndexes.joinToString(", ")))
            if (heaps.isNotEmpty()) warn(Txt.sqlServerImporter.nonclusteredPrimaryKeyHeap(tables = heaps.joinToString(", ")))
            val relationships = foreignKeys(readTables, inObjects)
            reportOtherObjects()
            return DbImportResult(Diagram(tables = readTables.map { it.table }, relationships = relationships, database = Database.SQLSERVER)
                .withDefaultSchemaOfTables(read.values.firstOrNull { it.equals(current, ignoreCase = true) }), warnings)
        }

        /** Columns by table and column id, as read. */
        private val columnIds = mutableMapOf<Pair<Int, Int>, Column>()

        private fun Column.isNullable() = !notNull && !primaryKey

        /** The options of an index that differ from SQL Server's defaults, in the model's spelling `fillfactor = 90`. */
        private fun options(rs: ResultSet): String = buildList {
            rs.getInt(9).takeIf { it != 0 && it != 100 }?.let { add("fillfactor = $it") }
            if (rs.getBoolean(10)) add("pad_index = on")
            if (rs.getBoolean(11)) add("ignore_dup_key = on")
            if (!rs.getBoolean(12)) add("allow_row_locks = off")
            if (!rs.getBoolean(13)) add("allow_page_locks = off")
            rs.getString(14)?.takeIf { it != "NONE" }?.let { add("data_compression = ${it.lowercase()}") }
        }.joinToString(", ")

        // ------------------------------------------------------------ Foreign keys

        private fun foreignKeys(tables: List<ReadTable>, inObjects: (String) -> String): List<Relationship> {
            val byId = tables.associateBy { it.relation.id }
            val pairs = query(
                "SELECT constraint_object_id, parent_column_id, referenced_column_id FROM sys.foreign_key_columns WHERE ${inObjects("parent_object_id")} ORDER BY constraint_object_id, constraint_column_id",
            ) { it.getInt(1) to (it.getInt(2) to it.getInt(3)) }.groupBy({ it.first }, { it.second })
            return query(
                """
                SELECT object_id, parent_object_id, referenced_object_id, name, is_system_named, delete_referential_action, update_referential_action
                FROM sys.foreign_keys WHERE ${inObjects("parent_object_id")} ORDER BY name
                """.trimIndent(),
            ) { rs -> listOf(rs.getInt(1), rs.getInt(2), rs.getInt(3)) to Triple(rs.getString(4), rs.getBoolean(5), rs.getInt(6) to rs.getInt(7)) }.mapNotNull { (ids, fk) ->
                val (fkId, childId, parentId) = ids
                val (name, generated, actions) = fk
                val child = byId.getValue(childId)
                val parent = byId[parentId]
                if (parent == null) {
                    warn(Txt.sqlServerImporter.foreignKeyNotTakenOver(name = name, childName = qualified(child.relation.schema, child.relation.name)))
                    return@mapNotNull null
                }
                val columns = pairs[fkId].orEmpty().map { (c, p) -> columnIds.getValue(childId to c) to columnIds.getValue(parentId to p) }
                val childIds = columns.map { it.first.id }
                val childColumns = child.table.columns.filter { it.id in childIds }
                Relationship(
                    id = id("r"),
                    name = name.takeUnless { generated || GENERATED_NAME.matches(name) },
                    parentTableId = parent.table.id,
                    childTableId = child.table.id,
                    columns = columns.map { (c, p) -> ColumnPair(c.id, p.id) },
                    onDelete = action(actions.first),
                    onUpdate = action(actions.second),
                    parentCardinality = if (childColumns.all { it.notNull || it.primaryKey }) Cardinality.ONE else Cardinality.ZERO_OR_ONE,
                    childCardinality = if (childIds.toSet() in child.uniqueSets) Cardinality.ZERO_OR_ONE else Cardinality.ZERO_OR_MANY,
                )
            }
        }

        /** 0 NO ACTION (left out, as the export leaves it out), 1 CASCADE, 2 SET NULL, 3 SET DEFAULT. */
        private fun action(code: Int): ReferentialAction? = when (code) {
            1 -> ReferentialAction.CASCADE
            2 -> ReferentialAction.SET_NULL
            3 -> ReferentialAction.SET_DEFAULT
            else -> null
        }

        // ------------------------------------------------------------ Other objects

        private fun reportOtherObjects() {
            fun names(types: String) = query(
                "SELECT s.name, o.name FROM sys.objects o JOIN sys.schemas s ON s.schema_id = o.schema_id WHERE ${inSchemas("o.schema_id")} AND o.type IN ($types) AND o.is_ms_shipped = 0 ORDER BY 1, 2",
            ) { qualified(it.getString(1), it.getString(2)) }
            fun report(found: List<String>, what: String) {
                if (found.isNotEmpty()) warn(Txt.common.notTakenOver(count = found.size, what = what, names = found.joinToString(", ")))
            }
            report(names("'SO'"), Txt.common.sequence)
            report(names("'TR'"), Txt.common.trigger)
            report(names("'FN', 'IF', 'TF', 'P', 'PC', 'FS', 'FT'"), Txt.sqlServerImporter.functionProcedure)
            report(names("'SN'"), Txt.common.synonym)
        }
    }

    /** The type as the configuration spells it, from a row of `sys.columns` with `sys.types` (columns 4 to 9). */
    private fun spell(rs: ResultSet): String {
        val type = rs.getString(4).lowercase()
        val length = rs.getInt(7)
        val precision = rs.getInt(8)
        val scale = rs.getInt(9)
        val written = when (type) {
            "varchar", "char", "varbinary", "binary" -> "$type(${if (length == -1) "max" else length})"
            "nvarchar", "nchar" -> "$type(${if (length == -1) "max" else length / 2})"
            "decimal", "numeric" -> "$type($precision,$scale)"
            "datetime2", "time", "datetimeoffset" -> "$type($scale)"
            "float" -> "float($precision)"
            "vector" -> "vector(${(length - 8) / 4})"
            "timestamp" -> "rowversion"
            else -> if (rs.getBoolean(5)) rs.getString(4) else type
        }
        return typeOf(written)
    }

    /**
     * A type as written in SQL (by the export, SSMS or by hand) in the spelling of the catalog import: lower case,
     * aliases as the built-in type (`integer` → `int`), defaults left out (`datetime2(7)` → `datetime2`, `decimal(18,0)` →
     * `decimal`, `float(53)` → `float`), except for the types that need a length (`varchar(1)`); brackets off.
     */
    fun typeOf(written: String): String {
        val text = StringBuilder()
        for (t in SqlTokens.tokenize(written).filter { !it.isComment }) {
            val piece = if (t.kind == Token.Kind.QUOTED) t.name.lowercase() else t.text.lowercase()
            val glue = text.isNotEmpty() && t.kind != Token.Kind.SYMBOL && text.last() !in "(,."
            if (glue) text.append(' ')
            text.append(piece)
        }
        val type = text.toString().replace(" (", "(")
        val base = type.substringBefore('(').trim()
        val canonical = config.types.aliases[base]?.lowercase() ?: base
        val args = type.substringAfter('(', "").removeSuffix(")").takeIf { '(' in type }
        if (args != null && canonical !in config.types.lengthRequired && config.types.defaultArguments[canonical]?.replace(" ", "") == args) return canonical
        // float(1) to float(24) is real
        if (canonical == "float" && args?.toIntOrNull()?.let { it <= 24 } == true) return "real"
        return if (args == null) canonical else "$canonical($args)"
    }

    /** Index options with SQL Server's default values: left out, as the catalog import leaves them out. */
    private val DEFAULT_OPTIONS = setOf(
        "pad_index = off", "statistics_norecompute = off", "sort_in_tempdb = off", "drop_existing = off", "online = off",
        "allow_row_locks = on", "allow_page_locks = on", "optimize_for_sequential_key = off", "ignore_dup_key = off",
        "fillfactor = 0", "fillfactor = 100", "data_compression = none", "statistics_incremental = off", "resumable = off",
    )

    /** Index options as written (`FILLFACTOR = 90, PAD_INDEX = OFF`) in the spelling of the catalog import: defaults left out. */
    internal fun indexOptions(written: List<String>): String =
        DdlImporter.indexOptions(written).split(", ").filter { it.isNotEmpty() }.map { it.lowercase() }.filter { it !in DEFAULT_OPTIONS }.joinToString(", ")

    /** The query of a view from its `CREATE VIEW … AS …` text. */
    internal fun viewQuery(definition: String): String {
        val tokens = SqlTokens.tokenize(definition).filter { !it.isComment }
        val at = tokens.indexOfFirst { it.isWord("AS") }.takeIf { it >= 0 } ?: return definition.trim()
        return definition.substring(tokens[at].end).trim().removeSuffix(";").trimEnd()
    }

    /**
     * SQL text as SQL Server stores it (defaults, checks, filters) in the model's spelling: outer parentheses off,
     * names in brackets as the export writes them (`[status]` → `status`, `[Order]` → `"Order"`).
     */
    internal fun modelSql(sql: String): String {
        val text = unwrapped(sql)
        val out = StringBuilder()
        var at = 0
        for (t in SqlTokens.tokenize(text)) {
            if (t.kind == Token.Kind.QUOTED && t.text.startsWith("[")) {
                out.append(text, at, t.start).append(config.naming.quote(t.name))
                at = t.end
            }
        }
        return out.append(text, at, text.length).toString()
    }

    /** [sql] without the parentheses SQL Server puts around what it stores: `((1))` → `1`. */
    private fun unwrapped(sql: String): String {
        val tokens = SqlTokens.tokenize(sql)
        // the closing parenthesis of each opening one, found in one pass: a script may nest thousands
        val closing = IntArray(tokens.size) { -1 }
        val open = ArrayDeque<Int>()
        tokens.forEachIndexed { i, t ->
            if (t.isSymbol("(")) open.addLast(i)
            if (t.isSymbol(")")) open.removeLastOrNull()?.let { closing[it] = i }
        }
        var first = 0
        var last = tokens.lastIndex
        while (first < last && closing[first] == last) { first++; last-- }
        return if (first == 0) sql.trim() else sql.substring(tokens[first - 1].end, tokens[last + 1].start).trim()
    }

    /**
     * A default as SQL Server stores it: `('text')` and `(N'text')` become a value, `(getdate())` `CURRENT_TIMESTAMP`,
     * `CONVERT([date],getdate())` `CAST(GETDATE() AS date)`, anything else an expression without its outer parentheses.
     */
    internal fun defaultOf(sql: String): ColumnDefault {
        val types = config.typeSystem
        // the standard expressions in the spelling the export writes; SQL Server's own spelling has brackets
        val standard = (types.standardExpression(unwrapped(sql)) ?: types.standardExpression(modelSql(sql)))?.let { types.expression(it) }
        if (standard != null) return ColumnDefault.Expression(standard)
        val text = modelSql(sql)
        val tokens = SqlTokens.tokenize(text).filter { !it.isComment }
        val string = tokens.singleOrNull()
        if (string?.kind == Token.Kind.STRING && (string.text.startsWith("'") || string.text.startsWith("N'", ignoreCase = true))) return ColumnDefault.Literal(string.name)
        return ColumnDefault.Expression(text)
    }

    private data class Relation(val id: Int, val schema: String, val name: String, val view: Boolean, val definition: String?)

    private data class KeyRow(val table: Int, val name: String, val type: String, val generated: Boolean, val indexId: Int)

    private data class IndexRow(
        val table: Int, val indexId: Int, val name: String, val type: String, val unique: Boolean, val primaryKey: Boolean,
        val uniqueConstraint: Boolean, val filter: String?, val options: String,
    )

    private data class IndexColumnRow(val column: Int, val descending: Boolean, val included: Boolean)

    /** A table read so far, with the column sets that are unique (for the cardinality of foreign keys). */
    private class ReadTable(val relation: Relation, val table: Table, val uniqueSets: List<Set<String>>)
}
