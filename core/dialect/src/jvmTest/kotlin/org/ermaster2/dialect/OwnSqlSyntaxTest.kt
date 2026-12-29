package org.ermaster2.dialect

import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

class OwnSqlSyntaxTest {

    private fun found(sql: String, database: Database = Database.POSTGRESQL): List<String> =
        OwnSqlSyntax.check(Diagram(database = database, sqlBlocks = listOf(SqlBlock("s", "x", SqlPosition.AT_END, sql)))).map { it.second.removePrefix("Eigenes SQL „x“: ") }

    @Test
    fun `typing errors at the start of a statement are found`() {
        assertEquals(listOf("„EhhhhNUM“ nach CREATE TYPE … AS unbekannt, erwartet: ENUM, RANGE, ("), found("CREATE TYPE ticket_state AS EhhhhNUM ('open', 'waiting', 'done');"))
        assertEquals(listOf("unbekannte Anweisung „GRNAT“"), found("SELECT 1; -- a;\nGRNAT SELECT ON a TO b;"))
        assertEquals(listOf("„TRIGER“ nach CREATE unbekannt", "„FUNCTON“ nach DROP unbekannt"), found("CREATE OR REPLACE TRIGER a; DROP FUNCTON b()"))
        assertEquals(listOf("„OBJEKT“ nach CREATE TYPE … AS unbekannt, erwartet: OBJECT, TABLE, VARRAY, VARYING, OPAQUE, JSON"), found("CREATE TYPE a.b FORCE AS OBJEKT (x number);\n/", Database.ORACLE))
        assertEquals(listOf("„TABEL“ nach CREATE TYPE … AS unbekannt, erwartet: TABLE"), found("CREATE TYPE [a b] AS TABEL (x int)", Database.SQLSERVER))
        assertEquals(listOf("„TRIGER“ nach CREATE unbekannt"), found("CREATE DEFINER='a'@'%' TRIGER t BEFORE INSERT ON a FOR EACH ROW SET NEW.a = 1", Database.MYSQL))
        // behind a routine the next statement is seen again
        assertEquals(listOf("unbekannte Anweisung „INSRT“"), found("CREATE PROCEDURE IF NOT EXISTS p(x int) BEGIN IF x <> IF(x, 1, 0) THEN SELECT 1; END IF; IF (x) THEN SELECT 2; END IF; END;\nINSRT INTO a VALUES (1)", Database.MYSQL))
        assertEquals(listOf("unbekannte Anweisung „INSRT“"), found("CREATE TRIGGER t AFTER INSERT ON a BEGIN UPDATE a SET b = CASE WHEN 1 THEN 2 END; END; INSRT INTO a VALUES (1)", Database.SQLITE))
        assertEquals(listOf("unbekannte Anweisung „INSRT“"), found("CREATE FUNCTION f RETURN number IS BEGIN RETURN 1; END;\n/\nINSRT INTO a VALUES (1);", Database.ORACLE))
        assertEquals(listOf("unbekannte Anweisung „INSRT“"), found("DELIMITER //\nCREATE PROCEDURE p() BEGIN SELECT 1; END//\nINSRT INTO a VALUES (1)//\nDELIMITER ;", Database.MYSQL))
    }

    @Test
    fun `open quotes and parentheses are found`() {
        assertEquals(listOf("„'“ wird nicht geschlossen"), found("CREATE TYPE a AS ENUM ('open, 'done');"))
        assertEquals(listOf("„\$body\$“ wird nicht geschlossen"), found("CREATE FUNCTION f() AS \$body\$ SELECT 1; $$ LANGUAGE sql"))
        assertEquals(listOf("„/*“ wird nicht geschlossen"), found("SELECT 1; /* a /* b */"))
        assertEquals(listOf("„(“ wird nicht geschlossen"), found("CREATE TYPE a AS ENUM ('(';"))
        assertEquals(listOf("„)“ ohne öffnende Klammer"), found("GRANT SELECT ON a) TO b"))
    }

    @Test
    fun `correct SQL gives no warning`() {
        val fine = listOf(
            Database.POSTGRESQL to "CREATE TYPE a; CREATE TYPE a AS (x int); CREATE TYPE a AS RANGE (subtype = int); CREATE TYPE a (INPUT = f); CREATE UNIQUE INDEX i ON t (a)",
            Database.POSTGRESQL to "CREATE FUNCTION f() RETURNS int LANGUAGE sql BEGIN ATOMIC SELECT CASE WHEN true THEN 1 END; SELECT 2; END; ALTER DEFAULT PRIVILEGES GRANT SELECT ON TABLES TO a",
            Database.POSTGRESQL to "SELECT E'it\\'s', a\$b, \"(\" /* a /* b */ ' */; BEGIN; \\connect x\nCOMMIT; CREATE FOREIGN DATA WRAPPER w; CREATE FOREIGN TABLE t (a int)",
            Database.POSTGRESQL to "COPY a (b) FROM stdin;\nBerlin\t1\nit's (\n\\.\n\\echo it's done\nSELECT ARRAY[coalesce(v[1], 0)] FROM a; CREATE RULE r AS ON INSERT TO v DO INSTEAD (INSERT INTO a VALUES (1); INSERT INTO b VALUES (2);); SELECT 1",
            Database.ORACLE to "SET SERVEROUTPUT ON\n  PROMPT it's\nBEGIN\n  IF 1 = 1 THEN NULL; END IF;\nEND;\n/\nSET ROLE a;\nSELECT nq'[it's]' FROM dual;\nCREATE TABLE a (b int,\n  prompt clob);\nCREATE USECASE DOMAIN d AS (a AS number);",
            Database.POSTGRESQL to "SELECT 'x' \\gexec\n\\copy a from stdin\nit's (\n\\.\nSELECT 1 \\gset\nSELECT 2",
            Database.ORACLE to "EXEC p( -\n  'x')\nHOST echo it's\nCREATE VIEW v AS WITH FUNCTION f RETURN number IS BEGIN RETURN 1; END; SELECT f() x FROM dual;\n/",
            Database.SQLITE to ".print it's\nSELECT 1;\n.read a.sql", Database.MARIADB to "CREATE PACKAGE p FUNCTION f() RETURNS INT; PROCEDURE q(); END; SELECT 1",
            Database.MYSQL to "CREATE FUNCTION g(x INT) RETURNS INT NO SQL LANGUAGE JAVASCRIPT AS $$ let y = x; return y; $$; SELECT 1",
            Database.H2 to "// it's a comment\n/* a /* b */ it's */ DECLARE GLOBAL TEMPORARY TABLE t (a int)",
            Database.MYSQL to "CREATE TRIGGER e BEFORE UPDATE ON t FOR EACH ROW BEGIN IF NEW.end IS NULL THEN SET NEW.end = NOW(); END IF; SET NEW.b = 2; END ;\nCREATE TABLE event (id int, begin date); CREATE TABLE y (a int)",
            Database.ORACLE to "PROMPT it's (\nREM don't\nSELECT q'[it's (]', sys\$a\$b FROM dual;\nDECLARE\n  rem number;\nBEGIN\n  NULL;\nEND;\n/\nCREATE TYPE BODY a AS MEMBER FUNCTION f RETURN number IS BEGIN RETURN 1; END; END;\n/",
            Database.SQLSERVER to "sp_rename 'a', 'b'\nGO\nCREATE PROC p AS SELECT [it's (]; foo: GOTO foo; END;\nGO 2\nCREATE TYPE t FROM int; ;WITH x AS (SELECT 1 a) SELECT * FROM x",
            Database.MYSQL to "SELECT 5--1, 'it\\'s' # don't (\n; CREATE ALGORITHM=MERGE DEFINER=`a b`@`%` SQL SECURITY INVOKER VIEW v AS SELECT 1; /*!40101 SET NAMES utf8 */; CREATE DEFINER=CURRENT_USER() EVENT e ON SCHEDULE EVERY 1 DAY DO BEGIN x: LOOP LEAVE x; END LOOP; END",
            Database.MARIADB to "BEGIN NOT ATOMIC DECLARE i int; FOR i IN 1..2 DO SELECT i; END FOR; REPEAT SELECT REPEAT('a', 2); UNTIL 1 END REPEAT; END; CREATE SEQUENCE s",
            Database.SQLITE to "PRAGMA user_version = 7; CREATE VIRTUAL TABLE t USING fts5(a); CREATE TEMP TRIGGER t AFTER INSERT ON a BEGIN SELECT 1; END",
            Database.H2 to "CREATE CACHED LOCAL TEMPORARY TABLE t (a int); CREATE ALIAS a AS $$ int f() { return ')'; } $$; DROP ALL OBJECTS; CREATE PRIMARY KEY ON t (a)",
        )
        fine.forEach { (database, sql) -> assertEquals(emptyList(), found(sql, database), "$database: $sql") }
    }

    @Test
    fun `the end of a statement is found behind any DEFINER and IF`() {
        fun parts(sql: String, database: Database = Database.MYSQL): List<String> =
            SqlText.withoutComments(sql, database, strings = true).let { code -> SqlText.statements(code, database).map { sql.substring(it.start, it.end) } }
        for (account in listOf("'root'@'localhost'", "root@localhost", "`a b` @ `%`", "event@localhost", "root@view", "root@a.view", "root@aggregate", "sql", "CURRENT_USER ( )", "/* a */ 'x'", "a.b@10.0.0.%")) {
            val routine = "CREATE DEFINER = $account PROCEDURE p() BEGIN SELECT IF(a, b, c); IF (a) THEN SELECT 1; END IF; END"
            assertEquals(listOf(routine, "SELECT 2"), parts("$routine; SELECT 2"), account)
        }
        assertEquals(3, parts("CREATE DEFINER=a@b SQL SECURITY INVOKER VIEW v AS SELECT event FROM t; BEGIN; SELECT 2").size)
        assertEquals(listOf("IF (a THEN", "SELECT 1"), parts("IF (a THEN; SELECT 1"))
        assertEquals(listOf("SELECT 1"), parts("\\copy a from stdin\nit's;\n\\.\n\\copy b from stdin\nSELECT 1", Database.POSTGRESQL))
    }

    /** One step of a regular expression per part ended in a StackOverflowError (#216). */
    @Test
    fun `names with many parts are read`() {
        val parts = ".a".repeat(50_000)
        for ((database, sql) in listOf(
            Database.POSTGRESQL to "ALTER TABLE a$parts x", Database.POSTGRESQL to "CREATE TYPE a$parts x", Database.SQLSERVER to "GRANT SELECT ON a$parts TO b",
            Database.ORACLE to "CREATE " + "TEMP ".repeat(20_000) + "TRIGGER;",
        )) {
            val d = Diagram(database = database, sqlBlocks = listOf(SqlBlock("s", "x", SqlPosition.BEFORE_TABLES, sql)))
            ModelCheck.check(d)
            OwnSql.createdTypes(d)
            OwnSql.section(d, SqlPosition.BEFORE_TABLES)
        }
    }

    @Test
    fun `large blocks are checked and written fast`() {
        val blocks = listOf(
            Database.POSTGRESQL to "CREATE FUNCTION f() RETURNS int LANGUAGE sql AS 'SELECT 1';\n".repeat(4600), Database.POSTGRESQL to "GRANT EXECUTE TO app\n".repeat(14_000),
            Database.MYSQL to "CREATE TRIGGER t BEFORE INSERT ON a FOR EACH ROW BEGIN SET NEW.b = 1; END;\n".repeat(4500), Database.MYSQL to "-- a comment\n".repeat(27_000) + "SELECT 1",
            Database.SQLSERVER to "CREATE ASSEMBLY a FROM 0x" + "4DFA".repeat(75_000), Database.SQLSERVER to "GRANT EXECUTE TO app\n".repeat(14_000),
            Database.ORACLE to "/*" + "a\n".repeat(30_000) + "*/ SELECT 1 FROM dual", Database.ORACLE to "x a%ROWTYPE;\n".repeat(20_000),
            Database.SQLSERVER to "GRANT SELECT ON a\n".repeat(4000), Database.ORACLE to (1..8000).joinToString("\n") { "v$it a$it%ROWTYPE;" },
            Database.ORACLE to "CREATE SEQUENCE a; -- one\n\n".repeat(8000), Database.POSTGRESQL to "SELECT 1 \\gexec\n".repeat(14_000),
            Database.SQLITE to "CREATE TABLE t (a int);\n".repeat(12_000),
            Database.MYSQL to "CREATE PROCEDURE p() BEGIN " + "IF a ".repeat(60_000) + "END;", Database.MARIADB to "CREATE PROCEDURE p() BEGIN " + "IF (a THEN ".repeat(40_000) + "END;",
            Database.POSTGRESQL to "\\copy a from stdin\n".repeat(25_000),
            Database.MYSQL to "CREATE DEFINER=" + " ".repeat(20_000) + "@" + " ".repeat(20_000) + "x", Database.SQLITE to "CREATE TRIGGER t BEGIN " + "[".repeat(100_000),
            Database.ORACLE to "a;".repeat(400_000),
        )
        blocks.forEach { (database, sql) ->
            val d = Diagram(database = database, sqlBlocks = listOf(SqlBlock("s", "x", SqlPosition.AT_END, sql)))
            val time = measureTime { ModelCheck.check(d); OwnSql.section(d, SqlPosition.AT_END) }
            // up to a few seconds here; quadratic it took from 18 seconds on
            assertTrue(time < 15.seconds, "$database: $time for ${sql.take(40)}")
        }
    }
}
