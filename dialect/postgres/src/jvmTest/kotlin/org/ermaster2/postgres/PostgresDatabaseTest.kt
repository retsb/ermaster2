package org.ermaster2.postgres

import org.ermaster2.dbimport.DbImportResult
import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.dbimport.PostgresImporter
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.ViewAnalysis
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.erm.DatabaseVersions
import org.ermaster2.erm.DefaultSchemaModel
import org.ermaster2.erm.KeyOrder
import org.ermaster2.erm.OwnSqlScripts
import org.ermaster2.erm.SchemaQuery
import org.ermaster2.erm.StoredModel
import org.ermaster2.erm.TestCorpus
import org.ermaster2.erm.withStoredSchemas
import org.ermaster2.model.Bounds
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Policy
import org.ermaster2.model.PolicyCommand
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.ViewDefinition
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import org.testcontainers.DockerClientFactory
import org.testcontainers.images.builder.Transferable
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.SQLException
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Runs the generated DDL in real PostgreSQL servers (Docker, current major versions) and then
 * checks the catalog: tables, columns, foreign keys, indexes and comments.
 * Without Docker the test fails; without corpus/ only the feature tests run.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresDatabaseTest {

    /** The official PostgreSQL images plus the pgvector extension. */
    private val images = listOf("pgvector/pgvector:pg18", "pgvector/pgvector:pg19")
    private val corpus: Path = Path.of(System.getProperty("ermaster2.corpus"))
    private val containers = mutableListOf<PostgreSQLContainer>()
    private val outDir: Path = Path.of("build/test-output/sql")

    /**
     * Models with a genuine error: in the older versions datol3/datol4, a free-text constraint names the
     * column datol_sivu_id, which is already called differently there (fixed in datol.erm).
     */
    private val knownBroken = mapOf(
        "datol3.erm" to "column \"datol_sivu_id\" named in key does not exist",
        "datol4.erm" to "column \"datol_sivu_id\" named in key does not exist",
    )

    @AfterAll
    fun stop() = containers.forEach { it.stop() }

    @TestFactory
    fun `DDL of all test models runs in PostgreSQL`(): List<DynamicContainer> {
        check(DockerClientFactory.instance().isDockerAvailable) { "Docker is not available" }
        check(DockerClientFactory.instance().info.osType == "linux") { "Docker runs no Linux containers" }
        val files = if (!Files.isDirectory(corpus)) emptyList()
        else TestCorpus.filesFor(Database.POSTGRESQL)
        return DatabaseVersions.of(images).map { image ->
            val db by lazy {
                PostgreSQLContainer(DockerImageName.parse(image).asCompatibleSubstituteFor("postgres")).also { it.start(); containers += it }
            }
            val features = DynamicTest.dynamicTest("index and constraint features") {
                val diagram = Diagram(tables = listOf(featureTable))
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(diagram)) }
                    verifyCatalog(conn, diagram)
                    verifyImport(db, conn, diagram)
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
            val japanese = DynamicTest.dynamicTest("Japanese names without quotes") {
                val diagram = japaneseNames(Database.POSTGRESQL, "integer", "varchar(50)")
                val sql = PostgresDdlGenerator.generate(diagram)
                assertTrue("CREATE TABLE 顧客\n" in sql && '"' !in sql, sql)
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use { it.execute(sql) }
                    verifyCatalog(conn, diagram)
                    verifyImport(db, conn, diagram)
                }
            }
            val keyOrder = DynamicTest.dynamicTest("order of the primary key") {
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use { st -> KeyOrder.statements.forEach { st.execute(it) } }
                    val back = PostgresImporter.import(conn)
                    KeyOrder.check(back.diagram, back.warnings, PostgresDdlGenerator.generate(back.diagram))
                }
            }
            val defaultSchema = DynamicTest.dynamicTest("default schema of the diagram") {
                val model = DefaultSchemaModel(Database.POSTGRESQL, "bigint", "varchar(200)")
                val sql = PostgresDdlGenerator.generate(model.diagram, DdlOptions(dropTables = true))
                db.createConnection("").use { conn ->
                    reset(conn)
                    // the connection works in public, where nothing may land
                    conn.createStatement().use { it.execute(sql) }
                    val back = PostgresImporter.import(conn)
                    assertEquals(emptyList(), back.warnings)
                    model.check(back.diagram)
                    storedModel.assertKeeps(model.diagram, back.diagram)
                    model.check(DdlImporter.import(sql, Database.POSTGRESQL).diagram)
                    model.check(DdlImporter.import(dump(db), Database.POSTGRESQL).diagram)
                    // a connection that works in archive: its current schema is the default
                    conn.createStatement().use { it.execute("SET search_path TO archive") }
                    val other = PostgresImporter.import(conn).diagram
                    assertEquals("archive" to setOf("sales", null), other.defaultSchema to other.tables.map { it.schema }.toSet())
                    storedModel.assertKeeps(model.diagram, other)
                    conn.createStatement().use { it.execute("RESET search_path") }
                    reset(conn)
                }
            }
            val inherited = DynamicTest.dynamicTest("inherited columns and sequences named like those of serial") {
                val script = """
                    CREATE SCHEMA shop;
                    CREATE SEQUENCE plain_id_seq;
                    CREATE SEQUENCE shop.plain_id_seq;
                    CREATE TABLE plain (id integer DEFAULT nextval('plain_id_seq') NOT NULL);
                    CREATE TABLE shop.plain (id integer DEFAULT nextval('shop.plain_id_seq') NOT NULL);
                    CREATE TABLE shop.other (id integer DEFAULT nextval('public.plain_id_seq') NOT NULL);
                    CREATE TABLE cities (id serial PRIMARY KEY, name text);
                    CREATE TABLE capitals (state text) INHERITS (cities);
                """.trimIndent()
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use { it.execute(script) }
                    val catalog = PostgresImporter.import(conn, listOf("public", "shop"))
                    val types = { d: Diagram -> d.tables.associate { t -> "${t.schema}.${t.name}" to t.columns.first { it.name == "id" }.type } }
                    val expected = mapOf("null.plain" to "serial", "shop.plain" to "serial", "shop.other" to "integer", "null.cities" to "serial", "null.capitals" to "integer")
                    assertEquals(expected, types(catalog.diagram))
                    val fromFile = DdlImporter.import(script, Database.POSTGRESQL)
                    assertEquals(expected, types(fromFile.diagram))
                    // the export of the file import: the child takes its numbers from the parent's sequence
                    reset(conn)
                    conn.createStatement().use { st ->
                        st.execute("DROP SCHEMA IF EXISTS shop CASCADE")
                        st.execute(PostgresDdlGenerator.generate(fromFile.diagram))
                        st.execute("INSERT INTO cities (name) VALUES ('a'); INSERT INTO capitals (name) VALUES ('b')")
                        st.executeQuery("SELECT count(*), count(DISTINCT id) FROM cities").use { rs ->
                            rs.next()
                            assertEquals(2 to 2, rs.getInt(1) to rs.getInt(2))
                        }
                    }
                }
            }
            val uniqueTargets = DynamicTest.dynamicTest("foreign keys to unique keys") {
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(uniqueTargetDiagram)) }
                    verifyCatalog(conn, uniqueTargetDiagram)
                    verifyImport(db, conn, uniqueTargetDiagram)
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
                    verifyImport(db, conn, viewDiagram)
                }
            }
            val derived = DynamicTest.dynamicTest("view columns derived from the query match the catalog") {
                db.createConnection("").use { conn ->
                    reset(conn)
                    val diagram = functionColumnsDiagram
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
            val types = DynamicTest.dynamicTest("all suggested built-in and extension types") {
                // a type offered by the type completion must be valid as written; the export creates the extensions
                val suggested = PostgresDialect.config.types.builtIn + PostgresDialect.config.extensions.flatMap { it.types }
                val table = Table("types", "all_types", Bounds(0, 0), columns = suggested.mapIndexed { i, type -> Column("c$i", "c$i", type) })
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(Diagram(tables = listOf(table)))) }
                    assertEquals(suggested.size, catalogColumns(conn, "all_types").size)
                }
            }
            val pgvector = DynamicTest.dynamicTest("pgvector") {
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(pgvectorDiagram)) }
                    verifyCatalog(conn, pgvectorDiagram)
                    verifyImport(db, conn, pgvectorDiagram)
                    val definition = conn.createStatement().use { st ->
                        st.executeQuery("SELECT indexdef FROM pg_indexes WHERE indexname = 'document_embedding_idx'").use { it.next(); it.getString(1) }
                    }
                    assertEquals("CREATE INDEX document_embedding_idx ON public.document USING hnsw (embedding vector_cosine_ops) WITH (m='16', ef_construction='64')", definition)
                    // the operator classes of the configuration are those pgvector has, and only ivfflat has a default
                    val actual = conn.createStatement().use { st ->
                        st.executeQuery(
                            "SELECT am.amname, format_type(o.opcintype, NULL), o.opcname, o.opcdefault FROM pg_opclass o JOIN pg_am am ON am.oid = o.opcmethod " +
                                "WHERE am.amname IN ('hnsw', 'ivfflat') ORDER BY 1, 2, 3",
                        ).use { rs -> buildList { while (rs.next()) add("${rs.getString(1)} ${rs.getString(2)} ${rs.getString(3)} ${rs.getBoolean(4)}") } }
                    }
                    val configured = listOf("hnsw", "ivfflat").flatMap { m ->
                        PostgresDialect.config.indexMethods.rules.getValue(m).types.orEmpty().flatMap { (type, rule) ->
                            rule.operatorClasses.map { "$m $type $it ${it == rule.defaultOperatorClass}" }
                        }
                    }.sorted()
                    assertEquals(actual, configured)
                }
            }
            val extensions = DynamicTest.dynamicTest("extensions") {
                // an operator class, default classes for scalar types and an enum, column types: the DDL runs in an empty database
                val sql = """
                    CREATE TYPE mood AS ENUM ('ok', 'bad');
                    CREATE TABLE room_booking (
                      id uuid PRIMARY KEY, room_id uuid NOT NULL, title text NOT NULL, period tstzrange NOT NULL, state mood,
                      EXCLUDE USING gist (room_id WITH =, period WITH &&), EXCLUDE USING gist (state WITH =, period WITH &&)
                    );
                    CREATE INDEX room_booking_title_idx ON room_booking USING gin (title gin_trgm_ops);
                    CREATE INDEX room_booking_room_idx ON room_booking USING gin (room_id);
                    CREATE TABLE word (id int PRIMARY KEY, name citext, forms citext[], path ltree, more hstore);
                """.trimIndent()
                val diagram = DdlImporter.import(sql, Database.POSTGRESQL).diagram
                val names = listOf("pg_trgm", "btree_gist", "btree_gin", "citext", "hstore", "ltree")
                assertEquals(names, PostgresDialect.config.extensionsUsed(diagram).map { it.name })
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(diagram)) }
                    val back = PostgresImporter.import(conn)
                    storedModel.assertKeeps(diagram, back.diagram)
                    assertEquals(names.sorted(), back.diagram.extensions)
                    assertEquals(names.sorted(), DdlImporter.import(dump(db), Database.POSTGRESQL).diagram.extensions.sorted())
                    // one nothing depends on is only named, one in a schema of its own is reported
                    conn.createStatement().use {
                        it.execute("CREATE EXTENSION unaccent; CREATE SCHEMA ext; CREATE EXTENSION isn SCHEMA ext; CREATE TABLE book (id ext.isbn);" +
                            "CREATE TABLE words (w text); ALTER EXTENSION unaccent ADD TABLE words; CREATE INDEX ON words (w)")
                    }
                    val more = PostgresImporter.import(conn)
                    assertEquals((names + "isn").sorted(), more.diagram.extensions)
                    assertEquals(
                        listOf(
                            "Erweiterung „isn“: Schema „ext“ nicht übernommen; der Export legt sie im aktuellen Schema an.",
                            "1 Erweiterung(en) nicht übernommen, weil keine Tabelle oder View sie braucht: unaccent",
                        ),
                        more.warnings.filter { "Erweiterung" in it },
                    )
                    // the suggested ones exist under this name, apart from those of other projects
                    val available = conn.createStatement().use { st ->
                        st.executeQuery("SELECT name FROM pg_available_extensions").use { rs -> buildSet { while (rs.next()) add(rs.getString(1)) } }
                    }
                    val others = listOf("pgrouting", "postgis", "postgis_raster", "postgis_topology")
                    val suggested = PostgresDialect.config.suggestedExtensions
                    assertEquals(others, suggested - available)
                    reset(conn)
                    conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(Diagram(extensions = suggested - others))) }
                    // an extension that needs another one
                    reset(conn)
                    conn.createStatement().use { it.execute("CREATE SCHEMA ext; CREATE EXTENSION cube SCHEMA ext; CREATE EXTENSION earthdistance; CREATE TABLE place (at earth)") }
                    val place = PostgresImporter.import(conn)
                    assertEquals(listOf("earthdistance") to listOf("Erweiterung „cube“: Schema „ext“ nicht übernommen; der Export legt sie im aktuellen Schema an."), place.diagram.extensions to place.warnings.filter { "Erweiterung" in it })
                    reset(conn)
                    conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(place.diagram)) }
                    storedModel.assertKeeps(place.diagram, PostgresImporter.import(conn).diagram)
                }
            }
            val ownSql = DynamicTest.dynamicTest("own SQL") {
                val d = Diagram(
                    tables = listOf(
                        Table(
                            "t", "ticket", Bounds(0, 0),
                            columns = listOf(
                                Column("c1", "id", "bigint", primaryKey = true, default = ColumnDefault.Expression("nextval('ticket_no')")),
                                Column("c2", "state", "mood", default = ColumnDefault.Expression("first_mood()")),
                            ),
                        ),
                        Table("v", "open_ticket", Bounds(0, 0), view = ViewDefinition("SELECT id FROM tickets_in('ok')")),
                    ),
                    sqlBlocks = listOf(
                        SqlBlock("s1", "mood", SqlPosition.BEFORE_TABLES, "CREATE TYPE mood AS ENUM ('ok', 'bad')"),
                        SqlBlock("s2", "ticket_no", SqlPosition.BEFORE_TABLES, "CREATE SEQUENCE ticket_no START 5"),
                        // reads a table that comes later: PostgreSQL would refuse it without check_function_bodies = false
                        SqlBlock("s3", "ticket_count", SqlPosition.BEFORE_TABLES, "CREATE FUNCTION ticket_count() RETURNS bigint LANGUAGE sql AS 'SELECT count(*) FROM ticket'"),
                        SqlBlock("s4", "first_mood", SqlPosition.BEFORE_TABLES, "CREATE FUNCTION first_mood() RETURNS mood LANGUAGE sql AS $$ SELECT 'ok'::mood; $$;"),
                        SqlBlock("s5", "tickets_in", SqlPosition.BEFORE_VIEWS, "CREATE FUNCTION tickets_in(m mood) RETURNS SETOF ticket LANGUAGE sql AS $$ SELECT * FROM ticket WHERE state = m $$"),
                        SqlBlock("s6", "rights", SqlPosition.AT_END, "GRANT SELECT ON ALL TABLES IN SCHEMA public TO PUBLIC;\nREVOKE SELECT ON ticket FROM PUBLIC;"),
                    ),
                )
                assertEquals(emptyList(), ModelCheck.check(d).map { it.message })
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use { st ->
                        st.execute(PostgresDdlGenerator.generate(d))
                        st.execute("INSERT INTO ticket DEFAULT VALUES")
                        st.executeQuery("SELECT id, ticket_count(), has_table_privilege('pg_monitor', 'ticket', 'SELECT'), has_table_privilege('pg_monitor', 'open_ticket', 'SELECT'), current_setting('check_function_bodies') FROM open_ticket").use { rs ->
                            rs.next()
                            assertEquals(listOf("5", "1", "f", "t", "on"), (1..5).map { rs.getString(it) })
                        }
                    }
                }
            }
            val rowSecurity = DynamicTest.dynamicTest("row-level security") {
                fun column(id: String, name: String) = Column(id, name, "integer", notNull = true)
                val policies = listOf(
                    Policy("p1", "own", using = "visible(tenant)", comment = "Rows of the tenant"),
                    Policy("p2", "not zero", PolicyCommand.SELECT, listOf("rls_reader", "current_user"), restrictive = true, using = "id <> 0"),
                    Policy("p3", "insert_one", PolicyCommand.INSERT, listOf("rls_reader"), check = "(tenant = 1) OR (tenant = 2)"),
                    Policy("p4", "change", PolicyCommand.UPDATE, using = "tenant = 1", check = "EXISTS (SELECT 1 FROM tenants t WHERE t.tenant = doc.tenant)"),
                    Policy("p5", "remove", PolicyCommand.DELETE, using = "false"),
                )
                val d = Diagram(
                    tables = listOf(
                        Table("t1", "doc", Bounds(0, 0), columns = listOf(column("c1", "id"), column("c2", "tenant")), rowSecurity = RowSecurity(enabled = true, forced = true, policies = policies)),
                        Table("t2", "closed", Bounds(0, 0), columns = listOf(column("c3", "id")), rowSecurity = RowSecurity(enabled = true)),
                        Table("v1", "tenants", Bounds(0, 0), view = ViewDefinition("SELECT DISTINCT tenant FROM doc")),
                        Table("v2", "as_caller", Bounds(0, 0), view = ViewDefinition("SELECT id FROM doc", securityInvoker = true)),
                        Table("v3", "as_owner", Bounds(0, 0), view = ViewDefinition("SELECT id FROM doc")),
                    ),
                    sqlBlocks = listOf(
                        SqlBlock("s1", "role", SqlPosition.BEFORE_TABLES, "DROP ROLE IF EXISTS rls_reader; CREATE ROLE rls_reader;"),
                        SqlBlock("s2", "visible", SqlPosition.AT_END, "CREATE FUNCTION visible(t integer) RETURNS boolean LANGUAGE sql AS 'SELECT t = 1';"),
                        SqlBlock("s3", "grants", SqlPosition.AT_END, "GRANT USAGE ON SCHEMA public TO rls_reader; GRANT ALL ON ALL TABLES IN SCHEMA public TO rls_reader;"),
                    ),
                )
                db.createConnection("").use { conn ->
                    reset(conn)
                    fun count(sql: String) = conn.createStatement().use { st -> st.executeQuery(sql).use { it.next(); it.getInt(1) } }
                    conn.createStatement().use { st ->
                        st.execute(PostgresDdlGenerator.generate(d))
                        st.execute("INSERT INTO doc VALUES (0, 1), (1, 1), (2, 1), (3, 2)")
                        st.execute("INSERT INTO closed VALUES (1)")
                        st.execute("SET ROLE rls_reader")
                    }
                    assertEquals(listOf(2, 0, 2, 4), listOf("doc", "closed", "as_caller", "as_owner").map { count("SELECT count(*) FROM $it") })
                    conn.createStatement().use { st -> assertFails { st.execute("INSERT INTO doc VALUES (9, 3)") } }
                    conn.createStatement().use { it.execute("RESET ROLE") }

                    val imported = PostgresImporter.import(conn)
                    assertEquals(listOf("Policies nennen Rollen, die es in der Datenbank geben muss: rls_reader, ${db.username}"), imported.warnings.filter { "Polic" in it || "Row-Level" in it })
                    // PostgreSQL stores current_user of a policy as the role that created it
                    fun Diagram.withoutCurrentUser() = copy(
                        tables = tables.map { t -> t.copy(rowSecurity = t.rowSecurity.copy(policies = t.rowSecurity.policies.map { it.copy(roles = it.roles.filter { r -> r == "rls_reader" }) })) },
                    )
                    storedModel.assertKeeps(d.withoutCurrentUser(), imported.diagram.withoutCurrentUser())
                    val back = imported.diagram.tables.single { it.name == "doc" }.rowSecurity.policies.associateBy { it.name }
                    assertEquals("visible(tenant)" to "Rows of the tenant", back.getValue("own").let { it.using to it.comment })
                    assertEquals("tenant = 1 OR tenant = 2", back.getValue("insert_one").check)
                    // what the import read and what pg_dump writes create the same again
                    val dumped = DdlImporter.import(dump(db), Database.POSTGRESQL).diagram
                    storedModel.assertKeeps(imported.diagram, dumped)
                    listOf(imported.diagram.copy(sqlBlocks = d.sqlBlocks.drop(1)), dumped).forEach { again ->
                        reset(conn)
                        conn.createStatement().use { st -> st.execute(PostgresDdlGenerator.generate(again)) }
                        storedModel.assertKeeps(imported.diagram, PostgresImporter.import(conn).diagram)
                    }
                    reset(conn)
                    conn.createStatement().use { it.execute("DROP OWNED BY rls_reader; DROP ROLE rls_reader") }
                }
            }
            val importedOwnSql = DynamicTest.dynamicTest("own SQL of imported scripts") {
                OwnSqlScripts.models(Database.POSTGRESQL).forEach { (file, d) ->
                    fun run(d: Diagram, name: String) = db.createConnection("").use { conn ->
                        reset(conn)
                        val sql = PostgresDdlGenerator.generate(d)
                        Files.createDirectories(outDir)
                        Files.writeString(outDir.resolve("own-sql-$name"), sql)
                        db.copyFileToContainer(Transferable.of(sql), "/tmp/$name")
                        val result = db.execInContainer("psql", "-v", "ON_ERROR_STOP=1", "-U", db.username, "-d", db.databaseName, "-f", "/tmp/$name")
                        assertEquals(0, result.exitCode, "$name: ${result.stderr}")
                        sql
                    }
                    OwnSqlScripts.assertKeeps(d, run(d, file))
                    // pg_dump writes the same objects in its own words and order; its script runs again, too
                    val fromDump = DdlImporter.import(dump(db), Database.POSTGRESQL).diagram
                    fun names(d: Diagram) = d.sqlBlocks.map { "${it.position} ${it.name}" }.sorted()
                    assertEquals(names(d), names(fromDump), file)
                    run(fromDump, "dump-$file")
                }
            }
            val defaultClasses = DynamicTest.dynamicTest("types an extension makes indexable") {
                // every type of the configuration: an index over it runs with the extension and fails without
                db.createConnection("").use { conn ->
                    for (e in PostgresDialect.config.extensions) {
                        val (method, types) = e.defaultClasses ?: continue
                        reset(conn)
                        types.forEachIndexed { i, type -> conn.createStatement().use { it.execute("CREATE TABLE probe_$i (x $type)") } }
                        types.forEachIndexed { i, type ->
                            // PostgreSQL 19 has a class of its own for them
                            if (method == "gist" && type in setOf("inet", "cidr")) return@forEachIndexed
                            assertFailsWith<SQLException>("$method $type") { conn.createStatement().use { it.execute("CREATE INDEX ON probe_$i USING $method (x)") } }
                        }
                        conn.createStatement().use { it.execute("CREATE EXTENSION ${e.name}") }
                        types.forEachIndexed { i, _ -> conn.createStatement().use { it.execute("CREATE INDEX ON probe_$i USING $method (x)") } }
                    }
                }
            }
            val methodRules = DynamicTest.dynamicTest("index method rules and option ranges") {
                // every method of the configuration: what its rules forbid fails, each option range ends where PostgreSQL's does
                val rules = PostgresDialect.config.indexMethods.rules
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use {
                        it.execute("CREATE EXTENSION vector; CREATE TABLE probe (n int, m int, a int[], p point, r int4range, e vector(3))")
                    }
                    /** An element each method indexes without an extra operator class. */
                    val element = mapOf("btree" to "n", "hash" to "n", "gin" to "a", "gist" to "p", "brin" to "n", "spgist" to "p",
                        "hnsw" to "e vector_l2_ops", "ivfflat" to "e")
                    fun index(method: String, sql: String) = conn.createStatement().use { it.execute("CREATE INDEX ON probe USING $method $sql") }
                    fun fails(method: String, sql: String) = assertFailsWith<SQLException>("$method $sql") { index(method, sql) }
                    assertEquals(PostgresDialect.config.indexMethods.all.sorted(), element.keys.sorted())
                    for ((method, r) in rules) {
                        val e = element.getValue(method)
                        index(method, "($e)")
                        if (!r.unique) assertFailsWith<SQLException>(method) { conn.createStatement().use { it.execute("CREATE UNIQUE INDEX ON probe USING $method ($e)") } }
                        if (!r.multiColumn) fails(method, "($e, $e)")
                        if (!r.include) fails(method, "($e) INCLUDE (m)")
                        if (!r.order) fails(method, "($e DESC)")
                        fails(method, "($e) WITH (no_such_option = 1)")
                        for ((option, range) in r.options.orEmpty()) {
                            // hnsw: ef_construction has to be at least twice m (not part of the model check)
                            val extra = when {
                                method == "hnsw" && option == "m" -> ", ef_construction = 1000"
                                method == "hnsw" && option == "ef_construction" -> ", m = 2"
                                else -> ""
                            }
                            if (range == null) continue
                            index(method, "($e) WITH ($option = ${range[0]}$extra)")
                            index(method, "($e) WITH ($option = ${range[1]}$extra)")
                            fails(method, "($e) WITH ($option = ${range[0] - 1L}$extra)")
                            fails(method, "($e) WITH ($option = ${range[1] + 1L}$extra)")
                        }
                        r.example?.let { index(method, "($e) WITH ($it)") }
                    }
                }
            }
            val checkedTypes = DynamicTest.dynamicTest("types judged by the model check") {
                // what the check calls valid runs in PostgreSQL, what it calls invalid fails there
                val samples = ModelCheckTest()
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use { it.execute("CREATE EXTENSION vector") }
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
            val websiteQuery = DynamicTest.dynamicTest("query of the website names every schema") {
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use {
                        it.execute(
                            "CREATE SCHEMA shop; CREATE TYPE shop.mood AS ENUM ('ok'); CREATE TABLE shop.item (id int PRIMARY KEY, m shop.mood, n text DEFAULT 'x'); " +
                                "CREATE TABLE public.item (id int); CREATE VIEW shop.v AS SELECT id FROM shop.item; " +
                                "CREATE TABLE shop.child () INHERITS (shop.item); ALTER TABLE shop.child ALTER n SET DEFAULT 'y'; " +
                                "CREATE TABLE shop.plain () INHERITS (shop.item); ALTER TABLE shop.plain ALTER n DROP DEFAULT, ALTER m SET NOT NULL",
                        )
                    }
                    val usual = SchemaQuery.run(conn, Database.POSTGRESQL)
                    conn.createStatement().use { it.execute("SET search_path TO shop") }
                    assertEquals(usual, SchemaQuery.run(conn, Database.POSTGRESQL), "whatever the search path is")
                    assertTrue("FROM shop.item" in usual && "m shop.mood" in usual, usual)
                    assertEquals("shop", conn.createStatement().use { st -> st.executeQuery("SHOW search_path").use { it.next(); it.getString(1) } }, "the setting of the session stays")
                    conn.createStatement().use { it.execute("RESET search_path") }
                    val child = DdlImporter.import(usual, Database.POSTGRESQL).diagram.tables.single { it.name == "child" }
                    assertEquals(ColumnDefault.Literal("y"), child.columns.single { it.name == "n" }.default)
                    val plain = DdlImporter.import(usual, Database.POSTGRESQL).diagram.tables.single { it.name == "plain" }
                    assertEquals(null, plain.columns.single { it.name == "n" }.default)
                    assertEquals(listOf("id", "m"), plain.columns.filter { it.notNull }.map { it.name })
                    conn.createStatement().use { it.execute("DROP SCHEMA shop CASCADE") }
                }
            }
            val handWritten = DynamicTest.dynamicTest("import of a hand-written schema") {
                db.createConnection("").use { conn ->
                    reset(conn)
                    conn.createStatement().use { it.execute("DROP SCHEMA IF EXISTS shop CASCADE; DROP SCHEMA IF EXISTS other CASCADE;") }
                    conn.createStatement().use { it.execute(handWrittenSchema) }
                    var dump = ""
                    var query: DbImportResult? = null
                    val result = try {
                        dump = dump(db)
                        query = SchemaQuery.import(conn, Database.POSTGRESQL, outDir.resolve("query-hand-written.sql"))
                        PostgresImporter.import(conn, listOf("shop", "missing"))
                    } finally {
                        conn.createStatement().use { it.execute("DROP SCHEMA shop CASCADE; DROP SCHEMA other CASCADE;") }
                    }
                    val d = result.diagram
                    // the DDL file import of the pg_dump script: the same model for the schema shop
                    val fromDump = DdlImporter.import(dump, Database.POSTGRESQL)
                    val shop = fromDump.diagram.tables.filter { fromDump.diagram.schemaOf(it) == "shop" }.map { it.id }.toSet()
                    storedModel.assertKeeps(d, fromDump.diagram.copy(
                        tables = fromDump.diagram.tables.filter { it.id in shop },
                        relationships = fromDump.diagram.relationships.filter { it.childTableId in shop && it.parentTableId in shop },
                    ))
                    assertEquals(
                        listOf(
                            "Index „room_label“ (shop.room): COLLATE und NULLS FIRST/LAST werden nicht übernommen: label COLLATE \"POSIX\" DESC NULLS LAST, lower(label) COLLATE \"default\"",
                            "2 Partition(en) (nur die partitionierte Tabelle) nicht übernommen: shop.event_2025, shop.event_2026",
                            "Row-Level Security von 1 Tabelle(n) nicht übernommen: shop.event_2025",
                            "1 Policy/Policies der Row-Level Security nicht übernommen: shop.event_all (event_2025)",
                            "1 eigene(r) Typ(en) als eigenes SQL übernommen: shop.mood",
                            "1 eigenständige Sequenz(en) als eigenes SQL übernommen: shop.ticket_numbers",
                            "1 Funktion(en)/Prozedur(en) als eigenes SQL übernommen: shop.touch",
                            "1 Trigger als eigenes SQL übernommen: shop.item_touch (item)",
                            "Rechte als eigenes SQL übernommen (1 Anweisung(en) wie GRANT oder REVOKE).",
                        ),
                        fromDump.warnings.map { it.replace(Regex("^Zeile \\d+: "), "") },
                    )
                    // the query of the website: the same, apart from what it leaves out (functions, triggers, privileges)
                    val fromQuery = query!!.diagram
                    val inShop = fromQuery.tables.filter { fromQuery.schemaOf(it) == "shop" }.map { it.id }.toSet()
                    storedModel.assertKeeps(d, fromQuery.copy(
                        tables = fromQuery.tables.filter { it.id in inShop },
                        relationships = fromQuery.relationships.filter { it.childTableId in inShop && it.parentTableId in inShop },
                    ))
                    fun List<String>.withoutLines() = map { it.replace(Regex("^Zeile \\d+: "), "") }.sorted()
                    assertEquals(
                        fromDump.warnings.withoutLines().filter { w -> listOf("Funktion(en)", "Trigger", "Rechte").none { it in w } },
                        query!!.warnings.withoutLines(),
                    )
                    assertEquals(
                        listOf(
                            "Schema nicht gefunden: missing",
                            "2 Partition(en) nicht übernommen (nur die partitionierte Tabelle): shop.event_2025, shop.event_2026",
                            "Index „room_label“ (shop.room): COLLATE und NULLS FIRST/LAST werden nicht übernommen: label COLLATE \"POSIX\" DESC NULLS LAST, lower(label) COLLATE \"default\"",
                            "Fremdschlüssel „item_owner_fkey“ von „shop.item“ nicht übernommen: Die referenzierte Tabelle wird nicht importiert (anderes Schema?).",
                            "1 Trigger nicht übernommen: shop.item_touch (item)",
                            "1 Funktion(en)/Prozedur(en) nicht übernommen: shop.touch",
                            "1 eigene(r) Typ(en) (Spalten behalten den Typnamen) nicht übernommen: shop.mood",
                            "1 eigenständige Sequenz(en) nicht übernommen: shop.ticket_numbers",
                            "Row-Level Security von 1 Tabelle(n) nicht übernommen: shop.event_2025",
                            "1 Policy/Policies der Row-Level Security nicht übernommen: shop.event_all (event_2025)",
                        ),
                        result.warnings,
                    )
                    assertEquals(listOf("event", "item", "room", "cheap_items", "item_rooms"), d.tables.map { it.name }.sortedBy { it.endsWith("s") && it != "items" })
                    val item = d.tables.single { it.name == "item" }
                    assertEquals("shop" to null, d.defaultSchema to item.schema, "the only schema read becomes the default")
                    assertEquals("Things we sell", item.comment)
                    assertEquals(
                        listOf(
                            Column("", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.ALWAYS),
                            Column("", "code", "varchar(16)", notNull = true, unique = true, uniqueName = "item_code_unique", collation = "C"),
                            Column("", "price", "numeric(10,2)", default = ColumnDefault.Expression("0")),
                            Column("", "status", "shop.mood", default = ColumnDefault.Literal("ok"), comment = "how it feels"),
                            Column("", "tags", "text[]", default = ColumnDefault.Literal("{}")),
                            Column("", "gross", "numeric", rawConstraint = "GENERATED ALWAYS AS (price * 1.19) STORED"),
                            Column("", "created", "timestamp", notNull = true, default = ColumnDefault.Expression("now()")),
                            Column("", "owner", "bigint"),
                        ),
                        item.columns.map { it.copy(id = "") },
                    )
                    assertEquals(listOf(CheckConstraint("", null, "price >= 0::numeric")), item.checkConstraints.map { it.copy(id = "") })
                    val index = item.indexes.single()
                    assertEquals("gin", index.method)
                    assertEquals(listOf(IndexColumn(item.columns[4].id, operatorClass = "array_ops")).map { it.copy(operatorClass = null) }, index.columns.map { it.copy(operatorClass = null) })
                    assertEquals("tags of items", index.comment)
                    val room = d.tables.single { it.name == "room" }
                    assertEquals(listOf("CONSTRAINT no_overlap EXCLUDE USING gist (id WITH =, during WITH &&)"), room.rawConstraints)
                    assertEquals("WITH (fillfactor=70)", room.rawOptions)
                    assertEquals("PARTITION BY RANGE (at)", d.tables.single { it.name == "event" }.rawOptions)
                    val view = d.tables.single { it.name == "cheap_items" }.view!!
                    assertTrue(view.materialized && "WHERE price < 10" in view.sql, view.sql)
                    assertEquals("Below 10", d.tables.single { it.name == "cheap_items" }.comment)
                    val itemRooms = d.tables.single { it.name == "item_rooms" }
                    assertEquals("Rooms per item", itemRooms.comment)
                    assertEquals(listOf("code" to "", "rooms" to "number of rooms"), itemRooms.columns.map { it.name to it.comment })
                    assertEquals(listOf("varchar(16)", "bigint"), itemRooms.columns.map { it.type })
                    assertTrue(!itemRooms.view!!.materialized && "LEFT JOIN shop.room r ON r.id = i.id" in itemRooms.view!!.sql, itemRooms.view!!.sql)
                }
            }
            DynamicContainer.dynamicContainer(image, listOf(features, japanese, keyOrder, defaultSchema, inherited, uniqueTargets, views, derived, types, pgvector, extensions, ownSql, rowSecurity, importedOwnSql, defaultClasses, methodRules, checkedTypes, websiteQuery, handWritten) + files.map { file ->
                DynamicTest.dynamicTest(TestCorpus.label(file)) {
                    val diagram = TestCorpus.loadFor(file, Database.POSTGRESQL)
                    Files.createDirectories(outDir)
                    Files.writeString(outDir.resolve(TestCorpus.label(file).substringBeforeLast('.') + ".sql"), PostgresDdlGenerator.generate(diagram))
                    db.createConnection("").use { conn ->
                        knownBroken[file.name]?.let { error ->
                            reset(conn)
                            val e = assertFailsWith<SQLException> { conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(diagram)) } }
                            assertTrue(error in e.message.orEmpty(), e.message)
                            return@dynamicTest
                        }
                        for (options in listOf(DdlOptions(dropTables = true, serialAsIdentity = true), DdlOptions())) {
                            reset(conn)
                            conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(diagram, options)) }
                            verifyCatalog(conn, diagram)
                        }
                        verifyImport(db, conn, diagram)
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

    /**
     * The database holds the DDL of [diagram]: the PostgreSQL import reads back what PostgreSQL keeps of it, and its
     * result, exported and run again, is imported unchanged (PostgreSQL rewrites expressions, so these are compared there).
     */
    private fun verifyImport(db: PostgreSQLContainer, conn: Connection, diagram: Diagram) {
        val first = PostgresImporter.import(conn)
        assertEquals(emptyList(), first.warnings)
        storedModel.assertKeeps(diagram, first.diagram)
        // the DDL file import of what pg_dump writes gives the same model as the database import
        val fromDump = DdlImporter.import(dump(db), Database.POSTGRESQL)
        assertEquals(emptyList(), fromDump.warnings)
        storedModel.assertKeeps(first.diagram, fromDump.diagram)
        // and so does the query of the website
        SchemaQuery.assertReads(conn, storedModel, first.diagram, outDir.resolve("query-${diagram.tables.first().name}.sql"))
        reset(conn)
        conn.createStatement().use { it.execute(PostgresDdlGenerator.generate(first.diagram)) }
        val second = PostgresImporter.import(conn)
        assertEquals(canonical(first.diagram), canonical(second.diagram))
    }

    private val storedModel = PostgresDialect.config.typeSystem.let { types ->
        // free-text UNIQUE constraints are read back as structured ones
        val rawUnique = Regex("""^(CONSTRAINT \S+ )?UNIQUE( NULLS NOT DISTINCT)? \(([^)]*)\)""", RegexOption.IGNORE_CASE)
        StoredModel(
            "PostgreSQL",
            tableName = { "${it.schema ?: "public"}.${it.name}" },
            type = { types.normalize(it.type) },
            notNull = { it.notNull || it.primaryKey || it.identity != null || types.normalize(it.type).endsWith("serial") },
            comment = { it.trim() },
            default = null,
            rawConstraint = null,
            primaryKeyName = false,
            columnChecks = StoredModel.ColumnChecks.COUNTED,
            uniqueName = null,
            moreUniques = { t -> t.rawConstraints.mapNotNull { rawUnique.find(it.trim())?.groupValues?.get(3)?.split(",")?.map { c -> c.trim() } } },
            indexMethod = { it ?: "btree" },
            indexExpression = { "(expression)" },
            operatorClass = true,
            include = true,
            where = { "true" },
            indexOptions = { it.replace(" ", "") },
            relationshipName = false,
            // views without a query are skipped by the export
            keepsView = { it.view!!.sql.isNotBlank() },
            materialized = true,
            viewQuery = true,
            viewColumns = StoredModel.ViewColumns.COMMENTS,
        )
    }

    /** The model with ids replaced by names, sorted, for comparing two imports. */
    private val casts = Regex("""::(character varying|text)(\[])?""")

    private fun canonical(diagram: Diagram): Diagram {
        val d = diagram.withStoredSchemas()
        val tableName = d.tables.associate { it.id to "${it.schema}.${it.name}" }
        val columnName = d.tables.flatMap { t -> t.columns.map { it.id to "${t.schema}.${t.name}.${it.name}" } }.toMap()
        return d.copy(
            tables = d.tables.map { t ->
                t.copy(
                    id = "", columns = t.columns.map { it.copy(id = columnName.getValue(it.id)) },
                    indexes = t.indexes.map { i ->
                        i.copy(id = "", columns = i.columns.map { it.copy(columnId = it.columnId?.let(columnName::getValue)) }, includeColumnIds = i.includeColumnIds.map(columnName::getValue))
                    },
                    uniqueConstraints = t.uniqueConstraints.map { u -> u.copy(id = "", columnIds = u.columnIds.map(columnName::getValue)) },
                    // PostgreSQL spells a check again on every round: `x::text = ANY (ARRAY['a'::character varying]::text[])`
                    // becomes `ARRAY['a'::character varying::text]`; the casts do not change what it checks
                    checkConstraints = t.checkConstraints.map { it.copy(id = "", expression = it.expression.replace(casts, "")) },
                )
            }.sortedBy { "${it.schema}.${it.name}" },
            relationships = d.relationships.map { r ->
                r.copy(
                    id = "", parentTableId = tableName.getValue(r.parentTableId), childTableId = tableName.getValue(r.childTableId),
                    columns = r.columns.map { ColumnPair(columnName.getValue(it.childColumnId), columnName.getValue(it.parentColumnId)) },
                )
            }.sortedBy { it.childTableId + it.columns + it.name },
        )
    }

    private val handWrittenSchema = """
        CREATE EXTENSION IF NOT EXISTS btree_gist;
        CREATE SCHEMA other;
        CREATE TABLE other.person (id bigint PRIMARY KEY);
        CREATE SCHEMA shop;
        CREATE TYPE shop.mood AS ENUM ('ok', 'bad');
        CREATE SEQUENCE shop.ticket_numbers;
        CREATE TABLE shop.item (
            id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
            code varchar(16) COLLATE "C" NOT NULL CONSTRAINT item_code_unique UNIQUE,
            price numeric(10, 2) DEFAULT 0 CHECK (price >= 0),
            status shop.mood DEFAULT 'ok',
            tags text[] DEFAULT '{}',
            gross numeric GENERATED ALWAYS AS (price * 1.19) STORED,
            created timestamp NOT NULL DEFAULT now(),
            owner bigint REFERENCES other.person
        );
        COMMENT ON TABLE shop.item IS 'Things we sell';
        COMMENT ON COLUMN shop.item.status IS 'how it feels';
        CREATE INDEX item_tags ON shop.item USING gin (tags);
        COMMENT ON INDEX shop.item_tags IS 'tags of items';
        CREATE TABLE shop.room (id int PRIMARY KEY, label text COLLATE "C", during tstzrange, CONSTRAINT no_overlap EXCLUDE USING gist (id WITH =, during WITH &&)) WITH (fillfactor = 70);
        CREATE INDEX room_label ON shop.room (label COLLATE "POSIX" DESC NULLS LAST, id DESC NULLS FIRST, lower(label) COLLATE "default");
        CREATE TABLE shop.event (at date NOT NULL, what text) PARTITION BY RANGE (at);
        CREATE TABLE shop.event_2025 PARTITION OF shop.event FOR VALUES FROM ('2025-01-01') TO ('2026-01-01');
        CREATE TABLE shop.event_2026 PARTITION OF shop.event FOR VALUES FROM ('2026-01-01') TO ('2027-01-01');
        CREATE MATERIALIZED VIEW shop.cheap_items AS SELECT id, code FROM shop.item WHERE price < 10;
        CREATE VIEW shop.item_rooms AS SELECT i.code, count(r.id) AS rooms FROM shop.item i LEFT JOIN shop.room r ON r.id = i.id GROUP BY i.code;
        COMMENT ON VIEW shop.item_rooms IS 'Rooms per item';
        COMMENT ON COLUMN shop.item_rooms.rooms IS 'number of rooms';
        COMMENT ON MATERIALIZED VIEW shop.cheap_items IS 'Below 10';
        CREATE FUNCTION shop.touch() RETURNS trigger LANGUAGE plpgsql AS 'BEGIN NEW.created := now(); RETURN NEW; END';
        CREATE TRIGGER item_touch BEFORE UPDATE ON shop.item FOR EACH ROW EXECUTE FUNCTION shop.touch();
        ALTER TABLE shop.item ENABLE ROW LEVEL SECURITY;
        ALTER TABLE shop.event_2025 ENABLE ROW LEVEL SECURITY;
        ALTER TABLE shop.room FORCE ROW LEVEL SECURITY;
        CREATE POLICY item_read ON shop.item FOR SELECT USING (price > 0);
        CREATE POLICY event_all ON shop.event_2025 USING (true);
        GRANT SELECT ON shop.item TO PUBLIC;
    """.trimIndent()

    /** `pg_dump --schema-only` of the test database, run inside the container. */
    private fun dump(db: PostgreSQLContainer): String {
        val result = db.execInContainer("pg_dump", "--schema-only", "-U", db.username, db.databaseName)
        assertEquals(0, result.exitCode, result.stderr)
        return result.stdout
    }

    /** Drops every schema of the user (models may have their own besides `public`) and creates `public` again. */
    private fun reset(conn: Connection) = conn.createStatement().use {
        it.execute(
            "DO $$ DECLARE s text; BEGIN FOR s IN SELECT nspname FROM pg_namespace WHERE nspname $USER_SCHEMA " +
                "LOOP EXECUTE format('DROP SCHEMA %I CASCADE', s); END LOOP; END $$; CREATE SCHEMA public;",
        )
    }

    private fun verifyCatalog(conn: Connection, diagram: Diagram) {
        fun count(sql: String) = conn.createStatement().use { st -> st.executeQuery(sql).use { it.next(); it.getInt(1) } }
        fun names(sql: String) = conn.createStatement().use { st ->
            st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add(rs.getString(1)) } }
        }
        val tables = diagram.tables.filter { !it.isView }
        assertEquals(
            tables.map { it.name }.sorted(),
            names("SELECT table_name FROM information_schema.tables WHERE table_schema $USER_SCHEMA AND table_type = 'BASE TABLE' ORDER BY 1").sorted(),
            "tables",
        )
        assertEquals(
            tables.sumOf { it.columns.size },
            count("SELECT count(*) FROM information_schema.columns c JOIN information_schema.tables t USING (table_schema, table_name) WHERE c.table_schema $USER_SCHEMA AND t.table_type = 'BASE TABLE'"),
            "columns",
        )
        val views = diagram.tables.filter { it.isView && it.view!!.sql.isNotBlank() }
        assertEquals(
            views.map { it.name + if (it.view!!.materialized) " (m)" else "" }.sorted(),
            names("SELECT viewname FROM pg_views WHERE schemaname $USER_SCHEMA UNION ALL SELECT matviewname || ' (m)' FROM pg_matviews WHERE schemaname $USER_SCHEMA").sorted(),
            "views",
        )
        assertEquals(
            diagram.relationships.size,
            count("SELECT count(*) FROM pg_constraint c JOIN pg_namespace n ON n.oid = c.connamespace WHERE n.nspname $USER_SCHEMA AND c.contype = 'f'"),
            "foreign keys",
        )
        assertEquals(
            diagram.tables.count { it.primaryKey.isNotEmpty() },
            count("SELECT count(*) FROM pg_constraint c JOIN pg_namespace n ON n.oid = c.connamespace WHERE n.nspname $USER_SCHEMA AND c.contype = 'p'"),
            "primary keys",
        )
        val indexes = names("SELECT indexname FROM pg_indexes WHERE schemaname $USER_SCHEMA").toSet()
        diagram.tables.flatMap { t -> t.indexes.map { it.name } }.forEach { assertEquals(true, it in indexes, "index $it missing") }
        assertEquals(
            (tables + views).sumOf { t -> t.columns.count { it.comment.isNotBlank() } },
            count("SELECT count(*) FROM pg_description d JOIN pg_class c ON c.oid = d.objoid JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname $USER_SCHEMA AND d.objsubid > 0"),
            "column comments",
        )
    }

    private companion object {
        /** Condition on a schema name: a schema of the user, not of the system. */
        const val USER_SCHEMA = "!~ '^(pg_|information_schema$)'"
    }
}
