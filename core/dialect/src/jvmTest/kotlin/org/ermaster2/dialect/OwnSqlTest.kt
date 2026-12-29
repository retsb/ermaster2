package org.ermaster2.dialect

import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import kotlin.test.Test
import kotlin.test.assertEquals

class OwnSqlTest {

    private fun section(database: Database, sql: String, position: SqlPosition = SqlPosition.AT_END, name: String = "") =
        OwnSql.section(Diagram(database = database, sqlBlocks = listOf(SqlBlock("s", name, position, sql))), position)

    private fun body(database: Database, sql: String) = section(database, sql).removePrefix("/* Eigenes SQL */\n\n").trimEnd()

    @Test
    fun `blocks stand under their name in their order, empty ones and other positions are left out`() {
        val d = Diagram(
            sqlBlocks = listOf(
                SqlBlock("a", "b\nDROP", SqlPosition.AT_END, "GRANT a TO b;\n"), SqlBlock("b", "empty", SqlPosition.AT_END, " "),
                SqlBlock("c", "type", SqlPosition.BEFORE_TABLES, "CREATE TYPE x AS ENUM ()"), SqlBlock("d", "a", SqlPosition.AT_END, "GRANT c TO d"),
            ),
        )
        assertEquals("/* Eigenes SQL */\n\n-- b DROP\nGRANT a TO b;\n\n-- a\nGRANT c TO d;\n\n", OwnSql.section(d, SqlPosition.AT_END))
        assertEquals("", OwnSql.section(d, SqlPosition.BEFORE_VIEWS))
    }

    @Test
    fun `a routine gets what the command line client needs`() {
        val oracle = "CREATE OR REPLACE FUNCTION f RETURN number IS BEGIN RETURN 1; END;"
        assertEquals("$oracle\n/", body(Database.ORACLE, oracle))
        assertEquals("$oracle\n/", body(Database.ORACLE, "$oracle\n/\n"))
        assertEquals("CREATE SEQUENCE s;", body(Database.ORACLE, "CREATE SEQUENCE s"))
        val mysql = "CREATE TRIGGER t BEFORE INSERT ON a FOR EACH ROW BEGIN SET NEW.b = 1; END"
        assertEquals("DO 0;\nDELIMITER $$\n$mysql\n$$\nDELIMITER ;", body(Database.MYSQL, "$mysql;"))
        val delimited = "DELIMITER ;;\n$mysql;;\nDELIMITER ;"
        assertEquals("DO 0;\n$delimited", body(Database.MARIADB, delimited))
        assertEquals("CREATE FUNCTION f() RETURNS int RETURN 1;", body(Database.MYSQL, "CREATE FUNCTION f() RETURNS int RETURN 1"))
        assertEquals("GO\nCREATE TYPE x FROM int\nGO", body(Database.SQLSERVER, "CREATE TYPE x FROM int"))
    }

    @Test
    fun `comments and strings do not hide the end of a statement`() {
        assertEquals("SELECT 1 -- one\n;", body(Database.SQLITE, "SELECT 1 -- one"))
        assertEquals("CREATE TYPE x AS ENUM ('a') /* b; */\n;", body(Database.POSTGRESQL, "CREATE TYPE x AS ENUM ('a') /* b; */"))
        assertEquals("SELECT 1; -- one", body(Database.SQLITE, "SELECT 1; -- one"))
        assertEquals("CREATE DOMAIN x AS text DEFAULT '--';", body(Database.POSTGRESQL, "CREATE DOMAIN x AS text DEFAULT '--'"))
        assertEquals("CREATE FUNCTION f() AS $$ x -- it's $$;", body(Database.POSTGRESQL, "CREATE FUNCTION f() AS $$ x -- it's $$"))
        assertEquals("-- later", body(Database.ORACLE, "-- later"))
    }

    @Test
    fun `Oracle, only a routine at the end gets a slash`() {
        val f = "CREATE FUNCTION f RETURN number IS\nBEGIN RETURN 1; END;"
        assertEquals("$f\n/\nCREATE SEQUENCE s;", body(Database.ORACLE, "$f\n/\nCREATE SEQUENCE s"))
        assertEquals("CREATE SEQUENCE s;\n$f\n/", body(Database.ORACLE, "CREATE SEQUENCE s;\n$f"))
        assertEquals("$f\n/\n-- done", body(Database.ORACLE, "$f\n/\n-- done"))
    }

    @Test
    fun `MySQL, several routines in one block are sent one by one`() {
        val a = "CREATE TRIGGER a BEFORE INSERT ON t FOR EACH ROW SET NEW.b = IF(NEW.b > 1, 1, 0)"
        val b = "CREATE TRIGGER b BEFORE UPDATE ON t FOR EACH ROW BEGIN IF NEW.b IS NULL THEN SET NEW.b = CASE WHEN 1 THEN 2 END; END IF; WHILE 0 DO SET @x = 1; END WHILE; END"
        assertEquals("$a;\nCREATE VIEW v AS SELECT 1;", body(Database.MYSQL, "$a;\nCREATE VIEW v AS SELECT 1"))
        assertEquals("DO 0;\nDELIMITER $$\n$a\n$$\n-- two\n$b\n$$\nCREATE VIEW v AS SELECT 1 -- end\n$$\nDELIMITER ;", body(Database.MARIADB, "$a;\n-- two\n$b;\nCREATE VIEW v AS SELECT 1; -- end"))
    }

    @Test
    fun `the end of the block is completed whatever stands there`() {
        val t = "CREATE TRIGGER a BEFORE INSERT ON t FOR EACH ROW BEGIN SET NEW.b = 1; END"
        assertEquals("DO 0;\nDELIMITER $$\n$t\n$$\n$t /* x */\n$$\nDELIMITER ;", body(Database.MYSQL, "$t ;\n$t /* x */ ;"))
        assertEquals("DO 0;\nDELIMITER $$\n$t$$\nDELIMITER ;\nSELECT 1\n;", body(Database.MYSQL, "DELIMITER $$\n$t$$\nDELIMITER ;\nSELECT 1"))
        assertEquals("DO 0;\nDELIMITER $$\n$t$$\nDELIMITER ;", body(Database.MYSQL, "DELIMITER $$\n$t$$"))
        assertEquals("DO 0;\nDELIMITER $$\n$t\n$$\nDELIMITER ;", body(Database.MYSQL, "DELIMITER $$\n$t"))
        assertEquals("COPY a FROM stdin;\nx\n\\.", body(Database.POSTGRESQL, "COPY a FROM stdin;\nx\n\\."))
        assertEquals("CREATE AND COMPILE JAVA SOURCE NAMED x AS class X { int a; }\n/", body(Database.ORACLE, "CREATE AND COMPILE JAVA SOURCE NAMED x AS class X { int a; }"))
        assertEquals("SET SERVEROUTPUT ON", body(Database.ORACLE, "SET SERVEROUTPUT ON"))
        assertEquals("SET SERVEROUTPUT ON\nBEGIN NULL; END;\n/", body(Database.ORACLE, "SET SERVEROUTPUT ON\nBEGIN NULL; END;"))
    }

    @Test
    fun `SQL Plus sees every end of a statement`() {
        assertEquals("CREATE SEQUENCE a;\n-- one\nCREATE SEQUENCE b;\n/* two */", body(Database.ORACLE, "CREATE SEQUENCE a; -- one\nCREATE SEQUENCE b; /* two */"))
        assertEquals("CREATE SEQUENCE a;\nCREATE SEQUENCE b;", body(Database.ORACLE, "CREATE SEQUENCE a; CREATE SEQUENCE b;"))
        val f = "CREATE FUNCTION f RETURN number IS\nBEGIN RETURN 1; -- one\nEND;"
        assertEquals("$f\n/\n-- done", body(Database.ORACLE, "$f\n/ -- done"))
        assertEquals("$f -- end\n/", body(Database.ORACLE, "$f -- end"))
        val v = "CREATE VIEW v AS WITH FUNCTION f RETURN number IS BEGIN RETURN 1; END; SELECT f() x FROM dual;"
        assertEquals("$v\n/", body(Database.ORACLE, v))
        assertEquals("SET SQLBLANKLINES ON\n\nCREATE TABLE a (\n\n  b int\n);\n\nSET SQLBLANKLINES OFF", body(Database.ORACLE, "CREATE TABLE a (\n\n  b int\n)"))
    }

    @Test
    fun `commands of psql and sqlite3 get no semicolon`() {
        assertEquals("SELECT 'CREATE ROLE a' WHERE true\\gexec", body(Database.POSTGRESQL, "SELECT 'CREATE ROLE a' WHERE true\\gexec"))
        assertEquals("SELECT 1\n\\gset", body(Database.POSTGRESQL, "SELECT 1\n\\gset"))
        assertEquals(".read other.sql", body(Database.SQLITE, ".read other.sql"))
    }

    @Test
    fun `MySQL, Windows line ends, empty statements, packages and JavaScript`() {
        val t = "CREATE TRIGGER a BEFORE INSERT ON t FOR EACH ROW BEGIN SET NEW.b = 1; END"
        assertEquals("DO 0;\nDELIMITER $$\n$t$$\nDELIMITER ;", body(Database.MYSQL, "DELIMITER $$\r\n$t$$\r\nDELIMITER ;"))
        assertEquals("DO 0;\nDELIMITER $$\n$t\n$$\nCREATE VIEW v AS SELECT 1\n$$\nDELIMITER ;", body(Database.MYSQL, "$t;\n;\nCREATE VIEW v AS SELECT 1;;"))
        val p = "CREATE PACKAGE p FUNCTION f() RETURNS INT; PROCEDURE q(); END"
        assertEquals("DO 0;\nDELIMITER $$\n$p\n$$\nDELIMITER ;", body(Database.MARIADB, "$p;"))
        val js = "CREATE FUNCTION g(x INT) RETURNS INT NO SQL LANGUAGE JAVASCRIPT AS $$ let y = x; return y; $$"
        assertEquals("DO 0;\nDELIMITER //\n$js\n//\n$t\n//\nDELIMITER ;", body(Database.MYSQL, "$js;\n$t;"))
        val e = "CREATE TRIGGER e BEFORE INSERT ON t FOR EACH ROW BEGIN INSERT INTO log (start, end) VALUES (1, CASE WHEN 1 THEN 2 END); SET NEW.b = 1; END"
        assertEquals("DO 0;\nDELIMITER $$\n$e\n$$\nDELIMITER ;", body(Database.MYSQL, "$e;"))
    }

    @Test
    fun `MySQL, routines without BEGIN and DELIMITER behind comments`() {
        val t = "CREATE TRIGGER t BEFORE INSERT ON a FOR EACH ROW IF NEW.b IS NULL THEN SET NEW.b = 1; END IF"
        assertEquals("DO 0;\nDELIMITER $$\n$t\n$$\nDELIMITER ;", body(Database.MYSQL, "$t;"))
        assertEquals("DO 0;\nDELIMITER $$\n$t -- c\n$$\nDELIMITER ;", body(Database.MYSQL, "$t -- c"))
        assertEquals(
            "-- mine\nDO 0;\nDELIMITER $$\n$t$$\n# done\nDO 0$$\nDELIMITER ;",
            body(Database.MYSQL, "-- mine\nDELIMITER $$\n$t$$\n# done\nDELIMITER ;"),
        )
    }

    @Test
    fun `PostgreSQL checks functions only when everything is there`() {
        val f = "CREATE FUNCTION f() RETURNS int LANGUAGE sql AS 'SELECT 1';"
        assertEquals("/* Eigenes SQL */\n\nSET check_function_bodies = false;\n\n$f\n\nRESET check_function_bodies;\n\n", section(Database.POSTGRESQL, f, SqlPosition.BEFORE_VIEWS))
        assertEquals("/* Eigenes SQL */\n\n$f\n\n", section(Database.POSTGRESQL, f))
        // one may call the other
        assertEquals("/* Eigenes SQL */\n\nSET check_function_bodies = false;\n\n$f\n$f\n\nRESET check_function_bodies;\n\n", section(Database.POSTGRESQL, "$f\n$f"))
    }

    @Test
    fun `a type a block creates is known`() {
        fun messages(database: Database, type: String, sql: String, position: SqlPosition = SqlPosition.BEFORE_TABLES) = ModelCheck.check(
            Diagram(
                database = database, tables = listOf(Table("t", "t", Bounds(0, 0), columns = listOf(Column("c", "c", type)))),
                sqlBlocks = listOf(SqlBlock("s", "types", position, sql)),
            ),
        ).map { it.message }
        assertEquals(emptyList(), messages(Database.POSTGRESQL, "mood", "CREATE TYPE public.mood AS ENUM ('a')"))
        assertEquals(emptyList(), messages(Database.POSTGRESQL, "app.Mood[]", "create domain \"mood\" as text"))
        assertEquals(emptyList(), messages(Database.SQLSERVER, "Phone", "CREATE TYPE [dbo].[Phone] FROM varchar(20)"))
        assertEquals(emptyList(), messages(Database.ORACLE, "place", "CREATE OR REPLACE EDITIONABLE TYPE place AS OBJECT (x number)"))
        // a block taken along from another database: MySQL has no CREATE TYPE
        assertEquals(
            listOf("Eigenes SQL „types“: „TYPE“ nach CREATE unbekannt", "Spalte t.c: unbekannter Typ „mood“ (MySQL hat keine eigenen Typen)"),
            messages(Database.MYSQL, "mood", "CREATE TYPE mood AS ENUM ('a')"),
        )
        assertEquals(1, messages(Database.POSTGRESQL, "mood", "-- CREATE TYPE mood AS ENUM ('a')").size)
        assertEquals(1, messages(Database.POSTGRESQL, "mood", "CREATE TYPE moody AS ENUM ('a')").size)
        assertEquals(1, messages(Database.POSTGRESQL, "mood", "CREATE TYPE mood AS ENUM ('a')", SqlPosition.AT_END).size)
        assertEquals(listOf("Eigenes SQL „types“ ist leer, wird beim Export übersprungen"), messages(Database.POSTGRESQL, "int", ""))
    }
}
