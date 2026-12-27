package org.ermaster2.dialect

import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Table
import org.ermaster2.model.ViewDefinition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExtensionsTest {

    private val config = DialectConfig.of(Database.POSTGRESQL)

    private fun used(d: Diagram) = config.extensionsUsed(d).map { it.name }

    /** What a table with one column `c` of [type] needs, with an index by [method] or the constraint [raw]. */
    private fun needs(type: String, method: String? = null, operatorClass: String? = null, raw: String? = null): List<String> {
        val index = Index("i", "i", method = method, columns = listOf(IndexColumn("c", operatorClass = operatorClass)))
        val table = Table("t", "t", Bounds(0, 0), columns = listOf(Column("c", "c", type)), indexes = listOfNotNull(index.takeIf { method != null }), rawConstraints = listOfNotNull(raw))
        return used(Diagram(tables = listOf(table)))
    }

    @Test
    fun `an index needs the extension its operator class comes from`() {
        assertEquals(listOf("pg_trgm"), needs("text", "gin", "gin_trgm_ops"))
        assertEquals(listOf("pg_trgm"), needs("text", "GiST", "public.gist_trgm_ops(siglen = 32)"))
        assertEquals(listOf("btree_gist"), needs("uuid", "gist"))
        assertEquals(listOf("btree_gist"), needs("character varying(20)", "gist"))
        assertEquals(listOf("btree_gin"), needs("int8", "gin"))
        assertEquals(listOf("btree_gist"), needs("inet", "gist", "gist_inet_ops"))
        // what PostgreSQL indexes itself, a class of its own, another method
        assertEquals(emptyList(), needs("tstzrange", "gist"))
        assertEquals(emptyList(), needs("uuid[]", "gin"))
        assertEquals(emptyList(), needs("jsonb", "gin", "jsonb_path_ops"))
        assertEquals(emptyList(), needs("uuid", "btree"))
        // an own type may bring a class of its own (PostGIS)
        assertEquals(emptyList(), needs("geometry(Point, 4326)", "gist"))
    }

    @Test
    fun `an exclusion constraint needs the extension like an index`() {
        assertEquals(listOf("btree_gist"), needs("uuid", raw = "EXCLUDE USING gist (c WITH =, period WITH &&)"))
        assertEquals(listOf("btree_gist"), needs("uuid", raw = "CONSTRAINT x EXCLUDE USING gist (tstzrange(a, b, '[)') WITH &&, \"c\" WITH OPERATOR(pg_catalog.=)) WHERE (d > 0)"))
        assertEquals(listOf("btree_gist"), needs("shop.mood", raw = "exclude using gist (C with =)"))
        assertEquals(emptyList(), needs("geometry", raw = "EXCLUDE USING gist (c WITH &&)"))
        assertEquals(emptyList(), needs("tstzrange", raw = "EXCLUDE USING gist (c WITH &&)"))
        assertEquals(emptyList(), needs("uuid", raw = "EXCLUDE USING hash (c WITH =)"))
        assertEquals(emptyList(), needs("uuid", raw = "EXCLUDE (c WITH =)"))
        assertEquals(emptyList(), needs("uuid", raw = "CHECK (c IS NOT NULL)"))
        assertEquals(listOf("pg_trgm"), needs("text", raw = "EXCLUDE USING gist (c gist_trgm_ops WITH %)"))
        assertEquals(emptyList(), needs("uuid", raw = "EXCLUDE USING gist (c WITH ="))
        assertEquals(listOf("pg_trgm"), needs("text", raw = "EXCLUDE USING gist ((lower(c)) gist_trgm_ops(siglen=32) WITH %, coalesce(a, ')') WITH =)"))
        assertEquals(listOf("pg_trgm"), needs("text", raw = "EXCLUDE USING gist (f(g(c), c) gist_trgm_ops WITH %)"))
        assertEquals(listOf("btree_gist"), needs("text", raw = "EXCLUDE USING gist (c COLLATE \"my coll\" DESC NULLS LAST WITH =)"))
        assertEquals(listOf("btree_gist"), needs("text", raw = "EXCLUDE USING gist (c COLLATE pg_catalog.\"C\" WITH =)"))
    }

    @Test
    fun `names of extensions are read as in SQL`() {
        assertEquals(listOf("postgis", "uuid-ossp", "Odd\"Name"), listOf(" PostGIS ", "\"uuid-ossp\"", "\"Odd\"\"Name\"").map(config::extensionName))
    }

    @Test
    fun `column types and the list of the model name extensions, each once`() {
        assertEquals(listOf("vector"), needs("halfvec(3)[]"))
        assertEquals(listOf("citext"), needs("citext"))
        assertEquals(TypeCheck.Invalid, config.typeSystem.classify("citext(5)"))
        // a foreign key from citext to text, which PostgreSQL takes
        assertEquals(true to false, config.typeSystem.compatible("citext", "text") to config.typeSystem.compatible("citext", "bigint"))
        val table = Table("t", "t", Bounds(0, 0), columns = listOf(Column("c", "c", "hstore")))
        val d = Diagram(tables = listOf(table), extensions = listOf("postgis", " hstore ", "vector", "postgis", ""))
        assertEquals(listOf("vector", "hstore", "postgis"), used(d))
        assertEquals("pgvector", config.extensionsUsed(d).first().displayName)
        assertEquals(listOf("hstore"), config.extensionsDetected(d).map { it.name })
        // offered are those the export would not create yet
        val choices = config.extensionChoices(d)
        assertEquals(choices.sorted(), choices)
        assertTrue("unaccent" in choices && "btree_gist" in choices && choices.none { it in listOf("vector", "hstore", "postgis") }, "$choices")
        // columns of views are not part of the DDL, other databases have no extensions
        assertEquals(emptyList(), used(Diagram(tables = listOf(table.copy(view = ViewDefinition("SELECT 1"))))))
        assertEquals(emptyList(), DialectConfig.of(Database.MYSQL).extensionsUsed(d))
    }
}
