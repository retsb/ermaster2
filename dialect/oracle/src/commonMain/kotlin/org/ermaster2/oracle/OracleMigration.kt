package org.ermaster2.oracle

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
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import org.ermaster2.oracle.OracleDdlGenerator.defaultSql

/**
 * The migration from one version of a model to another for Oracle (#203), as a script for SQL*Plus or SQLcl.
 *
 * Every DDL statement commits. A schema is a user, so no statement moves a table to another one, and an existing column cannot
 * become an identity: such a table gets a new one with a copy of the rows. Constraints without a name are looked up in PL/SQL blocks.
 */
object OracleMigration : MigrationGenerator {
    override fun generate(before: Diagram, after: Diagram): String = Migration(before, after).write()
}

private class Migration(before: Diagram, after: Diagram) : StepMigration(before, after) {
    override val keysShareIndexes get() = true
    override val typeBlocksKeys get() = true

    override val keysUseLongerIndexes get() = true
    override val descendingBlocksRename get() = true

    override fun statements(d: Diagram): SchemaStatements {
        val writer = OracleDdlGenerator.Writer(d, d.exportOptions)
        return object : SchemaStatements by writer {
            /** Without the right to refer to the parent if it is there: only the parent's owner can give it, and the old key is gone by then. */
            override fun foreignKey(r: Relationship) = writer.foreignKey(r)?.let { sql -> if (sql.startsWith("GRANT ") && isGranted(d, r)) sql.substringAfter(";\n") else sql }
        }
    }

    private fun isGranted(d: Diagram, r: Relationship): Boolean {
        fun schemaOf(d: Diagram, id: String) = d.tables.firstOrNull { it.id == id }?.let { stored(it.schema.orEmpty()) }
        val parent = sameTableBefore(r.parentTableId) ?: return false
        return before.relationships.any { it.parentTableId == parent.id && schemaOf(before, it.childTableId) == schemaOf(d, r.childTableId) }
    }

    /** `SQL*Plus` would ask for a value at `&` and end a statement at an empty line, without calling that an error. */
    override fun frame(script: String) = "SET DEFINE OFF\nSET SQLBLANKLINES ON\n\n$script"

    /** A name as Oracle keeps it: without quotes in upper case. */
    override fun stored(name: String) = if (q(name) == name) name.uppercase() else name

    override fun renameTable(from: Table, to: String) = "ALTER TABLE ${name(from)} RENAME TO ${q(to)};"
    override fun renameColumn(table: Table, from: String, to: String) = "ALTER TABLE ${name(table)} RENAME COLUMN ${q(from)} TO ${q(to)};"
    override fun renameIndex(table: Table, from: String, to: String) = "ALTER INDEX ${config.naming.qualify(table.schema, from)} RENAME TO ${q(to)};"

    /** The index of a key keeps its name, and nothing else could be called that. */
    override fun renameConstraint(table: Table, from: String, to: String, key: Key): String {
        val rename = "ALTER TABLE ${name(table)} RENAME CONSTRAINT ${q(from)} TO ${q(to)};"
        if (key != Key.PRIMARY && key != Key.UNIQUE) return rename
        return rename + "\n" + each(table, stored(from), INDEX, literal(renameIndex(table, from, to).removeSuffix(";")))
    }

    /** Schemas are users; the script only says which have to exist. */
    override fun createSchema(name: String) = Txt.oracleDdlGenerator.oracleSchemaUserTheseUsers + "\n" + hint(q(name))
    override fun dropSchema(name: String): String? = null
    override fun dropView(view: Table) = "DROP ${if (view.view!!.materialized) "MATERIALIZED VIEW" else "VIEW"} ${name(view)};"
    override fun dropIndex(table: Table, name: String) = "DROP INDEX ${config.naming.qualify(table.schema, name)};"

    override fun setComment(table: Table, column: Column?, index: Index?, text: String, before: String): String {
        val target = when {
            column != null -> "COLUMN ${name(table)}.${q(column.name)}"
            // Oracle has no comments for indexes
            index != null -> return ""
            else -> (if (table.view?.materialized == true) "MATERIALIZED VIEW " else "TABLE ") + name(table)
        }
        return "COMMENT ON $target IS ${literal(text)};"
    }

    // ------------------------------------------------------------ Names Oracle gave

    private fun owner(table: Table) = table.schema.given()?.let { literal(stored(it)) } ?: "SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA')"

    /** The names a query needs, as variables: so all blocks share one query for Oracle, which takes long to parse those over the data dictionary. */
    private fun variables(vararg values: Pair<String, String?>) = values.filter { it.second != null }.joinToString("") { (name, value) -> "\t$name VARCHAR2(4000) := $value;\n" }
    private fun of(table: Table) = arrayOf("v_owner" to owner(table), "v_table" to literal(stored(table.name)))

    /** Runs [statement], an expression, for every row of [query] as `r`; [name]: as Oracle keeps it. */
    private fun each(table: Table, name: String?, query: String, statement: String, only: String? = null) =
        "DECLARE\n${variables(*of(table), "v_name" to name?.let(::literal))}BEGIN\n\tFOR r IN ($query) LOOP\n\t\t${only?.let { "IF $it THEN " }.orEmpty()}EXECUTE IMMEDIATE $statement;${if (only == null) "" else " END IF;"}\n\tEND LOOP;\nEND;\n/"

    override fun dropNameless(table: Table, key: Key, columns: List<Column>, parent: Table?, parentColumns: List<Column>): String {
        fun names(c: List<Column>) = literal(c.joinToString(",") { stored(it.name) })
        fun columnsOf(constraint: String) = "(SELECT LISTAGG(k.column_name, ',') WITHIN GROUP (ORDER BY k.position) FROM all_cons_columns k WHERE k.owner = $constraint.owner AND k.constraint_name = $constraint.constraint_name)"
        val type = mapOf(Key.PRIMARY to "P", Key.UNIQUE to "U", Key.CHECK to "C", Key.FOREIGN to "R").getValue(key)
        // there is only one primary key, and the model does not know the order of its columns
        val byColumns = key != Key.PRIMARY
        val variables = variables(
            *of(table), "v_columns" to names(columns).takeIf { byColumns },
            "v_parent_owner" to parent?.let(::owner), "v_parent" to parent?.let { literal(stored(it.name)) }, "v_parent_columns" to parent?.let { names(parentColumns) },
        )
        return "DECLARE\n$variables\tv_name VARCHAR2(128);\nBEGIN\n\tSELECT c.constraint_name INTO v_name FROM all_constraints c" +
            (if (parent != null) " JOIN all_constraints p ON p.owner = c.r_owner AND p.constraint_name = c.r_constraint_name" else "") +
            "\n\t\tWHERE c.owner = v_owner AND c.table_name = v_table AND c.constraint_type = '$type' AND c.generated = 'GENERATED NAME'" +
            (if (byColumns) "\n\t\tAND ${columnsOf("c")} = v_columns" else "") +
            (if (parent != null) "\n\t\tAND p.owner = v_parent_owner AND p.table_name = v_parent AND ${columnsOf("p")} = v_parent_columns" else "") +
            "\n\t\tFETCH FIRST ROW ONLY;\n\tEXECUTE IMMEDIATE ${literal("ALTER TABLE ${name(table)} DROP CONSTRAINT \"")} || v_name || '\"';" +
            (if ((key == Key.UNIQUE || key == Key.PRIMARY) && keepsIndex(table)) "\n\tFOR r IN ($INDEX) LOOP\n\t\tEXECUTE IMMEDIATE ${literal("DROP INDEX ${table.schema.given()?.let { q(it) + "." }.orEmpty()}\"")} || r.index_name || '\"';\n\tEND LOOP;" else "") + "\nEND;\n/"
    }

    /** Oracle keeps the index of a key that can be deferred when the key goes, and nothing else could have its name. */
    private fun keepsIndex(t: Table) = t.uniqueConstraints.any { it.deferrable } || (t.rawConstraints + t.columns.map { it.rawConstraint }).any { DEFERRABLE.containsMatchIn(words.keywords(it)) }

    override fun dropConstraint(table: Table, name: String): String {
        val drop = super.dropConstraint(table, name)
        if (!keepsIndex(table)) return drop
        val index = words.unquote(name).let { if (it == name) it.uppercase() else it }
        return drop + "\n" + each(table, index, INDEX, literal("DROP INDEX ${table.schema.given()?.let { q(it) + "." }.orEmpty()}\"") + " || r.index_name || '\"'")
    }

    /** `NOT NULL` is a check as well; not in the query, which would read the text of every constraint there is. */
    override fun dropNamelessChecks(table: Table, count: Int, others: Int): List<String> = listOf(
        each(
            table, null,
            "SELECT c.constraint_name, c.search_condition_vc, (SELECT MIN(t.nullable) FROM all_cons_columns k JOIN all_tab_columns t ON t.owner = k.owner AND t.table_name = k.table_name AND t.column_name = k.column_name\n" +
                "\t\tWHERE k.owner = c.owner AND k.constraint_name = c.constraint_name) AS nullable FROM all_constraints c\n\t\tWHERE c.owner = v_owner AND c.table_name = v_table AND c.constraint_type = 'C' AND c.generated = 'GENERATED NAME'",
            "${literal("ALTER TABLE ${name(table)} DROP CONSTRAINT \"")} || r.constraint_name || '\"'",
            "r.nullable = 'Y' OR NOT REGEXP_LIKE(r.search_condition_vc, '^\"[^\"]+\" IS NOT NULL$')",
        ),
    )

    // ------------------------------------------------------------ Columns

    override fun needsNewTable(m: SchemaDiff.TableMatch): Boolean {
        val old = m.columns.firstOrNull { it.old?.identity != null }
        val new = m.columns.firstOrNull { it.new?.identity != null }
        return new != null && old != new && (new.isKept || old != null)
    }

    override fun needsNewColumn(m: SchemaDiff.Match<Column>) = super.needsNewColumn(m) || (m.has(SchemaProperty.TYPE) && !OracleTypes.converts(m.old!!.type, m.new!!.type))

    override val dropsExpressionAnew get() = true

    /** The values go through a new column, as nothing makes a virtual one ordinary. */
    override fun dropExpression(table: Table, column: Column): String {
        val (t, c) = name(table) to q(column.name)
        val steps = listOfNotNull(
            "ALTER TABLE $t DROP COLUMN $c",
            "ALTER TABLE $t RENAME COLUMN migration_tmp TO $c", "ALTER TABLE $t MODIFY $c NOT NULL".takeIf { column.notNull },
        )

        // in one block, so that the column stays if the values cannot be copied
        fun run(sql: String) = "EXECUTE IMMEDIATE ${literal(sql)};"
        return "BEGIN\n\t${run("ALTER TABLE $t ADD migration_tmp ${column.type.trim()}")}\n" +
            "\tBEGIN\n\t\t${run("UPDATE $t SET migration_tmp = $c")}\n\tEXCEPTION WHEN OTHERS THEN\n\t\t${run("ALTER TABLE $t DROP COLUMN migration_tmp")}\n\t\tRAISE;\n\tEND;\n" +
            steps.joinToString("\n") { "\t" + run(it) } + "\nEND;\n/"
    }

    override fun copyRows(from: Table, to: Table, columns: List<Pair<Column, Column>>): List<String> {
        val insert = "INSERT INTO ${name(to)} (${columns.joinToString(", ") { q(it.second.name) }}) SELECT ${columns.joinToString(", ") { q(it.first.name) }} FROM ${name(from)};"
        val id = columns.firstOrNull { it.second.identity != null }?.second ?: return listOf(insert, "COMMIT;")
        val modify = "ALTER TABLE ${name(to)} MODIFY ${q(id.name)}"
        return listOfNotNull(
            "$modify ${Identity.BY_DEFAULT.sql};".takeIf { id.identity == Identity.ALWAYS }, insert, "COMMIT;",
            // goes on behind the largest number
            "$modify ${id.identity!!.sql} (START WITH LIMIT VALUE);",
        )
    }

    override fun widens(o: Column, n: Column) = OracleTypes.widens(o.type, n.type)

    /** Whether a column takes NULL is not always known from the model: a key may have made it `NOT NULL`, or not. */
    private fun nullable(table: Table, c: Column, nullable: Boolean) = each(
        table, stored(c.name),
        "SELECT 1 FROM all_tab_columns c WHERE c.owner = v_owner AND c.table_name = v_table AND c.column_name = v_name AND c.nullable = '${if (nullable) "N" else "Y"}'",
        literal("ALTER TABLE ${name(table)} MODIFY ${q(c.name)} ${if (nullable) "NULL" else "NOT NULL"}"),
    )

    override fun alterColumn(table: KeptTable, m: SchemaDiff.Match<Column>, o: Column, n: Column): ColumnChange {
        val modify = "ALTER TABLE ${table.newName} MODIFY ${q(n.name)}"
        // a virtual column without a type has got the new one already
        val typeChanged = m.has(SchemaProperty.TYPE) && !(o.type.isBlank() && isGenerated(o) && !isGenerated(n))
        val statements = mutableListOf<String>()
        val always = mutableListOf<String>()
        val (oldDefault, newDefault) = o.default.takeIf { o.identity == null } to n.default.takeIf { n.identity == null }
        val dropDefault = oldDefault != null && (typeChanged || newDefault == null)
        if (o.identity != null && n.identity == null) statements += "$modify DROP IDENTITY;"
        // a default cannot be removed, only be NULL
        if (dropDefault) statements += "$modify DEFAULT NULL;"
        if (typeChanged) statements += "$modify ${n.type.trim()};"
        if (o.identity != null && n.identity != null && n.identity != o.identity) statements += "$modify ${n.identity!!.sql};"
        if (newDefault != null && (oldDefault == null || m.has(SchemaProperty.DEFAULT) || dropDefault)) statements += "$modify DEFAULT ${defaultSql(newDefault)};"
        if (required(n)) {
            if (!required(o)) {
                always += hint(Txt.migration.setRequired(column = q(n.name)))
                newDefault?.let { always += comment("UPDATE ${table.newName} SET ${q(n.name)} = ${defaultSql(it)} WHERE ${q(n.name)} IS NULL;") }
                if (n.notNull) always += "$modify NOT NULL;"
            } else if (o.primaryKey && !n.primaryKey) always += nullable(table.new, n, nullable = false)
        } else if (required(o)) (if (o.identity != null) statements else always) += if (o.primaryKey || o.identity != null) nullable(table.new, n, nullable = true) else "$modify NULL;"
        return ColumnChange(typeChanged && !widens(o, n), statements, emptyList(), always)
    }
}

private val DEFERRABLE = Regex("""(?i)(?<!NOT\s)\bDEFERRABLE\b|\bINITIALLY\s+DEFERRED\b""")

/** The index with the name of a constraint. */
private const val INDEX = "SELECT i.index_name FROM all_indexes i WHERE i.owner = v_owner AND i.table_name = v_table AND i.index_name = v_name"

/** Which types hold more than others. */
internal object OracleTypes {
    private val config = DialectConfig.of(Database.ORACLE)
    private val TYPE = Regex("""^([a-z][a-z0-9_ ]*?)(?:\(([0-9]+|\*)(?:,(-?[0-9]+))?(?: ?(byte|char))?\)(.*))?$""")

    /** They hold whole numbers without arguments, unlike `number`. */
    private val WHOLE = setOf("integer", "int", "smallint", "numeric", "decimal", "dec")
    private val LARGE = setOf("clob", "blob", "nclob", "json", "vector", "xmltype")

    private fun normalize(type: String) = type.trim().lowercase().let { if (it in WHOLE) "number(38,0)" else config.typeSystem.normalize(it) }

    /** Whether `MODIFY` can make a column of type [from] one of type [to], at least while it is empty. */
    fun converts(from: String, to: String): Boolean {
        val (a, b) = normalize(from).substringBefore('(').trim() to normalize(to).substringBefore('(').trim()
        return a == b || when (a) {
            "long" -> b == "clob" || b == "nclob" || b !in LARGE
            "long raw" -> b == "blob" || b !in LARGE
            else -> a !in LARGE && b !in LARGE
        }
    }

    /** Whether every value of type [from] fits into [to] unchanged and Oracle changes the type with rows in the table; `false` when in doubt. */
    fun widens(from: String, to: String): Boolean {
        val (x, y) = normalize(from) to normalize(to)
        if (x == y) return true
        val a = TYPE.find(x)?.groupValues ?: return false
        val b = TYPE.find(y)?.groupValues ?: return false
        if (a[1] != b[1] || a[5] != b[5]) return false
        fun longer(default: Int) = (a[2].toIntOrNull() ?: default) <= (b[2].toIntOrNull() ?: default)
        return when (a[1]) {
            "number" -> when {
                b[2].isEmpty() -> true
                a[2].isEmpty() -> false
                else -> {
                    fun digits(g: List<String>) = g[2].toIntOrNull() ?: 38
                    val (s, u) = (a[3].toIntOrNull() ?: 0) to (b[3].toIntOrNull() ?: 0)
                    s <= u && digits(a) - s <= digits(b) - u
                }
            }
            // a length without a unit counts bytes
            "varchar2", "char" -> longer(1) && (a[4] == b[4] || a[4] == "byte" || a[4].isEmpty())
            "nvarchar2", "nchar", "raw" -> longer(1)
            "float" -> longer(126)
            "timestamp", "timestamp with time zone", "timestamp with local time zone" -> longer(6)
            else -> false
        }
    }
}
