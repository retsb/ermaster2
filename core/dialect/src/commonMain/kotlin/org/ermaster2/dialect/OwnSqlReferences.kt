package org.ermaster2.dialect

import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table

/**
 * Tables and views the model's own SQL names at places where only one can stand: `CREATE TRIGGER … ON t`, `CREATE POLICY … ON t`,
 * `ALTER TABLE t`, `GRANT … ON t`, `REFERENCES t`, `RETURNS SETOF t`, `t%ROWTYPE`. The bodies of functions are left out: they also
 * name variables, `WITH` queries, temporary and system tables, and a check that is often wrong hides the findings that are right.
 */
internal object OwnSqlReferences {

    /** A name a block uses: not in the model ([table] `null`), or created only behind the block. */
    data class Finding(val name: String, val table: Table?)

    private const val PART = """(?:"[^"]+"|`[^`]+`|\[[^\]]+\]|[\p{L}_][\p{L}\p{N}_$#]*)"""
    private const val NAME = """$PART(?:\s*\.\s*$PART)*+"""
    private val PARTS = Regex(PART)
    private val WHOLE_NAME = Regex("""($NAME)\s*(?:\([^)]*\))?""")

    private fun regex(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

    private val TRIGGER = regex(
        """\bCREATE\s+(?:OR\s+(?:REPLACE|ALTER)\s+)?(?:(?:CONSTRAINT|TEMP|TEMPORARY|(?:NON)?EDITIONABLE|DEFINER\s*=\s*\S+)\s+)*+TRIGGER\b[^;]{0,2000}?\bON\s+($NAME)""",
    )
    private val POLICY = regex("""\bCREATE\s+POLICY\s+$PART\s+ON\s+($NAME)""")

    /** Not with `IF EXISTS`: the script expects that the table may be missing. */
    private val ALTER = regex("""\bALTER\s+TABLE\s+(?!IF\s+EXISTS\b)(?:ONLY\s+)?($NAME)""")
    private val REFERENCES = regex("""\bREFERENCES\s+(?!ON\b|TO\b)($NAME)""")
    private val SETOF = regex("""\bSETOF\s+($NAME)""")
    private val ROWTYPE = regex("""%\s*ROWTYPE\b""")
    private val NAME_AT_END = Regex("""(?:^|[^\p{L}\p{N}_$#."])($NAME)\s*$""")

    /** At the start of a statement: `ALTER DEFAULT PRIVILEGES … GRANT … ON TABLES` names no table. */
    private val GRANT = regex("""^[ \t]*(?:GRANT|REVOKE|DENY)\b([^;]{0,4000}?)\bON\s+([^;]{0,4000}?)\s+(?:TO|FROM)\b""")

    /** SQL Server needs no `;` between the statements. */
    private val GRANT_START = Regex("""^[ \t]*(?:GRANT|REVOKE|DENY)\b""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    /** `SELECT … INTO t` creates a table (PostgreSQL, SQL Server). */
    private val SELECT_INTO = regex("""\bSELECT\b[^;]{0,4000}?\bINTO\s+($NAME)""")

    /** A name with a word behind it, as in a declaration: `c t_cursor`. */
    private val DECLARED = Regex("""\b([\p{L}_][\p{L}\p{N}_$#]*)\s+[\p{L}_]""")
    private val CURSOR = regex("""\bCURSOR\s+($PART)""")
    private val RENAMED = regex("""\bRENAME\s+TO\s+($NAME)""")
    private val GRANT_PREFIX = regex("""^(?:TABLE\s+|OBJECT\s*::\s*)""")

    /** What the blocks create themselves, of whatever kind: rights on a sequence look like those on a table. */
    private val CREATED = regex(
        """\bCREATE\s+(?:[\w=@`%]+\s+){0,6}?(?:TABLE|VIEW|SEQUENCE|SYNONYM|FUNCTION|PROCEDURE|PACKAGE|TYPE|DOMAIN|ALIAS)\s+(?:IF\s+NOT\s+EXISTS\s+)?($NAME)""",
    )

    private val PARENTHESES = Regex("""\([^)]*\)""")

    /** Rights a table can have; others (EXECUTE, USAGE …) are about something else. */
    private val TABLE_RIGHTS = setOf("select", "insert", "update", "delete", "truncate", "references", "trigger", "maintain", "all", "index", "alter")

    /** Not the name of a table behind `ON` of a trigger (database and schema triggers). */
    private val NO_TABLE = setOf("database", "schema", "all", "nested", "pluggable")

    /** Result types behind `SETOF` that the type system does not list or that consist of two words. */
    private val PSEUDO_TYPES = setOf("record", "trigger", "void", "double", "bit", "national", "refcursor", "unknown", "cstring", "name", "tid", "xid", "xid8", "cid", "oid",
        "aclitem", "pg_lsn", "regclass", "regproc", "regprocedure", "regtype", "regrole", "regnamespace", "jsonpath", "timestamp", "time", "interval", "character", "hstore",
        "geometry", "geography", "geometry_dump", "geomval", "raster", "box2d", "box3d")
    private val SYSTEM_SCHEMAS = setOf("pg_catalog", "information_schema", "sys", "system", "mysql", "performance_schema")
    private val SYSTEM_NAME = regex("""(?:pg_|sqlite_|v\$|v_\$|dba_|all_|sys|nls_|dual$).*""")

    /** Views of the Oracle catalog behind `user_`: the prefix alone could be a table of the model. */
    private val USER_VIEWS = (
        "tables tab_columns tab_cols views objects constraints cons_columns indexes ind_columns sequences triggers source errors users segments extents tab_privs " +
            "role_privs sys_privs synonyms jobs scheduler_jobs sdo_geom_metadata sdo_index_metadata procedures arguments types type_attrs tablespaces free_space " +
            "tab_comments col_comments dependencies mviews lobs db_links tab_partitions ind_partitions tab_statistics recyclebin"
        ).split(' ').map { "user_$it" }.toSet() + setOf("session_privs", "session_roles", "role_tab_privs", "role_role_privs", "role_sys_privs", "dictionary", "dict", "cat", "tab")

    /** Tables and views PostGIS creates. */
    private val POSTGIS = setOf("spatial_ref_sys", "geometry_columns", "geography_columns", "raster_columns", "raster_overviews")

    fun check(d: Diagram): List<Pair<SqlBlock, Finding>> {
        if (d.sqlBlocks.isEmpty()) return emptyList()
        val config = DialectConfig.of(d.database)
        val code = d.sqlBlocks.associateWith { SqlText.withoutComments(it.sql, d.database, strings = true) }
        val created = code.values.flatMap { c -> (CREATED.findAll(c) + RENAMED.findAll(c) + (if (d.database == Database.POSTGRESQL || d.database == Database.SQLSERVER) SELECT_INTO.findAll(c) else emptySequence())).map { parts(it.groupValues[1]).last() } }.toMutableSet()
        if (d.database == Database.ORACLE) created += USER_VIEWS
        if (d.database == Database.POSTGRESQL) created += POSTGIS
        // cursors and variables, which may be declared in the block of the package
        val declared = if (d.database != Database.ORACLE) emptySet() else code.values.flatMap { c -> (CURSOR.findAll(c) + DECLARED.findAll(c)).map { parts(it.groupValues[1]).last() } }.toSet()
        // the sequences behind serial columns
        if (d.database == Database.POSTGRESQL) d.tables.forEach { t -> t.columns.mapTo(created) { "${t.name}_${it.name}_seq".lowercase() } }
        val tables = d.tables.groupBy { it.name.lowercase() }
        val schemas = (d.schemasInUse + listOfNotNull(config.identifiers.defaultSchema)).map { it.lowercase() }.toSet()

        /** [early]: the database accepts the name before the table exists. */
        fun finding(b: SqlBlock, written: String, early: Boolean = false): Finding? {
            val parts = parts(written)
            val name = parts.last()
            val schema = parts.dropLast(1).lastOrNull()
            if (parts.size > 2 || name in created || schema in SYSTEM_SCHEMAS || (schema == null && SYSTEM_NAME.matches(name))) return null
            // a schema the model does not use belongs to somebody else
            if (schema != null && (!config.features.schemas || schema !in schemas)) return null
            val found = config.inSchema(d, tables[name].orEmpty(), schema, ignoreCase = true).firstOrNull() ?: return Finding(display(written), null)
            val later = b.position == SqlPosition.BEFORE_TABLES || (found.isView && b.position == SqlPosition.BEFORE_VIEWS)
            return if (later && !early) Finding(display(written), found) else null
        }

        return code.flatMap { (b, c) ->
            val findings = buildList {
                for (r in listOf(TRIGGER, POLICY, ALTER, REFERENCES)) r.findAll(c).map { it.groupValues[1] }.filter { it.lowercase() !in NO_TABLE }.forEach { add(finding(b, it)) }
                SETOF.findAll(c).map { it.groupValues[1] }.filter { isRelation(it, d, config) }.forEach { add(finding(b, it)) }
                // Oracle compiles the function again when the table is there
                if (d.database == Database.ORACLE) rowTypes(c).filter { '.' in it || it.trim('"').lowercase() !in declared }.forEach { add(finding(b, it, early = true)) }
                SqlText.statements(c, d.database).forEach { s ->
                    val statement = c.substring(s.start, s.end)
                    val starts = if (d.database == Database.SQLSERVER) GRANT_START.findAll(statement).map { it.range.first }.toList() else listOf(0)
                    val grants = starts.mapIndexedNotNull { i, at -> GRANT.find(statement.substring(at, starts.getOrElse(i + 1) { statement.length })) }
                    grants.forEach { m -> grantedOn(m.groupValues[1], m.groupValues[2]).forEach { add(finding(b, it)) } }
                }
            }
            findings.filterNotNull().distinct().map { b to it }
        }
    }

    /** What `%ROWTYPE` stands behind. */
    private fun rowTypes(code: String): List<String> = ROWTYPE.findAll(code)
        .mapNotNull { NAME_AT_END.find(code.substring(maxOf(0, it.range.first - 200), it.range.first))?.groupValues?.get(1) }.distinct().toList()

    /** The tables in the list behind `ON`; none if the rights or the list are about something else. */
    private fun grantedOn(rights: String, objects: String): List<String> {
        val words = rights.replace(PARENTHESES, " ").replace(regex("""^\s*GRANT\s+OPTION\s+FOR\b"""), " ").split(',').map { it.trim().substringBefore(' ').lowercase() }
        if (words.any { it !in TABLE_RIGHTS }) return emptyList()
        val names = objects.trim().replace(GRANT_PREFIX, "").replace(PARENTHESES, "").split(',').map { WHOLE_NAME.matchEntire(it.trim())?.groupValues?.get(1) }
        // ALL TABLES IN SCHEMA a, b: the others are schemas, too
        return if (names.first() == null) emptyList() else names.filterNotNull()
    }

    /** `SETOF` also takes plain types: only what is no known type can be a table. */
    private fun isRelation(name: String, d: Diagram, config: DialectConfig): Boolean {
        val simple = parts(name).last()
        return simple !in PSEUDO_TYPES && !simple.startsWith("any") && config.typeSystem.classify(simple) !is TypeCheck.Known && d.tables.none { t -> t.columns.any { OwnSql.simpleName(it.type) == simple } }
    }

    private fun parts(name: String): List<String> = PARTS.findAll(name).map { it.value.trim('"', '`', '[', ']').lowercase() }.toList()

    private fun display(name: String): String = PARTS.findAll(name).joinToString(".") { it.value.trim('"', '`', '[', ']') }
}
