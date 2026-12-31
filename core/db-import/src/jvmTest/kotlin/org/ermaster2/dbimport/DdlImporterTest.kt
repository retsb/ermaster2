package org.ermaster2.dbimport

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.Cardinality
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Identity
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Language
import org.ermaster2.model.Policy
import org.ermaster2.model.PolicyCommand
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.Table
import org.ermaster2.model.Texts
import org.ermaster2.model.Txt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** DDL written by hand: what the export and pg_dump do not produce (see the round trip tests in the dialect modules). */
class DdlImporterTest {

    @Test
    fun `a script added to a model references its tables but leaves them alone`() {
        val model = DdlImporter.import(
            "CREATE TABLE customer (id bigint PRIMARY KEY, email text); CREATE TABLE orders (id bigint PRIMARY KEY);",
            Database.POSTGRESQL,
        ).diagram
        val sql = """
            CREATE TABLE invoice (id bigint PRIMARY KEY, customer_id bigint NOT NULL REFERENCES public.customer);
            CREATE TABLE customer (id int);
            ALTER TABLE orders ADD COLUMN invoice_id bigint;
            ALTER TABLE orders ADD CONSTRAINT orders_customer FOREIGN KEY (id) REFERENCES customer (id);
            DROP TABLE orders;
        """.trimIndent()
        val result = Texts.inLanguage(Language.ENGLISH) { DdlImporter.import(sql, Database.POSTGRESQL, existing = model.tables) }
        assertEquals(listOf("invoice"), result.diagram.tables.map { it.name })
        val customer = model.tables.single { it.name == "customer" }
        val orders = model.tables.single { it.name == "orders" }
        val invoice = result.diagram.tables.single()
        val toCustomer = result.diagram.relationships.single { it.childTableId == invoice.id }
        val fromOrders = result.diagram.relationships.single { it.childTableId != invoice.id }
        // a foreign key to an existing table keeps its IDs, also one that an existing table gets
        assertEquals(customer.id, toCustomer.parentTableId)
        assertEquals(customer.primaryKey.single().id, toCustomer.columns.single().parentColumnId)
        assertEquals(orders.id, fromOrders.childTableId)
        assertEquals(
            listOf(
                "Line 2: “customer” exists in the model already; not taken over.",
                "“orders” exists in the model and is not dropped.",
                "changes to the existing table “orders” not taken over.",
            ),
            result.warnings,
        )
    }

    @Test
    fun `a hand-written PostgreSQL script with routines, data and psql commands`() {
        val sql = """
            \connect shop
            SET client_encoding = 'UTF8';
            CREATE SEQUENCE order_no_seq OWNED BY Orders.No;
            CREATE TABLE Customer (
                ID bigserial PRIMARY KEY,
                "Name" text NOT NULL,
                note text DEFAULT E'it\'s\nnew'
            );
            CREATE TABLE Orders (
                No integer NOT NULL DEFAULT nextval('order_no_seq'::regclass),
                customer_id bigint REFERENCES customer ON DELETE CASCADE,
                total numeric(10,2) DEFAULT '0'::numeric CHECK (total >= 0),
                CONSTRAINT orders_pkey PRIMARY KEY (no)
            );
            CREATE UNIQUE INDEX ON orders (customer_id) WHERE total > 0;
            CREATE FUNCTION touch() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN NEW.total := 0; RETURN NEW; END; $$;
            CREATE FUNCTION add(a int, b int) RETURNS int LANGUAGE sql BEGIN ATOMIC; SELECT a + b; END;
            CREATE TRIGGER orders_touch BEFORE UPDATE ON orders FOR EACH ROW EXECUTE FUNCTION touch();
            COPY customer (id, "Name") FROM stdin;
            1	Anna; Berta
            \.
            INSERT INTO orders VALUES (1, 1, 2);
            CREATE RULE r AS ON DELETE TO orders DO INSTEAD NOTHING;
            ALTER TABLE orders RENAME TO purchase;
            COMMENT ON TABLE customer IS 'People who buy';
            COMMENT ON COLUMN customer."Name" IS NULL;
            COMMENT ON COLUMN customer.missing IS 'x';
            CREATE INDEX nowhere_idx ON nowhere (x);
            CREATE TABLE broken (id int, x int DEFAULT);
        """.trimIndent()
        val result = DdlImporter.import(sql, Database.POSTGRESQL)
        assertEquals(
            listOf(
                "Zeile 24: ALTER TABLE „orders“ nicht ausgeführt: RENAME TO purchase",
                "Zeile 27: Kommentar übersprungen: „customer.missing“ nicht gefunden.",
                "Zeile 28: Index „nowhere_idx“ übersprungen: Tabelle „nowhere“ nicht gefunden.",
                "Zeile 29: „broken“: nicht verstanden, übersprungen: x int DEFAULT",
                "1 weitere Anweisung(en) nicht übernommen: CREATE RULE r AS ON DELETE TO orders DO INSTEAD NOTHING (Zeile 23)",
                "2 Funktion(en)/Prozedur(en) als eigenes SQL übernommen: touch, add",
                "1 Trigger als eigenes SQL übernommen: orders_touch (orders)",
                "Daten nicht übernommen (2 Anweisung(en) wie INSERT oder COPY).",
            ),
            result.warnings,
        )
        val d = result.diagram
        assertEquals(listOf("customer", "orders", "broken"), d.tables.map { it.name })
        val customer = d.tables[0]
        // unquoted names are folded as PostgreSQL does, quoted ones stay
        assertEquals(listOf("id", "Name", "note"), customer.columns.map { it.name })
        assertEquals("People who buy", customer.comment)
        assertEquals(listOf("bigserial", "text", "text"), customer.columns.map { it.type })
        assertEquals(ColumnDefault.Literal("it's\nnew"), customer.columns[2].default)
        val orders = d.tables[1]
        // integer with the default of its own sequence: serial
        assertEquals("serial", orders.columns[0].type)
        assertNull(orders.columns[0].default)
        assertEquals(listOf(true, false, false), orders.columns.map { it.primaryKey })
        assertNull(orders.primaryKeyName, "name PostgreSQL would choose itself")
        assertEquals(ColumnDefault.Literal("0"), orders.columns[2].default)
        assertEquals("CHECK (total >= 0)", orders.columns[2].rawConstraint)
        val index = orders.indexes.single()
        assertEquals("orders_customer_id_idx", index.name)
        assertEquals("total > 0", index.where)
        val fk = d.relationships.single()
        assertEquals(customer.id to orders.id, fk.parentTableId to fk.childTableId)
        assertEquals(ReferentialAction.CASCADE, fk.onDelete)
        // nullable FK column; a unique index makes it 1:1
        assertEquals(Cardinality.ZERO_OR_ONE to Cardinality.ZERO_OR_MANY, fk.parentCardinality to fk.childCardinality)
        assertEquals(listOf("id"), d.tables[2].columns.map { it.name })
    }

    @Test
    fun `an index with another collation or place of the NULLs is reported`() {
        val sql = """
            CREATE TABLE person (name text, code text COLLATE "C", born date);
            CREATE INDEX usual ON person (name COLLATE pg_catalog."default", code COLLATE "C", born DESC NULLS FIRST, name ASC NULLS LAST);
            CREATE INDEX other ON person (name COLLATE "C" text_pattern_ops, born DESC NULLS LAST, (code) NULLS FIRST, code, lower(name) COLLATE "C");
        """.trimIndent()
        val result = DdlImporter.import(sql, Database.POSTGRESQL)
        assertEquals(
            listOf(
                "Zeile 3: Index „other“ (person): COLLATE und NULLS FIRST/LAST werden nicht übernommen: " +
                    "name COLLATE \"C\" text_pattern_ops, born DESC NULLS LAST, (code) NULLS FIRST, lower(name) COLLATE \"C\"",
            ),
            result.warnings,
        )
        val other = result.diagram.tables.single().indexes[1]
        assertEquals("text_pattern_ops" to true, other.columns[0].operatorClass to other.columns[1].descending)
        // H2: NULLs count as smaller than every value
        val h2 = DdlImporter.import("CREATE TABLE t (a int, b int); CREATE INDEX i ON t (a NULLS FIRST, b DESC NULLS LAST); CREATE INDEX j ON t (a NULLS LAST, b);", Database.H2)
        assertEquals(listOf("Zeile 1: Index „j“ (t): COLLATE und NULLS FIRST/LAST werden nicht übernommen: a NULLS LAST"), h2.warnings)
    }

    @Test
    fun `a hand-written SQLite script keeps names as written and reads comments`() {
        val sql = """
            PRAGMA foreign_keys = ON;
            BEGIN TRANSACTION;
            -- People
            CREATE TABLE IF NOT EXISTS [Person] ( -- who buys
                Id INTEGER PRIMARY KEY AUTOINCREMENT,
                `Mail` TEXT COLLATE NOCASE UNIQUE ON CONFLICT REPLACE, -- login
                -- shown in lists
                Nick TEXT DEFAULT (upper('x')),
                Born TEXT AS (date('now')) STORED
            ) STRICT;
            CREATE TABLE pet (owner INTEGER NOT NULL REFERENCES person(id), name TEXT, PRIMARY KEY (name, owner)) WITHOUT ROWID;
            -- one per name
            CREATE UNIQUE INDEX pet_name ON pet (name COLLATE NOCASE DESC);
            CREATE TRIGGER pet_check BEFORE INSERT ON pet BEGIN
                SELECT CASE WHEN NEW.name IS NULL THEN RAISE(ABORT, 'name') END;
            END;
            CREATE VIEW owners (who) AS SELECT name FROM person;
            CREATE VIRTUAL TABLE notes USING fts5(body);
            COMMIT;
        """.trimIndent()
        assertEquals(Database.SQLITE, DdlImporter.guessDatabase(sql))
        val result = DdlImporter.import(sql, Database.SQLITE)
        assertEquals(
            listOf(
                "Zeile 11: Tabelle „pet“: Die Spalten des Primärschlüssels stehen in der Reihenfolge des Schlüssels (name, owner), die von der Spaltenreihenfolge der Datenbank abweicht.",
                "Zeile 17: View „owners“: Die Spaltenliste hinter dem Namen wird nicht übernommen; die Spalten heißen wie in der Abfrage.",
                "1 virtuelle Tabelle(n) nicht übernommen: notes",
                "1 Trigger als eigenes SQL übernommen: pet_check (pet)",
            ),
            result.warnings,
        )
        val d = result.diagram
        val person = d.tables[0]
        assertEquals("Person", person.name)
        assertEquals("who buys", person.comment)
        assertEquals(listOf("Id", "Mail", "Nick", "Born"), person.columns.map { it.name })
        assertEquals(listOf("", "login", "shown in lists", ""), person.columns.map { it.comment })
        assertEquals(Identity.AUTOINCREMENT, person.columns[0].identity)
        assertEquals("NOCASE" to true, person.columns[1].collation to person.columns[1].unique)
        assertEquals(ColumnDefault.Expression("upper('x')"), person.columns[2].default)
        assertEquals("AS (date('now')) STORED", person.columns[3].rawConstraint)
        assertEquals(true, person.strict)
        val pet = d.tables[1]
        assertEquals(true, pet.withoutRowid)
        assertEquals("one per name", pet.indexes.single().comment)
        // the collation stays as an expression, as the import from a SQLite database reads it
        assertEquals(listOf(IndexColumn(null, descending = true, expression = "name COLLATE NOCASE")), pet.indexes.single().columns)
        // the parent is found although written in another case
        val fk = d.relationships.single()
        assertEquals(person.id to Cardinality.ONE, fk.parentTableId to fk.parentCardinality)
        assertEquals("SELECT name FROM person", d.tables[2].view!!.sql)
    }

    @Test
    fun `pgvector indexes as pg_dump writes them`() {
        val sql = """
            CREATE EXTENSION IF NOT EXISTS vector WITH SCHEMA public;
            COMMENT ON EXTENSION vector IS 'vector data type and ivfflat and hnsw access methods';
            CREATE TABLE public.item (id bigint NOT NULL, embedding public.vector(3), note text);
            CREATE INDEX item_embedding_idx ON public.item USING hnsw (embedding public.vector_cosine_ops) WITH (m='16', ef_construction='64');
            CREATE INDEX item_ivf ON public.item USING ivfflat (embedding) WITH (lists = 100);
            CREATE INDEX item_note_idx ON public.item USING btree (note) WITH (FillFactor=90, deduplicate_items='off', other='a b');
        """.trimIndent()
        val result = DdlImporter.import(sql, Database.POSTGRESQL)
        assertEquals(emptyList(), result.warnings)
        assertEquals(Database.POSTGRESQL, DdlImporter.guessDatabase(sql))
        val item = result.diagram.tables.single()
        assertEquals("vector(3)", item.columns[1].type)
        val (hnsw, ivf, btree) = item.indexes
        assertEquals("hnsw", hnsw.method)
        assertEquals("vector_cosine_ops", hnsw.columns.single().operatorClass)
        assertEquals("m = 16, ef_construction = 64", hnsw.options)
        assertEquals("lists = 100", ivf.options)
        assertNull(ivf.columns.single().operatorClass)
        assertEquals("fillfactor = 90, deduplicate_items = off, other = 'a b'", btree.options)
        // the database import reads reloptions like this
        assertEquals("m = 16, ef_construction = 64", DdlImporter.indexOptions(listOf("m=16", "ef_construction=64")))
    }

    @Test
    fun `the database is guessed from typical words`() {
        assertEquals(Database.POSTGRESQL, DdlImporter.guessDatabase("CREATE TABLE t (id bigserial, data jsonb);"))
        assertEquals(Database.SQLITE, DdlImporter.guessDatabase("CREATE TABLE t (id INTEGER PRIMARY KEY AUTOINCREMENT);"))
        assertEquals(Database.MYSQL, DdlImporter.guessDatabase("CREATE TABLE `t` (`id` int unsigned NOT NULL AUTO_INCREMENT) ENGINE=InnoDB;"))
        assertNull(DdlImporter.guessDatabase("CREATE TABLE t (id int);"))
        assertEquals(Database.MARIADB, DdlImporter.guessDatabase("/*M!999999\\- enable the sandbox mode */\nCREATE TABLE `t` (`id` int(11) NOT NULL AUTO_INCREMENT) ENGINE=InnoDB;"))
    }

    @Test
    fun `a MariaDB dump with sequences, json as longtext and display widths`() {
        val sql = """
            /*M!999999\- enable the sandbox mode */
            -- MariaDB dump 10.19-13.1.2-MariaDB, for debian-linux-gnu (x86_64)
            /*!40101 SET NAMES utf8mb4 */;
            /*M!100616 SET @OLD_NOTE_VERBOSITY=@@NOTE_VERBOSITY, NOTE_VERBOSITY=0 */;
            DROP SEQUENCE IF EXISTS `seq`;
            CREATE SEQUENCE `seq` start with 1 minvalue 1 maxvalue 9223372036854775806 increment by 1 cache 1000 nocycle ENGINE=InnoDB;
            DO SETVAL(`seq`, 1, 0);
            CREATE TABLE `doc` (
              `id` uuid NOT NULL DEFAULT uuid(),
              `n` int(11) NOT NULL DEFAULT 1 CHECK (`n` > 0),
              `big` bigint(20) unsigned DEFAULT NULL,
              `z` int(5) unsigned zerofill DEFAULT NULL,
              `data` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '{}' CHECK (json_valid(`data`)),
              `body` text DEFAULT NULL,
              `changed` timestamp NOT NULL DEFAULT current_timestamp() ON UPDATE current_timestamp(),
              `parent` uuid DEFAULT NULL,
              PRIMARY KEY (`id`),
              UNIQUE KEY `body` (`body`) USING HASH,
              KEY `by_body` (`body`(768)),
              KEY `parent` (`parent`),
              CONSTRAINT `1` FOREIGN KEY (`parent`) REFERENCES `doc` (`id`) ON DELETE SET NULL,
              CONSTRAINT `CONSTRAINT_1` CHECK (`big` < 100)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci WITH SYSTEM VERSIONING;
        """.trimIndent()
        assertEquals(Database.MARIADB, DdlImporter.guessDatabase(sql))
        val result = DdlImporter.import(sql, Database.MARIADB)
        assertEquals(listOf("1 eigenständige Sequenz(en) als eigenes SQL übernommen: seq"), result.warnings)
        val doc = result.diagram.tables.single()
        assertEquals(Database.MARIADB, result.diagram.database)
        assertEquals(
            listOf(
                "id uuid uuid() pk",
                "n int 1 CHECK (n > 0)",
                "big bigint unsigned",
                "z int(5) unsigned zerofill",
                "data json '{}'",
                "body text unique",
                "changed timestamp current_timestamp() ON UPDATE CURRENT_TIMESTAMP()",
                "parent uuid",
            ),
            doc.columns.map { c ->
                listOfNotNull(
                    c.name, c.type, (c.default as? ColumnDefault.Expression)?.sql ?: (c.default as? ColumnDefault.Literal)?.let { "'${it.value}'" },
                    c.collation, "unique".takeIf { c.unique }, "pk".takeIf { c.primaryKey }, c.rawConstraint.ifEmpty { null },
                ).joinToString(" ")
            },
        )
        assertEquals(listOf("by_body"), doc.indexes.map { it.name })
        assertEquals(listOf(null to "big < 100"), doc.checkConstraints.map { it.name to it.expression })
        assertEquals(listOf(null to ReferentialAction.SET_NULL), result.diagram.relationships.map { it.name to it.onDelete })
        assertTrue("WITH SYSTEM VERSIONING" in doc.rawOptions, doc.rawOptions)
    }

    @Test
    fun `a hand-written MySQL dump with executable comments, keys inside CREATE TABLE, views twice and a trigger`() {
        val sql = """
            -- MySQL dump 10.13
            /*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
            /*!50503 SET NAMES utf8mb4 */;
            DROP TABLE IF EXISTS `customer`;
            CREATE TABLE `customer` (
              `id` bigint unsigned NOT NULL AUTO_INCREMENT,
              `email` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT 'login, C:\\path''s',
              `active` tinyint(1) NOT NULL DEFAULT '1',
              `score` decimal(10,2) DEFAULT '0.00',
              `note` text DEFAULT (_utf8mb4'none'),
              `changed` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
              PRIMARY KEY (`id`),
              UNIQUE KEY `email` (`email`),
              UNIQUE KEY `customer_name` (`email`,`score`),
              KEY `by_score` (`score` DESC) COMMENT 'ranking',
              KEY `by_mail` (`email`(10)),
              FULLTEXT KEY `note_text` (`note`),
              CONSTRAINT `customer_chk_1` CHECK ((`score` >= 0)),
              CONSTRAINT `known` CHECK ((`email` <> _utf8mb4'x')) /*!80016 NOT ENFORCED */
            ) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='People';
            CREATE TABLE `purchase` (
              `id` int NOT NULL,
              `customer_id` bigint unsigned NOT NULL,
              PRIMARY KEY (`id`),
              KEY `customer_id` (`customer_id`),
              CONSTRAINT `purchase_ibfk_1` FOREIGN KEY (`customer_id`) REFERENCES `customer` (`id`) ON DELETE CASCADE
            ) ENGINE=InnoDB;
            LOCK TABLES `purchase` WRITE;
            INSERT INTO `purchase` VALUES (1,7);
            UNLOCK TABLES;
            /*!50001 DROP VIEW IF EXISTS `active_customer`*/;
            /*!50001 CREATE VIEW `active_customer` AS SELECT 1 AS `id`*/;
            DELIMITER ;;
            /*!50003 CREATE*/ /*!50017 DEFINER=`root`@`%`*/ /*!50003 TRIGGER `touch` BEFORE UPDATE ON `purchase` FOR EACH ROW BEGIN
              SET NEW.id = NEW.id; END */;;
            DELIMITER ;
            /*!50001 DROP VIEW IF EXISTS `active_customer`*/;
            /*!50001 CREATE ALGORITHM=UNDEFINED */
            /*!50013 DEFINER=`root`@`%` SQL SECURITY DEFINER */
            /*!50001 VIEW `active_customer` AS select `c`.`id` AS `id`,`c`.`email` AS `email` from `customer` `c` where (`c`.`active` = 1) */;
        """.trimIndent()
        val result = DdlImporter.import(sql, Database.MYSQL)
        assertEquals(
            listOf(
                "Zeile 16: „customer“: Präfixlänge bei „email“ nicht übernommen.",
                "1 Trigger als eigenes SQL übernommen: touch (purchase)",
                "Daten nicht übernommen (1 Anweisung(en) wie INSERT oder COPY).",
            ),
            result.warnings,
        )
        val d = result.diagram
        assertEquals(listOf("customer", "purchase", "active_customer"), d.tables.map { it.name })
        val customer = d.tables[0]
        assertEquals("People", customer.comment)
        assertEquals("ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci", customer.rawOptions)
        assertEquals(
            listOf(
                "id bigint unsigned AUTOINCREMENT pk",
                "email varchar(255) 'login, C:\\path's' unique utf8mb4_bin",
                "active boolean 1",
                "score decimal(10,2) 0.00",
                "note text 'none'",
                "changed datetime CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP",
            ),
            customer.columns.map { c ->
                listOfNotNull(
                    c.name, c.type, c.identity?.name, (c.default as? ColumnDefault.Expression)?.sql ?: (c.default as? ColumnDefault.Literal)?.let { "'${it.value}'" },
                    c.uniqueName, c.comment.takeIf { it.isNotEmpty() }?.let { "'$it'" }, "unique".takeIf { c.unique }, c.collation, "pk".takeIf { c.primaryKey },
                    c.rawConstraint.ifEmpty { null },
                ).joinToString(" ")
            },
        )
        assertEquals(listOf("customer_name"), customer.uniqueConstraints.map { it.name })
        assertEquals(listOf("by_score DESC ranking", "by_mail null", "note_text fulltext"), customer.indexes.map { i ->
            listOfNotNull(i.name, "DESC".takeIf { i.columns.single().descending }, i.method, i.comment.ifEmpty { null }).joinToString(" ").let { if (i.name == "by_mail") "$it null" else it }
        })
        assertEquals(listOf(null to "score >= 0"), customer.checkConstraints.map { it.name to it.expression })
        assertEquals(listOf("CONSTRAINT known CHECK (email <> 'x') NOT ENFORCED"), customer.rawConstraints)
        // the index MySQL added for the foreign key and its generated name stay out
        val purchase = d.tables[1]
        assertEquals(emptyList(), purchase.indexes)
        val fk = d.relationships.single()
        assertEquals(listOf(null, ReferentialAction.CASCADE), listOf(fk.name, fk.onDelete))
        // the second view definition replaces the placeholder
        assertEquals("select c.id AS id,c.email AS email from customer c where (c.active = 1)", d.tables[2].view!!.sql)
    }

    // ------------------------------------------------------------ What scripts of other projects do (#111)

    private fun columns(sql: String, database: Database) = DdlImporter.import(sql, database).also { assertEquals(emptyList(), it.warnings) }
        .diagram.tables.associate { t -> t.name to t.columns.map { it.name } }

    @Test
    fun `different markers count more than one that appears often`() {
        val comments = (1..50).joinToString("\n") { "COMMENT ON COLUMN t.c$it IS 'x';" }
        assertEquals(Database.ORACLE, DdlImporter.guessDatabase("rem the shop\nCREATE TABLE t (a VARCHAR2(10), b NUMBER(5));\n$comments"))
    }

    @Test
    fun `commands of SQL*Plus are skipped, also with a single quote`() {
        val sql = """
            rem Don't run this as SYS
            SET FEEDBACK 1
            PROMPT it's the customers' table
            /* a comment
            set in a comment */
            CREATE TABLE customer (
              id NUMBER(6) CONSTRAINT customer_pk PRIMARY KEY,
              name VARCHAR2(20)
            );
            prompt done
            ALTER TABLE customer ADD (email VARCHAR2(50), CONSTRAINT customer_email_uk UNIQUE (email));
            ALTER TABLE customer ADD (phone VARCHAR2(20)) ADD (fax VARCHAR2(20));
        """.trimIndent()
        assertEquals(mapOf("customer" to listOf("id", "name", "email", "phone", "fax")), columns(sql, Database.ORACLE))
        assertEquals(listOf("customer_email_uk"), DdlImporter.import(sql, Database.ORACLE).diagram.tables.single().let { t -> t.uniqueConstraints.map { it.name } + t.columns.filter { it.unique }.map { it.uniqueName } })
    }

    @Test
    fun `Oracle index over an expression without parentheses and over a constant`() {
        val sql = "CREATE TABLE t (a NUMBER, b VARCHAR2(9));\n" +
            "CREATE INDEX i1 ON t (CASE WHEN a = 1 THEN b END DESC, b);\nCREATE INDEX i2 ON t (a, 0);\nCREATE INDEX i3 ON t (upper(b) || 'x');"
        val result = DdlImporter.import(sql, Database.ORACLE)
        assertEquals(emptyList(), result.warnings)
        val t = result.diagram.tables.single()
        assertEquals(
            listOf(
                listOf("CASE WHEN a = 1 THEN b END" to true, null to false),
                listOf(null to false, "0" to false),
                listOf("upper(b) || 'x'" to false),
            ),
            t.indexes.map { i -> i.columns.map { it.expression to it.descending } },
        )
    }

    @Test
    fun `T-SQL statements need no semicolon, procedures reach to the end of the batch`() {
        val sql = """
            :setvar Path "C:\Temp\it's"
            RAISERROR('Creating tables', 0, 1)
            CREATE TABLE a (id int NOT NULL PRIMARY KEY, x int)
            CREATE TABLE b (id int NOT NULL PRIMARY KEY, a_id int)
            ALTER TABLE b ADD CONSTRAINT b_a FOREIGN KEY (a_id) REFERENCES a (id), CONSTRAINT b_check CHECK (id > 0)
            ALTER TABLE a ALTER COLUMN x bigint
            CREATE INDEX a_x ON a (x)
            BULK INSERT a FROM 'a.csv' WITH (CODEPAGE = 'ACP')
            GO
            CREATE PROC p AS
            BEGIN
              SELECT 1;
              CREATE TABLE inside (id int);
            END;
            GO
            ALTER PROCEDURE p AS SELECT 2; CREATE TABLE inside2 (id int);
            GO
            CREATE TABLE c (id int)
            GO
        """.trimIndent()
        val result = DdlImporter.import(sql, Database.SQLSERVER)
        assertEquals(listOf("a", "b", "c"), result.diagram.tables.map { it.name })
        assertEquals(listOf("b_a"), result.diagram.relationships.map { it.name })
        assertEquals(2, result.warnings.size, result.warnings.toString())
        assertEquals("bigint", result.diagram.tables.first().columns[1].type)
        assertEquals(listOf("a_x"), result.diagram.tables.first().indexes.map { it.name })
        assertEquals(listOf("b_check"), result.diagram.tables[1].checkConstraints.map { it.name })
    }

    /** Before #255 the index at the table was a column named INDEX. */
    @Test
    fun `SQL Server indexes inside CREATE TABLE`() {
        val sql = """
            CREATE TABLE t (
                INDEX ix_ab UNIQUE NONCLUSTERED ([a] DESC, b) INCLUDE (c) WHERE a > 0 WITH (FILLFACTOR = 90) ON [PRIMARY],
                a int INDEX ix_a NOT NULL, b int NULL CONSTRAINT b_d DEFAULT 1 INDEX ix_b CLUSTERED WITH (PAD_INDEX = ON), c AS a + b INDEX ix_c, [index] int,
                INDEX cs CLUSTERED COLUMNSTORE, INDEX h NONCLUSTERED HASH (a) WITH (BUCKET_COUNT = 8)
            );
            ALTER TABLE t ADD d int INDEX ix_d;
            ALTER TABLE t ADD INDEX ix_e (d);
        """.trimIndent()
        val result = DdlImporter.import(sql, Database.SQLSERVER)
        val t = result.diagram.tables.single()
        assertEquals(listOf("a int true", "b int false", "c  false", "index int false", "d int false"), t.columns.map { "${it.name} ${it.type} ${it.notNull}" })
        fun names(ids: List<String?>) = ids.map { id -> t.columns.single { it.id == id }.name }
        assertEquals(
            listOf("ix_a false null [a] []  null", "ix_b false clustered [b] [] pad_index = on null", "ix_c false null [c] []  null", "ix_ab true null [a, b] [c] fillfactor = 90 a > 0", "ix_d false null [d] []  null", "ix_e false null [d] []  null"),
            t.indexes.map { "${it.name} ${it.unique} ${it.method} ${names(it.columns.map { c -> c.columnId })} ${names(it.includeColumnIds)} ${it.options} ${it.where}" },
        )
        assertEquals(listOf(true, false), t.indexes.single { it.name == "ix_ab" }.columns.map { it.descending })
        assertEquals(2, result.warnings.size, result.warnings.toString())
        assertTrue(result.warnings.any { "COLUMNSTORE" in it } && result.warnings.any { "HASH" in it }, result.warnings.toString())
    }

    @Test
    fun `SQL Server columns that are NOT NULL without saying so`() {
        val sql = "CREATE TABLE t (a sysname, b sysname NULL, c int, d int NOT NULL, e varchar(5) NOT NULL);\n" +
            "ALTER TABLE t ALTER COLUMN d bigint;\nALTER TABLE t ALTER COLUMN e varchar(9) COLLATE Latin1_General_BIN NOT NULL;"
        assertEquals(
            listOf("sysname true null", "sysname false null", "int false null", "bigint false null", "varchar(9) true Latin1_General_BIN"),
            DdlImporter.import(sql, Database.SQLSERVER).diagram.tables.single().columns.map { "${it.type} ${it.notNull} ${it.collation}" },
        )
    }

    @Test
    fun `the columns of the primary key take its order, also for a foreign key that names none`() {
        val sql = "CREATE TABLE p (a int, x int, b int);\nALTER TABLE p ADD PRIMARY KEY (b, a);\nCREATE TABLE c (q int, r int, FOREIGN KEY (q, r) REFERENCES p);"
        val d = DdlImporter.import(sql, Database.POSTGRESQL).diagram
        val (p, c) = d.tables
        assertEquals(listOf("b", "x", "a"), p.columns.map { it.name })
        assertEquals(listOf("q" to "b", "r" to "a"), d.relationships.single().columns.map { c.column(it.childColumnId)!!.name to p.column(it.parentColumnId)!!.name })
    }

    @Test
    fun `changes the import does not apply are reported, those without a trace in the diagram are not`() {
        val sql = """
            CREATE TABLE t (id bigint GENERATED ALWAYS AS IDENTITY, a int, b int GENERATED ALWAYS AS (a + 1) STORED, CONSTRAINT t_a CHECK (a > 0));
            CREATE VIEW v AS SELECT a FROM t;
            ALTER TABLE t ALTER COLUMN id SET GENERATED BY DEFAULT;
            ALTER TABLE t ALTER COLUMN a SET STATISTICS 100, ALTER COLUMN a SET STORAGE PLAIN;
            ALTER TABLE t ALTER COLUMN b DROP EXPRESSION;
            ALTER TABLE t SET SCHEMA shop;
            ALTER VIEW v OWNER TO me;
            ALTER VIEW v RENAME TO w;
            COMMENT ON CONSTRAINT t_a ON t IS 'positive';
        """.trimIndent()
        val result = Texts.inLanguage(Language.ENGLISH) { DdlImporter.import(sql, Database.POSTGRESQL) }
        assertEquals(Identity.BY_DEFAULT, result.diagram.tables.first().columns[0].identity)
        assertEquals(4, result.warnings.size, result.warnings.toString())
        assertTrue("DROP EXPRESSION" in result.warnings[0] && "SET SCHEMA" in result.warnings[1], result.warnings.toString())
        assertTrue("ALTER VIEW v RENAME" in result.warnings[2] && "comments on 1 constraint" in result.warnings[3], result.warnings.toString())
    }

    @Test
    fun `CREATE OR ALTER stays one statement, a table called Event is no routine`() {
        val sql = "CREATE TABLE dbo.Event (Id int); CREATE TABLE Log (Event nvarchar(50), Id int); CREATE TABLE dbo.Ticket (Id int);\nGO\n" +
            "CREATE OR ALTER VIEW dbo.v AS SELECT Id FROM dbo.Event;\nGO\nCREATE OR ALTER PROCEDURE p AS SELECT 1;\nGO\n"
        val result = Texts.inLanguage(Language.ENGLISH) { DdlImporter.import(sql, Database.SQLSERVER) }
        assertEquals(listOf("Event", "Log", "Ticket", "v"), result.diagram.tables.map { it.name })
        assertEquals(listOf("1 function(s)/procedure(s) taken over as own SQL: p"), result.warnings)
        val oracle = "CREATE TABLE event (type VARCHAR2(9), id NUMBER);\nCREATE TABLE b (type NUMBER);\nCREATE TYPE x AS OBJECT (a NUMBER);\n/\nCREATE TABLE c (id NUMBER);"
        assertEquals(listOf("event", "b", "c"), DdlImporter.import(oracle, Database.ORACLE).diagram.tables.map { it.name })
    }

    @Test
    fun `T-SQL inside IF … BEGIN … END and before PRINT needs no semicolon`() {
        val sql = """
            CREATE TABLE a (id int NOT NULL, x int)
            SET ANSI_NULLS ON
            CREATE TABLE b (id int, a_id int, CONSTRAINT b_a FOREIGN KEY (a_id) REFERENCES a (id) ON DELETE SET NULL)
            IF COL_LENGTH('a', 'c') IS NULL BEGIN ALTER TABLE a ADD c int NULL END
            CREATE INDEX a_x ON a (x)
            PRINT 'index done'
            ALTER TABLE a ADD d AS CASE WHEN x > 1 THEN 1 ELSE 0 END
            CREATE INDEX a_c ON a (c)
            IF 1 = 1 PRINT 'x'
            ALTER TABLE dbo.b SET (LOCK_ESCALATION = AUTO)
            ALTER TABLE b DROP CONSTRAINT IF EXISTS b_zz
        """.trimIndent()
        val result = Texts.inLanguage(Language.ENGLISH) { DdlImporter.import(sql, Database.SQLSERVER) }
        val a = result.diagram.tables.first()
        assertEquals(listOf("id", "x", "c", "d"), a.columns.map { it.name })
        assertEquals(listOf("a_x", "a_c"), a.indexes.map { it.name })
        assertEquals(ReferentialAction.SET_NULL, result.diagram.relationships.single().onDelete)
        assertTrue(result.warnings.none { "not understood" in it }, result.warnings.toString())
    }

    @Test
    fun `a PL SQL block is no SQL*Plus command, a command may go on in the next line`() {
        val sql = """
            BEGIN
              v := 1;
              EXECUTE IMMEDIATE 'CREATE TABLE tmp (
                id NUMBER)';
              set_it;
            END;
            /
            EXEC dbms_stats.gather_table_stats( -
              'X', 'T')
            prompt it's done -----
            CREATE TABLE a (id NUMBER);
            COMMENT ON TABLE a IS 'x';
        """.trimIndent()
        assertEquals(listOf("a" to "x"), DdlImporter.import(sql, Database.ORACLE).diagram.tables.map { it.name to it.comment })
    }

    @Test
    fun `T-SQL statements after ALTER TABLE and IF start by themselves`() {
        val sql = """
            CREATE TABLE a (id int)
            IF @@ERROR <> 0 PRINT 'failed'
            EXEC sys.sp_addextendedproperty 'MS_Description', 'text', 'SCHEMA', 'dbo', 'TABLE', 'a'
            IF 1 = 1 ALTER TABLE a ADD c int ELSE PRINT 'x'
            ALTER TABLE a ADD d int
            UPDATE a SET d = 1
            ALTER TABLE a ADD e int
            SET @x = 1
            CREATE TABLE b (id int, a_id int REFERENCES a (id) ON UPDATE CASCADE ON DELETE CASCADE)
            CREATE INDEX b_i ON b (a_id)
            COMMIT
        """.trimIndent()
        val result = Texts.inLanguage(Language.ENGLISH) { DdlImporter.import(sql, Database.SQLSERVER) }
        val (a, b) = result.diagram.tables
        assertEquals("text" to listOf("id", "c", "d", "e"), a.comment to a.columns.map { it.name })
        assertEquals(listOf("b_i"), b.indexes.map { it.name })
        assertEquals(ReferentialAction.CASCADE to ReferentialAction.CASCADE, result.diagram.relationships.single().let { it.onUpdate to it.onDelete })
        assertEquals(listOf("data not taken over (1 statement(s) such as INSERT or COPY)."), result.warnings)
    }

    @Test
    fun `SQL*Plus commands are not looked for inside strings and comments`() {
        val sql = "CREATE TABLE t (id NUMBER);\nCOMMENT ON TABLE t IS 'first line;\nSet by hand; it''s\nshow';\n" +
            "/* a;\nset b */\nEXEC dbms_stats.gather_schema_stats('X')\nDESC t\nCREATE TABLE u (a VARCHAR2(9) DEFAULT 'it''s;',\nstart_at DATE);\nprompt don't\nCREATE TABLE v (id NUMBER);"
        val result = DdlImporter.import(sql, Database.ORACLE)
        assertEquals(emptyList(), result.warnings)
        assertEquals(listOf("t", "u", "v"), result.diagram.tables.map { it.name })
        assertEquals("first line;\nSet by hand; it's\nshow", result.diagram.tables[0].comment)
        assertEquals(listOf("a", "start_at"), result.diagram.tables[1].columns.map { it.name })
    }

    @Test
    fun `inherited serial and key columns take their numbers from the parent's sequence`() {
        val sql = "CREATE TABLE cities (id serial PRIMARY KEY, name text);\nCREATE TABLE capitals (state text) INHERITS (cities);"
        val child = DdlImporter.import(sql, Database.POSTGRESQL).diagram.tables[1]
        val id = child.columns.single { it.name == "id" }
        assertEquals("integer" to true, id.type to id.notNull)
        assertEquals(false, id.primaryKey)
        assertEquals(ColumnDefault.Expression("nextval('cities_id_seq'::regclass)"), id.default)
    }

    @Test
    fun `END CASE inside a routine does not leave it open`() {
        val sql = "CREATE PROCEDURE p(x int) BEGIN CASE x WHEN 1 THEN SELECT 1; END CASE; SELECT CASE WHEN x THEN 1 END; END;\nCREATE TABLE b (id int);"
        assertEquals(listOf("b"), DdlImporter.import(sql, Database.MYSQL).diagram.tables.map { it.name })
    }

    @Test
    fun `END IF inside a routine does not end it`() {
        val sql = """
            CREATE TABLE a (id int PRIMARY KEY);
            CREATE TRIGGER t BEFORE INSERT ON a FOR EACH ROW BEGIN
              IF NEW.id > 1 THEN
                SET NEW.id = 1;
              END IF;
              INSERT INTO a VALUES (2);
            END;
            CREATE TABLE b (id int PRIMARY KEY);
        """.trimIndent()
        val result = DdlImporter.import(sql, Database.MYSQL)
        assertEquals(listOf("a", "b"), result.diagram.tables.map { it.name })
        assertEquals(1, result.warnings.size, result.warnings.toString())
    }

    @Test
    fun `a PostgreSQL table has the columns it inherits, and a sequence named like that of serial makes one`() {
        val sql = """
            CREATE SEQUENCE payment_id_seq;
            CREATE SEQUENCE other;
            CREATE TABLE payment (id integer DEFAULT nextval('payment_id_seq'::regclass) NOT NULL, amount numeric, at date);
            CREATE TABLE payment_2007 (CHECK (at < '2008-01-01'), amount numeric NOT NULL) INHERITS (payment);
            CREATE TABLE note (id integer DEFAULT nextval('other'::regclass));
        """.trimIndent()
        val result = DdlImporter.import(sql, Database.POSTGRESQL)
        assertEquals(listOf("1 eigenständige Sequenz(en) als eigenes SQL übernommen: other"), result.warnings)
        val (payment, year, note) = result.diagram.tables
        assertEquals("serial" to null, payment.columns[0].let { it.type to it.default })
        assertEquals(setOf("id", "amount", "at"), year.columns.map { it.name }.toSet())
        assertTrue(year.columns.single { it.name == "amount" }.notNull)
        assertEquals("integer", note.columns.single().type)
    }

    @Test
    fun `a MySQL column has a collation only where it differs from the table's`() {
        val sql = "CREATE TABLE t (a varchar(9) CHARACTER SET utf8mb3 COLLATE utf8mb3_bin, b varchar(9) COLLATE utf8mb4_bin) DEFAULT CHARSET=utf8 COLLATE utf8_bin;"
        assertEquals(listOf(null, "utf8mb4_bin"), DdlImporter.import(sql, Database.MYSQL).diagram.tables.single().columns.map { it.collation })
    }

    /** The time grows with the length of a script, not with its square: a fixed limit would depend on the machine (#111). */
    @Test
    fun `a long INSERT does not slow the import down`() {
        fun nanos(rows: Int): Long {
            val sql = "CREATE TABLE t (a int, b text);\nINSERT INTO t VALUES " + (1..rows).joinToString(",\n") { "($it, 'text $it')" } + ";"
            return (1..3).minOf {
                val start = System.nanoTime()
                DdlImporter.import(sql, Database.POSTGRESQL)
                System.nanoTime() - start
            }
        }
        nanos(4_000)
        val small = nanos(4_000)
        val large = nanos(32_000)
        // 8 times the rows: about 8 times the time, 64 times if it were quadratic
        assertTrue(large < small * 30, "4000 rows: ${small / 1_000_000} ms, 32000 rows: ${large / 1_000_000} ms")
    }

    private fun schemas(sql: String, database: Database = Database.POSTGRESQL): Pair<String?, List<String?>> {
        val result = DdlImporter.import(sql, database)
        assertEquals(emptyList(), result.warnings)
        return result.diagram.defaultSchema to result.diagram.tables.map { it.schema }
    }

    @Test
    fun `the script says which schema is the default`() {
        val tables = "CREATE TABLE a (id int); CREATE TABLE b (id int);"
        assertEquals(null to listOf(null, null), schemas(tables))
        for (set in listOf("SET search_path TO sales, public", "SET search_path = 'sales'", "SET LOCAL search_path = pg_catalog, sales", "SET SCHEMA 'sales'")) {
            assertEquals("sales" to listOf(null, null), schemas("$set; $tables"), set)
        }
        // these depend on the connection
        for (set in listOf("SET search_path TO DEFAULT", "SET search_path = \"\$user\", public", "SET search_path = ''", "SET search_path = sales; RESET search_path")) {
            assertEquals(null to listOf(null, null), schemas("$set; $tables"), set)
        }
        assertEquals("sales" to listOf(null, null), schemas("SET SCHEMA Sales; $tables", Database.H2))
        assertEquals("sales" to listOf(null, null), schemas("ALTER SESSION SET CURRENT_SCHEMA = SALES; $tables", Database.ORACLE))
        // SET inside other settings does not matter
        assertEquals(null to listOf(null, null), schemas("ALTER SESSION SET NLS_DATE_FORMAT = 'YYYY'; $tables", Database.ORACLE))
    }

    @Test
    fun `a script that names every schema gets the current, the usual or the most frequent one as its default`() {
        assertEquals("sales" to listOf(null, null, "archive"), schemas("CREATE TABLE sales.a (id int); CREATE TABLE sales.b (id int); CREATE TABLE archive.c (id int);"))
        // as the import from a database, where connections usually work in public
        assertEquals("public" to listOf("sales", "sales", null), schemas("CREATE TABLE sales.a (id int); CREATE TABLE sales.b (id int); CREATE TABLE public.c (id int);"))
        assertEquals("dbo" to listOf(null), schemas("CREATE TABLE [dbo].[a] ([id] int NOT NULL);", Database.SQLSERVER))
        assertEquals(
            "public" to listOf(null, "sales", "sales"),
            schemas("SET search_path = public; CREATE TABLE a (id int); SET search_path = sales; CREATE TABLE b (id int); CREATE TABLE c (id int); SET search_path = public;"),
        )
        // one table without a schema: a default would move it
        assertEquals(null to listOf(null, "sales"), schemas("CREATE TABLE a (id int); CREATE TABLE sales.b (id int);"))
        // public stands for the unknown current schema, as scripts name a table both ways
        val both = DdlImporter.import("CREATE TABLE a (id int PRIMARY KEY); CREATE TABLE b (id int REFERENCES public.a); COMMENT ON TABLE public.b IS 'x';", Database.POSTGRESQL)
        assertEquals(emptyList(), both.warnings)
        assertEquals(1 to "x", both.diagram.relationships.size to both.diagram.tables.last().comment)
    }

    @Test
    fun `a script added to a model with a default schema belongs there`() {
        val model = DdlImporter.import("CREATE TABLE sales.customer (id bigint PRIMARY KEY);", Database.POSTGRESQL).diagram
        val result = DdlImporter.import(
            "SET search_path TO DEFAULT; CREATE TABLE invoice (id bigint, customer_id bigint REFERENCES customer); CREATE TABLE sales.item (id bigint REFERENCES sales.customer); CREATE TABLE public.log (id bigint);",
            Database.POSTGRESQL, existing = model.tables, defaultSchema = model.defaultSchema,
        )
        assertEquals(emptyList(), result.warnings)
        assertEquals("sales" to listOf(null, null, "public"), result.diagram.defaultSchema to result.diagram.tables.map { it.schema })
        assertEquals(2, result.diagram.relationships.size)
    }

    @Test
    fun `a serial column of another schema is recognized by its unqualified sequence`() {
        val sql = "SET search_path = sales; CREATE SEQUENCE a_id_seq; CREATE TABLE a (id integer DEFAULT nextval('a_id_seq') NOT NULL); SET search_path = public;"
        val d = DdlImporter.import(sql, Database.POSTGRESQL)
        assertEquals(emptyList(), d.warnings)
        assertEquals("serial", d.diagram.tables.single().columns.single().type)
    }

    @Test
    fun `row-level security is taken over, grants become own SQL`() {
        val sql = """
            CREATE TABLE doc (id uuid PRIMARY KEY, tenant_id uuid NOT NULL);
            CREATE TABLE note (id uuid PRIMARY KEY);
            CREATE TABLE plain (id uuid PRIMARY KEY);
            GRANT SELECT, INSERT ON doc TO app;
            REVOKE ALL ON note FROM PUBLIC;
            ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO app;
            ALTER TABLE doc ENABLE ROW LEVEL SECURITY, FORCE ROW LEVEL SECURITY;
            ALTER TABLE ONLY note FORCE ROW LEVEL SECURITY;
            ALTER TABLE plain ENABLE ROW LEVEL SECURITY;
            ALTER TABLE plain DISABLE ROW LEVEL SECURITY;
            ALTER TABLE plain FORCE ROW LEVEL SECURITY;
            ALTER TABLE plain NO FORCE ROW LEVEL SECURITY;
            ALTER TABLE note DISABLE ROW LEVEL SECURITY;
            ALTER TABLE plain ENABLE TRIGGER ALL;
            CREATE POLICY doc_read ON doc FOR SELECT USING (tenant_id = current_tenant());
        """.trimIndent()
        assertEquals(
            listOf(
                "Rechte als eigenes SQL übernommen (3 Anweisung(en) wie GRANT oder REVOKE).", "Diese Rollen oder Benutzer legt das Skript nicht an; es muss sie in der Datenbank geben: app",
            ),
            DdlImporter.import(sql, Database.POSTGRESQL).warnings,
        )
        assertEquals(
            listOf(
                RowSecurity(enabled = true, forced = true, policies = listOf(Policy("", "doc_read", PolicyCommand.SELECT, using = "tenant_id = current_tenant()"))),
                RowSecurity(forced = true), RowSecurity(),
            ),
            DdlImporter.import(sql, Database.POSTGRESQL).diagram.tables.map { security(it) },
        )
        assertEquals(
            listOf("Rechte als eigenes SQL übernommen (3 Anweisung(en) wie GRANT oder REVOKE).", "Diese Rollen oder Benutzer legt das Skript nicht an; es muss sie in der Datenbank geben: app"),
            DdlImporter.import("CREATE TABLE t (id int)\nGO\nGRANT SELECT ON t TO app\nGO\nDENY DELETE ON t TO app\nGO\nREVOKE INSERT ON t FROM app\nGO\n", Database.SQLSERVER).warnings,
        )
    }

    @Test
    fun `T-SQL grants need no semicolon`() {
        val sql = """
            CREATE TABLE a (id int)
            GRANT SELECT, INSERT, UPDATE, DELETE ON a TO app WITH GRANT OPTION
            GRANT CREATE TABLE TO app
            DENY DELETE ON a TO guest
            REVOKE GRANT OPTION FOR SELECT ON a FROM app CASCADE
            CREATE TABLE b (id int)
        """.trimIndent()
        val result = DdlImporter.import(sql, Database.SQLSERVER)
        assertEquals(listOf("a", "b"), result.diagram.tables.map { it.name })
        assertEquals(listOf("Rechte als eigenes SQL übernommen (4 Anweisung(en) wie GRANT oder REVOKE).", "Diese Rollen oder Benutzer legt das Skript nicht an; es muss sie in der Datenbank geben: app"), result.warnings)
    }

    @Test
    fun `rights on the schema public that pg_dump writes by itself are not reported`() {
        val usual = """
            CREATE TABLE t (id int);
            REVOKE USAGE ON SCHEMA public FROM PUBLIC;
            REVOKE ALL ON SCHEMA public FROM postgres;
            GRANT ALL ON SCHEMA public TO PUBLIC;
        """.trimIndent()
        assertEquals(emptyList(), DdlImporter.import(usual, Database.POSTGRESQL).warnings)
        assertEquals(
            listOf("Rechte als eigenes SQL übernommen (2 Anweisung(en) wie GRANT oder REVOKE).", "Diese Rollen oder Benutzer legt das Skript nicht an; es muss sie in der Datenbank geben: app"),
            DdlImporter.import("$usual\nREVOKE CREATE ON SCHEMA public FROM PUBLIC;\nGRANT USAGE ON SCHEMA public TO app;", Database.POSTGRESQL).warnings,
        )
    }

    @Test
    fun `the right to reference a table, as the Oracle export writes it, is not reported`() {
        val script = "CREATE TABLE a (id number(9) PRIMARY KEY);\nGRANT REFERENCES ON a TO shop;\n"
        assertEquals(emptyList(), DdlImporter.import(script, Database.ORACLE).warnings)
        assertEquals(
            listOf("Rechte als eigenes SQL übernommen (1 Anweisung(en) wie GRANT oder REVOKE).", "Diese Rollen oder Benutzer legt das Skript nicht an; es muss sie in der Datenbank geben: shop"),
            DdlImporter.import(script + "GRANT SELECT ON a TO shop;", Database.ORACLE).warnings,
        )
    }

    @Test
    fun `extensions of a script come into the model`() {
        val sql = """
            CREATE EXTENSION IF NOT EXISTS plpgsql WITH SCHEMA pg_catalog;
            CREATE EXTENSION IF NOT EXISTS btree_gist WITH SCHEMA public;
            CREATE EXTENSION "uuid-ossp";
            CREATE EXTENSION old;
            DROP EXTENSION IF EXISTS old, other;
            CREATE EXTENSION postgis VERSION '3.5' SCHEMA gis CASCADE;
            CREATE EXTENSION btree_gist;
            COMMENT ON EXTENSION btree_gist IS 'support for indexing common datatypes in GiST';
            CREATE TABLE t (id int);
        """.trimIndent()
        val result = DdlImporter.import(sql, Database.POSTGRESQL)
        assertEquals(listOf("btree_gist", "uuid-ossp", "postgis"), result.diagram.extensions)
        assertEquals(listOf("Zeile 6: Erweiterung „postgis“: Schema „gis“ nicht übernommen; der Export legt sie im aktuellen Schema an."), result.warnings)
    }

    private fun security(t: Table) = t.rowSecurity.copy(policies = t.rowSecurity.policies.map { it.copy(id = "") })

    @Test
    fun `policies with every part, changed, renamed, commented and dropped`() {
        val result = DdlImporter.import(
            """
            CREATE ROLE reader;
            CREATE TABLE doc (id int, tenant int);
            CREATE POLICY "All Of It" ON doc AS RESTRICTIVE FOR UPDATE TO reader, "Ops Team", CURRENT_USER USING ((tenant > 0) OR (id = 1)) WITH CHECK ((tenant > 0));
            CREATE POLICY everyone ON doc TO reader, PUBLIC USING (true);
            CREATE POLICY gone ON doc TO nobody_left USING (true);
            CREATE POLICY old ON public.doc AS PERMISSIVE FOR INSERT WITH CHECK (id > 0);
            ALTER POLICY old ON doc RENAME TO new_one;
            ALTER POLICY new_one ON doc TO writer WITH CHECK (id > 5);
            COMMENT ON POLICY new_one ON doc IS 'It''s new';
            DROP POLICY IF EXISTS gone ON doc;
            CREATE POLICY lost ON missing USING (true);
            """.trimIndent(), Database.POSTGRESQL,
        )
        assertEquals(
            listOf(
                Policy("", "All Of It", PolicyCommand.UPDATE, listOf("reader", "Ops Team", "current_user"), true, "(tenant > 0) OR (id = 1)", "tenant > 0"),
                Policy("", "everyone", using = "true"),
                Policy("", "new_one", PolicyCommand.INSERT, listOf("writer"), check = "id > 5", comment = "It's new"),
            ),
            security(result.diagram.tables.single()).policies,
        )
        assertEquals(
            listOf(
                "Zeile 11: Policy „lost“ übersprungen: Tabelle „missing“ nicht gefunden.", "1 Rolle(n) als eigenes SQL übernommen: reader",
                "Policies nennen Rollen, die es in der Datenbank geben muss: Ops Team, writer",
            ),
            result.warnings,
        )
    }

    @Test
    fun `a policy written under a search path names the schema of what it uses`() {
        val d = DdlImporter.import(
            """
            CREATE SCHEMA app;
            SET search_path TO app, public;
            CREATE TABLE member (id int, doc_id int);
            CREATE FUNCTION allowed(i int) RETURNS boolean LANGUAGE sql AS 'SELECT true';
            CREATE TABLE doc (id int, member int);
            CREATE POLICY p ON doc USING (allowed(id) AND member IS DISTINCT FROM id AND EXISTS (SELECT 1 FROM member m JOIN doc d ON d.id = m.doc_id WHERE lower('x') = 'x'));
            """.trimIndent(), Database.POSTGRESQL,
        ).diagram
        assertEquals(
            "app.allowed(id) AND member IS DISTINCT FROM id AND EXISTS (SELECT 1 FROM app.member m JOIN app.doc d ON d.id = m.doc_id WHERE lower('x') = 'x')",
            d.tables.single { it.name == "doc" }.rowSecurity.policies.single().using,
        )
    }

    @Test
    fun `whatever a query in a policy reads gets its schema, and nothing else`() {
        fun using(condition: String, before: String = "") = DdlImporter.import(
            """
            SET search_path = app;
            CREATE FUNCTION my_teams() RETURNS SETOF int LANGUAGE sql AS 'SELECT 1';
            CREATE TABLE member (id int, team int);
            CREATE TABLE team (id int);
            CREATE TABLE created (id int);
            CREATE TYPE role AS ENUM ('a');
            CREATE TABLE doc (team int, created date);
            $before
            CREATE POLICY p ON app.doc USING ($condition);
            """.trimIndent(), Database.POSTGRESQL,
        ).diagram.tables.single { it.name == "doc" }.rowSecurity.policies.single().using
        assertEquals("team IN (SELECT * FROM app.my_teams())", using("team IN (SELECT * FROM my_teams())"))
        assertEquals("EXISTS (SELECT 1 FROM app.member m, app.team t WHERE m.id IN (1, team))", using("EXISTS (SELECT 1 FROM member m, team t WHERE m.id IN (1, team))"))
        assertEquals(
            "EXISTS (SELECT team, id FROM ONLY app.member JOIN (app.team t CROSS JOIN app.created c) ON true, LATERAL app.my_teams() ORDER BY id, team)",
            using("EXISTS (SELECT team, id FROM ONLY member JOIN (team t CROSS JOIN created c) ON true, LATERAL my_teams() ORDER BY id, team)"),
        )
        assertEquals("extract(year FROM created) > 2000 AND team IS DISTINCT FROM created", using("extract(year FROM created) > 2000 AND team IS DISTINCT FROM created"))
        listOf(
            "EXISTS (WITH team AS (SELECT 1 FROM app.member) SELECT 1 FROM team)",
            "EXISTS (WITH RECURSIVE team(id, member) AS (SELECT 1, 2 UNION ALL SELECT id, 3 FROM team JOIN app.member ON true) SELECT 1 FROM team)",
            "EXISTS (WITH m AS NOT MATERIALIZED (SELECT 1), team (id) AS (SELECT id FROM app.team) SELECT 1 FROM team, m) AND EXISTS (SELECT 1 FROM app.team)",
            "EXISTS (SELECT 1 FROM json_to_record('{}') AS (team int, member int))",
            "EXISTS (SELECT role.id AS role FROM app.member AS role WHERE CAST('a' AS app.role) = 'a'::app.role)",
            "EXISTS (SELECT 1 FROM (VALUES (team), (team)) v(x), app.team)",
        ).forEach { assertEquals(it, using(it.replace("app.", ""))) }
        // a policy written without the search path keeps its text
        assertEquals("EXISTS (SELECT 1 FROM team)", using("EXISTS (SELECT 1 FROM team)", "RESET search_path;"))
    }

    @Test
    fun `row-level security of a partition is reported, however the partition was created`() {
        val result = DdlImporter.import(
            """
            CREATE TABLE ev (id int) PARTITION BY RANGE (id);
            CREATE TABLE ev_1 PARTITION OF ev FOR VALUES FROM (1) TO (2);
            CREATE POLICY p ON ev_1 USING (true);
            COMMENT ON POLICY p ON ev_1 IS 'x';
            ALTER TABLE ev_1 ENABLE ROW LEVEL SECURITY;
            CREATE TABLE ev_3 PARTITION OF ev FOR VALUES FROM (3) TO (4);
            CREATE POLICY p ON ev_3 USING (true);
            DROP POLICY p ON ev_3;
            ALTER TABLE ev_3 ENABLE ROW LEVEL SECURITY;
            ALTER TABLE ev_3 DISABLE ROW LEVEL SECURITY;
            CREATE TABLE ev_2 (id int);
            ALTER TABLE ev ATTACH PARTITION ev_2 FOR VALUES FROM (2) TO (3);
            CREATE POLICY q ON ev_2 USING (true);
            ALTER TABLE ev_2 ENABLE ROW LEVEL SECURITY;
            """.trimIndent(), Database.POSTGRESQL,
        )
        assertEquals(
            listOf("Row-Level Security von 2 Tabelle(n) nicht übernommen: ev_1, ev_2", "2 Policy/Policies der Row-Level Security nicht übernommen: p (ev_1), q (ev_2)"),
            result.warnings.filter { "Row-Level" in it || "Polic" in it || "ALTER" in it },
        )
    }

    @Test
    fun `security_invoker of a view is taken over, other options are named`() {
        val result = DdlImporter.import(
            """
            CREATE TABLE t (id int);
            CREATE VIEW a WITH (security_invoker) AS SELECT id FROM t;
            CREATE VIEW b WITH (security_invoker = on, security_barrier = true) AS SELECT id FROM t;
            CREATE VIEW c WITH (security_invoker = false) AS SELECT id FROM t;
            CREATE VIEW d AS SELECT id FROM t;
            ALTER VIEW d SET (security_invoker = true);
            ALTER VIEW a RESET (security_invoker);
            CREATE VIEW e WITH (security_invoker = T) AS SELECT id FROM t;
            CREATE VIEW f AS SELECT id FROM t;
            ALTER TABLE f OWNER TO x, SET (security_invoker = true);
            CREATE MATERIALIZED VIEW g AS SELECT id FROM t;
            ALTER TABLE g SET TABLESPACE fast;
            """.trimIndent(), Database.POSTGRESQL,
        )
        assertEquals(listOf(false, true, false, true, true, true, false), result.diagram.tables.filter { it.isView }.map { it.view!!.securityInvoker })
        assertEquals(listOf("View „b“: Optionen nicht übernommen: security_barrier = true"), result.warnings)
    }

    @Test
    fun `row-level security of a table the model has already is not changed`() {
        val existing = DdlImporter.import("CREATE TABLE doc (id int);", Database.POSTGRESQL).diagram.tables
        val result = DdlImporter.import("CREATE POLICY p ON doc TO app USING (true); ALTER TABLE doc ENABLE ROW LEVEL SECURITY;", Database.POSTGRESQL, existing = existing)
        assertEquals(emptyList(), result.diagram.tables)
        assertEquals(1, result.warnings.size, result.warnings.toString())
    }

    @Test
    fun `data does not take part in guessing the database`() {
        val table = "CREATE TABLE `t` (`id` int AUTO_INCREMENT PRIMARY KEY) ENGINE=InnoDB;\n"
        val rows = "('NUMBER(1) VARCHAR2 NVARCHAR2 SYSDATE LONG RAW XMLTYPE'),\n".repeat(20_000)
        val start = System.nanoTime()
        assertEquals(Database.MYSQL, DdlImporter.guessDatabase("INSERT INTO `t` VALUES\n$rows('x');\n$table"))
        val one = "INSERT INTO `t` VALUES ${rows.replace("\n", "")}('x');\n"
        assertEquals(Database.MYSQL, DdlImporter.guessDatabase(one + table))
        assertTrue(System.nanoTime() - start < 2_000_000_000, "guessing takes too long")
        assertEquals(Database.MYSQL, DdlImporter.guessDatabase("INSERT INTO some_table_with_a_long_name (a_column, another_column) VALUES (1);\n".repeat(10_000) + table))
        // COPY, and an INSERT without a semicolon before the next statement
        assertEquals(Database.POSTGRESQL, DdlImporter.guessDatabase("COPY public.t (a) FROM stdin;\nVARCHAR2;\nSYSDATE\n\\.\nCREATE TABLE u (a jsonb);"))
        assertEquals(Database.SQLSERVER, DdlImporter.guessDatabase("INSERT INTO [dbo].[t] VALUES (1)\nGO\nCREATE TABLE [dbo].[u] (a DATETIME2)\nGO\n"))
    }

    /** The queries of the website (`site/queries/`, #244); what tools add when their result is copied. */
    @Test
    fun `the copied result of a query is read whatever the tool puts around it`() {
        val rows = listOf("CREATE TABLE public.item (", "    \"order\" integer NOT NULL,", "    note text DEFAULT 'a \"b\"'::text", ");", "COMMENT ON TABLE public.item IS 'first", "", "third';")
        val heading = "-- ERMaster2: PostgreSQL"
        val end = "-- ERMaster2: end"
        val plain = (listOf(heading) + rows + end).joinToString("\n")
        fun quoted(row: String) = if (row.isEmpty()) "" else "\"" + row.replace("\"", "\"\"") + "\""
        val expected = DdlImporter.import(rows.joinToString("\n"), Database.POSTGRESQL).diagram.tables.single()
        assertEquals(listOf("order", "note") to "first\n\nthird", expected.columns.map { it.name } to expected.comment)
        for (copied in listOf(
            plain,
            "$plain\n(7 rows)\n", "$plain\n\n(7 rows affected)\n", "$plain\r\n\r\n7 rows selected.\r\n",
            "         $heading      \n-----------------------\n" + rows.joinToString("\n") + "\n$end\n(7 rows)\n\n", (rows + end).joinToString("\n") + "\n\n(7 rows affected)\n",
            (listOf(heading) + rows + end).joinToString("\n") { quoted(it) }, rows.joinToString("\n") { quoted(it) }, rows.joinToString("\r\n") { quoted(it) } + "\r\n",
        )) {
            val result = DdlImporter.import(copied, Database.POSTGRESQL)
            assertEquals(emptyList(), result.warnings, copied)
            val table = result.diagram.tables.single()
            assertEquals(expected.columns.map { it.copy(id = "") } to expected.comment, table.columns.map { it.copy(id = "") } to table.comment.replace("\r", ""), copied)
            if (heading in copied) assertEquals(Database.POSTGRESQL, DdlImporter.guessDatabase(copied), copied)
        }
        // the heading decides, also where the statements look like another database
        val mysql = "CREATE TABLE `t` (`a` int) ENGINE=InnoDB;"
        assertEquals(Database.MYSQL, DdlImporter.guessDatabase(mysql))
        for (database in Database.entries) assertEquals(database, DdlImporter.guessDatabase("-- ERMaster2: ${DialectConfig.of(database).name}\n$mysql"))
        assertEquals(Database.SQLSERVER, DdlImporter.guessDatabase("\"-- ERMaster2: SQL Server\"\r\n\"CREATE TABLE t (a int);\""))
        val h2 = DdlImporter.import("SCRIPT\n-- H2 2.6.260;\nCREATE MEMORY TABLE \"PUBLIC\".\"T\"(\"A\" INTEGER);\n(2 rows, 1 ms)", Database.H2)
        assertEquals(emptyList<String>() to listOf("t"), h2.warnings to h2.diagram.tables.map { it.name })
    }

    @Test
    fun `the result of a query says when it is incomplete`() {
        val sql = "-- ERMaster2: MySQL\nCREATE TABLE `t` (`a` int);\n-- ERMaster2: hidden v\n-- ERMaster2: hidden w x\n-- ERMaster2: end"
        assertEquals(listOf(Txt.ddlImporter.queryHidden(names = "v, w x")), DdlImporter.import(sql, Database.MYSQL).warnings)
        assertEquals(listOf(Txt.ddlImporter.queryResultCutOff), DdlImporter.import(sql.lines().take(2).joinToString("\n"), Database.MYSQL).warnings)
        assertEquals(emptyList(), DdlImporter.import(sql.lines()[1], Database.MYSQL).warnings)
        // only the rows with a comma or a quote are in quotes
        val some = "-- ERMaster2: PostgreSQL\nCREATE TABLE a (\n\"    id integer,\"\n\"    \"\"Na me\"\" text\"\n);\n-- ERMaster2: end\n(6 Zeilen)"
        val partly = DdlImporter.import(some, Database.POSTGRESQL)
        assertEquals(emptyList(), partly.warnings)
        assertEquals(listOf("id", "Na me"), partly.diagram.tables.single().columns.map { it.name })
        // a long row in quotes
        val labels = (1..5000).joinToString(", ") { "'label $it'" }
        val quoted = listOf("CREATE TYPE mood AS ENUM ($labels);", "CREATE TABLE t (\"\"m\"\" mood);").joinToString("\n") { "\"$it\"" }
        val back = DdlImporter.import(quoted, Database.POSTGRESQL).diagram
        assertEquals(listOf("m"), back.tables.single().columns.map { it.name })
        assertTrue("'label 5000'" in back.sqlBlocks.single().sql)
    }

    @Test
    fun `a script that only looks like a copied result stays as it is`() {
        val sql = "\"a\"\nCREATE TABLE t (\n\"x\"\n int);\n(12 rows)"
        assertEquals(listOf("x"), DdlImporter.import("CREATE TABLE t (\n\"x\" int\n);", Database.POSTGRESQL).diagram.tables.single().columns.map { it.name })
        assertTrue(DdlImporter.import(sql, Database.POSTGRESQL).warnings.isNotEmpty())
    }
}
