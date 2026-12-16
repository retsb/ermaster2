package org.ermaster2.postgres

import org.ermaster2.erm.ErmImporter
import org.ermaster2.dialect.DdlOptions
import org.ermaster2.dialect.ViewAnalysis
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.model.Diagram
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Table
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
import kotlin.test.assertIs
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Runs the generated DDL in real PostgreSQL servers (Docker, current major versions) and then
 * checks the catalog: tables, columns, foreign keys, indexes and comments.
 * Without Docker the test is skipped; without testdata/ only the feature tests run.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresDatabaseTest {

    private val images = listOf("postgres:18-alpine", "postgres:19-alpine")
    private val testdata: Path = Path.of(System.getProperty("ermaster2.testdata"))
    private val containers = mutableListOf<PostgreSQLContainer>()
    private val outDir: Path = Path.of("build/test-output/sql")

    /**
     * Models with a genuine error: in the older versions issue3/issue4, a free-text constraint names the
     * column issue_type_id, which is already called custom_type_id there (fixed in issue.erm).
     */
    private val knownBroken = mapOf(
        "issue3.erm" to "column \"issue_type_id\" named in key does not exist",
        "issue4.erm" to "column \"issue_type_id\" named in key does not exist",
    )

    @AfterAll
    fun stop() = containers.forEach { it.stop() }

    @TestFactory
    fun `DDL of all test models runs in PostgreSQL`(): List<DynamicContainer> {
        assumeTrue(DockerClientFactory.instance().isDockerAvailable, "Docker not available")
        // e.g. GitHub Windows runner: Docker only with Windows containers, the PostgreSQL image needs Linux
        assumeTrue(DockerClientFactory.instance().info.osType == "linux", "Docker without Linux containers")
        // without testdata/ (e.g. in CI) only the feature test runs
        val files = if (!Files.isDirectory(testdata)) emptyList()
        else Files.walk(testdata).use { s -> s.filter { it.extension == "erm" }.sorted().toList() }
        return images.map { image ->
            val db by lazy { PostgreSQLContainer(image).also { it.start(); containers += it } }
            val features = DynamicTest.dynamicTest("index and constraint features") {
                val diagram = Diagram(tables = listOf(featureTable))
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(diagram)) }
                    verifyCatalog(conn, diagram)
                    // partial expression index with INCLUDE and NULLS NOT DISTINCT arrives in the database like this
                    val definition = conn.createStatement().use { st ->
                        st.executeQuery("SELECT indexdef FROM pg_indexes WHERE indexname = 'doc_title_lower_idx'").use { it.next(); it.getString(1) }
                    }
                    assertEquals(
                        "CREATE UNIQUE INDEX doc_title_lower_idx ON public.doc USING btree (lower(title), version DESC) INCLUDE (data) NULLS NOT DISTINCT WHERE (NOT deleted)",
                        definition,
                    )
                }
            }
            val uniqueTargets = DynamicTest.dynamicTest("foreign keys to unique keys") {
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(uniqueTargetDiagram)) }
                    verifyCatalog(conn, uniqueTargetDiagram)
                }
            }
            val views = DynamicTest.dynamicTest("views and materialized views") {
                db.createConnection("").use { conn ->
                    for (options in listOf(DdlOptions(), DdlOptions(dropTables = true))) {
                        reset(conn)
                        conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(viewDiagram, options)) }
                        verifyCatalog(conn, viewDiagram)
                    }
                    // dropping and recreating over an existing schema works too
                    conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(viewDiagram, DdlOptions(dropTables = true))) }
                    verifyCatalog(conn, viewDiagram)
                }
            }
            val derived = DynamicTest.dynamicTest("view columns derived from the query match the catalog") {
                db.createConnection("").use { conn ->
                    reset(conn)
                    val diagram = derivedColumnsDiagram
                    conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(diagram)) }
                    for (v in diagram.tables.filter { it.isView && it.view!!.sql.isNotBlank() }) {
                        val analysis = ViewColumns.analyze(diagram, v)
                        assertIs<ViewAnalysis.Columns>(analysis, v.name)
                        val actual = catalogColumns(conn, v.name)
                        assertEquals(actual.map { it.first }, analysis.columns.map { it.name }, v.name)
                        // derived types are spelled as in the diagram: let PostgreSQL normalize them for the comparison
                        analysis.columns.zip(actual).filter { it.first.type != null }.forEach { (d, a) ->
                            val normalized = conn.createStatement().use { st ->
                                st.execute("CREATE TEMP TABLE type_probe (x ${d.type})")
                                catalogColumns(conn, "type_probe").single().second.also { st.execute("DROP TABLE type_probe") }
                            }
                            assertEquals(a.second, normalized, "${v.name}.${d.name}")
                        }
                    }
                }
            }
            val types = DynamicTest.dynamicTest("all suggested built-in types") {
                // a type offered by the type completion must be valid as written
                val table = Table(
                    "types", "all_types", Bounds(0, 0),
                    columns = PostgresDialect.config.types.builtIn.mapIndexed { i, type -> Column("c$i", "c$i", type) },
                )
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(Diagram(tables = listOf(table)))) }
                    assertEquals(PostgresDialect.config.types.builtIn.size, catalogColumns(conn, "all_types").size)
                }
            }
            val checkedTypes = DynamicTest.dynamicTest("types judged by the model check") {
                // what the check calls valid runs in PostgreSQL, what it calls invalid fails there
                val samples = ModelCheckTest()
                db.createConnection("").use { conn ->
                    reset(conn)
                    samples.validTypes.forEachIndexed { i, type -> conn.createStatement().use { it.execute("CREATE TABLE valid_$i (x $type)") } }
                    samples.invalidTypes.forEach { type ->
                        assertFailsWith<SQLException>(type) { conn.createStatement().use { it.execute("CREATE TABLE invalid (x $type)") } }
                    }
                    // identity: accepted exactly where the check allows it
                    (samples.validTypes + listOf("serial", "bigserial", "bigint[]", "int ARRAY")).forEachIndexed { i, type ->
                        val sql = "CREATE TABLE identity_$i (x $type GENERATED BY DEFAULT AS IDENTITY)"
                        if (PostgresDialect.config.typeSystem.identityAllowed(type)) conn.createStatement().use { it.execute(sql) }
                        else assertFailsWith<SQLException>(type) { conn.createStatement().use { it.execute(sql) } }
                    }
                }
            }
            DynamicContainer.dynamicContainer(image, listOf(features, uniqueTargets, views, derived, types, checkedTypes) + files.map { file ->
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

    /** Name and formatted type of the columns of a relation, in order. */
    private fun catalogColumns(conn: Connection, relation: String): List<Pair<String, String>> =
        conn.prepareStatement(
            "SELECT a.attname, format_type(a.atttypid, a.atttypmod) FROM pg_attribute a " +
                "WHERE a.attrelid = (SELECT oid FROM pg_class WHERE relname = ? ORDER BY relkind LIMIT 1) AND a.attnum > 0 AND NOT a.attisdropped ORDER BY a.attnum",
        ).use { ps ->
            ps.setString(1, relation)
            ps.executeQuery().use { rs -> generateSequence { if (rs.next()) rs.getString(1) to rs.getString(2) else null }.toList() }
        }

    private fun reset(conn: Connection) = conn.createStatement().use {
        it.execute("DROP SCHEMA public CASCADE; CREATE SCHEMA public;")
    }

    private fun verifyCatalog(conn: Connection, diagram: Diagram) {
        fun count(sql: String) = conn.createStatement().use { st -> st.executeQuery(sql).use { it.next(); it.getInt(1) } }
        fun names(sql: String) = conn.createStatement().use { st ->
            st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add(rs.getString(1)) } }
        }
        val tables = diagram.tables.filter { !it.isView }
        assertEquals(
            tables.map { it.name }.sorted(),
            names("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE' ORDER BY 1").sorted(),
            "tables",
        )
        assertEquals(
            tables.sumOf { it.columns.size },
            count("SELECT count(*) FROM information_schema.columns c JOIN information_schema.tables t USING (table_schema, table_name) WHERE c.table_schema = 'public' AND t.table_type = 'BASE TABLE'"),
            "columns",
        )
        val views = diagram.tables.filter { it.isView && it.view!!.sql.isNotBlank() }
        assertEquals(
            views.map { it.name + if (it.view!!.materialized) " (m)" else "" }.sorted(),
            names("SELECT viewname FROM pg_views WHERE schemaname = 'public' UNION ALL SELECT matviewname || ' (m)' FROM pg_matviews WHERE schemaname = 'public'").sorted(),
            "views",
        )
        assertEquals(
            diagram.relationships.size,
            count("SELECT count(*) FROM pg_constraint c JOIN pg_namespace n ON n.oid = c.connamespace WHERE n.nspname = 'public' AND c.contype = 'f'"),
            "foreign keys",
        )
        assertEquals(
            diagram.tables.count { it.primaryKey.isNotEmpty() },
            count("SELECT count(*) FROM pg_constraint c JOIN pg_namespace n ON n.oid = c.connamespace WHERE n.nspname = 'public' AND c.contype = 'p'"),
            "primary keys",
        )
        val indexes = names("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'").toSet()
        diagram.tables.flatMap { t -> t.indexes.map { it.name } }.forEach { assertEquals(true, it in indexes, "index $it missing") }
        assertEquals(
            (tables + views).sumOf { t -> t.columns.count { it.comment.isNotBlank() } },
            count("SELECT count(*) FROM pg_description d JOIN pg_class c ON c.oid = d.objoid JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'public' AND d.objsubid > 0"),
            "column comments",
        )
    }
}
