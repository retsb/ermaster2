package org.ermaster2.dbimport

import org.ermaster2.model.Database
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.SqlPosition.AT_END
import org.ermaster2.model.SqlPosition.BEFORE_TABLES
import org.ermaster2.model.SqlPosition.BEFORE_VIEWS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the SQL file import turns into own SQL (#177): the text of the blocks, their names and their positions. */
class ScriptObjectsTest {

    private fun blocks(sql: String, database: Database = Database.POSTGRESQL): List<Triple<SqlPosition, String, String>> =
        DdlImporter.import(sql.trimIndent(), database).diagram.sqlBlocks.map { Triple(it.position, it.name, it.sql) }

    private fun positions(sql: String, database: Database = Database.POSTGRESQL) = blocks(sql, database).associate { it.second to it.first }

    private fun text(sql: String, database: Database) = blocks(sql, database).joinToString("\n===\n") { it.third }

    @Test
    fun `every kind has its place, roles first and all rights together last`() {
        val sql = """
            GRANT SELECT ON ALL TABLES IN SCHEMA public TO app;
            CREATE TRIGGER t BEFORE UPDATE ON ticket FOR EACH ROW EXECUTE FUNCTION touch();
            CREATE SEQUENCE ticket_no START 1000;
            CREATE TYPE state AS ENUM ('open', 'done');
            CREATE ROLE app NOLOGIN;
            CREATE TABLE ticket (id bigint DEFAULT nextval('ticket_no'), state state);
            CREATE FUNCTION touch() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RETURN NEW; END $$;
            REVOKE SELECT ON ticket FROM app;
        """
        assertEquals(
            listOf(
                Triple(BEFORE_TABLES, "app", "CREATE ROLE app NOLOGIN;"),
                Triple(BEFORE_TABLES, "ticket_no", "CREATE SEQUENCE ticket_no START 1000;"),
                Triple(BEFORE_TABLES, "state", "CREATE TYPE state AS ENUM ('open', 'done');"),
                Triple(BEFORE_VIEWS, "touch", "CREATE FUNCTION touch() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RETURN NEW; END $$;"),
                Triple(AT_END, "t (ticket)", "CREATE TRIGGER t BEFORE UPDATE ON ticket FOR EACH ROW EXECUTE FUNCTION touch();"),
                Triple(AT_END, "Rechte", "GRANT SELECT ON ALL TABLES IN SCHEMA public TO app;\nREVOKE SELECT ON ticket FROM app;"),
            ),
            blocks(sql),
        )
    }

    @Test
    fun `a function stands where it is needed`() {
        val sql = """
            CREATE FUNCTION inner_step(a int) RETURNS int LANGUAGE sql AS 'SELECT a';
            CREATE FUNCTION in_check(a int) RETURNS boolean LANGUAGE sql AS $$ SELECT inner_step(a) > 0 $$;
            CREATE FUNCTION in_index(a text) RETURNS text LANGUAGE sql IMMUTABLE AS 'SELECT a';
            CREATE FUNCTION in_domain(a text) RETURNS boolean LANGUAGE sql AS 'SELECT true';
            CREATE FUNCTION name(a int) RETURNS int LANGUAGE sql AS 'SELECT a';
            CREATE DOMAIN mail AS text CHECK (public.in_domain(VALUE));
            CREATE TABLE t (id int PRIMARY KEY, name mail, CONSTRAINT positive CHECK (public.in_check(id)));
            CREATE INDEX t_name ON t (in_index(name));
            CREATE FUNCTION in_view() RETURNS SETOF t LANGUAGE sql AS 'SELECT * FROM t';
            CREATE VIEW v AS SELECT * FROM in_view();
            CREATE FUNCTION reads_view() RETURNS SETOF v LANGUAGE sql AS 'SELECT * FROM v';
            CREATE TYPE pair AS (one t, two t);
        """
        assertEquals(
            mapOf(
                "inner_step" to BEFORE_TABLES, "in_check" to BEFORE_TABLES, "in_index" to BEFORE_TABLES, "in_domain" to BEFORE_TABLES, "mail" to BEFORE_TABLES,
                // a column of the name is no call
                "name" to BEFORE_VIEWS,
                "in_view" to BEFORE_VIEWS, "pair" to BEFORE_VIEWS, "reads_view" to AT_END,
            ),
            positions(sql),
        )
    }

    @Test
    fun `functions of the same name, a second definition and DROP`() {
        val sql = """
            CREATE FUNCTION f(a int) RETURNS int LANGUAGE sql AS 'SELECT 1';
            CREATE FUNCTION f(a text) RETURNS int LANGUAGE sql AS 'SELECT 2';
            CREATE OR REPLACE FUNCTION f(a int) RETURNS int LANGUAGE sql AS 'SELECT 3';
            CREATE FUNCTION g() RETURNS int LANGUAGE sql AS 'SELECT 4';
            DROP FUNCTION g();
            CREATE TYPE old AS ENUM ('a');
            DROP TYPE IF EXISTS old, other CASCADE;
            CREATE TABLE t (id int);
            CREATE TRIGGER x BEFORE UPDATE ON t EXECUTE FUNCTION f();
            DROP TABLE t;
            CREATE SEQUENCE s;
            DROP SEQUENCE s;
        """
        val result = DdlImporter.import(sql.trimIndent(), Database.POSTGRESQL)
        assertEquals(
            listOf("f" to "CREATE FUNCTION f(a text) RETURNS int LANGUAGE sql AS 'SELECT 2';", "f 2" to "CREATE OR REPLACE FUNCTION f(a int) RETURNS int LANGUAGE sql AS 'SELECT 3';"),
            result.diagram.sqlBlocks.map { it.name to it.sql },
        )
        assertEquals(listOf("2 Funktion(en)/Prozedur(en) als eigenes SQL übernommen: f, f"), result.warnings)
    }

    @Test
    fun `later changes and comments go along, owners do not`() {
        val sql = """
            CREATE TYPE state AS ENUM ('open');
            ALTER TYPE state OWNER TO boss;
            ALTER TYPE state ADD VALUE 'done';
            COMMENT ON TYPE state IS 'how far';
            CREATE TABLE t (id int, no int);
            CREATE SEQUENCE no_seq OWNED BY t.no CACHE 5;
            ALTER SEQUENCE no_seq OWNED BY t.no;
            ALTER SEQUENCE no_seq RESTART 7;
            CREATE FUNCTION f(a int DEFAULT 1) RETURNS trigger LANGUAGE sql AS 'SELECT 1';
            ALTER FUNCTION f(int) OWNER TO boss;
            COMMENT ON FUNCTION f(int) IS 'one';
            CREATE TRIGGER x BEFORE UPDATE ON t EXECUTE FUNCTION f();
            ALTER TABLE t DISABLE TRIGGER x;
            ALTER TABLE ONLY public.t ENABLE TRIGGER x;
            COMMENT ON TRIGGER x ON t IS 'off';
            COMMENT ON FUNCTION elsewhere(int) IS 'not ours';
        """
        assertEquals(
            """
            CREATE TYPE state AS ENUM ('open');
            ALTER TYPE state ADD VALUE 'done';
            COMMENT ON TYPE state IS 'how far';
            ===
            CREATE SEQUENCE no_seq  CACHE 5;
            ALTER SEQUENCE no_seq RESTART 7;
            ===
            CREATE FUNCTION f(a int DEFAULT 1) RETURNS trigger LANGUAGE sql AS 'SELECT 1';
            COMMENT ON FUNCTION f(int) IS 'one';
            ===
            CREATE TRIGGER x BEFORE UPDATE ON t EXECUTE FUNCTION f();
            ALTER TABLE t DISABLE TRIGGER x;
            COMMENT ON TRIGGER x ON t IS 'off';
            """.trimIndent(),
            text(sql, Database.POSTGRESQL),
        )
    }

    @Test
    fun `passwords stay out of the model`() {
        val sql = """
            CREATE ROLE app LOGIN PASSWORD 'secret';
            CREATE USER reader WITH ENCRYPTED PASSWORD 'secret';
            CREATE ROLE writer;
            ALTER ROLE writer PASSWORD 'secret';
            ALTER ROLE writer SET search_path TO shop;
            ALTER ROLE elsewhere PASSWORD 'secret';
            CREATE ROLE postgres SUPERUSER PASSWORD 'secret';
            CREATE TABLE t (password text);
            GRANT SELECT (password) ON t TO app, "Guest Room", other WITH GRANT OPTION;
            GRANT reader TO app;
        """
        val result = DdlImporter.import(sql.trimIndent(), Database.POSTGRESQL)
        assertEquals(
            listOf(
                "app" to "CREATE ROLE app LOGIN;", "reader" to "CREATE USER reader;",
                "writer" to "CREATE ROLE writer;\nALTER ROLE writer SET search_path TO shop;",
                "Rechte" to "GRANT SELECT (password) ON t TO app, \"Guest Room\", other WITH GRANT OPTION;\nGRANT reader TO app;",
            ),
            result.diagram.sqlBlocks.map { it.name to it.sql },
        )
        assertEquals(
            listOf(
                "3 Rolle(n) als eigenes SQL übernommen: app, reader, writer",
                "Passwort nicht übernommen, es gehört nicht in eine Modelldatei: app, reader, writer",
                "Rechte als eigenes SQL übernommen (2 Anweisung(en) wie GRANT oder REVOKE).",
                "Diese Rollen oder Benutzer legt das Skript nicht an; es muss sie in der Datenbank geben: Guest Room, other",
            ),
            result.warnings,
        )
        val mysql = DdlImporter.import(
            "CREATE USER 'web'@'%' IDENTIFIED BY 'secret';\nCREATE TABLE t (id int);\nGRANT ALL ON *.* TO 'web'@'%' IDENTIFIED BY 'secret' WITH GRANT OPTION;\n" +
                "GRANT SELECT ON t TO a IDENTIFIED BY 'secret', b;",
            Database.MARIADB,
        )
        assertEquals("GRANT ALL ON *.* TO 'web'@'%' WITH GRANT OPTION;\nGRANT SELECT ON t TO a, b;", mysql.diagram.sqlBlocks.single().sql)
        val oracle = DdlImporter.import("CREATE ROLE r IDENTIFIED BY secret;\nCREATE TABLE t (id number);", Database.ORACLE)
        assertEquals("CREATE ROLE r;", oracle.diagram.sqlBlocks.single().sql)
        assertFalse((result.warnings + mysql.warnings + oracle.warnings).any { "secret" in it }, "${mysql.warnings}")
    }

    @Test
    fun `names without a schema keep the one the script had set`() {
        val sql = """
            CREATE SCHEMA hr; CREATE SCHEMA tools; CREATE SCHEMA unused;
            SET search_path = hr, pg_catalog;
            CREATE TABLE staff (id int);
            CREATE FUNCTION count_staff() RETURNS bigint LANGUAGE sql AS 'SELECT count(*) FROM staff';
            SET search_path = public;
            CREATE FUNCTION tools.one() RETURNS int LANGUAGE sql AS 'SELECT 1';
        """
        assertEquals(
            listOf(
                Triple(BEFORE_TABLES, "tools", "CREATE SCHEMA IF NOT EXISTS tools;"),
                Triple(BEFORE_VIEWS, "hr.count_staff", "SET search_path = hr, pg_catalog;\nCREATE FUNCTION count_staff() RETURNS bigint LANGUAGE sql AS 'SELECT count(*) FROM staff';\nRESET search_path;"),
                Triple(BEFORE_VIEWS, "tools.one", "CREATE FUNCTION tools.one() RETURNS int LANGUAGE sql AS 'SELECT 1';"),
            ),
            blocks(sql),
        )
    }

    @Test
    fun `comments before a statement stay, headings of tools and of the export go`() {
        val sql = """
            -- Name: f; Type: FUNCTION

            -- what f does
            /* and why */
            CREATE FUNCTION f() RETURNS int LANGUAGE sql AS 'SELECT 1';

            /* Eigenes SQL */

            -- g
            CREATE FUNCTION g() RETURNS int LANGUAGE sql AS 'SELECT 1';
        """
        assertEquals(
            "-- what f does\n/* and why */\nCREATE FUNCTION f() RETURNS int LANGUAGE sql AS 'SELECT 1';\n===\nCREATE FUNCTION g() RETURNS int LANGUAGE sql AS 'SELECT 1';",
            text(sql, Database.POSTGRESQL),
        )
    }

    @Test
    fun `what belongs to partitions is left out like them`() {
        val sql = """
            CREATE TABLE m (d date) PARTITION BY RANGE (d);
            CREATE TABLE m1 PARTITION OF m FOR VALUES FROM ('2026-01-01') TO ('2027-01-01');
            CREATE TABLE m2 (d date);
            ALTER TABLE m ATTACH PARTITION m2 DEFAULT;
            CREATE TRIGGER x BEFORE UPDATE ON m1 FOR EACH ROW EXECUTE FUNCTION f();
            GRANT SELECT ON TABLE m1 TO public;
            GRANT SELECT ON m2 TO public;
            GRANT SELECT ON m TO public;
        """
        assertEquals("GRANT SELECT ON m TO public;", text(sql, Database.POSTGRESQL))
    }

    @Test
    fun `default privileges before the first table stay before it`() {
        val sql = """
            ALTER DEFAULT PRIVILEGES GRANT SELECT ON TABLES TO public;
            CREATE TABLE t (id int);
            ALTER DEFAULT PRIVILEGES GRANT INSERT ON TABLES TO public;
        """
        assertEquals(
            listOf(
                Triple(BEFORE_TABLES, "Standardrechte", "ALTER DEFAULT PRIVILEGES GRANT SELECT ON TABLES TO public;"),
                Triple(AT_END, "Rechte", "ALTER DEFAULT PRIVILEGES GRANT INSERT ON TABLES TO public;"),
            ),
            blocks(sql),
        )
    }

    @Test
    fun `MySQL routines come without delimiter, version comments and owner`() {
        val dump = """
            CREATE TABLE film (id int, n int);
            DELIMITER ;;
            /*!50003 CREATE*/ /*!50017 DEFINER=`root`@`%`*/ /*!50003 TRIGGER `ins` AFTER INSERT ON `film` FOR EACH ROW BEGIN
                IF NEW.id > 1 THEN SET @a = 1; END IF;
              END */;;
            CREATE DEFINER=CURRENT_USER() PROCEDURE p()
              WHILE @a < 3 DO SET @a = @a + 1; END WHILE;;
            DELIMITER ;
            CREATE EVENT e ON SCHEDULE EVERY 1 DAY DO DELETE FROM film;
        """
        assertEquals(
            """
            CREATE PROCEDURE p()
              WHILE @a < 3 DO SET @a = @a + 1; END WHILE;
            ===
            CREATE EVENT e ON SCHEDULE EVERY 1 DAY DO DELETE FROM film;
            ===
            CREATE TRIGGER `ins` AFTER INSERT ON `film` FOR EACH ROW BEGIN
                IF NEW.id > 1 THEN SET @a = 1; END IF;
              END;
            """.trimIndent(),
            text(dump, Database.MYSQL),
        )
    }

    @Test
    fun `Oracle packages and types keep their bodies`() {
        val sql = """
            CREATE TABLE t (id number);
            CREATE OR REPLACE PACKAGE shop AS
              FUNCTION a RETURN varchar2;
            END;
            /
            CREATE OR REPLACE EDITIONABLE PACKAGE BODY shop AS
              FUNCTION a RETURN varchar2 IS BEGIN RETURN q'[it's]'; END;
            END;
            /
            CREATE TYPE point AS OBJECT (x number, MEMBER FUNCTION f RETURN number);
            /
            CREATE TYPE BODY point AS MEMBER FUNCTION f RETURN number IS BEGIN RETURN x; END; END;
            /
            CREATE TRIGGER t_bi BEFORE INSERT ON t BEGIN NULL; END;
            /
            ALTER TRIGGER t_bi ENABLE;
            GRANT EXECUTE ON shop TO app;
        """
        assertEquals(
            """
            CREATE TYPE point AS OBJECT (x number, MEMBER FUNCTION f RETURN number);
            /
            CREATE TYPE BODY point AS MEMBER FUNCTION f RETURN number IS BEGIN RETURN x; END; END;
            ===
            CREATE OR REPLACE PACKAGE shop AS
              FUNCTION a RETURN varchar2;
            END;
            /
            CREATE OR REPLACE EDITIONABLE PACKAGE BODY shop AS
              FUNCTION a RETURN varchar2 IS BEGIN RETURN q'[it's]'; END;
            END;
            ===
            CREATE TRIGGER t_bi BEFORE INSERT ON t BEGIN NULL; END;
            ===
            GRANT EXECUTE ON shop TO app;
            """.trimIndent(),
            text(sql, Database.ORACLE),
        )
    }

    @Test
    fun `T-SQL routines reach to the end of their batch, and ALTER is the definition`() {
        val sql = """
            CREATE TYPE dbo.Flag FROM bit NOT NULL
            GO
            CREATE TABLE t (id int, f dbo.Flag, twice AS (dbo.twice(id)))
            GO
            CREATE PROCEDURE p AS SELECT 1
            GO
            /****** Object:  StoredProcedure [dbo].[p] ******/
            ALTER PROCEDURE p AS
            SELECT 2;
            SELECT 3;
            GO
            CREATE FUNCTION dbo.twice(@a int) RETURNS int AS BEGIN RETURN @a * 2 END
            GO
            CREATE TRIGGER x ON t AFTER INSERT AS SELECT 1; SELECT 2;
            GO
            DISABLE TRIGGER x ON t
            GO
            EXEC sys.sp_addextendedproperty 'MS_Description', 'two', 'SCHEMA', 'dbo', 'PROCEDURE', 'p'
            GO
        """
        assertEquals(
            """
            CREATE TYPE dbo.Flag FROM bit NOT NULL
            ===
            CREATE FUNCTION dbo.twice(@a int) RETURNS int AS BEGIN RETURN @a * 2 END
            ===
            CREATE PROCEDURE p AS
            SELECT 2;
            SELECT 3;
            GO
            EXEC sys.sp_addextendedproperty 'MS_Description', 'two', 'SCHEMA', 'dbo', 'PROCEDURE', 'p';
            ===
            CREATE TRIGGER x ON t AFTER INSERT AS SELECT 1; SELECT 2;
            GO
            DISABLE TRIGGER x ON t;
            """.trimIndent(),
            text(sql, Database.SQLSERVER),
        )
    }

    @Test
    fun `a T-SQL script without GO`() {
        val sql = "CREATE TABLE t (id int);\nCREATE PROCEDURE p AS SELECT 1; SELECT 2;"
        assertEquals("CREATE PROCEDURE p AS SELECT 1; SELECT 2;", text(sql, Database.SQLSERVER))
    }

    @Test
    fun `H2 and SQLite`() {
        val h2 = """
            CREATE USER IF NOT EXISTS "SA" SALT 'aa' HASH 'bb' ADMIN;
            CREATE DOMAIN "PUBLIC"."MAIL" AS CHARACTER VARYING(99);
            CREATE CACHED TABLE "PUBLIC"."T"("ID" BIGINT, "M" "PUBLIC"."MAIL");
            CREATE FORCE ALIAS "PUBLIC"."TWICE" AS $$ int twice(int a) { return a * 2; } $$;
            CREATE FORCE TRIGGER "PUBLIC"."TR" BEFORE INSERT ON "PUBLIC"."T" QUEUE 1024 CALL 'x.Y';
        """
        assertEquals(mapOf("mail" to BEFORE_TABLES, "twice" to BEFORE_VIEWS, "tr (t)" to AT_END), positions(h2, Database.H2))
        val sqlite = "CREATE TABLE t (id int);\nCREATE TRIGGER x AFTER INSERT ON t BEGIN UPDATE t SET id = 1; SELECT 1; END;"
        assertEquals("CREATE TRIGGER x AFTER INSERT ON t BEGIN UPDATE t SET id = 1; SELECT 1; END;", text(sqlite, Database.SQLITE))
    }

    @Test
    fun `an event trigger of PostgreSQL is a trigger`() {
        assertEquals(mapOf("guard" to AT_END), positions("CREATE EVENT TRIGGER old ON sql_drop EXECUTE FUNCTION f(); DROP EVENT TRIGGER old; CREATE EVENT TRIGGER guard ON ddl_command_start EXECUTE FUNCTION f();"))
        assertTrue(DdlImporter.import("CREATE TABLE t (id int);", Database.POSTGRESQL).warnings.isEmpty())
    }

    @Test
    fun `whatever uses an object that has to wait waits, too`() {
        val views = """
            CREATE TABLE t (id int, close int, CONSTRAINT c CHECK (valid(id)));
            CREATE VIEW v AS SELECT id, total FROM t;
            CREATE FUNCTION a_rows() RETURNS SETOF v LANGUAGE sql AS $$ SELECT * FROM v $$;
            CREATE FUNCTION b_count() RETURNS bigint LANGUAGE sql AS $$ SELECT count(*) FROM a_rows() $$;
            CREATE FUNCTION valid(a int) RETURNS boolean LANGUAGE sql AS $$ SELECT a > 0 /* as in recent() */ $$;
            CREATE FUNCTION recent() RETURNS SETOF t LANGUAGE sql AS $$ SELECT * FROM t $$;
            CREATE TYPE state AS ENUM ('open', 'close');
            CREATE TABLE u (s state);
            CREATE FUNCTION close(o t) RETURNS void LANGUAGE sql AS $$ SELECT 'recent()' $$;
            CREATE FUNCTION total() RETURNS SETOF v LANGUAGE sql AS 'SELECT * FROM v';
        """
        assertEquals(
            mapOf(
                "a_rows" to AT_END, "b_count" to AT_END, "valid" to BEFORE_TABLES, "recent" to BEFORE_VIEWS, "state" to BEFORE_TABLES,
                "close" to BEFORE_VIEWS, "total" to AT_END,
            ),
            positions(views).toSortedMap().toMap(),
        )
        val tsql = """
            CREATE TABLE inv (id int)
            GO
            CREATE VIEW dbo.vInv AS SELECT id FROM dbo.inv
            GO
            CREATE FUNCTION dbo.byId(@a int) RETURNS TABLE AS RETURN SELECT id FROM dbo.vInv WHERE id = @a
            GO
            CREATE PROCEDURE dbo.run AS SELECT * FROM dbo.byId(1)
            GO
        """
        assertEquals(mapOf("byId" to AT_END, "run" to AT_END), positions(tsql, Database.SQLSERVER))
        // the trigger behind its function, although the script has it before
        val trigger = "CREATE TABLE t (id int); CREATE VIEW v AS SELECT 1; CREATE TRIGGER x AFTER INSERT ON t EXECUTE FUNCTION f(); CREATE FUNCTION f() RETURNS trigger LANGUAGE sql AS 'SELECT * FROM v';"
        assertEquals(listOf("f", "x (t)"), blocks(trigger).map { it.second })
    }

    @Test
    fun `tables name the schema of what they use when the script had set one`() {
        val sql = """
            CREATE SCHEMA app;
            CREATE FUNCTION other() RETURNS int LANGUAGE sql AS 'SELECT 1';
            SET search_path TO app, public;
            CREATE TYPE state AS ENUM ('a');
            CREATE TYPE "My State" AS ENUM ('a');
            CREATE SEQUENCE no;
            CREATE FUNCTION next_no() RETURNS bigint LANGUAGE sql AS 'SELECT 1';
            CREATE TABLE t (
                id bigint DEFAULT next_no(), n int DEFAULT nextval('no'), o int DEFAULT other(), next_no int,
                s state DEFAULT 'a'::state, l state[], m "My State", CONSTRAINT c CHECK (next_no() > next_no AND public.next_no() > 0)
            );
            CREATE INDEX i ON t (next_no()) WHERE s <> 'a'::state;
            CREATE TABLE public.p (s state);
        """
        val d = DdlImporter.import(sql.trimIndent(), Database.POSTGRESQL).diagram
        val t = d.tables.single { it.name == "t" }
        assertEquals(listOf("bigint", "int", "int", "int", "app.state", "app.state[]", "app.\"My State\""), t.columns.map { it.type }.map { if (it == "integer") "int" else it })
        assertEquals(
            listOf("app.next_no()", "nextval('app.no')", "other()"),
            t.columns.take(3).map { (it.default as org.ermaster2.model.ColumnDefault.Expression).sql },
        )
        assertEquals("app.next_no() > next_no AND public.next_no() > 0", t.checkConstraints.single().expression)
        assertEquals("app.next_no()", t.indexes.single().columns.single().expression)
        assertEquals("app.state", d.tables.single { it.name == "p" }.columns.single().type)
        // a reserved word, an array of a quoted type, a type further back in the path
        val path = """
            CREATE TYPE shared.mood AS ENUM ('a');
            CREATE TYPE public.color AS ENUM ('a');
            SET search_path TO "user", shared, public;
            CREATE TYPE "State" AS ENUM ('a');
            CREATE TABLE t (a "State", b "State"[], c mood, d color);
        """
        assertEquals(
            listOf("\"user\".\"State\"", "\"user\".\"State\"[]", "shared.mood", "color"),
            DdlImporter.import(path.trimIndent(), Database.POSTGRESQL).diagram.tables.single().columns.map { it.type },
        )
        val h2 = "CREATE SCHEMA shop; SET SCHEMA shop; CREATE DOMAIN money AS decimal(9,2); CREATE SEQUENCE no; CREATE TABLE t (id bigint DEFAULT NEXT VALUE FOR no, p money);"
        val columns = DdlImporter.import(h2, Database.H2).diagram.tables.single().columns
        assertEquals("shop.money", columns[1].type)
        assertTrue("${columns[0].default}".endsWith("shop.no)"), "${columns[0].default}")
        // as the export writes it
        assertEquals("shop.money", DdlImporter.import("CREATE TABLE t (p shop.money);", Database.H2).diagram.tables.single().columns.single().type)
    }

    @Test
    fun `begin as a name opens no block`() {
        val sql = """
            CREATE FUNCTION between_days(begin date, "end" date) RETURNS boolean LANGUAGE sql AS $$ SELECT begin < "end" $$;
            CREATE FUNCTION atomic() RETURNS int LANGUAGE sql BEGIN ATOMIC SELECT 1; SELECT CASE WHEN true THEN 1 END; END;
            CREATE TABLE t (id int);
        """
        val result = DdlImporter.import(sql.trimIndent(), Database.POSTGRESQL).diagram
        assertEquals(listOf("between_days", "atomic"), result.sqlBlocks.map { it.name })
        assertEquals(listOf("t"), result.tables.map { it.name })
        val sqlite = "CREATE TABLE a (begin text);\nCREATE TRIGGER x AFTER INSERT ON a BEGIN UPDATE a SET begin = 'x'; SELECT 1; END;\nCREATE TABLE b (id int);"
        assertEquals("CREATE TRIGGER x AFTER INSERT ON a BEGIN UPDATE a SET begin = 'x'; SELECT 1; END;", text(sqlite, Database.SQLITE))
        assertEquals(2, DdlImporter.import(sqlite, Database.SQLITE).diagram.tables.size)
    }

    @Test
    fun `MariaDB packages, comments behind a delimiter and dollar delimiters`() {
        val packages = """
            DELIMITER ;;
            CREATE DEFINER=`root`@`localhost` PACKAGE `pk` AS FUNCTION f() RETURN int; PROCEDURE g(); END ;;
            CREATE DEFINER=`root`@`localhost` PACKAGE BODY `pk` AS FUNCTION f() RETURN int AS BEGIN RETURN 1; END; PROCEDURE g() AS BEGIN SELECT 2; END; END ;;
            DELIMITER ;
            CREATE TABLE u (id int);
            CREATE TABLE v (id int);
        """
        assertEquals(listOf("u" to "", "v" to ""), DdlImporter.import(packages.trimIndent(), Database.MARIADB).diagram.tables.map { it.name to it.rawOptions })
        assertEquals(
            "CREATE PACKAGE `pk` AS FUNCTION f() RETURN int; PROCEDURE g(); END ;\n" +
                "CREATE PACKAGE BODY `pk` AS FUNCTION f() RETURN int AS BEGIN RETURN 1; END; PROCEDURE g() AS BEGIN SELECT 2; END; END ;",
            text(packages, Database.MARIADB).replace("END;\nCREATE PACKAGE BODY", "END ;\nCREATE PACKAGE BODY").replace(Regex("END;$"), "END ;"),
        )
        assertEquals("CREATE PACKAGE p AS FUNCTION f() RETURN int; END;", text("CREATE PACKAGE p AS FUNCTION f() RETURN int; END; CREATE TABLE t (id int);", Database.MARIADB))
        for (delimiter in listOf("//", "$$")) {
            val sql = """
                DELIMITER $delimiter
                CREATE PROCEDURE p() BEGIN SELECT '$delimiter'; /* $delimiter */ END $delimiter -- done
                CREATE PROCEDURE q() BEGIN SELECT 2; END $delimiter CREATE PROCEDURE r() SELECT 3$delimiter
                DELIMITER ;
                CREATE USER a IDENTIFIED BY 'pw1';
                CREATE TABLE t (id int);
            """
            val result = DdlImporter.import(sql.trimIndent(), Database.MYSQL)
            assertEquals(
                listOf("CREATE PROCEDURE p() BEGIN SELECT '$delimiter'; /* $delimiter */ END;", "CREATE PROCEDURE q() BEGIN SELECT 2; END;", "CREATE PROCEDURE r() SELECT 3;"),
                result.diagram.sqlBlocks.map { it.sql },
            )
            assertEquals(listOf("t"), result.diagram.tables.map { it.name })
        }
    }

    @Test
    fun `two minus signs are a comment in MySQL only before a blank`() {
        val sql = "DELIMITER $$\nCREATE PROCEDURE p() BEGIN SET @a = 5--1; END$$\nCREATE PROCEDURE q() SELECT 1; -- $$\n$$\nDELIMITER ;"
        assertEquals(listOf("p", "q"), blocks(sql, Database.MYSQL).map { it.second })
    }

    @Test
    fun `MySQL routines keep a mode under which they read differently`() {
        val sql = """
            CREATE TABLE t (id int);
            /*!50003 SET sql_mode = 'ANSI_QUOTES,STRICT_TRANS_TABLES' */ ;
            DELIMITER ;;
            CREATE FUNCTION "nm"() RETURNS int BEGIN RETURN 1; END ;;
            DELIMITER ;
            /*!50003 SET sql_mode = @saved_sql_mode */ ;
            CREATE PROCEDURE p() SELECT 1;
            SET sql_mode = 'STRICT_TRANS_TABLES';
            CREATE PROCEDURE q() SELECT 1;
            CREATE AGGREGATE FUNCTION med RETURNS REAL SONAME 'med.so';
            CREATE AGGREGATE FUNCTION med2 RETURNS REAL SONAME 'med.so';
        """
        assertEquals(
            listOf(
                "nm" to "SET sql_mode = 'ANSI_QUOTES,STRICT_TRANS_TABLES';\nCREATE FUNCTION \"nm\"() RETURNS int BEGIN RETURN 1; END;\nSET sql_mode = DEFAULT;",
                "p" to "CREATE PROCEDURE p() SELECT 1;", "q" to "CREATE PROCEDURE q() SELECT 1;",
                "med" to "CREATE AGGREGATE FUNCTION med RETURNS REAL SONAME 'med.so';", "med2" to "CREATE AGGREGATE FUNCTION med2 RETURNS REAL SONAME 'med.so';",
            ),
            blocks(sql, Database.MYSQL).map { it.second to it.third },
        )
    }

    @Test
    fun `Oracle, a header on two lines and national strings`() {
        val sql = """
            CREATE TABLE t (id number);
            CREATE OR REPLACE
            PROCEDURE decl AS
              a NUMBER;
              col NUMBER;
              timing NUMBER := 3;
            BEGIN
              a := LENGTH(nq'[it's]');
            END;
            /
            CREATE ROLE app IDENTIFIED BY secret;
            CREATE TABLE u (id number);
        """
        val d = DdlImporter.import(sql.trimIndent(), Database.ORACLE).diagram
        assertEquals(listOf("CREATE ROLE app;", sql.trimIndent().substringAfter("(id number);\n").substringBefore("\n/")), d.sqlBlocks.map { it.sql })
        assertEquals(listOf("t", "u"), d.tables.map { it.name })
    }

    @Test
    fun `a routine behind thousands of comments`() {
        val comments = (1..20_000).joinToString("\n") { "-- change $it" }
        for (database in listOf(Database.SQLSERVER, Database.ORACLE, Database.POSTGRESQL)) {
            assertEquals("$comments\nCREATE PROCEDURE p AS SELECT 1;", text("$comments\nCREATE PROCEDURE p AS SELECT 1;", database))
        }
    }

    @Test
    fun `the notes show no password`() {
        fun warnings(sql: String, database: Database) = DdlImporter.import(sql.trimIndent(), database).warnings.joinToString("\n")
        val all = warnings(
            """
            CREATE USER :app_user WITH PASSWORD 'geheim';
            CREATE USER ${'$'}{APP} PASSWORD 'geheim';
            DO $$ BEGIN CREATE ROLE app PASSWORD 'geheim'; END $$;
            CREATE SUBSCRIPTION s CONNECTION 'password=geheim' PUBLICATION p;
            """,
            Database.POSTGRESQL,
        ) + warnings(
            """
            CREATE APPLICATION ROLE a WITH PASSWORD = N'geheim'
            GO
            CREATE MASTER KEY ENCRYPTION BY PASSWORD = 'geheim'
            GO
            EXEC sp_addlogin 'app', 'geheim'
            GO
            """,
            Database.SQLSERVER,
        ) + warnings("CREATE SERVER s FOREIGN DATA WRAPPER mysql OPTIONS (USER 'u', PASSWORD 'geheim');", Database.MYSQL)
        assertFalse("geheim" in all, all)
        assertTrue("CREATE SUBSCRIPTION s CONNECTION …" in all, all)
        // a column of the name is none
        assertEquals("GRANT SELECT (identified, id) ON t TO b;", text("CREATE TABLE t (id int, identified bool); GRANT SELECT (identified, id) ON t TO b;", Database.POSTGRESQL))
    }

    @Test
    fun `owners go, and the notes name everybody who must exist`() {
        val pg = DdlImporter.import("ALTER DEFAULT PRIVILEGES FOR ROLE boss IN SCHEMA app GRANT SELECT ON TABLES TO reader;", Database.POSTGRESQL)
        assertTrue(pg.warnings.any { it.endsWith("geben: reader, boss") || it.endsWith("geben: boss, reader") }, "${pg.warnings}")
        val tsql = """
            CREATE ROLE [readers] AUTHORIZATION [boss]
            GO
            CREATE SCHEMA [rpt] AUTHORIZATION [boss]
            GO
            CREATE PROCEDURE rpt.p AS SELECT 1
            GO
            ALTER ROLE [readers] ADD MEMBER [app]
            GO
            ALTER ROLE [db_datareader] ADD MEMBER [web]
            GO
        """
        val result = DdlImporter.import(tsql.trimIndent(), Database.SQLSERVER)
        assertEquals(
            listOf("CREATE ROLE [readers];\nALTER ROLE [readers] ADD MEMBER [app];", "CREATE SCHEMA [rpt];", "CREATE PROCEDURE rpt.p AS SELECT 1", "ALTER ROLE [db_datareader] ADD MEMBER [web];"),
            result.diagram.sqlBlocks.map { it.sql },
        )
        assertTrue(result.warnings.any { it.endsWith("geben: app, web") }, "${result.warnings}")
    }

    @Test
    fun `rights of dropped tables go, a closed schema public stays closed`() {
        val sql = "CREATE TABLE gone (id int); GRANT SELECT ON gone TO PUBLIC; DROP TABLE gone; REVOKE ALL ON SCHEMA public FROM PUBLIC; GRANT ALL ON SCHEMA public TO postgres;"
        assertEquals("REVOKE ALL ON SCHEMA public FROM PUBLIC;", text(sql, Database.POSTGRESQL))
        // pg_dump writes it also where nobody has ever granted anything
        assertEquals("", text("-- PostgreSQL database dump\nREVOKE USAGE ON SCHEMA public FROM PUBLIC;", Database.POSTGRESQL))
        val create = "REVOKE ALL ON SCHEMA public FROM PUBLIC;\nGRANT CREATE ON SCHEMA public TO PUBLIC;"
        assertEquals(create, text(create, Database.POSTGRESQL))
        assertEquals("", text("REVOKE ALL ON SCHEMA public FROM PUBLIC; GRANT ALL ON SCHEMA public TO PUBLIC;", Database.POSTGRESQL))
    }

    @Test
    fun `a renamed function is known by its new name`() {
        val sql = "CREATE FUNCTION f(a int) RETURNS int LANGUAGE sql AS 'SELECT 1'; ALTER FUNCTION f(int) RENAME TO g; CREATE TABLE t (id int DEFAULT g(1));"
        assertEquals(mapOf("g" to BEFORE_TABLES), positions(sql))
        // the export writes the name before it
        assertFalse("-- g" in text("-- g\n$sql", Database.POSTGRESQL))
    }
}
