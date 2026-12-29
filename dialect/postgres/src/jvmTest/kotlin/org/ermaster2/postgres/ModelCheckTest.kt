package org.ermaster2.postgres

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.ModelCheck.Severity.ERROR
import org.ermaster2.dialect.ModelCheck.Severity.WARNING
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Bounds
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Policy
import org.ermaster2.model.PolicyCommand
import org.ermaster2.model.Relationship
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.Table
import org.ermaster2.model.ViewDefinition
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ModelCheckTest {

    private val types = DialectConfig.of(Database.POSTGRESQL).typeSystem

    /** Valid spellings, each accepted by PostgreSQL (also checked in the database test). */
    val validTypes = listOf(
        "bigint", "INTEGER", "int", "int8", "varchar(128)", "character varying(20)", "numeric(10, 2)", "numeric(5,-2)", "text[]",
        "integer[][]", "bigint ARRAY", "timestamp(3) with time zone", "time without time zone", "double precision", "bit varying(8)",
        "interval day to second", "interval(6)", "char(3)", "float8", "decimal(12,4)", "bool", "jsonb", "int4range",
        // pgvector
        "vector", "vector(1)", "vector(16000)", "halfvec(16000)", "sparsevec(1000000000)", "VECTOR(3)[]",
    )

    /** Malformed types, each rejected by PostgreSQL. */
    val invalidTypes = listOf("varchar(", "varchar(abc)", "numeric(1)(2)", "big int", "integer]", "text[", "123", "a-b", "varchar(1.5)",
        "vector(0)", "vector(16001)", "halfvec(0)", "halfvec(16001)", "sparsevec(1000000001)", "vector(3,4)")

    @Test
    fun `types are classified as known, unknown, invalid or missing`() {
        validTypes.forEach { assertIs<TypeCheck.Known>(types.classify(it), it) }
        invalidTypes.forEach { assertEquals(TypeCheck.Invalid, types.classify(it), it) }
        assertEquals(TypeCheck.Known("varchar"), types.classify("Character Varying(20)[]"))
        assertEquals(TypeCheck.Known("interval"), types.classify("interval year to month"))
        listOf("isbn", "geometry(Point, 4326)", "public.mood", "\"MyType\"").forEach { assertEquals(TypeCheck.Unknown, types.classify(it), it) }
        listOf("", "  ", "?").forEach { assertEquals(TypeCheck.Missing, types.classify(it), it) }
    }

    @Test
    fun `names, types and identities of columns`() {
        val t = Table(
            "t1", "customer", Bounds(0, 0),
            columns = listOf(
                Column("c1", "id", "text", identity = Identity.ALWAYS),
                Column("c2", "", "text"),
                Column("c3", "name", ""),
                Column("c4", "name", "varchar(x)"),
                Column("c5", "Mail Address", "isbn"),
                Column("c6", "order ", "text"),
            ),
        )
        assertEquals(
            listOf(
                Triple(ERROR, "c4", "Spalte customer.name kommt 2-mal vor"),
                Triple(ERROR, "c3", "Spalte customer.name kommt 2-mal vor"),
                Triple(ERROR, "c1", "Spalte customer.id: Identity nur bei smallint, integer oder bigint"),
                Triple(ERROR, "c2", "Spalte customer.?: Name fehlt"),
                Triple(ERROR, "c3", "Spalte customer.name: Typ fehlt"),
                Triple(ERROR, "c4", "Spalte customer.name: ungültiger Typ „varchar(x)“"),
                Triple(WARNING, "c5", "Spalte customer.Mail Address: Name muss in SQL in Anführungszeichen stehen (Großbuchstaben, Sonderzeichen oder reserviertes Wort)"),
                Triple(WARNING, "c5", "Spalte customer.Mail Address: unbekannter Typ „isbn“ (eigener Typ oder Erweiterung?)"),
                Triple(ERROR, "c6", "Spalte customer.order : Leerzeichen am Anfang oder Ende des Namens"),
            ).sortedBy { it.toString() },
            ModelCheck.check(Diagram(tables = listOf(t))).map { Triple(it.severity, it.columnId, it.message) }.sortedBy { it.toString() },
        )
    }

    @Test
    fun `duplicate tables, index names, skipped elements and mismatching foreign keys`() {
        val a = Table("t1", "item", Bounds(0, 0), columns = listOf(Column("a1", "id", "bigint", primaryKey = true)), indexes = listOf(Index("i1", "item")))
        val b = Table("t2", "item", Bounds(0, 0), schema = "public", columns = listOf(Column("b1", "code", "text")))
        val c = Table("t3", "item", Bounds(0, 0), schema = "archive", columns = listOf(Column("c1", "item_id", "text")))
        val v = Table("v1", "item_view", Bounds(0, 0), view = ViewDefinition(""), columns = listOf(Column("vc", "x", "")))
        val r = Relationship("r1", parentTableId = "t1", childTableId = "t3", columns = listOf(ColumnPair("c1", "a1")))
        val issues = ModelCheck.check(Diagram(tables = listOf(a, b, c, v), relationships = listOf(r)))
        assertEquals(
            listOf(
                "Index item (item): keine Spalten, wird beim Export übersprungen",
                "Index item (item): Name schon vergeben (Indizes, Tabellen und Views teilen sich die Namen eines Schemas)",
                "Beziehung item → item: item.item_id (text) passt nicht zu item.id (bigint)",
                "Tabelle item: Ohne Standardschema landet der Name im aktuellen Schema der Verbindung und kann mit public.item zusammenfallen",
                "View item_view: keine Abfrage, wird beim Export übersprungen",
            ).sorted(),
            issues.map { it.message }.sorted(),
        )
    }

    @Test
    fun `the test models have no errors`() {
        val corpus = Path.of(System.getProperty("ermaster2.corpus"))
        assumeTrue(Files.isDirectory(corpus), "corpus/ not available")
        val files = TestCorpus.modelFiles()
        val errors = files.flatMap { f -> ModelCheck.check(TestCorpus.load(f)).filter { it.isError }.map { "${f.fileName}: ${it.message}" } }
        assertEquals(emptyList(), errors)
        // every model by its own database's types (the showcases are for different databases)
        val unknown = files.map(TestCorpus::load).flatMap { d -> d.tables.flatMap { it.columns }.map { d.database to it.type } }
            .filter { (database, type) -> DialectConfig.of(database).typeSystem.classify(type) == TypeCheck.Unknown }.toSet()
        assertEquals(emptySet(), unknown)
    }

    @Test
    fun `the pgvector sample has no findings`() {
        assertEquals(emptyList(), ModelCheck.check(pgvectorDiagram))
    }

    @Test
    fun `index methods are checked against their rules`() {
        val t = Table(
            "t", "doc", Bounds(0, 0),
            columns = listOf(
                Column("e", "e", "vector(3)"), Column("u", "u", "vector"), Column("b", "big", "vector(2001)"), Column("h", "h", "halfvec(4001)"),
                Column("s", "s", "sparsevec(5)"), Column("x", "x", "text"), Column("a", "a", "vector(3)[]"), Column("i", "id", "bigint"),
            ),
            indexes = listOf(
                Index("1", "no_opclass", method = "hnsw", columns = listOf(IndexColumn("e"))),
                Index("2", "no_dims", method = "hnsw", columns = listOf(IndexColumn("u", operatorClass = "vector_l2_ops"))),
                Index("3", "too_big", method = "hnsw", columns = listOf(IndexColumn("b", operatorClass = "vector_l2_ops"), IndexColumn("h", operatorClass = "halfvec_l2_ops"))),
                Index("4", "wrong_type", method = "ivfflat", columns = listOf(IndexColumn("s", operatorClass = "sparsevec_l2_ops"))),
                Index("5", "wrong_opclass", method = "ivfflat", columns = listOf(IndexColumn("e", operatorClass = "vector_l1_ops"))),
                Index("6", "text", method = "hnsw", unique = true, columns = listOf(IndexColumn("x", descending = true)), includeColumnIds = listOf("i")),
                Index("7", "array", method = "hnsw", columns = listOf(IndexColumn("a", operatorClass = "vector_l2_ops"))),
                Index("8", "options", method = "hnsw", columns = listOf(IndexColumn("e", operatorClass = "vector_l2_ops")), options = "m = 1, lists = 5, ef_construction='64', fast"),
                Index("9", "expression", method = "hnsw", columns = listOf(IndexColumn(null, expression = "e::halfvec(3)"), IndexColumn(null, expression = "e", operatorClass = "gist_ops"))),
                Index("10", "default_opclass", method = "ivfflat", columns = listOf(IndexColumn("e")), options = "lists = 32768"),
                Index("11", "btree", columns = listOf(IndexColumn("e")), options = "fillfactor = 5, deduplicate_items = off"),
                Index("12", "hash", method = "hash", unique = true, columns = listOf(IndexColumn("i"), IndexColumn("x"))),
                Index("13", "gin_free", method = "gin", columns = listOf(IndexColumn("x", operatorClass = "gin_trgm_ops")), options = "fastupdate = off"),
            ),
        )
        assertEquals(
            listOf(
                "Index no_opclass (doc): Spalte e: Methode hnsw braucht eine Operator-Klasse (vector_l2_ops, vector_ip_ops, vector_cosine_ops, vector_l1_ops)",
                "Index no_dims (doc): Spalte u: vector braucht für hnsw eine Dimension, z. B. vector(1536)",
                "Index too_big (doc): Methode hnsw kann nur ein Element indizieren",
                "Index too_big (doc): Spalte big: hnsw indiziert vector nur bis 2000 Dimensionen",
                "Index too_big (doc): Spalte h: hnsw indiziert halfvec nur bis 4000 Dimensionen",
                "Index wrong_type (doc): Spalte s (sparsevec(5)): Methode ivfflat indiziert nur vector, halfvec, bit",
                "Index wrong_opclass (doc): Spalte e: Operator-Klasse vector_l1_ops passt nicht zu vector und ivfflat (vector_l2_ops, vector_ip_ops, vector_cosine_ops)",
                "Index text (doc): Methode hnsw kann keine Unique-Indizes",
                "Index text (doc): Methode hnsw kann kein INCLUDE",
                "Index text (doc): Methode hnsw kennt kein DESC",
                "Index text (doc): Spalte x (text): Methode hnsw indiziert nur vector, halfvec, sparsevec, bit",
                "Index array (doc): Spalte a (vector(3)[]): Methode hnsw indiziert nur vector, halfvec, sparsevec, bit",
                "Index options (doc): Option m: Wert von 2 bis 100",
                "Index options (doc): Methode hnsw kennt die Option lists nicht (m, ef_construction)",
                "Index options (doc): Option „fast“ nicht in der Form name = Wert",
                "Index expression (doc): Methode hnsw kann nur ein Element indizieren",
                "Index expression (doc): Methode hnsw braucht eine Operator-Klasse (vector_l2_ops, vector_ip_ops, vector_cosine_ops, vector_l1_ops, halfvec_l2_ops, halfvec_ip_ops, halfvec_cosine_ops, halfvec_l1_ops, sparsevec_l2_ops, sparsevec_ip_ops, sparsevec_cosine_ops, sparsevec_l1_ops, bit_hamming_ops, bit_jaccard_ops)",
                "Index expression (doc): Operator-Klasse gist_ops gibt es für hnsw nicht (vector_l2_ops, vector_ip_ops, vector_cosine_ops, vector_l1_ops, halfvec_l2_ops, halfvec_ip_ops, halfvec_cosine_ops, halfvec_l1_ops, sparsevec_l2_ops, sparsevec_ip_ops, sparsevec_cosine_ops, sparsevec_l1_ops, bit_hamming_ops, bit_jaccard_ops)",
                "Index btree (doc): Option fillfactor: Wert von 10 bis 100",
                "Index hash (doc): Methode hash kann keine Unique-Indizes",
                "Index hash (doc): Methode hash kann nur ein Element indizieren",
            ),
            ModelCheck.check(Diagram(tables = listOf(t))).filter { it.isError }.map { it.message },
        )
        // other databases have neither the methods nor the options
        val sqlite = ModelCheck.check(Diagram(tables = listOf(t.copy(indexes = t.indexes.take(1).map { it.copy(options = "m = 16") })), database = Database.SQLITE))
        assertEquals(
            listOf(
                "Index no_opclass (doc): die Methode hnsw gibt es in SQLite nicht, wird beim Export ignoriert",
                "Index no_opclass (doc): Index-Optionen (WITH) gibt es in SQLite nicht, wird beim Export ignoriert",
            ),
            sqlite.map { it.message }.filter { it.startsWith("Index") },
        )
    }

    @Test
    fun `identity is allowed on integer types only`() {
        listOf("bigint", "int", "INTEGER", "int2", "smallint", "int8").forEach { kotlin.test.assertTrue(types.identityAllowed(it), it) }
        listOf("varchar(20)", "text", "numeric", "bigserial", "serial", "uuid", "bigint[]", "int ARRAY", "", "my_int").forEach {
            kotlin.test.assertFalse(types.identityAllowed(it), it)
        }
    }

    @Test
    fun `the constraints of a table share their names`() {
        val p = Table("p", "p", Bounds(0, 0), columns = listOf(Column("p1", "id", "bigint", primaryKey = true)))
        val c = Table(
            "c", "c", Bounds(0, 0), columns = listOf(Column("c1", "p_id", "bigint"), Column("c2", "x", "integer")),
            checkConstraints = listOf(CheckConstraint("k", "c_p", "x > 0")),
        )
        val other = c.copy(id = "o", name = "o")
        val d = Diagram(
            tables = listOf(p, c, other),
            relationships = listOf(
                Relationship("r1", "c_p", "p", "c", listOf(ColumnPair("c1", "p1"))),
                Relationship("r2", "c_p", "p", "o", listOf(ColumnPair("c1", "p1"))),
            ),
        )
        assertEquals(
            listOf(
                "Check-Constraint c_p (c): Name schon vergeben (Fremdschlüssel c_p (c)); in PostgreSQL teilen sich die Constraints einer Tabelle die Namen",
                "Check-Constraint c_p (o): Name schon vergeben (Fremdschlüssel c_p (o)); in PostgreSQL teilen sich die Constraints einer Tabelle die Namen",
                "Fremdschlüssel c_p (c): Name schon vergeben (Check-Constraint c_p (c)); in PostgreSQL teilen sich die Constraints einer Tabelle die Namen",
                "Fremdschlüssel c_p (o): Name schon vergeben (Check-Constraint c_p (o)); in PostgreSQL teilen sich die Constraints einer Tabelle die Namen",
            ),
            ModelCheck.check(d).filter { it.isError }.map { it.message }.sorted(),
        )
    }

    @Test
    fun `primary keys and unique constraints are indexes and share the names of a schema`() {
        fun table(id: String, schema: String? = null) = Table(
            id, id, Bounds(0, 0), schema = schema, primaryKeyName = "pk",
            columns = listOf(Column("${id}1", "id", "bigint", primaryKey = true), Column("${id}2", "code", "text")),
            uniqueConstraints = listOf(org.ermaster2.model.UniqueConstraint("u$id", "uk", listOf("${id}2"))),
        )
        val shared = "in PostgreSQL sind Primärschlüssel und Unique-Constraints Indizes und teilen sich die Namen eines Schemas mit Tabellen, Views und Indizes"
        assertEquals(
            listOf(
                "Primärschlüssel pk (a): Name schon vergeben (Primärschlüssel pk (b)); $shared",
                "Primärschlüssel pk (b): Name schon vergeben (Primärschlüssel pk (a)); $shared",
                "Unique-Constraint uk (a): Name schon vergeben (Tabelle uk, Unique-Constraint uk (b)); $shared",
                "Unique-Constraint uk (b): Name schon vergeben (Tabelle uk, Unique-Constraint uk (a)); $shared",
            ),
            ModelCheck.check(Diagram(tables = listOf(table("a"), table("b"), Table("uk", "uk", Bounds(0, 0), columns = listOf(Column("x", "x", "int"))))))
                .filter { it.isError }.map { it.message }.sorted(),
        )
        assertEquals(emptyList(), ModelCheck.check(Diagram(tables = listOf(table("a", "s1"), table("b", "s2")))).filter { it.isError }.map { it.message }, "other schema")
    }

    @Test
    fun `the default schema decides which names clash`() {
        fun table(id: String, schema: String?) = Table(id, "item", Bounds(0, 0), schema = schema, columns = listOf(Column("$id-1", "id", "bigint")))
        fun messages(default: String?, vararg schemas: String?) =
            ModelCheck.check(Diagram(tables = schemas.mapIndexed { i, s -> table("t$i", s) }, defaultSchema = default)).map { it.isError to it.message }
        val twice = true to "Tabelle item: Name kommt 2-mal vor"
        assertEquals(listOf(twice, twice), messages("sales", null, "sales"))
        assertEquals(listOf(twice, twice), messages("public", null, "public"))
        assertEquals(emptyList(), messages("sales", null, "public"))
        assertEquals(emptyList(), messages(null, null, "sales"))
        assertEquals(
            listOf(false to "Tabelle item: Ohne Standardschema landet der Name im aktuellen Schema der Verbindung und kann mit public.item zusammenfallen"),
            messages(null, null, "public"),
        )
        // the name of the default schema itself is checked once
        assertEquals(1, messages("Sales", null).size)
    }

    @Test
    fun `row-level security that PostgreSQL refuses or that protects nothing`() {
        fun findings(security: RowSecurity) = ModelCheck.check(Diagram(listOf(Table("t", "doc", Bounds(0, 0), columns = listOf(Column("c", "id", "integer")), rowSecurity = security))))
            .map { it.severity to it.message }
        val ok = Policy("p", "p", using = "true")
        assertEquals(emptyList(), findings(RowSecurity(true, true, listOf(ok, ok.copy(id = "q", name = "q", command = PolicyCommand.INSERT, using = "", check = "true")))))
        assertEquals(
            listOf(
                ERROR to "Policy a (doc): USING ist bei INSERT nicht erlaubt", ERROR to "Policy b (doc): WITH CHECK ist bei SELECT nicht erlaubt",
                ERROR to "Policy c (doc): WITH CHECK ist bei DELETE nicht erlaubt", WARNING to "Policy d (doc): ohne Bedingung wirkungslos",
            ),
            findings(
                RowSecurity(
                    true,
                    policies = listOf(
                        Policy("1", "a", PolicyCommand.INSERT, using = "true"), Policy("2", "b", PolicyCommand.SELECT, check = "true"),
                        Policy("3", "c", PolicyCommand.DELETE, check = "true"), Policy("4", "d"),
                    ),
                ),
            ),
        )
        assertEquals(2, findings(RowSecurity(true, policies = listOf(ok, ok.copy(id = "q")))).count { it.first == ERROR && "2" in it.second })
        assertEquals(ERROR, findings(RowSecurity(true, policies = listOf(ok, ok.copy(id = "q", name = "")))).single().first)
        val off = "Tabelle doc: Row-Level Security ist nicht eingeschaltet (ENABLE), FORCE und Policies wirken nicht"
        assertEquals(listOf(WARNING to off), findings(RowSecurity(policies = listOf(ok))))
        assertEquals(listOf(WARNING to off), findings(RowSecurity(forced = true)))
        val closed = "Tabelle doc: Row-Level Security ohne erlaubende Policy (PERMISSIVE mit Bedingung); Zeilen sieht nur, für wen sie nicht gilt, z. B. der Eigentümer ohne FORCE"
        assertEquals(listOf(WARNING to closed), findings(RowSecurity(true)))
        assertEquals(listOf(WARNING to closed), findings(RowSecurity(true, policies = listOf(ok.copy(restrictive = true)))))
    }

    @Test
    fun `other databases say that they leave row-level security out`() {
        val d = Diagram(
            listOf(
                Table("t", "doc", Bounds(0, 0), columns = listOf(Column("c", "id", "integer")), rowSecurity = RowSecurity(true)),
                Table("v", "docs", Bounds(0, 0), view = ViewDefinition("SELECT id FROM doc", securityInvoker = true)),
            ),
            database = Database.SQLITE,
        )
        assertEquals(
            listOf("Tabelle doc: Row-Level Security gibt es in SQLite nicht, wird beim Export ignoriert", "View docs: security_invoker gibt es in SQLite nicht, wird beim Export ignoriert"),
            ModelCheck.check(d).map { it.message },
        )
        val materialized = Diagram(listOf(Table("v", "docs", Bounds(0, 0), view = ViewDefinition("SELECT 1 AS id", materialized = true, securityInvoker = true))))
        assertEquals(listOf("View docs: security_invoker gibt es bei materialisierten Views nicht, wird beim Export ignoriert"), ModelCheck.check(materialized).map { it.message })
    }
}
