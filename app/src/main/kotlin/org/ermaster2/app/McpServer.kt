package org.ermaster2.app

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondText
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.server.mcpStatelessStreamableHttp
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.ermaster2.aiops.AiOpException
import org.ermaster2.aiops.ColumnChange
import org.ermaster2.aiops.ColumnSpec
import org.ermaster2.aiops.ModelOps
import org.ermaster2.aiops.OpResult
import org.ermaster2.aiops.Position
import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.model.Diagram
import org.ermaster2.model.Texts
import org.ermaster2.render.AutoArrange
import kotlin.math.roundToInt
import java.security.MessageDigest
import java.security.SecureRandom

/** The model an MCP server works on: the open diagram of the app (or a test double). */
interface ModelHost {
    /** Name of the open model, for the AI's orientation. */
    suspend fun name(): String

    suspend fun <T> read(block: (Diagram) -> T): T

    /** Applies a change and returns the report; throws [AiOpException] if the change is refused. */
    suspend fun change(block: (Diagram) -> OpResult): String
}

/**
 * MCP server for AI clients (e.g. Claude Code): Streamable HTTP, stateless, on 127.0.0.1 only, every request needs
 * `Authorization: Bearer <token>`. The tools ([McpTools]) read and change the model open in the app.
 */
class McpServer(private val host: ModelHost, val port: Int, private val token: String) {
    private var engine: EmbeddedServer<*, *>? = null

    val url: String get() = "http://127.0.0.1:$port/mcp"

    /** Starts listening; throws if the port is taken. */
    fun start() {
        val expected = "Bearer $token".encodeToByteArray()
        val server = embeddedServer(CIO, port = port, host = "127.0.0.1") {
            install(createApplicationPlugin("ERMaster2-Token") {
                onCall { call ->
                    val given = call.request.headers[HttpHeaders.Authorization]?.encodeToByteArray() ?: ByteArray(0)
                    if (!MessageDigest.isEqual(given, expected)) {
                        call.respondText("Missing or wrong token (Authorization: Bearer …)", status = HttpStatusCode.Unauthorized)
                    }
                }
            })
            mcpStatelessStreamableHttp { McpTools.server(host) }
        }
        server.start(wait = false)
        engine = server
    }

    fun stop() {
        engine?.stop(gracePeriodMillis = 200, timeoutMillis = 1000)
        engine = null
    }

    companion object {
        const val DEFAULT_PORT = 7413

        /** Random token, 32 bytes as hex. */
        fun newToken(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

        /** Command that registers the server in Claude Code. */
        fun claudeCodeCommand(port: Int, token: String) =
            "claude mcp add --transport http ermaster2 http://127.0.0.1:$port/mcp --header \"Authorization: Bearer $token\""
    }
}

/** The tools of the MCP server: names, descriptions and input schemas, mapped to [ModelOps]. */
internal object McpTools {
    private const val INSTRUCTIONS =
        "ERMaster2 is an ER diagram editor; these tools read and change the model that is open in it right now. " +
            "Tables, columns and relationships are addressed by name (schema.table when names repeat across schemas). " +
            "Start with get_model to see the database and what exists. Write column types as the model's database spells " +
            "them (e.g. bigint, varchar(128), timestamptz for PostgreSQL). Several tables at once can come as DDL through " +
            "import_ddl. New elements are placed below the content; get_layout shows positions and sizes, move_elements " +
            "and auto_arrange lay them out. Changes appear at once, highlighted, and the user " +
            "keeps or discards them; saving the file is up to the user. Run validate_model after larger changes."


    fun server(host: ModelHost): Server {
        val server = Server(
            Implementation(name = "ermaster2", version = AppInfo.version, title = "ERMaster2"),
            ServerOptions(capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = false))),
            instructions = INSTRUCTIONS,
        )
        tools.forEach { tool ->
            server.addTool(
                name = tool.name,
                description = tool.description,
                inputSchema = ToolSchema(properties = tool.properties, required = tool.required),
                toolAnnotations = ToolAnnotations(readOnlyHint = tool.readOnly, destructiveHint = tool.destructive, openWorldHint = false),
            ) { request ->
                val args = request.params.arguments ?: JsonObject(emptyMap())
                try {
                    CallToolResult(listOf(TextContent(tool.run(host, Args(args)))))
                } catch (e: AiOpException) {
                    CallToolResult(listOf(TextContent(e.message ?: "Refused.")), isError = true)
                } catch (e: IllegalArgumentException) {
                    CallToolResult(listOf(TextContent(e.message ?: "Invalid arguments.")), isError = true)
                }
            }
        }
        return server
    }

    class Tool(
        val name: String,
        val description: String,
        val properties: JsonObject,
        val required: List<String>,
        val readOnly: Boolean = false,
        val destructive: Boolean = false,
        val run: suspend (ModelHost, Args) -> String,
    )

    /** Arguments of a call, with messages the AI understands when one is missing or of the wrong kind. */
    class Args(private val json: JsonObject) {
        fun string(name: String): String = optString(name) ?: throw IllegalArgumentException("Missing argument \"$name\".")
        fun optString(name: String): String? = (json[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
        fun optBoolean(name: String): Boolean? = (json[name] as? JsonPrimitive)?.booleanOrNull
        fun int(name: String): Int = (json[name] as? JsonPrimitive)?.takeIf { !it.isString }?.let { it.intOrNull ?: it.content.toDoubleOrNull()?.roundToInt() }
            ?: throw IllegalArgumentException("Missing argument \"$name\" (number).")
        fun strings(name: String): List<String> = optStrings(name) ?: throw IllegalArgumentException("Missing argument \"$name\" (array of strings).")
        fun optStrings(name: String): List<String>? = (json[name] as? JsonArray)?.map {
            (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: throw IllegalArgumentException("\"$name\" must be an array of strings.")
        }
        fun objects(name: String): List<Args>? = (json[name] as? JsonArray)?.map {
            Args(runCatching { it.jsonObject }.getOrElse { throw IllegalArgumentException("\"$name\" must be an array of objects.") })
        }
    }

    // ------------------------------------------------------------ Schemas

    private fun props(block: JsonObjectBuilder.() -> Unit) = buildJsonObject(block)

    private fun JsonObjectBuilder.string(name: String, description: String) =
        putJsonObject(name) { put("type", "string"); put("description", description) }

    private fun JsonObjectBuilder.boolean(name: String, description: String) =
        putJsonObject(name) { put("type", "boolean"); put("description", description) }

    private fun JsonObjectBuilder.integer(name: String, description: String) =
        putJsonObject(name) { put("type", "integer"); put("description", description) }

    private fun JsonObjectBuilder.strings(name: String, description: String) =
        putJsonObject(name) { put("type", "array"); put("description", description); putJsonObject("items") { put("type", "string") } }

    private val columnSchema = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            string("name", "Column name")
            string("type", "Type as the database spells it, e.g. bigint, varchar(128), numeric(10,2)")
            boolean("not_null", "NOT NULL (implied by primary_key)")
            boolean("primary_key", "Part of the primary key")
            boolean("unique", "Unique on its own")
            string("default", "Default as SQL, e.g. 0, 'open', now()")
            string("identity", "Generated key: always, by_default or autoincrement, as the database offers")
            string("comment", "Comment")
        }
        putJsonArray("required") { add(JsonPrimitive("name")); add(JsonPrimitive("type")) }
    }

    private fun JsonObjectBuilder.columns(description: String) =
        putJsonObject("columns") { put("type", "array"); put("description", description); put("items", columnSchema) }

    private fun Args.columnSpecs(name: String): List<ColumnSpec> = (objects(name) ?: throw IllegalArgumentException("Missing argument \"$name\".")).map {
        ColumnSpec(
            name = it.string("name"), type = it.string("type"), notNull = it.optBoolean("not_null") ?: false,
            primaryKey = it.optBoolean("primary_key") ?: false, unique = it.optBoolean("unique") ?: false,
            default = it.optString("default"), identity = it.optString("identity"), comment = it.optString("comment") ?: "",
        )
    }

    // ------------------------------------------------------------ Tools

    val tools: List<Tool> = listOf(
        Tool(
            "get_model", "Overview of the open model: database, tables with columns, views, relationships, categories.",
            props {}, emptyList(), readOnly = true,
        ) { host, _ -> "Model: ${host.name()}\n" + host.read { ModelOps.summary(it) } },
        Tool(
            "describe_table", "Everything about one table or view: columns, keys, indexes, constraints, relationships.",
            props { string("table", "Table or view name") }, listOf("table"), readOnly = true,
        ) { host, a -> host.read { ModelOps.describeTable(it, a.string("table")) } },
        Tool(
            "validate_model", "Checks the model against its database (types, names, keys); lists errors and warnings.",
            props {}, emptyList(), readOnly = true,
        ) { host, _ -> host.read { ModelOps.validate(it) } },
        Tool(
            "generate_ddl", "SQL DDL (CREATE TABLE …) of the whole model for its database.",
            props {}, emptyList(), readOnly = true,
        ) { host, _ -> host.read { ModelOps.ddl(it) } },
        Tool(
            "add_table", "Creates a table with columns; it is placed below the existing content.",
            props {
                string("name", "Table name")
                columns("Columns in order")
                string("comment", "Table comment")
                string("schema", "Schema, if the database has schemas and it is not the default one")
            },
            listOf("name", "columns"),
        ) { host, a -> host.change { ModelOps.addTable(it, a.string("name"), a.columnSpecs("columns"), a.optString("comment") ?: "", a.optString("schema")) } },
        Tool(
            "update_table", "Renames a table or view, or changes its comment or schema.",
            props {
                string("table", "Current name")
                string("new_name", "New name")
                string("comment", "New comment")
                string("schema", "New schema; empty for the default one")
            },
            listOf("table"),
        ) { host, a -> host.change { ModelOps.updateTable(it, a.string("table"), a.optString("new_name"), a.optString("comment"), a.optString("schema")) } },
        Tool(
            "drop_tables", "Deletes tables or views with their relationships.",
            props { strings("tables", "Names") }, listOf("tables"), destructive = true,
        ) { host, a -> host.change { ModelOps.dropTables(it, a.strings("tables")) } },
        Tool(
            "add_columns", "Adds columns at the end of a table.",
            props { string("table", "Table name"); columns("New columns") }, listOf("table", "columns"),
        ) { host, a -> host.change { ModelOps.addColumns(it, a.string("table"), a.columnSpecs("columns")) } },
        Tool(
            "update_column", "Changes a column; only the given properties change. An empty default removes it, identity none removes it.",
            props {
                string("table", "Table name")
                string("column", "Current column name")
                string("new_name", "New name")
                string("type", "New type")
                boolean("not_null", "NOT NULL")
                boolean("primary_key", "Part of the primary key")
                boolean("unique", "Unique on its own")
                string("default", "Default as SQL; empty removes it")
                string("identity", "always, by_default, autoincrement or none")
                string("comment", "Comment")
            },
            listOf("table", "column"),
        ) { host, a ->
            host.change {
                ModelOps.updateColumn(
                    it, a.string("table"), a.string("column"),
                    ColumnChange(
                        newName = a.optString("new_name"), type = a.optString("type"), notNull = a.optBoolean("not_null"),
                        primaryKey = a.optBoolean("primary_key"), unique = a.optBoolean("unique"), default = a.optString("default"),
                        identity = a.optString("identity"), comment = a.optString("comment"),
                    ),
                )
            }
        },
        Tool(
            "drop_columns", "Deletes columns; indexes, constraints and foreign keys using them are cleaned up.",
            props { string("table", "Table name"); strings("columns", "Column names") }, listOf("table", "columns"), destructive = true,
        ) { host, a -> host.change { ModelOps.dropColumns(it, a.string("table"), a.strings("columns")) } },
        Tool(
            "add_relationship",
            "Foreign key from the child table to the parent table. Without columns, an FK column <parent>_<column> is created in the child " +
                "for each primary key column of the parent. With columns, existing child columns reference the given parent columns.",
            props {
                string("parent", "Referenced (parent) table")
                string("child", "Referencing (child) table")
                putJsonObject("columns") {
                    put("type", "array")
                    put("description", "Existing columns to use: child column and the parent column it references")
                    putJsonObject("items") {
                        put("type", "object")
                        putJsonObject("properties") { string("child", "Column in the child table"); string("parent", "Column in the parent table") }
                        putJsonArray("required") { add(JsonPrimitive("child")); add(JsonPrimitive("parent")) }
                    }
                }
                string("on_delete", "CASCADE, SET NULL, SET DEFAULT, RESTRICT or NO ACTION")
                string("on_update", "CASCADE, SET NULL, SET DEFAULT, RESTRICT or NO ACTION")
            },
            listOf("parent", "child"),
        ) { host, a ->
            val pairs = a.objects("columns")?.map { it.string("child") to it.string("parent") }
            host.change { ModelOps.addRelationship(it, a.string("parent"), a.string("child"), pairs, a.optString("on_delete"), a.optString("on_update")) }
        },
        Tool(
            "drop_relationship", "Deletes a relationship; FK columns it created go along, existing ones stay.",
            props {
                string("parent", "Parent table")
                string("child", "Child table")
                strings("child_columns", "FK columns in the child, to pick one of several relationships")
            },
            listOf("parent", "child"), destructive = true,
        ) { host, a -> host.change { ModelOps.dropRelationship(it, a.string("parent"), a.string("child"), a.optStrings("child_columns")) } },
        Tool(
            "add_index", "Creates an index on columns of a table.",
            props {
                string("table", "Table name")
                strings("columns", "Columns in order")
                boolean("unique", "Unique index")
                string("name", "Index name; default <table>_<columns>_idx")
                string("method", "Access method, e.g. btree, gin (PostgreSQL)")
                string("where", "Condition of a partial index, as SQL")
            },
            listOf("table", "columns"),
        ) { host, a ->
            host.change { ModelOps.addIndex(it, a.string("table"), a.strings("columns"), a.optBoolean("unique") ?: false, a.optString("name"), a.optString("method"), a.optString("where")) }
        },
        Tool(
            "drop_index", "Deletes an index of a table.",
            props { string("table", "Table name"); string("index", "Index name") }, listOf("table", "index"), destructive = true,
        ) { host, a -> host.change { ModelOps.dropIndex(it, a.string("table"), a.string("index")) } },
        Tool(
            "add_foreign_key_indexes", "Creates the missing indexes on foreign key columns that validate_model reports.",
            props {}, emptyList(),
        ) { host, _ -> host.change { ModelOps.addForeignKeyIndexes(it) } },
        Tool(
            "add_note", "Adds a note to the diagram, optionally connected to tables.",
            props { string("text", "Note text"); strings("attach_to", "Tables the note refers to") }, listOf("text"),
        ) { host, a -> host.change { ModelOps.addNote(it, a.string("text"), a.optStrings("attach_to").orEmpty()) } },
        Tool(
            "set_category", "Adds tables to a category (creating it when needed) or removes them from it.",
            props {
                string("category", "Category name")
                strings("tables", "Table names")
                boolean("remove", "Remove the tables instead of adding them")
            },
            listOf("category", "tables"),
        ) { host, a -> host.change { ModelOps.setCategory(it, a.string("category"), a.strings("tables"), a.optBoolean("remove") ?: false) } },
        Tool(
            "add_view", "Creates a view from a query; its columns follow from the query. It is placed below the existing content.",
            props {
                string("name", "View name")
                string("query", "The query after AS, e.g. SELECT id, email FROM customer")
                boolean("materialized", "Materialized view (where the database has them)")
                string("comment", "View comment")
                string("schema", "Schema, if the database has schemas and it is not the default one")
            },
            listOf("name", "query"),
        ) { host, a ->
            host.change { ModelOps.addView(it, a.string("name"), a.string("query"), a.optBoolean("materialized") ?: false, a.optString("comment") ?: "", a.optString("schema")) }
        },
        Tool(
            "update_view", "Changes the query or the materialized flag of a view (rename, comment, schema: update_table).",
            props {
                string("view", "View name")
                string("query", "New query")
                boolean("materialized", "Materialized view")
            },
            listOf("view"),
        ) { host, a -> host.change { ModelOps.updateView(it, a.string("view"), a.optString("query"), a.optBoolean("materialized")) } },
        Tool(
            "add_unique_constraint", "Creates a unique constraint over columns of a table (for one column, unique in add_columns/update_column is simpler).",
            props {
                string("table", "Table name")
                strings("columns", "Columns in order")
                string("name", "Constraint name; empty lets the database name it")
            },
            listOf("table", "columns"),
        ) { host, a -> host.change { ModelOps.addUniqueConstraint(it, a.string("table"), a.strings("columns"), a.optString("name")) } },
        Tool(
            "add_check_constraint", "Creates a check constraint with a condition as SQL, e.g. price >= 0.",
            props {
                string("table", "Table name")
                string("expression", "Condition as SQL")
                string("name", "Constraint name; empty lets the database name it")
            },
            listOf("table", "expression"),
        ) { host, a -> host.change { ModelOps.addCheckConstraint(it, a.string("table"), a.string("expression"), a.optString("name")) } },
        Tool(
            "drop_constraint", "Deletes a unique or check constraint: by name, or an unnamed one by its columns (unique) or expression (check).",
            props {
                string("table", "Table name")
                string("name", "Constraint name")
                strings("columns", "Columns of an unnamed unique constraint")
                string("expression", "Condition of an unnamed check constraint")
            },
            listOf("table"), destructive = true,
        ) { host, a -> host.change { ModelOps.dropConstraint(it, a.string("table"), a.optString("name"), a.optStrings("columns"), a.optString("expression")) } },
        Tool(
            "get_layout", "Positions and sizes of tables, views, notes and category areas (model coordinates, x to the right, y down).",
            props {}, emptyList(), readOnly = true,
        ) { host, _ -> host.read { layout(it) } },
        Tool(
            "move_elements", "Puts tables, views and notes at positions (top left corner, as get_layout gives them).",
            props {
                putJsonObject("positions") {
                    put("type", "array")
                    put("description", "Where each element goes")
                    putJsonObject("items") {
                        put("type", "object")
                        putJsonObject("properties") {
                            string("element", "Table or view name, or note <n> as get_layout numbers the notes")
                            integer("x", "Left edge")
                            integer("y", "Top edge")
                        }
                        putJsonArray("required") { add(JsonPrimitive("element")); add(JsonPrimitive("x")); add(JsonPrimitive("y")) }
                    }
                }
            },
            listOf("positions"),
        ) { host, a ->
            val positions = (a.objects("positions") ?: throw IllegalArgumentException("Missing argument \"positions\".")).map { Position(it.string("element"), it.int("x"), it.int("y")) }
            host.change { ModelOps.moveElements(it, positions) }
        },
        Tool(
            "auto_arrange", "Arranges the whole diagram anew: tables in layers along their foreign keys, unconnected tables and views to the right.",
            props {}, emptyList(),
        ) { host, _ -> host.change { OpResult(AutoArrange.arrange(it, sharedRenderer.style), "Arranged ${it.tables.size} table(s) and view(s).") } },
        Tool(
            "import_ddl",
            "Adds tables, views, indexes and foreign keys from SQL DDL (CREATE TABLE, CREATE INDEX, ALTER TABLE … ADD FOREIGN KEY, " +
                "COMMENT ON, CREATE VIEW) written for the model's database. Foreign keys may reference tables of the model; " +
                "tables that exist already are not changed. Statements that are not understood come back as warnings.",
            props { string("sql", "The DDL script") },
            listOf("sql"),
        ) { host, a ->
            host.change { d ->
                // the importer's warnings in English, whatever language the app shows
                val result = Texts.inBothLanguages { DdlImporter.import(a.string("sql"), d.database, existing = d.tables) }.second
                ModelOps.addImported(d, result.diagram, result.warnings)
            }
        },
    )

    /** Positions and sizes as the editor draws them. */
    private fun layout(d: Diagram): String = buildString {
        val layout = sharedRenderer.layout(d)
        fun box(r: org.jetbrains.skia.Rect) = "x=${r.left.roundToInt()} y=${r.top.roundToInt()} width=${r.width.roundToInt()} height=${r.height.roundToInt()}"
        appendLine("Tables and views:")
        d.tables.forEach { t -> layout.tables[t.id]?.let { appendLine("- ${t.schema?.let { s -> "$s." } ?: ""}${t.name}: ${box(it.rect)}") } }
        if (d.notes.isNotEmpty()) {
            appendLine("Notes:")
            d.notes.forEachIndexed { i, n -> layout.notes.firstOrNull { it.note.id == n.id }?.let { appendLine("- note ${i + 1} (${ModelOps.noteText(n.text)}): ${box(it.rect)}") } }
        }
        if (layout.categories.isNotEmpty()) {
            appendLine("Category areas:")
            layout.categories.forEach { appendLine("- ${it.category.name}: ${box(it.rect)}") }
        }
        layout.bounds?.let { append("Whole diagram: ${box(it)}") } ?: append("The diagram is empty.")
    }.trimEnd()
}
