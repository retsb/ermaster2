package org.ermaster2.h2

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
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.Table
import org.ermaster2.model.Txt

/**
 * The migration from one version of a model to another for H2 (#201).
 *
 * H2 writes a table anew for a new type and stops halfway if a foreign key uses the column, so those go first. A view keeps the old
 * names of columns and is created again. No statement moves a table to another schema: it gets a new one with a copy of the rows.
 */
object H2Migration : MigrationGenerator {
    override fun generate(before: Diagram, after: Diagram): String = Migration(before, after).write()
}

private class Migration(before: Diagram, after: Diagram) : StepMigration(before, after) {
    override val addsInPlace = true
    override val keysShareIndexes = true

    override fun statements(d: Diagram): SchemaStatements = H2DdlGenerator.Writer(d, d.exportOptions)

    override fun renameTable(from: Table, to: String) = "ALTER TABLE ${name(from)} RENAME TO ${q(to)};"
    override fun renameColumn(table: Table, from: String, to: String) = "ALTER TABLE ${name(table)} ALTER COLUMN ${q(from)} RENAME TO ${q(to)};"
    override fun renameConstraint(table: Table, from: String, to: String, key: Key) = "ALTER TABLE ${name(table)} RENAME CONSTRAINT ${q(from)} TO ${q(to)};"
    override fun renameIndex(table: Table, from: String, to: String) = "ALTER INDEX ${config.naming.qualify(table.schema, from)} RENAME TO ${q(to)};"
    override fun dropIndex(table: Table, name: String) = "DROP INDEX ${config.naming.qualify(table.schema, name)};"
    override fun dropExpression(table: Table, column: Column) = "ALTER TABLE ${name(table)} ALTER COLUMN ${q(column.name)} DROP EXPRESSION;"

    override fun addColumn(table: KeptTable, column: Column, after: Column?, before: Column?): String {
        val place = after?.let { " AFTER ${q(it.name)}" } ?: before?.let { " BEFORE ${q(it.name)}" }.orEmpty()
        return "ALTER TABLE ${table.newName} ADD COLUMN ${new.column(column)}$place;"
    }

    override fun setComment(table: Table, column: Column?, index: Index?, text: String, before: String): String {
        val target = when {
            column != null -> "COLUMN ${name(table)}.${q(column.name)}"
            index != null -> "INDEX ${config.naming.qualify(table.schema, index.name)}"
            else -> (if (table.isView) "VIEW " else "TABLE ") + name(table)
        }
        return "COMMENT ON $target IS ${if (text.isBlank()) "NULL" else literal(text)};"
    }

    // ------------------------------------------------------------ Names H2 gave

    /** A name as H2 keeps it: without quotes in upper case. */
    override fun stored(name: String) = if (q(name) == name) name.uppercase() else name

    private fun lookUp(table: Table, condition: String, optional: Boolean = false) =
        "EXECUTE IMMEDIATE ${if (optional) "COALESCE(" else ""}(SELECT ${literal("ALTER TABLE ${name(table)} DROP CONSTRAINT \"")} || REPLACE(c.constraint_name, '\"', '\"\"') || '\"'\n" +
            "\tFROM information_schema.table_constraints c\n" +
            "\tWHERE c.table_schema = ${literal(stored(schema(table)))} AND c.table_name = ${literal(stored(table.name))} AND $condition\n" +
            "\tORDER BY c.constraint_name FETCH FIRST ROW ONLY)${if (optional) ", 'SET @migration = 0')" else ""};"

    private fun without(names: List<String>) = names.distinct().ifEmpty { null }?.joinToString(", ", " AND c.constraint_name NOT IN (", ")") { literal(it) }.orEmpty()

    override fun dropNameless(table: Table, key: Key, columns: List<Column>, parent: Table?, parentColumns: List<Column>): String {
        // by its index: key_column_usage has the old name of a renamed column until the database is opened again; the index may be a longer one, or in another order
        fun of(constraint: String, columns: List<Column>) = "(SELECT LISTAGG(k.column_name, ',') WITHIN GROUP (ORDER BY k.column_name) FROM information_schema.index_columns k " +
            "WHERE k.index_schema = $constraint.index_schema AND k.index_name = $constraint.index_name AND k.ordinal_position <= ${columns.size}) = ${literal(columns.map { stored(it.name) }.sorted().joinToString(","))}" +
            "\n\tAND (SELECT COUNT(*) FROM information_schema.key_column_usage u WHERE u.constraint_schema = $constraint.constraint_schema AND u.constraint_name = $constraint.constraint_name) = ${columns.size}"
        val to = parent?.let {
            "\n\tAND EXISTS (SELECT 1 FROM information_schema.referential_constraints r JOIN information_schema.table_constraints p ON p.constraint_schema = r.unique_constraint_schema AND p.constraint_name = r.unique_constraint_name\n" +
                "\t\tWHERE r.constraint_schema = c.constraint_schema AND r.constraint_name = c.constraint_name AND p.table_schema = ${literal(stored(schema(it)))} AND p.table_name = ${literal(stored(it.name))}\n" +
                "\t\tAND ${of("p", parentColumns)})"
        }.orEmpty()
        return lookUp(table, "c.constraint_type = '${key.sql}'${without(givenNames(table))}\n\tAND ${of("c", columns)}$to")
    }

    override fun dropNamelessChecks(table: Table, count: Int, others: Int): List<String> = List(count + others) { lookUp(table, "c.constraint_type = 'CHECK' AND c.constraint_name REGEXP '^CONSTRAINT_[0-9A-F_]+$'${without(givenNames(table))}", optional = it >= count) }

    // ------------------------------------------------------------ Columns

    override fun copyRows(from: Table, to: Table, columns: List<Pair<Column, Column>>): List<String> {
        val overriding = if (columns.any { it.second.identity == Identity.ALWAYS }) " OVERRIDING SYSTEM VALUE" else ""
        return listOf("INSERT INTO ${name(to)} (${columns.joinToString(", ") { q(it.second.name) }})$overriding SELECT ${columns.joinToString(", ") { q(it.first.name) }} FROM ${name(from)};") +
            columns.filter { it.second.identity != null }.map { restart(name(to), it.second) }
    }

    /** Goes on behind the largest number. */
    private fun restart(table: String, c: Column) = "ALTER TABLE $table ALTER COLUMN ${q(c.name)} RESTART WITH (SELECT GREATEST(COALESCE(MAX(${q(c.name)}), 0), 0) + 1 FROM $table);"

    override fun widens(o: Column, n: Column) = H2Types.widens(o.type, n.type)

    override fun alterColumn(table: KeptTable, m: SchemaDiff.Match<Column>, o: Column, n: Column): ColumnChange {
        val alter = "ALTER TABLE ${table.newName} ALTER COLUMN ${q(n.name)}"
        val typeChanged = m.has(SchemaProperty.TYPE)
        val statements = mutableListOf<String>()
        val hints = mutableListOf<String>()
        val always = mutableListOf<String>()
        val becomesNumbered = o.identity == null && n.identity != null
        val dropDefault = o.default != null && (typeChanged || n.default == null)
        if (o.identity != null && n.identity == null) statements += "$alter DROP IDENTITY;"
        if (dropDefault) statements += "$alter DROP DEFAULT;"
        if (becomesNumbered) {
            if (!required(o)) hints += hint(Txt.migration.setRequired(column = q(n.name)))
            statements += "$alter ${n.type.trim()} ${n.identity!!.sql};"
            statements += restart(table.newName, n)
        } else {
            if (typeChanged) statements += "$alter SET DATA TYPE ${n.type.trim()};"
            // the numbers would end where those of the old type do
            if (typeChanged && n.identity != null) statements += "$alter SET NO MAXVALUE;"
            if (n.identity != null && n.identity != o.identity) statements += "$alter SET ${n.identity!!.sql.substringBefore(" AS IDENTITY")};"
        }
        if (n.default != null && (m.has(SchemaProperty.DEFAULT) || dropDefault)) statements += "$alter SET DEFAULT ${H2DdlGenerator.defaultSql(n.default!!)};"
        if (!becomesNumbered && !required(o) && required(n)) {
            always += hint(Txt.migration.setRequired(column = q(n.name)))
            n.default?.let { always += comment("UPDATE ${table.newName} SET ${q(n.name)} = ${H2DdlGenerator.defaultSql(it)} WHERE ${q(n.name)} IS NULL;") }
            always += "$alter SET NOT NULL;"
        } else if (required(o) && !required(n)) (if (o.identity != null) statements else always) += "$alter DROP NOT NULL;"
        return ColumnChange(typeChanged && !widens(o, n), statements, hints, always, losesComment = becomesNumbered)
    }
}

/** Which types hold more than others. */
internal object H2Types {
    private val config = DialectConfig.of(Database.H2)
    private val TYPE = Regex("""^([a-z][a-z0-9_ ]*?)(?:\(([0-9]+)(?:,([0-9]+))?\))?( array(?:\[[0-9]+])?)?$""")
    private val VALUE = Regex("""'(?:[^']|'')*+'""")
    private val DIGITS = mapOf("tinyint" to 3, "smallint" to 5, "integer" to 10, "bigint" to 19)
    private val AS_TEXT = DIGITS.keys + setOf("boolean", "uuid", "date")

    /** Whether every value of type [from] fits into [to] unchanged; `false` when in doubt. */
    fun widens(from: String, to: String): Boolean {
        if (listOf(from, to).all { it.trim().startsWith("enum", ignoreCase = true) && it.trim().endsWith(")") }) return VALUE.findAll(to).map { it.value }.toSet().containsAll(VALUE.findAll(from).map { it.value }.toSet())
        val a = TYPE.find(config.typeSystem.normalize(from))?.groupValues ?: return false
        val b = TYPE.find(config.typeSystem.normalize(to))?.groupValues ?: return false
        if (a[4] != b[4]) return false
        val (n, m) = a[2].toIntOrNull() to b[2].toIntOrNull()
        val (s, u) = (a[3].toIntOrNull() ?: 0) to (b[3].toIntOrNull() ?: 0)
        fun precision(default: Int) = (n ?: default) <= (m ?: default)
        return when (b[1]) {
            "varchar" -> if (m == null) a[1] in AS_TEXT || a[1] == "varchar" || a[1] == "char" else (a[1] == "varchar" && n != null && n <= m) || (a[1] == "char" && (n ?: 1) <= m)
            "clob" -> a[1] in setOf("varchar", "char", "clob") && m == null
            "varchar_ignorecase", "varbinary" -> a[1] == b[1] && (m == null || (n != null && n <= m))
            "blob" -> a[1] in setOf("varbinary", "binary", "blob") && m == null
            "tinyint", "smallint", "integer", "bigint" -> DIGITS[a[1]]?.let { it <= DIGITS.getValue(b[1]) } == true
            "numeric" -> when {
                m == null -> a[1] in DIGITS
                a[1] == "numeric" -> n != null && s <= u && n - s <= m - u
                else -> DIGITS[a[1]]?.let { it <= m - u } == true
            }
            "real" -> a[1] in setOf("tinyint", "smallint")
            "double precision" -> m == null && a[1] in setOf("real", "tinyint", "smallint", "integer")
            "decfloat" -> a[1] in DIGITS && m == null
            "timestamp" -> a[1] == "date" || (a[1] == "timestamp" && precision(6))
            "timestamp with time zone" -> a[1] == b[1] && precision(6)
            "time", "time with time zone" -> a[1] == b[1] && precision(0)
            "char" -> a[1] == b[1] && precision(1)
            // a binary would be padded; float(n) is a real or a double precision
            else -> a[1] == b[1] && a[2] == b[2] && a[3] == b[3]
        }
    }
}
