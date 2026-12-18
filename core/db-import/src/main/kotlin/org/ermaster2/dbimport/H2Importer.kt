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
import java.nio.file.Path
import java.sql.Connection
import java.sql.Driver
import java.sql.ResultSet
import java.util.Properties

/**
 * Reads the schema of an H2 database (version 2.3 or later) from `INFORMATION_SCHEMA` into a model for H2: a database
 * file, opened read-only (H2 leaves it unchanged, also while an application has it open), or an H2 server over TCP.
 *
 * Taken over: tables and views with columns (types in the spelling of the configuration, arrays as `type array`,
 * `enum(…)`, `geometry(type, srid)`, defaults, identity, generated columns and `ON UPDATE` as free text, comments),
 * primary keys, unique and check constraints, foreign keys, indexes (HASH, SPATIAL, DESC, NULLS NOT DISTINCT,
 * comments). H2 stores unquoted names in upper case: a name that an unquoted lower-case name gives comes back in lower
 * case, also inside the SQL of views, checks and defaults. Names H2 chose itself (`CONSTRAINT_1A`) and the indexes it
 * adds for constraints stay out of the model. Materialized views have no query in the catalog; domains, sequences,
 * triggers, routines, synonyms and constants are reported.
 */
object H2Importer {

    const val DEFAULT_PORT = 9092

    /** Read-only, and never creates a database where none is (`IFEXISTS`). */
    private const val READ_ONLY = ";ACCESS_MODE_DATA=r;IFEXISTS=TRUE"

    /** URL of a database file: the path without H2's `.mv.db` ending. */
    fun url(file: Path): String = "jdbc:h2:" + file.toAbsolutePath().toString().removeSuffix(".mv.db") + READ_ONLY

    /** URL of a database on an H2 server; [ServerConnection.database] is its name or path on the server. */
    fun url(c: ServerConnection): String = "jdbc:h2:tcp://${c.urlHost}:${c.port}/${c.database.trim()}$READ_ONLY"

    /** Reads the database file [file] with [driver]; [schemas] empty: all. */
    fun import(file: Path, user: String, password: String, driver: Driver, schemas: List<String> = emptyList()): DbImportResult =
        import(url(file), user, password, driver, schemas)

    /** Reads the database of an H2 server with [driver] (10 s timeout); [schemas] empty: all. */
    fun import(connection: ServerConnection, driver: Driver, schemas: List<String> = emptyList()): DbImportResult =
        import(url(connection), connection.user, connection.password, driver, schemas)

    private fun import(url: String, user: String, password: String, driver: Driver, schemas: List<String>): DbImportResult {
        val properties = Properties().apply {
            setProperty("user", user)
            setProperty("password", password)
            setProperty("NETWORK_TIMEOUT", "10000")
        }
        val jdbc = driver.connect(url, properties) ?: error("${driver.javaClass.name}: no H2 driver")
        return jdbc.use { import(it, schemas) }
    }

    /** Reads [schemas] (empty: all but `INFORMATION_SCHEMA`) of an open connection. */
    fun import(connection: Connection, schemas: List<String> = emptyList()): DbImportResult {
        val readOnly = connection.isReadOnly
        connection.isReadOnly = true
        try {
            return Reader(connection, schemas.map { it.trim() }.filter { it.isNotEmpty() }).read()
        } finally {
            connection.isReadOnly = readOnly
        }
    }

    private val config = DialectConfig.of(Database.H2)
    private val plain = Regex(config.identifiers.plain)

    /**
     * The model's name for a name H2 stores: `CUSTOMER` becomes `customer`, because the export writes `customer`
     * unquoted and H2 stores it in upper case again. Other names stay as they are and are quoted by the export.
     */
    internal fun modelName(name: String): String {
        val lower = name.lowercase()
        return if (name == name.uppercase() && lower.matches(plain) && name !in config.identifiers.reserved) lower else name
    }

    /** A name H2 keeps in lower case (quoted when created): the export writes it unquoted, so H2 would store it in upper case. */
    private fun keptLowerCase(name: String) = name.matches(plain) && name.uppercase() !in config.identifiers.reserved

    /** SQL text as H2 writes it, with `"NAME"` as `name` wherever [modelName] folds the name. */
    internal fun modelSql(sql: String): String {
        val tokens = SqlTokens.tokenize(sql)
        val out = StringBuilder()
        var at = 0
        for (t in tokens) {
            if (t.kind != Token.Kind.QUOTED || !t.text.startsWith("\"")) continue
            val folded = modelName(t.name)
            if (folded == t.name) continue
            out.append(sql, at, t.start).append(folded)
            at = t.end
        }
        return out.append(sql, at, sql.length).toString()
    }

    private val GENERATED_CONSTRAINT = Regex("CONSTRAINT_[0-9A-F]+")

    /** Lengths H2 reports for a type declared without one. */
    private const val NO_LENGTH = 1_000_000_000L
    private const val NO_LOB_LENGTH = Long.MAX_VALUE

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

        /** Schemas read: the chosen ones (given as in the model, e.g. `shop`), or all but `INFORMATION_SCHEMA`. */
        private lateinit var read: List<String>

        private fun inSchemas(column: String) = "$column IN (${read.joinToString(", ") { "?" }})"

        /** Rows of [sql] for the schemas read, grouped by `schema.table` (the first two columns). */
        private fun <T> perTable(sql: String, row: (ResultSet) -> T): Map<Pair<String, String>, List<T>> =
            query(sql, *read.toTypedArray()) { (it.getString(1) to it.getString(2)) to row(it) }.groupBy({ it.first }, { it.second })

        fun read(): DbImportResult {
            val version = query("SELECT H2VERSION()") { it.getString(1) }.single()
            val (major, minor) = version.split('.').let { (it.getOrNull(0)?.toIntOrNull() ?: 0) to (it.getOrNull(1)?.toIntOrNull() ?: 0) }
            require(major > 2 || major == 2 && minor >= 3) { tr("H2 $version wird nicht unterstützt (ab Version 2.3).", "H2 $version is not supported (version 2.3 or later).") }

            val existing = query("SELECT SCHEMA_NAME FROM INFORMATION_SCHEMA.SCHEMATA WHERE SCHEMA_NAME <> 'INFORMATION_SCHEMA' ORDER BY 1") { it.getString(1) }
            read = if (schemas.isEmpty()) existing else {
                val chosen = schemas.map { wanted -> existing.firstOrNull { modelName(it) == wanted || it == wanted } ?: wanted }
                (chosen - existing.toSet()).takeIf { it.isNotEmpty() }?.let {
                    warn("Schema nicht gefunden: ${it.joinToString(", ")}", "Schema not found: ${it.joinToString(", ")}")
                }
                chosen.filter { it in existing }
            }
            if (read.isEmpty()) return DbImportResult(Diagram(database = Database.H2), warnings)

            val relations = query(
                "SELECT TABLE_SCHEMA, TABLE_NAME, TABLE_TYPE, REMARKS, TABLE_CLASS FROM INFORMATION_SCHEMA.TABLES WHERE ${inSchemas("TABLE_SCHEMA")} ORDER BY 1, 2",
                *read.toTypedArray(),
            ) { Relation(it.getString(1), it.getString(2), it.getString(3), it.getString(4).orEmpty(), it.getString(5).orEmpty()) }
            // the storage of a materialized view is a table named after it: MV$1
            val materialized = relations.filter { it.isMaterialized }.map { it.schema to it.name }.toSet()
            val storage = relations.filter { r -> r.type == "BASE TABLE" && materialized.any { (s, n) -> s == r.schema && Regex(Regex.escape(n) + "\\$\\d+").matches(r.name) } }
            val others = relations.filter { it.type != "BASE TABLE" && it.type != "VIEW" }
            if (others.isNotEmpty()) warn(
                "${others.size} Tabelle(n) anderer Art nicht übernommen: ${others.joinToString(", ") { "${it.qualified} (${it.type})" }}",
                "${others.size} table(s) of another kind not taken over: ${others.joinToString(", ") { "${it.qualified} (${it.type})" }}",
            )
            val wanted = relations - storage.toSet() - others.toSet()

            val types = TypeReader()
            val columns = perTable(
                """
                SELECT TABLE_SCHEMA, TABLE_NAME, COLUMN_NAME, IS_NULLABLE, COLUMN_DEFAULT, IS_IDENTITY, IDENTITY_GENERATION, IS_GENERATED,
                       GENERATION_EXPRESSION, COLUMN_ON_UPDATE, REMARKS, DOMAIN_SCHEMA, DOMAIN_NAME, DTD_IDENTIFIER, ${TypeInfo.COLUMNS}
                FROM INFORMATION_SCHEMA.COLUMNS WHERE ${inSchemas("TABLE_SCHEMA")} ORDER BY TABLE_SCHEMA, TABLE_NAME, ORDINAL_POSITION
                """.trimIndent(),
            ) { rs ->
                val domain = rs.getString(13)
                val type = if (domain != null) modelName(domain) else types.spell(rs.getString(1), rs.getString(2), rs.getString(14), TypeInfo.of(rs, 15))
                val generated = rs.getString(8) == "ALWAYS"
                val raw = listOfNotNull(
                    rs.getString(9)?.takeIf { generated }?.let { "GENERATED ALWAYS AS (${modelSql(it)})" },
                    rs.getString(10)?.let { "ON UPDATE ${modelSql(it)}" },
                ).joinToString(" ")
                Column(
                    id = id("c"), name = modelName(rs.getString(3)), type = type, notNull = rs.getString(4) == "NO",
                    default = rs.getString(5)?.takeIf { !generated }?.let { defaultOf(it) },
                    rawConstraint = raw, comment = rs.getString(11).orEmpty(),
                    identity = if (rs.getString(6) == "YES") (if (rs.getString(7) == "ALWAYS") Identity.ALWAYS else Identity.BY_DEFAULT) else null,
                ).let { Triple(it, domain, rs.getString(3)) }
            }
            val domains = columns.values.flatten().mapNotNull { it.second }.distinct()
            if (domains.isNotEmpty()) warn(
                "${domains.size} Domain(s) nicht übernommen (Spalten behalten den Namen als Typ): ${domains.joinToString(", ")}",
                "${domains.size} domain(s) not taken over (columns keep the name as type): ${domains.joinToString(", ")}",
            )

            val constraints = perTable(
                """
                SELECT TABLE_SCHEMA, TABLE_NAME, CONSTRAINT_NAME, CONSTRAINT_TYPE, NULLS_DISTINCT, INDEX_SCHEMA, INDEX_NAME
                FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS WHERE ${inSchemas("TABLE_SCHEMA")} ORDER BY CONSTRAINT_NAME
                """.trimIndent(),
            ) { ConstraintRow(it.getString(3), it.getString(4), it.getString(5) == "NO") }
            val keyColumns = query(
                """
                SELECT CONSTRAINT_SCHEMA, CONSTRAINT_NAME, COLUMN_NAME, POSITION_IN_UNIQUE_CONSTRAINT
                FROM INFORMATION_SCHEMA.KEY_COLUMN_USAGE WHERE ${inSchemas("CONSTRAINT_SCHEMA")} ORDER BY CONSTRAINT_SCHEMA, CONSTRAINT_NAME, ORDINAL_POSITION
                """.trimIndent(),
                *read.toTypedArray(),
            ) { (it.getString(1) to it.getString(2)) to (it.getString(3) to it.getObject(4) as Number?) }.groupBy({ it.first }, { it.second })
            val checks = query(
                "SELECT CONSTRAINT_SCHEMA, CONSTRAINT_NAME, CHECK_CLAUSE FROM INFORMATION_SCHEMA.CHECK_CONSTRAINTS WHERE ${inSchemas("CONSTRAINT_SCHEMA")}",
                *read.toTypedArray(),
            ) { (it.getString(1) to it.getString(2)) to it.getString(3) }.toMap()
            val indexes = perTable(
                """
                SELECT TABLE_SCHEMA, TABLE_NAME, INDEX_NAME, INDEX_TYPE_NAME, NULLS_DISTINCT, REMARKS
                FROM INFORMATION_SCHEMA.INDEXES WHERE ${inSchemas("TABLE_SCHEMA")} AND IS_GENERATED = FALSE ORDER BY INDEX_NAME
                """.trimIndent(),
            ) { IndexRow(it.getString(3), it.getString(4), it.getString(5) == "NO", it.getString(6).orEmpty()) }
            val indexColumns = query(
                """
                SELECT INDEX_SCHEMA, INDEX_NAME, COLUMN_NAME, ORDERING_SPECIFICATION
                FROM INFORMATION_SCHEMA.INDEX_COLUMNS WHERE ${inSchemas("INDEX_SCHEMA")} ORDER BY INDEX_SCHEMA, INDEX_NAME, ORDINAL_POSITION
                """.trimIndent(),
                *read.toTypedArray(),
            ) { (it.getString(1) to it.getString(2)) to (it.getString(3) to (it.getString(4) == "DESC")) }.groupBy({ it.first }, { it.second })
            val viewSql = query(
                "SELECT TABLE_SCHEMA, TABLE_NAME, VIEW_DEFINITION FROM INFORMATION_SCHEMA.VIEWS WHERE ${inSchemas("TABLE_SCHEMA")}",
                *read.toTypedArray(),
            ) { (it.getString(1) to it.getString(2)) to it.getString(3) }.toMap()

            val readTables = wanted.map { r ->
                val key = r.schema to r.name
                val cols = columns[key].orEmpty().map { it.first }
                val byName = cols.associateBy { it.name }
                fun column(name: String) = byName.getValue(modelName(name))
                if (r.type == "VIEW") {
                    val sql = viewSql[key]?.let { modelSql(it.trim()) }
                    if (sql == null) warn(
                        "Materialisierte View „${r.qualified}“: H2 gibt ihre Abfrage nicht heraus; bitte im Modell eintragen.",
                        "Materialized view “${r.qualified}”: H2 does not give out its query; please enter it in the model.",
                    )
                    val table = Table(
                        id = id("t"), name = modelName(r.name), bounds = Bounds(0, 0), schema = schemaOf(r.schema), comment = r.comment,
                        columns = cols.map { it.copy(notNull = false, default = null, identity = null, rawConstraint = "") },
                        view = ViewDefinition(sql.orEmpty(), materialized = r.isMaterialized),
                    )
                    return@map ReadTable(r, table, emptyList(), emptyList())
                }
                var tableColumns = cols
                var primaryKeyName: String? = null
                val uniques = mutableListOf<UniqueConstraint>()
                val tableChecks = mutableListOf<CheckConstraint>()
                val uniqueSets = mutableListOf<Set<String>>()
                val foreignKeys = mutableListOf<ConstraintRow>()
                for (c in constraints[key].orEmpty()) {
                    val name = modelName(c.name).takeUnless { GENERATED_CONSTRAINT.matches(c.name) }
                    val members = keyColumns[r.schema to c.name].orEmpty().map { column(it.first) }
                    when (c.type) {
                        "PRIMARY KEY" -> {
                            val pk = members.map { it.id }.toSet()
                            tableColumns = tableColumns.map { if (it.id in pk) it.copy(primaryKey = true) else it }
                            primaryKeyName = name
                            uniqueSets += pk
                        }
                        "UNIQUE" -> {
                            val single = members.singleOrNull()
                            if (single != null && !c.nullsNotDistinct && tableColumns.none { it.id == single.id && it.unique }) {
                                tableColumns = tableColumns.map { if (it.id == single.id) it.copy(unique = true, uniqueName = name) else it }
                            } else {
                                uniques += UniqueConstraint(id("u"), name, members.map { it.id }, c.nullsNotDistinct)
                            }
                            uniqueSets += members.map { it.id }.toSet()
                        }
                        "CHECK" -> checks[r.schema to c.name]?.let { tableChecks += CheckConstraint(id("k"), name, modelSql(it)) }
                        "FOREIGN KEY" -> foreignKeys += c
                    }
                }
                val tableIndexes = indexes[key].orEmpty().map { i ->
                    val words = i.type.split(' ')
                    Index(
                        id = id("i"), name = modelName(i.name), unique = "UNIQUE" in words,
                        method = when {
                            "HASH" in words -> "hash"
                            "SPATIAL" in words -> "spatial"
                            else -> null
                        },
                        columns = indexColumns[r.schema to i.name].orEmpty().map { (col, desc) -> IndexColumn(column(col).id, desc) },
                        nullsNotDistinct = "UNIQUE" in words && i.nullsNotDistinct,
                        comment = i.comment,
                    )
                }
                val table = Table(
                    id = id("t"), name = modelName(r.name), bounds = Bounds(0, 0), schema = schemaOf(r.schema), comment = r.comment,
                    columns = tableColumns, primaryKeyName = primaryKeyName, indexes = tableIndexes, uniqueConstraints = uniques,
                    checkConstraints = tableChecks,
                )
                ReadTable(r, table, foreignKeys, uniqueSets)
            }
            val relationships = foreignKeys(readTables, keyColumns)
            reportLowerCaseNames(wanted.map { it.name } + columns.filterKeys { k -> wanted.any { it.schema to it.name == k } }
                .flatMap { (k, cs) -> cs.map { "${k.second}.${it.third}" } })
            reportOtherObjects()
            return DbImportResult(Diagram(tables = readTables.map { it.table }, relationships = relationships, database = Database.H2), warnings)
        }

        /** `PUBLIC` is the default schema and stays unset. */
        private fun schemaOf(schema: String) = modelName(schema).takeUnless { it == config.identifiers.defaultSchema }

        // ------------------------------------------------------------ Foreign keys

        private fun foreignKeys(tables: List<ReadTable>, keyColumns: Map<Pair<String, String>, List<Pair<String, Number?>>>): List<Relationship> {
            if (tables.none { it.foreignKeys.isNotEmpty() }) return emptyList()
            val referential = query(
                """
                SELECT r.CONSTRAINT_SCHEMA, r.CONSTRAINT_NAME, r.UNIQUE_CONSTRAINT_SCHEMA, r.UNIQUE_CONSTRAINT_NAME, r.UPDATE_RULE, r.DELETE_RULE,
                       u.TABLE_SCHEMA, u.TABLE_NAME
                FROM INFORMATION_SCHEMA.REFERENTIAL_CONSTRAINTS r
                     JOIN INFORMATION_SCHEMA.TABLE_CONSTRAINTS u ON u.CONSTRAINT_SCHEMA = r.UNIQUE_CONSTRAINT_SCHEMA AND u.CONSTRAINT_NAME = r.UNIQUE_CONSTRAINT_NAME
                WHERE ${inSchemas("r.CONSTRAINT_SCHEMA")}
                """.trimIndent(),
                *read.toTypedArray(),
            ) { (it.getString(1) to it.getString(2)) to Referential(it.getString(3) to it.getString(4), it.getString(5), it.getString(6), it.getString(7) to it.getString(8)) }
                .toMap()
            val byRelation = tables.associateBy { it.relation.schema to it.relation.name }
            return tables.flatMap { child ->
                child.foreignKeys.mapNotNull { fk ->
                    val ref = referential[child.relation.schema to fk.name] ?: return@mapNotNull null
                    val parent = byRelation[ref.parentTable]
                    if (parent == null) {
                        warn("Fremdschlüssel „${fk.name}“ von „${child.relation.qualified}“ nicht übernommen: Die referenzierte Tabelle wird nicht importiert (anderes Schema?).",
                            "Foreign key “${fk.name}” of “${child.relation.qualified}” not taken over: the referenced table is not imported (other schema?).")
                        return@mapNotNull null
                    }
                    val parentKey = keyColumns[ref.unique].orEmpty().map { it.first }
                    val pairs = keyColumns[child.relation.schema to fk.name].orEmpty().map { (col, position) ->
                        val parentColumn = parentKey[(position?.toInt() ?: 1) - 1]
                        child.column(col) to parent.column(parentColumn)
                    }
                    val childIds = pairs.map { it.first.id }
                    Relationship(
                        id = id("r"),
                        name = modelName(fk.name).takeUnless { GENERATED_CONSTRAINT.matches(fk.name) },
                        parentTableId = parent.table.id,
                        childTableId = child.table.id,
                        columns = pairs.map { (c, p) -> ColumnPair(c.id, p.id) },
                        onUpdate = action(ref.onUpdate),
                        onDelete = action(ref.onDelete),
                        parentCardinality = if (pairs.all { it.first.notNull }) Cardinality.ONE else Cardinality.ZERO_OR_ONE,
                        childCardinality = if (childIds.toSet() in child.uniqueSets) Cardinality.ZERO_OR_ONE else Cardinality.ZERO_OR_MANY,
                    )
                }
            }
        }

        // ------------------------------------------------------------ Types

        /** Spells column types; array elements and enum values come from their own catalog tables. */
        private inner class TypeReader {
            private val elements: Map<Triple<String, String, String>, TypeInfo> = query(
                """
                SELECT OBJECT_SCHEMA, OBJECT_NAME, COLLECTION_TYPE_IDENTIFIER, DTD_IDENTIFIER, ${TypeInfo.COLUMNS}
                FROM INFORMATION_SCHEMA.ELEMENT_TYPES WHERE ${inSchemas("OBJECT_SCHEMA")} AND OBJECT_TYPE = 'TABLE'
                """.trimIndent(),
                *read.toTypedArray(),
            ) { Triple(it.getString(1), it.getString(2), it.getString(3)) to TypeInfo.of(it, 5).copy(identifier = it.getString(4)) }.toMap()
            private val enums: Map<Triple<String, String, String>, List<String>> = query(
                """
                SELECT OBJECT_SCHEMA, OBJECT_NAME, ENUM_IDENTIFIER, VALUE_NAME
                FROM INFORMATION_SCHEMA.ENUM_VALUES WHERE ${inSchemas("OBJECT_SCHEMA")} AND OBJECT_TYPE = 'TABLE' ORDER BY VALUE_ORDINAL
                """.trimIndent(),
                *read.toTypedArray(),
            ) { Triple(it.getString(1), it.getString(2), it.getString(3)) to it.getString(4) }.groupBy({ it.first }, { it.second })

            fun spell(schema: String, table: String, identifier: String, t: TypeInfo): String = when (t.type) {
                "ARRAY" -> {
                    val element = elements[Triple(schema, table, identifier)]
                    val inner = element?.let { spell(schema, table, it.identifier!!, it) } ?: "varchar"
                    inner + " array" + (t.cardinality?.takeIf { it != 65536L }?.let { "[$it]" } ?: "")
                }
                "ENUM" -> "enum(" + enums[Triple(schema, table, identifier)].orEmpty().joinToString(",") { config.naming.literal(it) } + ")"
                else -> spellPlain(t)
            }
        }

        // ------------------------------------------------------------ Names and other objects

        /**
         * Lower-case names H2 keeps as created (of tables and views, `table.column` for columns): the export would write
         * them unquoted and H2 store them in upper case.
         */
        private fun reportLowerCaseNames(stored: List<String>) {
            val names = stored.filter { keptLowerCase(it.substringAfterLast('.')) }
            if (names.isNotEmpty()) warn(
                "${names.size} Name(n) in Kleinbuchstaben angelegt: ${names.joinToString(", ")}. Der Export schreibt sie ohne Anführungszeichen; H2 legt sie dann in Großbuchstaben an.",
                "${names.size} name(s) created in lower case: ${names.joinToString(", ")}. The export writes them unquoted; H2 then creates them in upper case.",
            )
        }

        private fun reportOtherObjects() {
            fun names(sql: String) = query(sql, *read.toTypedArray()) { it.getString(1) }
            fun report(found: List<String>, de: String, en: String) {
                if (found.isNotEmpty()) warn("${found.size} $de nicht übernommen: ${found.joinToString(", ")}", "${found.size} $en not taken over: ${found.joinToString(", ")}")
            }
            report(names("SELECT SEQUENCE_SCHEMA || '.' || SEQUENCE_NAME FROM INFORMATION_SCHEMA.SEQUENCES WHERE ${inSchemas("SEQUENCE_SCHEMA")} ORDER BY 1"),
                "Sequenz(en)", "sequence(s)")
            report(names("SELECT TRIGGER_SCHEMA || '.' || TRIGGER_NAME || ' (' || EVENT_OBJECT_TABLE || ')' FROM INFORMATION_SCHEMA.TRIGGERS WHERE ${inSchemas("TRIGGER_SCHEMA")} ORDER BY 1"),
                "Trigger", "trigger(s)")
            report(names("SELECT DISTINCT ROUTINE_SCHEMA || '.' || ROUTINE_NAME FROM INFORMATION_SCHEMA.ROUTINES WHERE ${inSchemas("ROUTINE_SCHEMA")} ORDER BY 1"),
                "Funktion(en)/Prozedur(en)", "function(s)/procedure(s)")
            report(names("SELECT SYNONYM_SCHEMA || '.' || SYNONYM_NAME FROM INFORMATION_SCHEMA.SYNONYMS WHERE ${inSchemas("SYNONYM_SCHEMA")} ORDER BY 1"),
                "Synonym(e)", "synonym(s)")
            report(names("SELECT CONSTANT_SCHEMA || '.' || CONSTANT_NAME FROM INFORMATION_SCHEMA.CONSTANTS WHERE ${inSchemas("CONSTANT_SCHEMA")} ORDER BY 1"),
                "Konstante(n)", "constant(s)")
        }
    }

    /** The type as the configuration spells it, from what the catalog says about it (without arrays and enums). */
    private fun spellPlain(t: TypeInfo): String {
        fun length(base: String, unlimited: Long = NO_LENGTH) = if (t.length == null || t.length == unlimited) base else "$base(${t.length})"
        fun precision(base: String, default: Int) = if (t.datetimePrecision == null || t.datetimePrecision == default) base else "$base(${t.datetimePrecision})"
        return when (t.type) {
            "CHARACTER" -> "char(${t.length ?: 1})"
            "CHARACTER VARYING" -> length("varchar")
            "VARCHAR_IGNORECASE" -> length("varchar_ignorecase")
            "CHARACTER LARGE OBJECT" -> length("clob", NO_LOB_LENGTH)
            "BINARY" -> "binary(${t.length ?: 1})"
            "BINARY VARYING" -> length("varbinary")
            "BINARY LARGE OBJECT" -> length("blob", NO_LOB_LENGTH)
            "JSON" -> length("json")
            "JAVA_OBJECT" -> length("java_object")
            "NUMERIC" -> when {
                t.declaredPrecision == null -> "numeric"
                t.declaredScale == null -> "numeric(${t.declaredPrecision})"
                else -> "numeric(${t.declaredPrecision},${t.declaredScale})"
            }
            "DECFLOAT" -> if (t.declaredPrecision == null) "decfloat" else "decfloat(${t.declaredPrecision})"
            "TIME" -> precision("time", 0)
            "TIME WITH TIME ZONE" -> precision("time", 0) + " with time zone"
            "TIMESTAMP" -> precision("timestamp", 6)
            "TIMESTAMP WITH TIME ZONE" -> precision("timestamp", 6) + " with time zone"
            "INTERVAL" -> {
                val fields = t.intervalType.orEmpty().lowercase().split(" to ")
                val leading = t.intervalPrecision?.takeIf { it != 2 }?.let { "(${it})" } ?: ""
                val seconds = t.datetimePrecision?.takeIf { it != 6 && fields.last() == "second" }
                if (fields.size == 1) "interval ${fields[0]}" + when {
                    fields[0] == "second" && (leading.isNotEmpty() || seconds != null) -> "(${t.intervalPrecision ?: 2}${seconds?.let { ", $it" } ?: ""})"
                    else -> leading
                }
                else "interval ${fields[0]}$leading to ${fields[1]}${seconds?.let { "($it)" } ?: ""}"
            }
            "GEOMETRY" -> when {
                t.geometryType == null && t.srid == null -> "geometry"
                else -> "geometry(" + listOfNotNull(t.geometryType?.lowercase() ?: "geometry", t.srid?.toString()).joinToString(",") + ")"
            }
            else -> t.type.lowercase()
        }
    }

    /**
     * A type as written in SQL (by H2's `SCRIPT` or by hand) in the spelling of the catalog import: lower case outside
     * strings, H2's standard names short (`CHARACTER VARYING(20) ARRAY` → `varchar(20) array`), no space after commas.
     */
    internal fun typeOf(written: String): String {
        val text = StringBuilder()
        for (t in SqlTokens.tokenize(written).filter { !it.isComment }) {
            val piece = if (t.kind == Token.Kind.STRING) t.text else t.text.lowercase()
            val glue = text.isNotEmpty() && t.kind != Token.Kind.SYMBOL && text.last() !in "(,["
            if (glue) text.append(' ')
            text.append(piece)
        }
        return LONG_NAMES.entries.fold(text.toString()) { type, (long, short) -> type.replace(Regex("^$long\\b"), short) }
    }

    private val LONG_NAMES = linkedMapOf(
        "character varying" to "varchar", "char varying" to "varchar", "character large object" to "clob", "char large object" to "clob",
        "binary large object" to "blob", "binary varying" to "varbinary", "character" to "char",
    )

    /** `'text'` becomes a value, anything else an expression (names folded back as in [modelSql]). */
    internal fun defaultOf(sql: String): ColumnDefault {
        val tokens = SqlTokens.tokenize(sql)
        val single = tokens.singleOrNull()
        return if (single?.kind == Token.Kind.STRING && single.text.startsWith("'")) ColumnDefault.Literal(single.name) else ColumnDefault.Expression(modelSql(sql))
    }

    /** `NO ACTION` is the default and stays unset; H2 2.3 reports a missing action as `RESTRICT`, which acts the same in H2. */
    private fun action(rule: String?) = when (rule) {
        "CASCADE" -> ReferentialAction.CASCADE
        "SET NULL" -> ReferentialAction.SET_NULL
        "SET DEFAULT" -> ReferentialAction.SET_DEFAULT
        else -> null
    }

    /** What the catalog says about a type, in the columns [COLUMNS] (in `COLUMNS` and `ELEMENT_TYPES`). */
    private data class TypeInfo(
        val type: String, val length: Long?, val declaredPrecision: Int?, val declaredScale: Int?, val datetimePrecision: Int?,
        val intervalType: String?, val intervalPrecision: Int?, val cardinality: Long?, val geometryType: String?, val srid: Int?,
        val identifier: String? = null,
    ) {
        companion object {
            const val COLUMNS = "DATA_TYPE, CHARACTER_MAXIMUM_LENGTH, DECLARED_NUMERIC_PRECISION, DECLARED_NUMERIC_SCALE, DATETIME_PRECISION, " +
                "INTERVAL_TYPE, INTERVAL_PRECISION, MAXIMUM_CARDINALITY, GEOMETRY_TYPE, GEOMETRY_SRID"

            fun of(rs: ResultSet, first: Int): TypeInfo {
                fun long(i: Int) = (rs.getObject(first + i) as Number?)?.toLong()
                fun int(i: Int) = (rs.getObject(first + i) as Number?)?.toInt()
                return TypeInfo(rs.getString(first), long(1), int(2), int(3), int(4), rs.getString(first + 5), int(6), long(7), rs.getString(first + 8), int(9))
            }
        }
    }

    private data class Relation(val schema: String, val name: String, val type: String, val comment: String, val tableClass: String) {
        val qualified get() = "${modelName(schema)}.${modelName(name)}"
        val isMaterialized get() = tableClass.endsWith("MaterializedView")
    }

    private data class ConstraintRow(val name: String, val type: String, val nullsNotDistinct: Boolean)

    private data class IndexRow(val name: String, val type: String, val nullsNotDistinct: Boolean, val comment: String)

    private data class Referential(val unique: Pair<String, String>, val onUpdate: String?, val onDelete: String?, val parentTable: Pair<String, String>)

    /** A table read so far, with what its foreign keys need. */
    private class ReadTable(val relation: Relation, val table: Table, val foreignKeys: List<ConstraintRow>, val uniqueSets: List<Set<String>>) {
        fun column(name: String): Column = table.columns.first { it.name == modelName(name) }
    }
}
