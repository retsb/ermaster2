package org.ermaster2.dbimport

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
import org.ermaster2.model.Policy
import org.ermaster2.model.PolicyCommand
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import java.sql.Connection
import java.sql.Driver
import java.sql.ResultSet
import java.util.Properties

/**
 * Reads the schema of a PostgreSQL database (version 12 or later) from the system catalog into a model for PostgreSQL.
 *
 * Taken over: tables, views and materialized views with columns (types in the usual short spelling, defaults,
 * identity, serial, generated columns, collation, comments), primary, unique, check and exclusion constraints,
 * foreign keys, indexes (method, expressions, operator classes, DESC, INCLUDE, WHERE, NULLS NOT DISTINCT, WITH), table
 * options (`WITH (…)`, `PARTITION BY`). Names PostgreSQL chose itself (`orders_pkey`, `orders_customer_id_fkey` …)
 * stay unset in the model, so that the export leaves the choice to PostgreSQL again. Objects of extensions are
 * left out; triggers, functions, own types, sequences of their own, partitions with their row-level security are reported.
 * The connection is read-only.
 */
object PostgresImporter {

    /** The extension every database has. */
    internal const val LANGUAGE_EXTENSION = "plpgsql"

    const val DEFAULT_PORT = 5432

    fun url(c: ServerConnection): String = "jdbc:postgresql://${c.urlHost}:${c.port}/${c.database}"

    /** Connects with [driver] (10 s timeout), reads [schemas] (empty: all but the system schemas) and disconnects. */
    fun import(connection: ServerConnection, driver: Driver, schemas: List<String> = emptyList()): DbImportResult {
        val properties = Properties().apply {
            setProperty("user", connection.user)
            setProperty("password", connection.password)
            setProperty("connectTimeout", "10")
            setProperty("ApplicationName", "ERMaster2")
        }
        val jdbc = driver.connect(url(connection), properties) ?: error("${driver.javaClass.name}: no PostgreSQL driver")
        return jdbc.use { import(it, schemas) }
    }

    fun import(connection: Connection, schemas: List<String> = emptyList()): DbImportResult {
        val readOnly = connection.isReadOnly
        val autoCommit = connection.autoCommit
        connection.autoCommit = false
        connection.isReadOnly = true
        try {
            return Reader(connection, schemas.map { it.trim() }.filter { it.isNotEmpty() }).read()
        } finally {
            connection.rollback()
            connection.isReadOnly = readOnly
            connection.autoCommit = autoCommit
        }
    }

    private class Reader(val db: Connection, val schemas: List<String>) {
        private val warnings = mutableListOf<String>()
        private var nextId = 0
        private fun id(prefix: String) = prefix + ++nextId
        private fun warn(text: String) {
            warnings += text
        }

        private fun <T> query(sql: String, vararg args: Any?, row: (ResultSet) -> T): List<T> =
            db.prepareStatement(sql).use { st ->
                args.forEachIndexed { i, a ->
                    when (a) {
                        is List<*> -> st.setArray(i + 1, db.createArrayOf("text", a.toTypedArray()))
                        else -> st.setObject(i + 1, a)
                    }
                }
                st.executeQuery().use { rs -> buildList { while (rs.next()) add(row(rs)) } }
            }

        /** Condition on a namespace alias `n`: the chosen schemas, or all but the system schemas. */
        private val schemaFilter = if (schemas.isNotEmpty()) "n.nspname = ANY (?)" else
            "n.nspname NOT IN ('pg_catalog', 'information_schema') AND n.nspname NOT LIKE 'pg\\_toast%' AND n.nspname NOT LIKE 'pg\\_temp\\_%'"
        private val schemaArgs: Array<Any?> = if (schemas.isNotEmpty()) arrayOf(schemas) else emptyArray()

        /** Not a member of an extension. */
        private fun notExtension(oid: String, catalog: String) =
            "NOT EXISTS (SELECT 1 FROM pg_depend e WHERE e.objid = $oid AND e.classid = '$catalog'::regclass AND e.deptype = 'e')"

        fun read(): DbImportResult {
            val version = query("SELECT current_setting('server_version_num')::int") { it.getInt(1) }.single()
            require(version >= 120000) {
                Txt.postgresImporter.postgresqlNotSupportedVersion12(version = version / 10000)
            }
            if (schemas.isNotEmpty()) {
                val existing = query("SELECT nspname FROM pg_namespace n WHERE $schemaFilter", *schemaArgs) { it.getString(1) }.toSet()
                (schemas - existing).takeIf { it.isNotEmpty() }?.let {
                    warn(Txt.common.schemaNotFound(schemas = it.joinToString(", ")))
                }
            }
            val relations = query(
                """
                SELECT c.oid, n.nspname, c.relname, c.relkind, coalesce(obj_description(c.oid, 'pg_class'), ''), c.relispartition,
                       array_to_string(c.reloptions, ', '), c.relpersistence, CASE WHEN c.relkind = 'p' THEN pg_get_partkeydef(c.oid) END,
                       EXISTS (SELECT 1 FROM pg_inherits i WHERE i.inhrelid = c.oid),
                       c.relrowsecurity, c.relforcerowsecurity
                FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE c.relkind IN ('r', 'p', 'v', 'm') AND $schemaFilter AND ${notExtension("c.oid", "pg_class")}
                ORDER BY n.nspname, c.relname
                """.trimIndent(),
                *schemaArgs,
            ) { Relation(it.getLong(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5), it.getBoolean(6), it.getString(7), it.getString(8), it.getString(9), it.getBoolean(10), it.getBoolean(11), it.getBoolean(12)) }

            val partitions = relations.filter { it.isPartition }
            if (partitions.isNotEmpty()) warn(Txt.postgresImporter.partitionNotTakenOverOnly(partitionsCount = partitions.size, names = partitions.joinToString(", ") { it.qualified }),)
            relations.filter { it.inherits && !it.isPartition }.forEach {
                warn(Txt.postgresImporter.tableInheritsAnotherTableInherits(qualified = it.qualified))
            }
            relations.filter { it.persistence == "u" }.forEach {
                warn(Txt.postgresImporter.tableUnloggedNotTakenOver(qualified = it.qualified))
            }

            val read = relations.filter { !it.isPartition }.map { r -> if (r.kind == "v" || r.kind == "m") ReadRelation(r, view(r)) else table(r) }
            val byOid = read.associateBy { it.relation.oid }
            val relationships = read.filter { !it.table.isView }.flatMap { foreignKeys(it, byOid) }
            reportOtherObjects()
            val extensions = extensions()
            return DbImportResult(Diagram(tables = read.map { it.table }, relationships = relationships, database = Database.POSTGRESQL, extensions = extensions).withDefaultSchemaOfTables(searchPath.firstOrNull()), warnings)
        }

        // ------------------------------------------------------------ Tables

        private fun columns(r: Relation): List<Pair<Int, Column>> = query(
            """
            SELECT a.attnum, a.attname, format_type(a.atttypid, a.atttypmod), a.attnotnull, pg_get_expr(d.adbin, d.adrelid),
                   a.attidentity, a.attgenerated, coalesce(col_description(a.attrelid, a.attnum), ''),
                   CASE WHEN a.attcollation <> t.typcollation THEN (SELECT co.collname FROM pg_collation co WHERE co.oid = a.attcollation) END,
                   EXISTS (SELECT 1 FROM pg_depend s JOIN pg_class sc ON sc.oid = s.objid
                           WHERE s.refobjid = a.attrelid AND s.refobjsubid = a.attnum AND s.classid = 'pg_class'::regclass
                             AND sc.relkind = 'S' AND s.deptype = 'a')
            FROM pg_attribute a JOIN pg_type t ON t.oid = a.atttypid
                 LEFT JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
            WHERE a.attrelid = ? AND a.attnum > 0 AND NOT a.attisdropped
            ORDER BY a.attnum
            """.trimIndent(),
            r.oid,
        ) { rs ->
            var type = shortType(rs.getString(3))
            var default = rs.getString(5)
            val generated = rs.getString(7).orEmpty()
            var raw = ""
            when {
                generated == "s" || generated == "v" -> {
                    raw = "GENERATED ALWAYS AS (${stripParentheses(default.orEmpty())}) ${if (generated == "s") "STORED" else "VIRTUAL"}"
                    default = null
                }
                // serial: integer with a default from a sequence that belongs to the column
                // or one named as `serial` names it
                default?.startsWith("nextval(") == true && type in SERIAL && (rs.getBoolean(10) || namedAsSerial(r, rs.getString(2), default)) -> {
                    type = SERIAL.getValue(type)
                    default = null
                }
            }
            rs.getInt(1) to Column(
                id = id("c"), name = rs.getString(2), type = type, notNull = rs.getBoolean(4),
                default = default?.let { defaultOf(it) },
                rawConstraint = raw,
                collation = rs.getString(9),
                comment = rs.getString(8),
                identity = when (rs.getString(6)) {
                    "a" -> Identity.ALWAYS
                    "d" -> Identity.BY_DEFAULT
                    else -> null
                },
            )
        }

        /** Sequences without an owner that became part of a `serial` column (`schema.name`). */
        private val adoptedSequences = mutableSetOf<String>()

        /** Schemas PostgreSQL finds without a qualifier; the first one is the current schema. */
        private val searchPath: List<String> by lazy { query("SELECT unnest(current_schemas(false))") { it.getString(1) } }

        private fun namedAsSerial(r: Relation, column: String, default: String): Boolean {
            val sequence = NEXTVAL.matchEntire(default)?.groupValues?.get(1)?.replace("\"", "") ?: return false
            val name = serialSequence(r.name, column)
            // without a schema it is the one of the search path
            if (sequence != "${r.schema}.$name" && !(sequence == name && r.schema in searchPath)) return false
            adoptedSequences += "${r.schema}.$name"
            return true
        }

        private fun table(r: Relation): ReadRelation {
            val numbered = columns(r)
            var columns = numbered.map { it.second }
            val byNumber = numbered.toMap()
            fun ids(numbers: List<Int>) = numbers.mapNotNull { byNumber[it]?.id }

            val constraints = query(
                """
                SELECT conname, contype, conkey, confrelid, confkey, confupdtype, confdeltype, condeferrable, condeferred,
                       pg_get_constraintdef(oid, true)
                FROM pg_constraint WHERE conrelid = ? AND contype IN ('p', 'u', 'c', 'f', 'x')
                ORDER BY conname
                """.trimIndent(),
                r.oid,
            ) {
                ConstraintRow(
                    it.getString(1), it.getString(2), numbers(it, 3), it.getLong(4), numbers(it, 5),
                    it.getString(6), it.getString(7), it.getBoolean(8), it.getBoolean(9), it.getString(10),
                )
            }
            var primaryKeyName: String? = null
            val uniqueConstraints = mutableListOf<UniqueConstraint>()
            val checks = mutableListOf<CheckConstraint>()
            val raw = mutableListOf<String>()
            val uniqueSets = mutableListOf<Set<String>>()
            for (c in constraints) {
                val names = c.columns.mapNotNull { byNumber[it]?.name }
                when (c.type) {
                    "p" -> {
                        val pk = ids(c.columns).toSet()
                        columns = inKeyOrder(r.name, columns, ids(c.columns), ::warn)
                        primaryKeyName = c.name.takeUnless { it == "${r.name}_pkey" }
                        uniqueSets += pk
                    }
                    "u" -> {
                        val nullsNotDistinct = "NULLS NOT DISTINCT" in c.definition
                        val name = c.name.takeUnless { generatedName(it, r.name, names, "key") }
                        val column = c.columns.singleOrNull()?.let { byNumber[it] }
                        if (column != null && !nullsNotDistinct && !c.deferrable && columns.none { it.id == column.id && it.unique }) {
                            columns = columns.map { if (it.id == column.id) it.copy(unique = true, uniqueName = name) else it }
                        } else {
                            uniqueConstraints += UniqueConstraint(id("u"), name, ids(c.columns), nullsNotDistinct, c.deferrable, c.deferred)
                        }
                        uniqueSets += ids(c.columns).toSet()
                    }
                    "c" -> {
                        val expression = stripParentheses(c.definition.removePrefix("CHECK").trim().removeSuffix("NOT VALID").trim())
                        checks += CheckConstraint(id("k"), c.name.takeUnless { generatedName(it, r.name, null, "check") }, expression)
                    }
                    "x" -> raw += "CONSTRAINT ${quote(c.name)} ${c.definition}"
                }
            }
            val table = Table(
                id = id("t"), name = r.name, bounds = Bounds(0, 0), schema = r.schema,
                comment = r.comment, columns = columns, primaryKeyName = primaryKeyName,
                indexes = indexes(r, byNumber), uniqueConstraints = uniqueConstraints, checkConstraints = checks,
                rawConstraints = raw,
                rawOptions = listOfNotNull(r.partitionKey?.let { "PARTITION BY $it" }, r.options?.takeIf { it.isNotBlank() }?.let { "WITH ($it)" }).joinToString(" "),
                rowSecurity = RowSecurity(r.rowSecurity, r.rowSecurityForced, policies(r)),
            )
            return ReadRelation(r, table, constraints.filter { it.type == "f" }, byNumber, uniqueSets)
        }

        private fun indexes(r: Relation, columns: Map<Int, Column>): List<Index> {
            val rows = query(
                """
                SELECT i.indexrelid, ic.relname, i.indisunique, am.amname, i.indnatts, i.indnkeyatts, i.indkey::int2[], i.indoption::int2[],
                       (SELECT array_agg(NOT o.opcdefault ORDER BY k.n) FROM unnest(i.indclass::oid[]) WITH ORDINALITY k(oid, n) JOIN pg_opclass o ON o.oid = k.oid),
                       (SELECT array_agg(o.opcname ORDER BY k.n) FROM unnest(i.indclass::oid[]) WITH ORDINALITY k(oid, n) JOIN pg_opclass o ON o.oid = k.oid),
                       pg_get_expr(i.indpred, i.indrelid), coalesce(obj_description(i.indexrelid, 'pg_class'), ''), pg_get_indexdef(i.indexrelid),
                       ic.reloptions
                FROM pg_index i JOIN pg_class ic ON ic.oid = i.indexrelid JOIN pg_am am ON am.oid = ic.relam
                WHERE i.indrelid = ? AND NOT EXISTS (SELECT 1 FROM pg_constraint c WHERE c.conindid = i.indexrelid AND c.conrelid = i.indrelid AND c.contype IN ('p', 'u', 'x'))
                ORDER BY ic.relname
                """.trimIndent(),
                r.oid,
            ) { rs ->
                val oid = rs.getLong(1)
                val keys = numbers(rs, 7)
                val options = numbers(rs, 8)

                @Suppress("UNCHECKED_CAST")
                val ownClass = (rs.getArray(9)?.array as Array<Any?>?).orEmpty().map { it == true }

                @Suppress("UNCHECKED_CAST")
                val classNames = (rs.getArray(10)?.array as Array<Any?>?).orEmpty().map { it as String }
                val keyCount = rs.getInt(6)
                val elements = (0 until keyCount).map { k ->
                    val attnum = keys[k]
                    val opclass = classNames.getOrNull(k)?.takeIf { ownClass.getOrNull(k) == true }
                    val descending = (options.getOrElse(k) { 0 } and 1) != 0
                    if (attnum != 0) IndexColumn(columns[attnum]?.id, descending, operatorClass = opclass)
                    else IndexColumn(null, descending, expression = indexElement(oid, k + 1), operatorClass = opclass)
                }
                // PostgreSQL writes COLLATE and NULLS FIRST/LAST only where they differ from the usual ones
                val definition = rs.getString(13)
                val code = SqlTokens.tokenize(definition)
                val open = (code.indexOfFirst { it.isWord("USING") } until code.size).first { code[it].isSymbol("(") }
                val lost = SqlTokens.splitTopLevel(code.subList(open + 1, SqlTokens.closing(code, open)))
                    .filter { DdlImporter.losesOrdering(it, usualCollation = null, nullsHigh = true) }
                if (lost.isNotEmpty()) {
                    warn(Txt.common.indexOrderingNotTakenOver(
                        index = rs.getString(2), table = r.qualified, columns = lost.joinToString(", ") { SqlTokens.text(definition, it) },
                    ))
                }
                Index(
                    id = id("i"), name = rs.getString(2), unique = rs.getBoolean(3),
                    method = rs.getString(4).takeUnless { it == "btree" },
                    columns = elements,
                    includeColumnIds = keys.drop(keyCount).take(rs.getInt(5) - keyCount).mapNotNull { columns[it]?.id },
                    where = rs.getString(11),
                    nullsNotDistinct = " NULLS NOT DISTINCT" in rs.getString(13),
                    comment = rs.getString(12),
                    options = DdlImporter.indexOptions((rs.getArray(14)?.array as Array<*>?).orEmpty().map { it.toString() }),
                )
            }
            return rows
        }

        /** Text of an expression element of an index (without DESC, operator class or collation). */
        private fun indexElement(index: Long, position: Int): String =
            stripParentheses(query("SELECT pg_get_indexdef(?, ?, true)", index, position) { it.getString(1) }.single())

        // ------------------------------------------------------------ Row-level security

        /** Roles the policies name. */
        private val policyRoles = sortedSetOf<String>()

        private fun policies(r: Relation): List<Policy> = query(
            """
            SELECT p.polname, p.polcmd, p.polpermissive, pg_get_expr(p.polqual, p.polrelid, true), pg_get_expr(p.polwithcheck, p.polrelid, true),
                   ARRAY(SELECT o.rolname::text FROM pg_roles o WHERE o.oid = ANY (p.polroles) ORDER BY 1), coalesce(obj_description(p.oid, 'pg_policy'), '')
            FROM pg_policy p WHERE p.polrelid = ? ORDER BY p.polname
            """.trimIndent(),
            r.oid,
        ) { rs ->
            Policy(
                id = id("p"), name = rs.getString(1),
                command = when (rs.getString(2)) {
                    "r" -> PolicyCommand.SELECT
                    "a" -> PolicyCommand.INSERT
                    "w" -> PolicyCommand.UPDATE
                    "d" -> PolicyCommand.DELETE
                    else -> PolicyCommand.ALL
                },
                // no role: everyone
                roles = (rs.getArray(6).array as Array<*>).map { it.toString() }.also { policyRoles += it },
                restrictive = !rs.getBoolean(3),
                using = stripParentheses(rs.getString(4).orEmpty()), check = stripParentheses(rs.getString(5).orEmpty()),
                comment = rs.getString(7),
            )
        }

        // ------------------------------------------------------------ Views

        private fun view(r: Relation): Table {
            val (invoker, others) = r.options?.split(", ").orEmpty().filter { it.isNotBlank() }.partition { it.startsWith("security_invoker=") }
            if (others.isNotEmpty()) warn(Txt.common.viewOptionsNotTakenOver(view = r.qualified, options = others.joinToString(", ")))
            val sql = query("SELECT pg_get_viewdef(?::oid, true)", r.oid) { it.getString(1) }.single().trim().removeSuffix(";").trimEnd()
            return Table(
                id = id("t"), name = r.name, bounds = Bounds(0, 0), schema = r.schema, comment = r.comment,
                columns = columns(r).map { it.second.copy(notNull = false, default = null) },
                view = ViewDefinition(sql, materialized = r.kind == "m", securityInvoker = invoker.any { postgresTrue(it.substringAfter('=')) }),
            )
        }

        // ------------------------------------------------------------ Foreign keys

        private fun foreignKeys(child: ReadRelation, tables: Map<Long, ReadRelation>): List<Relationship> = child.foreignKeys.mapNotNull { fk ->
            val parent = tables[fk.parent]
            if (parent == null || parent.table.isView) {
                warn(Txt.common.foreignKeyNotTakenOver(fkName = fk.name, qualified = child.relation.qualified))
                return@mapNotNull null
            }
            val childColumns = fk.columns.map { child.columns.getValue(it) }
            val parentColumns = fk.parentColumns.map { parent.columns.getValue(it) }
            Relationship(
                id = id("r"),
                name = fk.name.takeUnless { generatedName(it, child.relation.name, childColumns.map { c -> c.name }, "fkey") },
                parentTableId = parent.table.id,
                childTableId = child.table.id,
                columns = childColumns.zip(parentColumns) { c, p -> ColumnPair(c.id, p.id) },
                onUpdate = action(fk.onUpdate),
                onDelete = action(fk.onDelete),
                parentCardinality = if (childColumns.all { c -> child.table.columns.first { it.id == c.id }.notNull }) Cardinality.ONE else Cardinality.ZERO_OR_ONE,
                childCardinality = if (childColumns.map { it.id }.toSet() in child.uniqueSets) Cardinality.ZERO_OR_ONE else Cardinality.ZERO_OR_MANY,
            )
        }

        // ------------------------------------------------------------ What is not taken over

        private fun reportOtherObjects() {
            fun names(sql: String) = query(sql, *schemaArgs) { it.getString(1) }
            fun report(found: List<String>, what: String) {
                if (found.isNotEmpty()) warn(Txt.common.notTakenOver(count = found.size, what = what, names = found.joinToString(", ")))
            }
            report(
                names("SELECT n.nspname || '.' || t.tgname || ' (' || c.relname || ')' FROM pg_trigger t JOIN pg_class c ON c.oid = t.tgrelid JOIN pg_namespace n ON n.oid = c.relnamespace WHERE NOT t.tgisinternal AND $schemaFilter ORDER BY 1"), Txt.common.trigger,
            )
            report(
                names("SELECT n.nspname || '.' || p.proname FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace WHERE $schemaFilter AND ${notExtension("p.oid", "pg_proc")} ORDER BY 1"), Txt.common.functionProcedure,
            )
            report(
                names(
                    """
                    SELECT n.nspname || '.' || t.typname FROM pg_type t JOIN pg_namespace n ON n.oid = t.typnamespace
                    WHERE t.typtype IN ('e', 'd', 'c', 'r') AND (t.typtype <> 'c' OR (SELECT relkind FROM pg_class WHERE oid = t.typrelid) = 'c')
                      AND $schemaFilter AND ${notExtension("t.oid", "pg_type")} ORDER BY 1
                    """.trimIndent(),
                ), Txt.common.ownTypeColumnsKeepType,
            )
            report(
                names(
                    """
                    SELECT n.nspname || '.' || c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                    WHERE c.relkind = 'S' AND $schemaFilter AND ${notExtension("c.oid", "pg_class")}
                      AND NOT EXISTS (SELECT 1 FROM pg_depend d WHERE d.objid = c.oid AND d.classid = 'pg_class'::regclass AND d.deptype IN ('a', 'i'))
                    ORDER BY 1
                    """.trimIndent(),
                ) - adoptedSequences, Txt.common.standaloneSequence,
            )
            val secured = names("SELECT n.nspname || '.' || c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE c.relispartition AND (c.relrowsecurity OR c.relforcerowsecurity) AND $schemaFilter AND ${notExtension("c.oid", "pg_class")} ORDER BY 1")
            if (secured.isNotEmpty()) warn(Txt.common.rowLevelSecurityNotTakenOver(count = secured.size, names = secured.joinToString(", ")))
            report(
                names("SELECT n.nspname || '.' || p.polname || ' (' || c.relname || ')' FROM pg_policy p JOIN pg_class c ON c.oid = p.polrelid JOIN pg_namespace n ON n.oid = c.relnamespace WHERE c.relispartition AND $schemaFilter AND ${notExtension("c.oid", "pg_class")} ORDER BY 1"), Txt.common.rowLevelSecurityPolicy,
            )
            policyRoles.filter { !it.startsWith("pg_") }.takeIf { it.isNotEmpty() }?.let { warn(Txt.common.policyRolesMustExist(names = it.joinToString(", "))) }
        }

        /**
         * The extensions the tables, indexes, constraints and views read here depend on: through a type, an operator class, a
         * function … The others installed in the database are only reported (monitoring tools and the like).
         */
        private fun extensions(): List<String> {
            val used = query(
                """
                WITH relation AS (
                    -- an index of an extension's table is no member of the extension itself
                    SELECT c.oid FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace LEFT JOIN pg_index i ON i.indexrelid = c.oid
                    WHERE $schemaFilter AND ${notExtension("coalesce(i.indrelid, c.oid)", "pg_class")}
                ), needed AS (
                    SELECT d.refclassid AS class, d.refobjid AS object FROM pg_depend d JOIN relation r ON d.classid = 'pg_class'::regclass AND d.objid = r.oid
                    UNION SELECT d.refclassid, d.refobjid FROM pg_depend d JOIN pg_constraint c ON d.classid = 'pg_constraint'::regclass AND d.objid = c.oid JOIN relation r ON r.oid = c.conrelid
                    UNION SELECT d.refclassid, d.refobjid FROM pg_depend d JOIN pg_attrdef a ON d.classid = 'pg_attrdef'::regclass AND d.objid = a.oid JOIN relation r ON r.oid = a.adrelid
                    UNION SELECT d.refclassid, d.refobjid FROM pg_depend d JOIN pg_rewrite w ON d.classid = 'pg_rewrite'::regclass AND d.objid = w.oid JOIN relation r ON r.oid = w.ev_class
                    -- the element type of an array
                    UNION SELECT 'pg_type'::regclass, t.typelem FROM pg_attribute a JOIN relation r ON r.oid = a.attrelid JOIN pg_type t ON t.oid = a.atttypid WHERE t.typelem <> 0
                )
                SELECT DISTINCT x.extname FROM pg_extension x
                JOIN pg_depend e ON e.refclassid = 'pg_extension'::regclass AND e.refobjid = x.oid AND e.deptype = 'e'
                JOIN needed ON needed.class = e.classid AND needed.object = e.objid
                ORDER BY 1
                """.trimIndent(),
                *schemaArgs,
            ) { it.getString(1) }
            val installed = query("SELECT x.extname, n.nspname FROM pg_extension x JOIN pg_namespace n ON n.oid = x.extnamespace ORDER BY 1") { it.getString(1) to it.getString(2) }
            // what a used one needs itself comes with it (the export writes CASCADE)
            val requires = query(
                "SELECT x.extname, y.extname FROM pg_depend d JOIN pg_extension x ON x.oid = d.objid JOIN pg_extension y ON y.oid = d.refobjid " +
                    "WHERE d.classid = 'pg_extension'::regclass AND d.refclassid = 'pg_extension'::regclass",
            ) { it.getString(1) to it.getString(2) }
            val needed = used.toMutableSet()
            while (needed.addAll(requires.filter { it.first in needed }.map { it.second })) Unit
            installed.filter { (name, schema) -> name in needed && schema != "public" && schema != "pg_catalog" }
                .forEach { (name, schema) -> warn(Txt.common.extensionSchemaNotTakenOver(name = name, schema = schema)) }
            val unused = installed.map { it.first } - needed - LANGUAGE_EXTENSION
            if (unused.isNotEmpty()) warn(Txt.postgresImporter.unusedExtensionNotTakenOver(count = unused.size, names = unused.joinToString(", ")))
            return used - LANGUAGE_EXTENSION
        }

        private fun numbers(rs: ResultSet, column: Int): List<Int> =
            (rs.getArray(column)?.array as Array<*>?).orEmpty().map { (it as Number).toInt() }
    }

    /** `NO ACTION` is the default and stays unset. */
    private fun action(code: String?) = when (code) {
        "r" -> ReferentialAction.RESTRICT
        "c" -> ReferentialAction.CASCADE
        "n" -> ReferentialAction.SET_NULL
        "d" -> ReferentialAction.SET_DEFAULT
        else -> null
    }

    /**
     * Name PostgreSQL gives a constraint without a name: `table_col1_col2_key`, `table_col_fkey`, `table_col_check`,
     * possibly with a number against duplicates; for checks the column is optional ([columns] `null`).
     */
    internal fun generatedName(name: String, table: String, columns: List<String>?, suffix: String): Boolean {
        val stem = if (columns == null) Regex.escape(table) + "(_.+)?" else Regex.escape((listOf(table) + columns).joinToString("_"))
        return Regex("${stem}_$suffix\\d*").matches(name)
    }

    /** Name PostgreSQL gives the sequence of a `serial` column. */
    internal fun serialSequence(table: String, column: String) = "${table}_${column}_seq"

    private val NEXTVAL = Regex("""nextval\('([^']+)'::regclass\)""")
    private val SERIAL = mapOf("smallint" to "smallserial", "integer" to "serial", "bigint" to "bigserial")

    /** The usual short spelling of what `format_type` writes out, e.g. `character varying(32)` → `varchar(32)`. */
    internal fun shortType(type: String): String = type
        .replace(Regex("""^character varying\b"""), "varchar")
        .replace(Regex("""^character\b"""), "char")
        .replace(Regex("""^(timestamp|time)(\(\d+\))? without time zone"""), "$1$2")
        .replace(Regex("""^bit varying\b"""), "varbit")

    /** `'text'::type` and `'text'` become a value, anything else an expression (as PostgreSQL wrote it). */
    internal fun defaultOf(sql: String): ColumnDefault {
        val tokens = SqlTokens.tokenize(sql)
        val string = tokens.firstOrNull()?.takeIf { it.kind == Token.Kind.STRING } ?: return ColumnDefault.Expression(sql)
        // a cast to a type name only: 'medium'::character varying, '{}'::text[]
        val castOnly = tokens.size >= 3 && tokens[1].isSymbol("::") && tokens.drop(2).all {
            it.kind == Token.Kind.WORD || it.kind == Token.Kind.NUMBER || it.kind == Token.Kind.QUOTED || it.text in setOf("(", ")", ",", ".")
        }
        return if (tokens.size == 1 || castOnly) ColumnDefault.Literal(string.name) else ColumnDefault.Expression(sql)
    }

    private fun stripParentheses(sql: String) = SqliteImporter.stripParentheses(sql)

    private fun quote(name: String) =
        if (Regex("[a-z_][a-z0-9_$]*").matches(name)) name else "\"" + name.replace("\"", "\"\"") + "\""

    private data class Relation(
        val oid: Long, val schema: String, val name: String, val kind: String, val comment: String, val isPartition: Boolean,
        val options: String?, val persistence: String, val partitionKey: String?, val inherits: Boolean, val rowSecurity: Boolean, val rowSecurityForced: Boolean,
    ) {
        val qualified get() = "$schema.$name"
    }

    private data class ConstraintRow(
        val name: String, val type: String, val columns: List<Int>, val parent: Long, val parentColumns: List<Int>,
        val onUpdate: String?, val onDelete: String?, val deferrable: Boolean, val deferred: Boolean, val definition: String,
    )

    /** A relation read so far, with what its foreign keys need. */
    private class ReadRelation(
        val relation: Relation,
        val table: Table,
        val foreignKeys: List<ConstraintRow> = emptyList(),
        val columns: Map<Int, Column> = emptyMap(),
        val uniqueSets: List<Set<String>> = emptyList(),
    )
}

/** A boolean option as PostgreSQL reads it: also `t`, `tr`, `y` …; it keeps the text as it was written. */
internal fun postgresTrue(value: String): Boolean = value.lowercase().let { it in setOf("on", "1") || (it.isNotEmpty() && ("true".startsWith(it) || "yes".startsWith(it))) }
