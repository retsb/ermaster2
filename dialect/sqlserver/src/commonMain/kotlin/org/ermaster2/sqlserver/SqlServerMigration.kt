package org.ermaster2.sqlserver

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.edit.MigrationGenerator
import org.ermaster2.edit.MigrationScript.Companion.comment
import org.ermaster2.edit.SchemaDiff
import org.ermaster2.edit.SchemaProperty
import org.ermaster2.edit.SchemaStatements
import org.ermaster2.edit.StepMigration
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import org.ermaster2.sqlserver.SqlServerDdlGenerator.defaultSql
import org.ermaster2.sqlserver.SqlServerDdlGenerator.unicode

/**
 * The migration from one version of a model to another for SQL Server (#202).
 *
 * Everything runs in one transaction that spans the batches; a batch after a failed one would run outside of it, so the script
 * switches the execution off then. A column with another type or nullability must not have any key, index, check or default, so
 * they go first and come again. `IDENTITY` cannot come or go: the table gets a new one with a copy of the rows.
 */
object SqlServerMigration : MigrationGenerator {
    override fun generate(before: Diagram, after: Diagram): String = Migration(before, after).write()
}

/** Computed columns as the export writes them: without what it leaves out, and NOT NULL only where they are stored. */
private fun withoutDerived(d: Diagram): Diagram {
    val config = DialectConfig.of(Database.SQLSERVER)
    return d.copy(tables = d.tables.map { t -> if (t.isView || t.columns.none(config::isComputed)) t else t.copy(columns = t.columns.map { if (config.isComputed(it)) it.copy(notNull = (it.notNull || it.primaryKey) && SqlServerDdlGenerator.persisted(it.rawConstraint) != null, default = null, collation = null, identity = null) else it }) })
}

private class Migration(before: Diagram, after: Diagram) : StepMigration(withoutDerived(before), withoutDerived(after)) {
    override val rollsBack get() = true
    override val typeBlocksKeys get() = true
    override val indexNamesPerSchema get() = false
    private val guard = "IF @@ERROR <> 0 AND @@TRANCOUNT > 0 ROLLBACK TRANSACTION;\nIF @@TRANCOUNT = 0 SET NOEXEC ON;\nGO"
    override val batchEnd get() = "GO\n$guard"

    /** What own SQL runs after one of its own batches has failed must not run outside of the transaction. */
    override fun ownSql(sql: String): String {
        // not a GO in a string; one with a comment behind it counts
        val ends = GO.findAll(words.code(sql)).map { sql.indexOf('\n', it.range.first).let { i -> if (i < 0) sql.length else i } }.toList()
        return buildString {
            var from = 0
            ends.forEach { end ->
                append(sql, from, end).append('\n').append(guard)
                from = end
            }
            append(sql, from, sql.length)
        }
    }

    /** Variables of the script: each its own, as they last until the end of the batch. */
    private var variables = 0
    private fun variable() = "@sql${++variables}"

    override fun statements(d: Diagram): SchemaStatements {
        val writer = SqlServerDdlGenerator.Writer(d, d.exportOptions)
        return object : SchemaStatements by writer {
            override fun createView(v: Table) = writer.createView(v).removeSuffix("GO") + batchEnd

            /** The export declares the schema of the tables without one once for all. */
            override fun comments(t: Table): List<String> {
                val comments = writer.comments(t)
                if (comments.none { "= @schema," in it }) return comments
                val name = variable()
                return listOf("DECLARE $name sysname = SCHEMA_NAME();") + comments.map { it.replaceFirst("= @schema,", "= $name,") }
            }
        }
    }

    override fun frame(script: String) = hint(Txt.migration.guarded) + "\nSET ANSI_NULLS ON;\nSET QUOTED_IDENTIFIER ON;\nSET XACT_ABORT ON;\nGO\nBEGIN TRANSACTION;\nGO\n\n" + script +
        "IF @@TRANCOUNT > 0 COMMIT TRANSACTION;\nGO\nSET NOEXEC OFF;\nSET XACT_ABORT OFF;\nGO\n"

    private fun objectId(table: Table) = "OBJECT_ID(${unicode(name(table))})"

    /** `sp_rename` says only by what it returns that it has failed: neither `XACT_ABORT` nor `@@ERROR` notices. */
    private fun rename(path: String, to: String, kind: String): String {
        val failed = "@failed${++variables}"
        return "DECLARE $failed int; EXEC $failed = sp_rename ${unicode(path)}, ${unicode(to)}, N'$kind'; IF $failed <> 0 THROW 50000, ${unicode(Txt.migration.renameFailed(from = path, to = to))}, 1;"
    }

    override fun renameTable(from: Table, to: String) = rename(name(from), to, "OBJECT")
    override fun renameColumn(table: Table, from: String, to: String) = rename("${name(table)}.${q(from)}", to, "COLUMN")
    override fun renameConstraint(table: Table, from: String, to: String, key: Key) = rename(config.naming.qualify(table.schema, from), to, "OBJECT")
    override fun renameIndex(table: Table, from: String, to: String) = rename("${name(table)}.${q(from)}", to, "INDEX")
    override fun moveTable(table: Table, schema: String) = "ALTER SCHEMA ${q(schema)} TRANSFER ${name(table)};"
    override fun moveHint(table: Table) = hint(Txt.migration.losesRights(table = name(table)))
    override fun createSchema(name: String) = SqlServerDdlGenerator.createSchema(name)
    override fun dropIndex(table: Table, name: String) = "DROP INDEX ${q(name)} ON ${name(table)};"

    // ------------------------------------------------------------ Names SQL Server gave

    /** Runs the statement [find] puts together. */
    private fun lookUp(table: Table, find: String): String {
        val sql = variable()
        return "DECLARE $sql nvarchar(max) = ($find);\nIF $sql IS NULL THROW 50000, ${unicode(Txt.migration.notFound(table = name(table)))}, 1;\nEXEC sp_executesql $sql;"
    }

    private fun drop(table: Table) = "${unicode("ALTER TABLE ${name(table)} DROP CONSTRAINT ")} + QUOTENAME(c.name) + N';'"
    private fun names(columns: List<Column>) = unicode(columns.joinToString(",") { it.name })

    override fun dropNameless(table: Table, key: Key, columns: List<Column>, parent: Table?, parentColumns: List<Column>): String {
        if (key != Key.FOREIGN) return lookUp(
            table,
            "SELECT TOP 1 ${drop(table)}\n\tFROM sys.key_constraints c WHERE c.parent_object_id = ${objectId(table)} AND c.is_system_named = 1 AND c.type = '${if (key == Key.PRIMARY) "PK" else "UQ"}'" +
                // there is only one primary key, and the model does not know the order of its columns
                if (key == Key.PRIMARY) "" else "\n\tAND (SELECT STRING_AGG(CAST(COL_NAME(i.object_id, i.column_id) AS nvarchar(max)), N',') WITHIN GROUP (ORDER BY i.key_ordinal) FROM sys.index_columns i WHERE i.object_id = c.parent_object_id AND i.index_id = c.unique_index_id) = ${names(columns)}",
        )
        fun of(side: String) = "(SELECT STRING_AGG(CAST(COL_NAME(f.${side}_object_id, f.${side}_column_id) AS nvarchar(max)), N',') WITHIN GROUP (ORDER BY f.constraint_column_id) FROM sys.foreign_key_columns f WHERE f.constraint_object_id = c.object_id)"
        return lookUp(
            table,
            "SELECT TOP 1 ${drop(table)}\n\tFROM sys.foreign_keys c WHERE c.parent_object_id = ${objectId(table)} AND c.is_system_named = 1" +
                parent?.let { " AND c.referenced_object_id = ${objectId(it)}\n\tAND ${of("referenced")} = ${names(parentColumns)}" }.orEmpty() + "\n\tAND ${of("parent")} = ${names(columns)}",
        )
    }

    override fun dropNamelessChecks(table: Table, count: Int, others: Int): List<String> =
        listOf(lookUp(table, "SELECT STRING_AGG(CAST(${drop(table)} AS nvarchar(max)), N' ') FROM sys.check_constraints c WHERE c.parent_object_id = ${objectId(table)} AND c.is_system_named = 1"))

    /** A default is a constraint, nearly always with a name SQL Server gave. */
    private fun dropDefault(table: Table, column: Column) =
        lookUp(table, "SELECT ${drop(table)} FROM sys.default_constraints c WHERE c.parent_object_id = ${objectId(table)} AND COL_NAME(c.parent_object_id, c.parent_column_id) = ${unicode(column.name)}")

    private fun hasDefault(c: Column) = c.default != null && c.identity == null

    // ------------------------------------------------------------ Columns

    override fun needsNewTable(m: SchemaDiff.TableMatch): Boolean {
        val old = m.columns.firstOrNull { it.old?.identity != null }
        val new = m.columns.firstOrNull { it.new?.identity != null }
        return if (old == new) false else new?.isKept == true || old?.isKept == true || (old != null && new != null)
    }

    override fun isGenerated(c: Column) = config.isComputed(c)
    override val dropsExpressionAnew get() = true

    /** The values go through a new column, as nothing makes a computed one ordinary. */
    override fun dropExpression(table: Table, column: Column): String {
        val (t, c) = name(table) to q(column.name)
        val new = generateSequence(1) { it + 1 }.map { if (it == 1) "migration_tmp" else "migration_tmp$it" }.first { n -> table.columns.none { it.name.equals(n, ignoreCase = true) } }
        return listOfNotNull(
            // a model from a script does not know the type of the values
            typeUnknown("$t.$c", column).takeIf { table.columns.any { it.id == column.id && it.type.isBlank() } },
            "ALTER TABLE $t ADD $new ${column.type.trim()} NULL;",
            // the server reads a batch as a whole before the column is there
            "EXEC sp_executesql ${unicode("UPDATE $t SET $new = $c")};",
            "ALTER TABLE $t DROP COLUMN $c;",
            rename("$t.$new", column.name, "COLUMN"),
            "ALTER TABLE $t ALTER COLUMN $c ${column.type.trim()} NOT NULL;".takeIf { required(column) },
        ).joinToString("\n")
    }

    private fun typeUnknown(column: String, new: Column) = hint(Txt.migration.computedTypeUnknown(column = column, type = new.type.trim()))
    override fun copyHints(table: Table, columns: List<SchemaDiff.Match<Column>>) = columns.filter(::hasNewType).map { typeUnknown("${name(table)}.${q(it.new!!.name)}", it.new!!) }

    private fun staysComputed(m: SchemaDiff.Match<Column>) = isGenerated(m.old!!) && isGenerated(m.new!!)

    /** A computed column of unknown type that became ordinary has got its new type already. */
    private fun hasNewType(m: SchemaDiff.Match<Column>) = m.old!!.type.isBlank() && isGenerated(m.old!!) && !isGenerated(m.new!!)
    private fun isRowversion(c: Column) = config.typeSystem.normalize(c.type) == "rowversion"
    override fun needsNewColumn(m: SchemaDiff.Match<Column>) = !staysComputed(m) && (super.needsNewColumn(m) || !SqlServerTypes.converts(m.old!!.type, m.new!!.type) || (isRowversion(m.old!!) && isRetyped(m)))
    override fun isRetyped(m: SchemaDiff.Match<Column>) = !staysComputed(m) && ((m.has(SchemaProperty.TYPE) && !hasNewType(m)) || m.has(SchemaProperty.COLLATION) || required(m.old!!) != required(m.new!!))

    override fun dropColumn(table: Table, column: Column) = (if (hasDefault(column) || DEFAULT.containsMatchIn(" " + words.keywords(column.rawConstraint))) dropDefault(table, column) + "\n" else "") + super.dropColumn(table, column)

    override fun copyRows(from: Table, to: Table, columns: List<Pair<Column, Column>>): List<String> {
        // SQL Server fills those itself
        val copied = columns.filter { !isRowversion(it.second) }
        if (copied.isEmpty()) return emptyList()
        val insert = "INSERT INTO ${name(to)} (${copied.joinToString(", ") { q(it.second.name) }}) SELECT ${copied.joinToString(", ") { q(it.first.name) }} FROM ${name(from)};"
        return if (copied.any { it.second.identity != null }) listOf("SET IDENTITY_INSERT ${name(to)} ON;", insert, "SET IDENTITY_INSERT ${name(to)} OFF;") else listOf(insert)
    }

    override fun widens(o: Column, n: Column) = (o.type.isBlank() || SqlServerTypes.widens(o.type, n.type)) &&
        // another code page, unless the type holds every character anyway
        (o.collation.given() == n.collation.given() || config.typeSystem.normalize(n.type).startsWith("n"))

    override fun alterColumn(table: KeptTable, m: SchemaDiff.Match<Column>, o: Column, n: Column): ColumnChange {
        val statements = mutableListOf<String>()
        val hints = mutableListOf<String>()
        val retyped = isRetyped(m)
        val defaultChanged = hasDefault(o) != hasDefault(n) || (hasDefault(n) && m.has(SchemaProperty.DEFAULT))
        if (hasDefault(o) && (retyped || defaultChanged)) statements += dropDefault(table.new, n)
        if (retyped) {
            if (!required(o) && required(n)) {
                hints += hint(Txt.migration.setRequired(column = q(n.name)))
                if (hasDefault(n)) hints += comment("UPDATE ${table.newName} SET ${q(n.name)} = ${defaultSql(n.default!!)} WHERE ${q(n.name)} IS NULL;")
            }
            val collation = n.collation.given()?.let { " COLLATE ${it.trim()}" }.orEmpty()
            // what the change takes away without a word comes again; the rest is in its way
            val free = words.withoutChecks(o).replace(MASKED, " ").replace(SPARSE, " ").trim()
            if (free.isNotEmpty() && !isGenerated(o)) hints += hint(Txt.migration.freeText(column = q(n.name), constraint = free.replace(Regex("\\s+"), " ")))
            statements += "ALTER TABLE ${table.newName} ALTER COLUMN ${q(n.name)} ${n.type.trim()}$collation ${if (required(n)) "NOT NULL" else "NULL"};"
            for (option in listOf(MASKED, SPARSE)) option.find(words.withoutChecks(n))?.let { statements += "ALTER TABLE ${table.newName} ALTER COLUMN ${q(n.name)} ADD ${it.value};" }
        }
        if (hasDefault(n) && (retyped || defaultChanged)) statements += "ALTER TABLE ${table.newName} ADD DEFAULT ${defaultSql(n.default!!)} FOR ${q(n.name)};"
        return ColumnChange(retyped && !widens(o, n), statements, hints)
    }

    override fun setComment(table: Table, column: Column?, index: Index?, text: String, before: String): String {
        val schema = table.schema.given()?.let(::unicode)
        val variable = if (schema == null) variable() else null
        val procedure = if (text.isBlank()) "sp_dropextendedproperty" else if (before.isBlank()) "sp_addextendedproperty" else "sp_updateextendedproperty"
        val value = if (text.isBlank()) "" else ", @value = ${unicode(text)}"
        val part = when {
            column != null -> ", @level2type = N'COLUMN', @level2name = ${unicode(column.name)}"
            index != null -> ", @level2type = N'INDEX', @level2name = ${unicode(index.name)}"
            else -> ""
        }
        return variable?.let { "DECLARE $it sysname = SCHEMA_NAME();\n" }.orEmpty() +
            "EXEC $procedure @name = N'MS_Description'$value, @level0type = N'SCHEMA', @level0name = ${schema ?: variable}, @level1type = N'${if (table.isView) "VIEW" else "TABLE"}', @level1name = ${unicode(table.name)}$part;"
    }
}

private val GO = Regex("(?im)^[ \\t]*GO(?:[ \\t]+[0-9]+)?[ \\t]*\\r?$")
private val DEFAULT = Regex("(?i)(?<!SET)\\s+DEFAULT\\b")
private val MASKED = Regex("(?i)\\bMASKED\\s+WITH\\s*\\(\\s*FUNCTION\\s*=\\s*'(?:[^']|'')*+'\\s*\\)")
private val SPARSE = Regex("(?i)\\bSPARSE\\b")

/** Which types hold more than others. */
internal object SqlServerTypes {
    private val config = DialectConfig.of(Database.SQLSERVER)
    private val TYPE = Regex("""^([a-z][a-z0-9_ ]*?)(?:\(([0-9]+|max)(?:,([0-9]+))?\))?$""")
    private val DIGITS = mapOf("tinyint" to 3, "smallint" to 5, "int" to 10, "bigint" to 19)
    private val TEXT = setOf("char", "varchar", "nchar", "nvarchar")

    private val NUMBERS = DIGITS.keys + setOf("bit", "decimal", "numeric", "money", "smallmoney")
    private val FLOATS = setOf("real", "float")
    private val DATES = setOf("datetime", "smalldatetime")
    private val NEW_DATES = setOf("date", "time", "datetime2", "datetimeoffset")
    private val CHARACTERS = TEXT + "sysname"
    private val BINARY = setOf("binary", "varbinary")
    private val KNOWN = config.types.builtIn.toSet()
    private val OBJECTS = setOf("hierarchyid", "geometry", "geography")

    /** Whether `ALTER COLUMN` can make a column of type [from] one of type [to]; the values themselves may still not fit. */
    fun converts(from: String, to: String): Boolean {
        val (x, y) = config.typeSystem.normalize(from) to config.typeSystem.normalize(to)
        val (a, b) = x.substringBefore('(') to y.substringBefore('(')
        // a type of the user's own: the server knows what it is
        if (a !in KNOWN || b !in KNOWN) return true
        val variant = if ("(max)" in x) emptySet() else setOf("sql_variant")
        return a == b || b in when (a) {
            in NUMBERS, in FLOATS -> NUMBERS + FLOATS + DATES + CHARACTERS + BINARY + variant
            in DATES, in NEW_DATES -> DATES + NEW_DATES - (if (a == "date") setOf("time") else if (a == "time") setOf("date") else emptySet()) + CHARACTERS + variant
            in CHARACTERS -> NUMBERS + FLOATS + DATES + NEW_DATES + CHARACTERS + OBJECTS + variant + setOf("text", "ntext", "uniqueidentifier", "xml", "json", "vector") + (if (a == "char" || a == "varchar") setOf("image") else emptySet())
            "text", "ntext" -> CHARACTERS + "xml"
            "image" -> BINARY
            in BINARY -> NUMBERS + DATES + CHARACTERS + BINARY + OBJECTS + variant + setOf("image", "uniqueidentifier", "xml")
            "uniqueidentifier" -> CHARACTERS + BINARY + variant
            "xml" -> CHARACTERS + BINARY
            "json" -> setOf("vector")
            "vector" -> CHARACTERS + "json"
            else -> emptySet()
        }
    }

    /** Whether every value of type [from] fits into [to] unchanged; `false` when in doubt. */
    fun widens(from: String, to: String): Boolean {
        val (x, y) = config.typeSystem.normalize(from) to config.typeSystem.normalize(to)
        if (x == y) return true
        val a = TYPE.find(x)?.groupValues ?: return false
        val b = TYPE.find(y)?.groupValues ?: return false
        fun length(g: List<String>, default: Int) = if (g[2] == "max") Int.MAX_VALUE else g[2].toIntOrNull() ?: default
        val (s, u) = (a[3].toIntOrNull() ?: 0) to (b[3].toIntOrNull() ?: 0)
        return when (b[1]) {
            "varchar" -> a[1] in setOf("char", "varchar") && length(a, 1) <= length(b, 1)
            "nvarchar" -> a[1] in TEXT && length(a, 1) <= length(b, 1)
            "char" -> a[1] == "char" && length(a, 1) <= length(b, 1)
            "nchar" -> a[1] in setOf("char", "nchar") && length(a, 1) <= length(b, 1)
            "varbinary" -> a[1] in setOf("binary", "varbinary") && length(a, 1) <= length(b, 1)
            "tinyint", "smallint", "int", "bigint" -> a[1] == "bit" || DIGITS[a[1]]?.let { it <= DIGITS.getValue(b[1]) } == true
            "decimal", "numeric" -> {
                val whole = length(b, 18) - u
                if (a[1] == "decimal" || a[1] == "numeric") s <= u && length(a, 18) - s <= whole else DIGITS[a[1]]?.let { it <= whole } == true
            }
            "real" -> a[1] in setOf("tinyint", "smallint")
            "float" -> length(b, 53) > 24 && a[1] in setOf("real", "float", "tinyint", "smallint", "int")
            "datetime2", "time", "datetimeoffset" -> (a[1] == b[1] && length(a, 7) <= length(b, 7)) || (b[1] == "datetime2" && a[1] in setOf("date", "smalldatetime"))
            else -> false
        }
    }
}
