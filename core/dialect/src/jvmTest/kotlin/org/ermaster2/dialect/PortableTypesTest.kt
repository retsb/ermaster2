package org.ermaster2.dialect

import org.ermaster2.model.Database
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortableTypesTest {

    private fun config(database: Database) = DialectConfig.of(database)

    /** Modifiers to try the targets with: kinds that keep one get an example. */
    private val sampleArguments = mapOf(
        PortableKind.CHAR to listOf("20"), PortableKind.VARCHAR to listOf("20"), PortableKind.BINARY to listOf("16"),
        PortableKind.VARBINARY to listOf("16"), PortableKind.DECIMAL to listOf("10", "2"), PortableKind.TIME to listOf("3"),
        PortableKind.TIMESTAMP to listOf("3"), PortableKind.TIMESTAMPTZ to listOf("3"), PortableKind.VECTOR to listOf("3"),
    )

    @Test
    fun `every built-in type has a kind or is listed without one`() = Database.entries.forEach { db ->
        val types = config(db).typeSystem
        val rules = assertNotNull(config(db).types.portable, "${db.id}: types.portable")
        // a type defined by a pattern only (H2 interval, which needs a field) counts as built in
        // types of extensions (pgvector) may have a kind too
        val builtIn = (config(db).types.builtIn + config(db).types.patterns.keys).map { it.lowercase() }.distinct()
        val extensionTypes = config(db).extensions.flatMap { e -> e.types.map { it.lowercase() } }.toSet()
        // a type with a word argument (SQL Server varchar(max)) may have a kind of its own, besides its base type
        val (spelled, bases) = rules.from.keys.partition { '(' in it }
        spelled.forEach { assertEquals(TypeCheck.Known(it.substringBefore('(')), types.classify(it), "${db.id}: $it") }
        val listed = bases.filter { it !in extensionTypes || it in builtIn } + rules.withoutEquivalent.map { it.lowercase() }
        assertEquals(builtIn.sorted(), listed.sorted(), "${db.id}: every built-in type exactly once in from or withoutEquivalent")
        assertEquals(listed.size, listed.toSet().size, "${db.id}: no type twice")
        // the keys are the names the type system gives
        bases.forEach {
            // a pattern-only type is checked in a spelling the pattern allows (H2: interval day to second)
            val ownPattern = config(db).types.patterns[it]?.let { p -> Regex(p).matches(it) } == true
            val spelled = when {
                it in extensionTypes -> "$it(3)" // pgvector's vector needs its dimensions
                it in config(db).types.stringArguments.map(String::lowercase) -> "$it('a')" // enum('a')
                it in config(db).types.builtIn.map(String::lowercase) || ownPattern -> it
                else -> "$it day to second"
            }
            assertEquals(TypeCheck.Known(it), types.classify(spelled), "${db.id}: $it")
        }
    }

    @Test
    fun `every kind has a valid type in every database`() = Database.entries.forEach { db ->
        val types = config(db).typeSystem
        assertEquals(PortableKind.entries.toSet(), config(db).types.portable!!.to.keys, "${db.id}: a target for every kind")
        PortableKind.entries.filter { it != PortableKind.ARRAY }.forEach { kind ->
            listOf(null, sampleArguments[kind]).distinct().forEach { arguments ->
                types.choices(kind).indices.forEach { choice ->
                    val target = assertNotNull(types.fromPortable(PortableType(kind, arguments), choice), "${db.id}: $kind")
                    assertTrue(types.classify(target.type) is TypeCheck.Known, "${db.id}: $kind$arguments ($choice) → ${target.type} is a built-in type")
                    assertTrue(!types.missingLength(target.type), "${db.id}: $kind$arguments ($choice) → ${target.type} has its length")
                }
            }
        }
        val array = types.fromPortable(PortableType(PortableKind.TEXT, array = true))!!
        assertTrue(types.classify(array.type) is TypeCheck.Known, "${db.id}: array → ${array.type}")
    }

    @Test
    fun `a kind comes back as itself or wider`() {
        // a database without the kind stores it in a wider one, or reports what is lost
        val wider = mapOf(
            PortableKind.INT16 to setOf(PortableKind.INT32, PortableKind.INT64), PortableKind.INT32 to setOf(PortableKind.INT64),
            PortableKind.FLOAT32 to setOf(PortableKind.FLOAT64), PortableKind.CHAR to setOf(PortableKind.VARCHAR),
            PortableKind.BINARY to setOf(PortableKind.VARBINARY, PortableKind.BLOB), PortableKind.VARBINARY to setOf(PortableKind.BLOB),
            // Oracle: date holds a time too; number(19) holds every int64, but more than an int64 can
            PortableKind.DATE to setOf(PortableKind.TIMESTAMP),
            PortableKind.INT64 to setOf(PortableKind.DECIMAL),
        )
        Database.entries.forEach { db ->
            val types = config(db).typeSystem
            PortableKind.entries.filter { it != PortableKind.ARRAY }.forEach { kind ->
                val target = types.fromPortable(PortableType(kind, sampleArguments[kind]))!!
                if (target.loss == null) {
                    val back = types.portable(target.type)?.kind
                    assertTrue(back == kind || back in wider[kind].orEmpty(), "${db.id}: $kind → ${target.type} → $back")
                }
            }
        }
    }

    @Test
    fun `standard expressions are recognized in any spelling and written in the database's`() {
        val pg = config(Database.POSTGRESQL).typeSystem
        val mysql = config(Database.MYSQL).typeSystem
        assertEquals("currentTimestamp", pg.standardExpression(" NOW( ) "))
        assertEquals("CURRENT_TIMESTAMP", mysql.expression("currentTimestamp"))
        assertEquals("(uuid())", mysql.expression(pg.standardExpression("gen_random_uuid()")!!))
        assertNull(config(Database.SQLITE).typeSystem.expression("randomUuid"))
        assertNull(pg.standardExpression("random()"))
    }

    private fun translate(type: String, from: Database, to: Database): TargetType? =
        config(from).typeSystem.portable(type)?.let { config(to).typeSystem.fromPortable(it) }

    @Test
    fun `types between databases`() {
        val pg = Database.POSTGRESQL
        val sqlite = Database.SQLITE
        val mysql = Database.MYSQL
        val mariadb = Database.MARIADB
        // from PostgreSQL
        assertEquals(TargetType("varchar(20)"), translate("character varying(20)", pg, mysql))
        assertEquals(TargetType("longtext"), translate("varchar", pg, mysql), "MySQL needs a length: unlimited is longtext")
        assertEquals(TargetType("datetime(6)", TypeLoss.TIME_ZONE), translate("timestamptz", pg, mysql), "microseconds as in PostgreSQL")
        assertEquals(TargetType("datetime(6)"), translate("timestamp", pg, mysql))
        assertEquals(TargetType("time(6)"), translate("time", pg, mysql))
        assertEquals(TargetType("decimal(65,30)"), translate("numeric", pg, mysql), "decimal alone has no decimal places in MySQL")
        assertEquals(TargetType("decimal(10,2)"), translate("numeric(10,2)", pg, mysql))
        assertEquals(TargetType("datetime(3)"), translate("timestamp(3)", pg, mysql))
        assertEquals(TargetType("longtext"), translate("text", pg, mysql))
        assertEquals(TargetType("longblob"), translate("bytea", pg, mysql))
        assertEquals(TargetType("char(36)", TypeLoss.TEXT), translate("uuid", pg, mysql))
        assertEquals(TargetType("uuid"), translate("uuid", pg, mariadb))
        assertEquals(TargetType("json", TypeLoss.ARRAY_AS_JSON), translate("text[]", pg, mysql))
        assertEquals(TargetType("TEXT", TypeLoss.ARRAY_AS_TEXT), translate("integer[]", pg, sqlite))
        assertEquals(TargetType("DECIMAL(10,2)"), translate("numeric(10, 2)", pg, sqlite))
        assertEquals(TargetType("TEXT", TypeLoss.JSON_VALIDATION), translate("jsonb", pg, sqlite))
        assertEquals(TargetType("INTEGER"), translate("bigserial", pg, sqlite))
        assertEquals(TargetType("double"), translate("double precision", pg, mysql))
        assertNull(translate("pg_lsn", pg, mysql), "no counterpart: kept and reported")
        assertEquals(TargetType("varchar(43)", TypeLoss.TEXT), translate("inet", pg, mysql))
        assertEquals(TargetType("inet"), translate("inet6", Database.MARIADB, pg))
        assertEquals(TargetType("numeric(19,2)"), translate("money", pg, Database.H2))
        assertEquals(TargetType("numeric(19,4)"), translate("money", Database.SQLSERVER, pg))
        assertEquals(TargetType("varchar(17)", TypeLoss.TEXT), translate("macaddr", pg, mysql))
        assertEquals(TargetType("smallint"), translate("year", mysql, pg))
        assertEquals(TargetType("varchar(6)", TypeLoss.VALUES), translate("enum('small','medium','large')", mysql, pg))
        assertEquals(TargetType("varchar(8)", TypeLoss.TEXT), translate("set('a','b','it''s')", mysql, pg))
        assertEquals(TargetType("geometry"), translate("point", mysql, Database.H2))
        assertEquals(TargetType("vector(3)"), translate("vector(3, float32)", Database.ORACLE, pg))
        assertEquals(TargetType("vector(3)"), translate("vector(3)", pg, Database.MARIADB))
        assertNull(translate("geometry", pg, mysql), "own and extension types have no kind")
        // to PostgreSQL
        assertEquals(TargetType("timestamp"), translate("datetime", mysql, pg))
        assertEquals(TargetType("timestamptz"), translate("timestamp", mysql, pg))
        assertEquals(TargetType("integer"), translate("int(11)", mysql, pg), "display width dropped")
        assertEquals(TargetType("time(6)", TypeLoss.TIME_ZONE), translate("timetz", pg, mysql), "the source type loses its zone")
        assertEquals(TargetType("mediumtext"), config(mysql).typeSystem.fromPortable(PortableType(PortableKind.TEXT), 1))
        assertEquals(TargetType("bigint"), translate("int unsigned", mysql, pg), "unsigned needs the wider kind")
        assertEquals(TargetType("numeric(20)"), translate("bigint unsigned", mysql, pg))
        assertEquals(TargetType("text"), translate("tinytext", mysql, pg))
        assertEquals(TargetType("bytea"), translate("varbinary(16)", mysql, pg))
        assertEquals(TargetType("bigint"), translate("INTEGER", sqlite, pg))
        assertEquals(TargetType("timestamp"), translate("DATETIME", sqlite, pg))
        assertEquals(TargetType("uuid"), translate("uuid", mariadb, pg))
        // to and from H2: arrays as "type array", intervals with a field, time zones kept
        val h2 = Database.H2
        assertEquals(TargetType("varchar(20) array"), translate("varchar(20)[]", pg, h2))
        assertEquals(TargetType("clob"), translate("text", pg, h2))
        assertEquals(TargetType("varchar"), config(h2).typeSystem.fromPortable(PortableType(PortableKind.TEXT), 1))
        assertEquals(TargetType("timestamp with time zone"), translate("timestamptz", pg, h2))
        assertEquals(TargetType("interval day to second", TypeLoss.INTERVAL_DAY_TO_SECOND), translate("interval", pg, h2))
        assertEquals(TargetType("interval year to month", TypeLoss.INTERVAL_YEAR_TO_MONTH), config(h2).typeSystem.fromPortable(PortableType(PortableKind.INTERVAL), 1))
        assertEquals(TargetType("varbinary(16)"), translate("varbinary(16)", mysql, h2))
        assertEquals(TargetType("blob"), translate("longblob", mysql, h2))
        assertEquals(TargetType("bigint"), translate("int unsigned", mysql, h2))
        assertEquals(TargetType("uuid"), translate("uuid", mariadb, h2))
        assertEquals(TargetType("clob", TypeLoss.TEXT), translate("xml", pg, h2))
        assertEquals(TargetType("integer[]"), translate("integer array", h2, pg))
        assertEquals(TargetType("interval"), translate("interval hour to minute", h2, pg))
        assertEquals(TargetType("timestamptz"), translate("timestamp with time zone", h2, pg))
        assertEquals(TargetType("text"), translate("clob", h2, pg))
        assertEquals(TargetType("varchar(30)"), translate("varchar_ignorecase(30)", h2, pg))
        assertEquals(TargetType("smallint"), translate("tinyint", h2, pg))
        assertEquals(TargetType("json", TypeLoss.ARRAY_AS_JSON), translate("integer array", h2, mysql))
        assertNull(translate("java_object", h2, pg), "no kind: kept and reported")
        assertEquals(TargetType("text", TypeLoss.TEXT), translate("geometry", h2, pg), "PostgreSQL has no geometry without PostGIS")
        assertEquals(TargetType("geometry"), translate("geometry(point, 4326)", h2, mysql))
        // within the MySQL family and from SQLite
        assertEquals(TargetType("char(36)", TypeLoss.TEXT), translate("uuid", mariadb, mysql))
        assertEquals(TargetType("REAL"), translate("double", mysql, sqlite))
        assertEquals(TargetType("bigint"), translate("INTEGER", sqlite, mysql))
        // to and from SQL Server: Unicode text, max instead of a length beyond the range, bit for boolean
        val mssql = Database.SQLSERVER
        assertEquals(TargetType("nvarchar(20)"), translate("varchar(20)", pg, mssql))
        assertEquals(TargetType("nvarchar(max)"), translate("varchar(10000)", pg, mssql), "nvarchar holds at most 4000 characters")
        assertEquals(TargetType("nvarchar(max)"), translate("varchar", pg, mssql))
        assertEquals(TargetType("nvarchar(max)"), translate("text", pg, mssql))
        assertEquals(TargetType("varchar(max)", TypeLoss.CODE_PAGE), config(mssql).typeSystem.fromPortable(PortableType(PortableKind.TEXT), 1))
        assertEquals(TargetType("bit"), translate("boolean", pg, mssql))
        assertEquals(TargetType("datetimeoffset(3)"), translate("timestamptz(3)", pg, mssql))
        assertEquals(TargetType("datetime2"), translate("timestamp", pg, mssql))
        assertEquals(TargetType("uniqueidentifier"), translate("uuid", pg, mssql))
        assertEquals(TargetType("varbinary(max)"), translate("bytea", pg, mssql))
        assertEquals(TargetType("nvarchar(max)", TypeLoss.JSON_VALIDATION), translate("jsonb", pg, mssql))
        assertEquals(TargetType("decimal(38,10)", TypeLoss.LENGTH), translate("numeric", pg, mssql))
        assertEquals(TargetType("text"), translate("nvarchar(max)", mssql, pg))
        assertEquals(TargetType("varchar(30)"), translate("nvarchar(30)", mssql, pg))
        assertEquals(TargetType("bytea"), translate("varbinary(max)", mssql, pg))
        assertEquals(TargetType("boolean"), translate("bit", mssql, pg))
        assertEquals(TargetType("smallint"), translate("tinyint", mssql, pg))
        assertEquals(TargetType("timestamp"), translate("datetime2(3)", mssql, pg).let { it?.copy(type = it.type.substringBefore('(')) })
        assertEquals(TargetType("uuid"), translate("uniqueidentifier", mssql, pg))
        assertNull(translate("hierarchyid", mssql, pg), "no kind: kept and reported")
    }

    @Test
    fun `SQL Server types with max and identical foreign key types`() {
        val types = config(Database.SQLSERVER).typeSystem
        assertEquals(TypeCheck.Known("varchar"), types.classify("varchar(max)"))
        assertEquals(TypeCheck.Known("nvarchar"), types.classify("NVARCHAR(MAX)"))
        assertEquals(TypeCheck.Invalid, types.classify("char(max)"))
        assertEquals(TypeCheck.Invalid, types.classify("nvarchar(4001)"))
        assertTrue(types.notInKeys("varchar(max)") && types.notInKeys("nvarchar( max )") && !types.notInKeys("varchar(10)"))
        assertTrue(types.missingLength("nvarchar") && !types.missingLength("nvarchar(max)"))
        assertTrue(types.identical("int", "integer"))
        assertTrue(types.identical("decimal", "decimal(18, 0)"))
        assertTrue(types.identical("varchar", "varchar(1)"))
        assertTrue(!types.identical("varchar(20)", "varchar(10)"))
        assertTrue(!types.identical("numeric(18,0)", "decimal(18,0)"))
        assertTrue(!types.identical("bigint", "int"))
        assertEquals("2025", types.minimumVersion("json"))
        assertNull(types.minimumVersion("nvarchar(max)"))
        assertEquals("N'顧客'", config(Database.SQLSERVER).naming.literal("顧客"))
        assertEquals("'it''s'", config(Database.SQLSERVER).naming.literal("it's"))
    }

    @Test
    fun `the precision of a timestamp with time zone goes before the time zone`() {
        val type = PortableType(PortableKind.TIMESTAMPTZ, listOf("0"))
        for (db in listOf(Database.POSTGRESQL, Database.H2, Database.ORACLE)) {
            val spelled = assertNotNull(config(db).typeSystem.fromPortable(type)).type
            assertTrue(spelled.matches(Regex("""(timestamp|timestamptz)\(0\)( with time zone)?""")), "${db.id}: $spelled")
        }
    }
}
