package org.ermaster2.dbimport

import org.ermaster2.model.Cardinality
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Identity
import org.ermaster2.model.ReferentialAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** DDL written by hand: what the export and pg_dump do not produce (see the round trip tests in the dialect modules). */
class DdlImporterTest {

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
                "1 Trigger nicht übernommen: orders_touch (orders)",
                "2 Funktion(en)/Prozedur(en) nicht übernommen: touch, add",
                "1 weitere Anweisung(en) nicht übernommen: CREATE RULE r AS ON DELETE TO orders DO INSTEAD NOTHING (Zeile 23)",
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
                "Zeile 11: „pet“: Der Primärschlüssel hat eine andere Spaltenreihenfolge als die Tabelle; übernommen wird die der Tabelle.",
                "Zeile 17: View „owners“: Die Spaltenliste hinter dem Namen wird nicht übernommen; die Spalten heißen wie in der Abfrage.",
                "1 virtuelle Tabelle(n) nicht übernommen: notes",
                "1 Trigger nicht übernommen: pet_check (pet)",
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
        assertEquals(true, pet.indexes.single().columns.single().descending)
        // the parent is found although written in another case
        val fk = d.relationships.single()
        assertEquals(person.id to Cardinality.ONE, fk.parentTableId to fk.parentCardinality)
        assertEquals("SELECT name FROM person", d.tables[2].view!!.sql)
    }

    @Test
    fun `the database is guessed from typical words`() {
        assertEquals(Database.POSTGRESQL, DdlImporter.guessDatabase("CREATE TABLE t (id bigserial, data jsonb);"))
        assertEquals(Database.SQLITE, DdlImporter.guessDatabase("CREATE TABLE t (id INTEGER PRIMARY KEY AUTOINCREMENT);"))
        assertNull(DdlImporter.guessDatabase("CREATE TABLE t (id int);"))
    }
}
