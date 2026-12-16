package org.ermaster2.postgres

import org.ermaster2.erm.ErmImporter
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.ViewDefinition
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.ModelCheck.Severity.ERROR
import org.ermaster2.dialect.ModelCheck.Severity.WARNING
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.model.Database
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
    )

    /** Malformed types, each rejected by PostgreSQL. */
    val invalidTypes = listOf("varchar(", "varchar(abc)", "numeric(1)(2)", "big int", "integer]", "text[", "123", "a-b", "varchar(1.5)")

    @Test
    fun `types are classified as known, unknown, invalid or missing`() {
        validTypes.forEach { assertIs<TypeCheck.Known>(types.classify(it), it) }
        invalidTypes.forEach { assertEquals(TypeCheck.Invalid, types.classify(it), it) }
        assertEquals(TypeCheck.Known("varchar"), types.classify("Character Varying(20)[]"))
        assertEquals(TypeCheck.Known("interval"), types.classify("interval year to month"))
        listOf("citext", "geometry(Point, 4326)", "public.mood", "\"MyType\"").forEach { assertEquals(TypeCheck.Unknown, types.classify(it), it) }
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
                Column("c5", "Mail Address", "citext"),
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
                Triple(WARNING, "c5", "Spalte customer.Mail Address: unbekannter Typ „citext“ (eigener Typ oder Erweiterung?)"),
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
                "Tabelle item: Name kommt 2-mal vor",
                "Tabelle item: Name kommt 2-mal vor",
                "View item_view: keine Abfrage, wird beim Export übersprungen",
            ).sorted(),
            issues.map { it.message }.sorted(),
        )
    }

    @Test
    fun `the test models have no errors`() {
        val testdata = Path.of(System.getProperty("ermaster2.testdata"))
        assumeTrue(Files.isDirectory(testdata), "testdata/ not available")
        val files = Files.walk(testdata).use { s -> s.filter { it.extension == "erm" }.sorted().toList() }
        val errors = files.flatMap { f -> ModelCheck.check(ErmImporter.import(f).diagram).filter { it.isError }.map { "${f.fileName}: ${it.message}" } }
        assertEquals(emptyList(), errors)
        val unknown = files.flatMap { f -> ErmImporter.import(f).diagram.tables.flatMap { it.columns }.map { it.type } }
            .filter { types.classify(it) == TypeCheck.Unknown }.toSet()
        assertEquals(emptySet(), unknown)
    }

    @Test
    fun `identity is allowed on integer types only`() {
        listOf("bigint", "int", "INTEGER", "int2", "smallint", "int8").forEach { kotlin.test.assertTrue(types.identityAllowed(it), it) }
        listOf("varchar(20)", "text", "numeric", "bigserial", "serial", "uuid", "bigint[]", "int ARRAY", "", "my_int").forEach {
            kotlin.test.assertFalse(types.identityAllowed(it), it)
        }
    }
}
