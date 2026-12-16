package org.ermaster2.postgres

import org.ermaster2.erm.ErmImporter
import org.ermaster2.model.Diagram
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import org.testcontainers.DockerClientFactory
import org.testcontainers.postgresql.PostgreSQLContainer
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.SQLException
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Spielt die erzeugte DDL in echte PostgreSQL-Server (Docker, aktuelle Hauptversionen) ein und prüft
 * anschließend den Katalog: Tabellen, Spalten, Fremdschlüssel, Indizes und Kommentare.
 * Ohne Docker wird der Test übersprungen, ohne testdata/ laufen nur die Feature-Tests.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresDatabaseTest {

    private val images = listOf("postgres:18-alpine", "postgres:19-alpine")
    private val testdata: Path = Path.of(System.getProperty("ermaster2.testdata"))
    private val containers = mutableListOf<PostgreSQLContainer>()
    private val outDir: Path = Path.of("build/test-output/sql")

    /**
     * Modelle mit echtem Fehler: In den älteren Versionen issue3/issue4 nennt ein Freitext-Constraint die
     * Spalte issue_type_id, die dort schon custom_type_id heißt (in issue.erm behoben).
     */
    private val knownBroken = mapOf(
        "issue3.erm" to "column \"issue_type_id\" named in key does not exist",
        "issue4.erm" to "column \"issue_type_id\" named in key does not exist",
    )

    @AfterAll
    fun stop() = containers.forEach { it.stop() }

    @TestFactory
    fun `DDL aller Testmodelle läuft in PostgreSQL`(): List<DynamicContainer> {
        assumeTrue(DockerClientFactory.instance().isDockerAvailable, "Docker nicht verfügbar")
        // z. B. GitHub-Windows-Runner: Docker nur mit Windows-Containern, das PostgreSQL-Image braucht Linux
        assumeTrue(DockerClientFactory.instance().info.osType == "linux", "Docker ohne Linux-Container")
        // ohne testdata/ (z. B. in der CI) läuft nur der Feature-Test
        val files = if (!Files.isDirectory(testdata)) emptyList()
        else Files.walk(testdata).use { s -> s.filter { it.extension == "erm" }.sorted().toList() }
        return images.map { image ->
            val db by lazy { PostgreSQLContainer(image).also { it.start(); containers += it } }
            val features = DynamicTest.dynamicTest("Index- und Constraint-Features") {
                val diagram = Diagram(tables = listOf(featureTable))
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(diagram)) }
                    verifyCatalog(conn, diagram)
                    // partieller Ausdrucks-Index mit INCLUDE und NULLS NOT DISTINCT kommt so in der Datenbank an
                    val definition = conn.createStatement().use { st ->
                        st.executeQuery("SELECT indexdef FROM pg_indexes WHERE indexname = 'doc_title_lower_idx'").use { it.next(); it.getString(1) }
                    }
                    assertEquals(
                        "CREATE UNIQUE INDEX doc_title_lower_idx ON public.doc USING btree (lower(title), version DESC) INCLUDE (data) NULLS NOT DISTINCT WHERE (NOT deleted)",
                        definition,
                    )
                }
            }
            DynamicContainer.dynamicContainer(image, listOf(features) + files.map { file ->
                DynamicTest.dynamicTest(file.name) {
                    val diagram = ErmImporter.import(file).diagram
                    Files.createDirectories(outDir)
                    Files.writeString(outDir.resolve(file.name.removeSuffix(".erm") + ".sql"), PostgresDdlGenerator.generate(diagram))
                    db.createConnection("").use { conn ->
                        knownBroken[file.name]?.let { error ->
                            reset(conn)
                            val e = assertFailsWith<SQLException> { conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(diagram)) } }
                            assertTrue(error in e.message.orEmpty(), e.message)
                            return@dynamicTest
                        }
                        for (options in listOf(DdlOptions(), DdlOptions(dropTables = true, serialAsIdentity = true))) {
                            reset(conn)
                            conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(diagram, options)) }
                            verifyCatalog(conn, diagram)
                        }
                    }
                }
            })
        }
    }

    private fun reset(conn: Connection) = conn.createStatement().use {
        it.execute("DROP SCHEMA public CASCADE; CREATE SCHEMA public;")
    }

    private fun verifyCatalog(conn: Connection, diagram: Diagram) {
        fun count(sql: String) = conn.createStatement().use { st -> st.executeQuery(sql).use { it.next(); it.getInt(1) } }
        fun names(sql: String) = conn.createStatement().use { st ->
            st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add(rs.getString(1)) } }
        }
        assertEquals(
            diagram.tables.map { it.name }.sorted(),
            names("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' ORDER BY 1").sorted(),
            "Tabellen",
        )
        assertEquals(
            diagram.tables.sumOf { it.columns.size },
            count("SELECT count(*) FROM information_schema.columns WHERE table_schema = 'public'"),
            "Spalten",
        )
        assertEquals(
            diagram.relationships.size,
            count("SELECT count(*) FROM pg_constraint c JOIN pg_namespace n ON n.oid = c.connamespace WHERE n.nspname = 'public' AND c.contype = 'f'"),
            "Fremdschlüssel",
        )
        assertEquals(
            diagram.tables.count { it.primaryKey.isNotEmpty() },
            count("SELECT count(*) FROM pg_constraint c JOIN pg_namespace n ON n.oid = c.connamespace WHERE n.nspname = 'public' AND c.contype = 'p'"),
            "Primärschlüssel",
        )
        val indexes = names("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'").toSet()
        diagram.tables.flatMap { t -> t.indexes.map { it.name } }.forEach { assertEquals(true, it in indexes, "Index $it fehlt") }
        assertEquals(
            diagram.tables.sumOf { t -> t.columns.count { it.comment.isNotBlank() } },
            count("SELECT count(*) FROM pg_description d JOIN pg_class c ON c.oid = d.objoid JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'public' AND d.objsubid > 0"),
            "Spaltenkommentare",
        )
    }
}
