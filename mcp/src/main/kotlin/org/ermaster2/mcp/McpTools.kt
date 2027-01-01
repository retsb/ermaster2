package org.ermaster2.mcp

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ContentBlock
import io.modelcontextprotocol.kotlin.sdk.types.ImageContent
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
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
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.edit.DatabaseConversion
import org.ermaster2.format.NativeFormat
import org.ermaster2.format.write
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import org.ermaster2.render.AutoArrange
import org.ermaster2.render.DiagramRenderer
import org.ermaster2.render.ImageExport
import org.ermaster2.render.svg
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.encoding.Base64
import kotlin.io.path.extension
import kotlin.math.roundToInt

/** The model an MCP server works on: the open diagram of the app (or a test double). */
interface ModelHost {
    /** Name of the open model, for the AI's orientation. */
    suspend fun name(): String

    suspend fun <T> read(block: (Diagram) -> T): T

    /** Applies a change and returns the report; throws [AiOpException] if the change is refused. */
    suspend fun change(block: (Diagram) -> OpResult): String

    /** The model's file, `null` while it has none (new or imported and not yet saved). */
    suspend fun file(): Path? = null
}

/** The tools of the MCP server: names, descriptions and input schemas, mapped to [ModelOps]. */
object McpTools {
    /** How to use the tools, for every server. */
    const val INSTRUCTIONS =
        "ERMaster2 is an ER diagram editor; these tools read and change an ER model, never a database. " +
            "Tables, columns and relationships are addressed by name (schema.table when names repeat across schemas). " +
            "Start with get_model to see the database and what exists. Write column types as the model's database spells " +
            "them (e.g. bigint, varchar(128), timestamptz for PostgreSQL). Several tables at once can come as DDL through " +
            "import_ddl. New elements are placed below the content; get_layout shows positions and sizes, move_elements " +
            "and auto_arrange lay them out, show_diagram shows the diagram as an image. Run validate_model after larger " +
            "changes. export_ddl and export_image write the DDL and the diagram to files."

    /** Part of the descriptions of `path`; the command line replaces it, paths there start in the current folder. */
    const val RELATIVE_PATHS = "relative paths start next to the model's file"

    /** Added by the server inside the app. */
    const val APP_INSTRUCTIONS =
        " The model is the one open in the app right now. Changes appear at once, highlighted, and the user keeps or " +
            "discards them; saving the file is up to the user."

    /**
     * MCP server with [tools] (default: the model tools) on [host]; [instructions] are added to the general ones.
     */
    fun server(host: ModelHost, version: String, tools: List<Tool> = McpTools.tools, instructions: String = INSTRUCTIONS + APP_INSTRUCTIONS): Server {
        val server = Server(
            Implementation(name = "ermaster2", version = version, title = "ERMaster2"),
            ServerOptions(capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = false))),
            instructions = instructions,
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
                    CallToolResult(tool.content(host, Args(args)))
                } catch (e: AiOpException) {
                    CallToolResult(listOf(TextContent(e.message ?: "Refused.")), isError = true)
                } catch (e: IllegalArgumentException) {
                    CallToolResult(listOf(TextContent(e.message ?: "Invalid arguments.")), isError = true)
                }
            }
        }
        return server
    }

    open class Tool(
        val name: String,
        val description: String,
        val properties: JsonObject,
        val required: List<String>,
        val readOnly: Boolean = false,
        val destructive: Boolean = false,
        run: suspend (ModelHost, Args) -> String,
    ) {
        val run: suspend (ModelHost, Args) -> String = { host, args -> drawing { run(host, args) } }

        /** What the call answers: the text of [run]; tools that answer with an image override it. */
        open suspend fun content(host: ModelHost, args: Args): List<ContentBlock> = listOf(TextContent(run(host, args)))
    }

    /** Arguments of a call, with messages the AI understands when one is missing or of the wrong kind. */
    class Args(private val json: JsonObject) {
        fun string(name: String): String = optString(name) ?: throw IllegalArgumentException("Missing argument \"$name\".")
        fun optString(name: String): String? = (json[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
        fun optBoolean(name: String): Boolean? = (json[name] as? JsonPrimitive)?.booleanOrNull
        fun optNumber(name: String): Double? = (json[name] as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.let {
            it.content.toDoubleOrNull() ?: throw IllegalArgumentException("\"$name\" must be a number.")
        }
        fun int(name: String): Int = (json[name] as? JsonPrimitive)?.takeIf { !it.isString }?.let { it.intOrNull ?: it.content.toDoubleOrNull()?.roundToInt() }
            ?: throw IllegalArgumentException("Missing argument \"$name\" (number).")
        fun strings(name: String): List<String> = optStrings(name) ?: throw IllegalArgumentException("Missing argument \"$name\" (array of strings).")
        fun optStrings(name: String): List<String>? = (json[name] as? JsonArray)?.map {
            (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: throw IllegalArgumentException("\"$name\" must be an array of strings.")
        }

        /** An object of whole numbers, e.g. `{"text": 2}`; empty when missing. */
        fun intMap(name: String): Map<String, Int> {
            val value = json[name] ?: return emptyMap()
            val obj = value as? JsonObject ?: throw IllegalArgumentException("\"$name\" must be an object of numbers, e.g. {\"text\": 1}.")
            return obj.mapValues { (key, v) ->
                (v as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull ?: throw IllegalArgumentException("\"$name\": \"$key\" must be a whole number.")
            }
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

    private fun JsonObjectBuilder.number(name: String, description: String) =
        putJsonObject(name) { put("type", "number"); put("description", description) }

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

    private const val SECURITY_INVOKER = "PostgreSQL: reads with the rights of who uses the view, so that row-level security of its tables applies; otherwise with those of its owner"

    /** The options of the SQL export, as tool arguments (snake case) → [DdlOptions] field. */
    private val ddlOptionArguments = listOf(
        Triple("drop_tables", "dropTables", "Drop tables and views first (DROP … IF EXISTS)"),
        Triple("create_schemas", "createSchemas", "CREATE SCHEMA for the schemas in use"),
        Triple("extensions", "extensions", "CREATE EXTENSION for the extensions the model uses"),
        Triple("foreign_keys", "foreignKeys", "Foreign keys"),
        Triple("indexes", "indexes", "Indexes"),
        Triple("comments", "comments", "Comments"),
        Triple("serial_as_identity", "serialAsIdentity", "Write serial types as GENERATED BY DEFAULT AS IDENTITY"),
        Triple("own_sql", "ownSql", "The model's own SQL (functions, types, grants …)"),
    )

    val tools: List<Tool> = listOf(
        Tool(
            "get_model", "Overview of the open model: database, tables with columns, views, relationships, categories. Start here; describe_table shows one table in full, with its indexes and constraints.",
            props {}, emptyList(), readOnly = true,
        ) { host, _ -> "Model: ${host.name()}\n" + host.read { ModelOps.summary(it) } },
        Tool(
            "describe_table", "Everything about one table or view: columns, keys, indexes, constraints, row-level security, relationships. Gives the names that update_column, drop_index, drop_constraint and others ask for.",
            props { string("table", "Table or view name") }, listOf("table"), readOnly = true,
        ) { host, a -> host.read { ModelOps.describeTable(it, a.string("table")) } },
        Tool(
            "validate_model", "Checks the model by the rules of its database (types, names, keys), without connecting to one; lists errors, warnings and hints. Use it after a series of changes. Changes nothing.",
            props {}, emptyList(), readOnly = true,
        ) { host, _ -> host.read { ModelOps.validate(it) } },
        Tool(
            "compare_model",
            "What changed in the schema since an older version of the model, another .erm2 file (e.g. one saved from Git): tables, columns, keys, indexes, " +
                "constraints, relationships, views, policies, extensions and own SQL that were added (+), removed (-) or changed (~). " +
                "Positions, colors, notes, categories and export options are not compared. Nothing is changed.",
            props { string("path", "Path of the older .erm2 file; $RELATIVE_PATHS") }, listOf("path"), readOnly = true,
        ) { host, a ->
            withOlder(host, a.string("path")) { old, problems, d -> (if (problems == null) "" else "$problems\n") + ModelOps.compare(old, d) }
        },
        Tool(
            "generate_migration",
            "SQL script that changes a database from an older version of the model, another .erm2 file (e.g. one saved from Git), to this one. " +
                "A draft to review: it assumes the database matches the older version, statements that delete data or may change it are comments (-- ), " +
                "and what has to be done by hand is named in comments. Nothing is changed or executed. compare_model shows the differences.",
            props { string("path", "Path of the older .erm2 file; $RELATIVE_PATHS") }, listOf("path"), readOnly = true,
        ) { host, a ->
            withOlder(host, a.string("path")) { old, problems, d -> (if (problems == null) "" else "-- ${problems.replace(Regex("\\s*[\r\n]\\s*"), " ")}\n") + ModelOps.migration(old, d) }
        },
        Tool(
            "generate_ddl",
            "SQL DDL (CREATE TABLE …) of the whole model for its database, with the SQL export options stored in the model (get_model names those that differ from the default). " +
                "To save it to a file, use export_ddl instead of copying the text.",
            props { ddlOptions() }, emptyList(), readOnly = true,
        ) { host, a -> host.read { ModelOps.ddl(it, a.ddlOptions(it)) } },
        Tool(
            "export_ddl",
            "Writes the SQL DDL of the whole model to a file, like File → Export → SQL in the app; answers with the path " +
                "and the size. Options as for generate_ddl.",
            props {
                string("path", "Path of the .sql file; $RELATIVE_PATHS. Default: " +
                    "<model name>.sql next to the model's file (needed when the model has no file yet)")
                boolean("overwrite", "Replace an existing file at path")
                ddlOptions()
            },
            emptyList(),
        ) { host, a ->
            val sql = host.read { d -> ModelOps.ddl(d, a.ddlOptions(d)) }
            val file = target(host, a, "sql", setOf("sql", "ddl"))
            write(file, sql.encodeToByteArray())
            "Wrote the DDL (${sql.lines().size} lines) to $file."
        },
        object : Tool(
            "show_diagram",
            "The diagram as a PNG image, as the app draws it, to look at it (e.g. to check the layout after auto_arrange " +
                "or move_elements). Large diagrams are scaled down to at most $MAX_SHOWN_PIXELS pixels on the longer side.",
            props { number("scale", "Scale factor, 0.1 to 2 (default 1)") }, emptyList(), readOnly = true,
            run = { _, _ -> error("answers with an image") },
        ) {
            override suspend fun content(host: ModelHost, args: Args): List<ContentBlock> = drawing {
                val requested = args.optNumber("scale")?.also { require(it in 0.1..2.0) { "\"scale\" must be between 0.1 and 2." } } ?: 1.0
                val (png, size) = host.read { d ->
                    val bounds = renderer.layout(d).bounds
                    val longer = ((bounds?.let { maxOf(it.width, it.height) } ?: 1f) + 40f) * requested.toFloat()
                    val scale = requested.toFloat() * minOf(1f, MAX_SHOWN_PIXELS / longer)
                    ImageExport.png(d, scale, renderer) to scale
                }
                val note = if (size < requested.toFloat()) " (scaled down to ${"%.2f".format(java.util.Locale.ROOT, size)} to fit)" else ""
                listOf(TextContent("The diagram at scale ${"%.2f".format(java.util.Locale.ROOT, size)}$note."), ImageContent(Base64.encode(png), "image/png"))
            }
        },
        Tool(
            "export_image",
            "Writes the diagram as an image file, like File → Export → Image in the app: PNG or SVG, by the file's extension; " +
                "answers with the path and the size. For documents and for sharing. An existing file is refused unless overwrite is set.",
            props {
                string("path", "Path of the .png or .svg file; $RELATIVE_PATHS. Default: " +
                    "<model name>.png next to the model's file (needed when the model has no file yet)")
                number("scale", "Scale factor for PNG, 0.1 to 4 (default 2, as in the app); SVG has no scale")
                boolean("overwrite", "Replace an existing file at path")
            },
            emptyList(),
        ) { host, a ->
            val scale = a.optNumber("scale")?.also { require(it in 0.1..4.0) { "\"scale\" must be between 0.1 and 4." } } ?: 2.0
            val file = target(host, a, "png", setOf("png", "svg"))
            val svg = file.extension.equals("svg", ignoreCase = true)
            val bytes = host.read { d -> if (svg) ImageExport.svg(d, renderer) else ImageExport.png(d, scale.toFloat(), renderer) }
            write(file, bytes)
            "Wrote the diagram as ${if (svg) "SVG" else "PNG at scale $scale"} (${bytes.size} bytes) to $file."
        },
        Tool(
            "add_table",
            "Creates a table with columns in the model; it is placed below the existing content. Refused if its schema has a table or view of that name (add_columns extends it). " +
                "Foreign keys come afterwards with add_relationship; several tables at once can come through import_ddl.",
            props {
                string("name", "Table name")
                columns("Columns in order")
                string("comment", "Table comment")
                string("schema", "Schema, if the database has schemas and it is not the default one")
            },
            listOf("name", "columns"),
        ) { host, a -> host.change { ModelOps.addTable(it, a.string("name"), a.columnSpecs("columns"), a.optString("comment") ?: "", a.optString("schema")) } },
        Tool(
            "update_table",
            "Renames a table or view of the model, or changes its comment or schema; what is not given stays. Relationships, indexes and constraints stay attached under their own names; " +
                "SQL text that contains the old name (views, conditions, own SQL) has to be changed. Refused if the name is taken in the schema. For columns use update_column, for the query of a view update_view.",
            props {
                string("table", "Current name")
                string("new_name", "New name")
                string("comment", "New comment")
                string("schema", "New schema; empty for the default one")
            },
            listOf("table"),
        ) { host, a -> host.change { ModelOps.updateTable(it, a.string("table"), a.optString("new_name"), a.optString("comment"), a.optString("schema")) } },
        Tool(
            "set_default_schema",
            "Sets the default schema of the model, for databases with schemas. Tables and views without a schema of their own are in it and move along; " +
                "the DDL qualifies them with it. Without a default schema they are written unqualified and go into the connection's current schema. " +
                "Refused if the database has no schemas or a name would exist twice.",
            props { string("schema", "Default schema; empty for none") },
            listOf("schema"),
        ) { host, a -> host.change { ModelOps.setDefaultSchema(it, a.string("schema")) } },
        Tool(
            "set_extensions",
            "Sets the extensions the DDL creates (PostgreSQL CREATE EXTENSION), as a complete list. Needed only for those it cannot find itself by the " +
                "column types and indexes that use them, e.g. postgis; get_model lists both. Refused for databases without extensions.",
            props { strings("extensions", "Names of the extensions; empty for none") },
            listOf("extensions"),
        ) { host, a -> host.change { ModelOps.setExtensions(it, a.strings("extensions")) } },
        Tool(
            "get_own_sql",
            "Shows the model's own SQL: named blocks with functions, types, triggers, grants and whatever else the model does not represent, which the DDL contains as they are. " +
                "Each block comes with its name, its position in the script (before_tables, before_views, at_end) and its full text, in the order of the script. " +
                "Use it before set_own_sql changes a block; for the whole script use generate_ddl. An unknown name is refused with a list of the blocks.",
            props { string("name", "Name of one block, upper and lower case do not matter (default: all blocks)") }, emptyList(), readOnly = true,
        ) { host, a -> host.read { ModelOps.ownSql(it, a.optString("name")) } },
        Tool(
            "set_own_sql",
            "Creates or changes a named block of the model's own SQL, written unchanged into the DDL. Only for what the model does not represent (functions, types, " +
                "triggers, roles, grants); tables, indexes and views have tools of their own. Do not put passwords into it.",
            props {
                string("name", "Name of the block, e.g. of the function it creates")
                string("sql", "The SQL as a script for the database's command line client, with its terminators (;, for PL/SQL a line with /, for MySQL routines DELIMITER); no GO for SQL Server")
                string("position", "before_tables (default; types, sequences, functions tables need), before_views (functions that read tables) or at_end (triggers, grants)")
                string("new_name", "Renames the block")
                string("before", "Places the block before this one of the same position")
            },
            listOf("name"),
        ) { host, a -> host.change { ModelOps.setOwnSql(it, a.string("name"), a.optString("sql"), a.optString("position"), a.optString("new_name"), a.optString("before")) } },
        Tool(
            "delete_own_sql",
            "Deletes named blocks of the model's own SQL (functions, types, triggers, grants …), so that the DDL no longer creates what they contain. Only whole blocks; to change the text " +
                "of one use set_own_sql. Tables, columns, views and other blocks that use a deleted function or type stay as they are and may need a change. " +
                "If one name is unknown, nothing is deleted, and the answer lists the blocks there are. A database is not touched.",
            props { strings("names", "Names of the blocks, as get_own_sql shows them; upper and lower case do not matter") }, listOf("names"), destructive = true,
        ) { host, a -> host.change { ModelOps.deleteOwnSql(it, a.strings("names")) } },
        Tool(
            "drop_tables",
            "Deletes tables or views from the model, with their indexes, constraints and relationships. Foreign key columns that a relationship created in other tables go along unless another one uses them, " +
                "existing columns stay; views that read from a deleted table stay and need a new query. If one name is unknown, nothing is deleted. For parts of a table use drop_columns, drop_index or drop_constraint.",
            props { strings("tables", "Names of tables or views") }, listOf("tables"), destructive = true,
        ) { host, a -> host.change { ModelOps.dropTables(it, a.strings("tables")) } },
        Tool(
            "add_columns",
            "Adds new columns at the end of a table of the model. Refused if a column of that name exists (change it with update_column) or for a view, whose columns follow from its query. " +
                "For a foreign key to a primary key, add_relationship creates the columns itself.",
            props { string("table", "Table name"); columns("New columns") }, listOf("table", "columns"),
        ) { host, a -> host.change { ModelOps.addColumns(it, a.string("table"), a.columnSpecs("columns")) } },
        Tool(
            "update_column", "Changes a column of a table; only the given properties change. An empty default removes it, identity none removes it. " +
                "Keys, indexes and relationships follow a new name, SQL text (views, conditions) does not; foreign key columns that reference the column keep their type: change them too. For a view only the comment can be changed, and the type where the query does not reveal it (update_view).",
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
            "drop_columns", "Deletes columns of a table. Indexes, unique constraints and foreign keys lose these columns and are deleted when none is left; the foreign key columns of other tables that referenced them stay. " +
                "SQL text that names them (check constraints, index conditions, policies, views, own SQL) stays and has to be changed. Refused for a view.",
            props { string("table", "Table name"); strings("columns", "Column names") }, listOf("table", "columns"), destructive = true,
        ) { host, a -> host.change { ModelOps.dropColumns(it, a.string("table"), a.strings("columns")) } },
        Tool(
            "add_relationship",
            "Foreign key from the child table to the parent table. Without columns, an FK column <parent>_<column> is created in the child " +
                "for each primary key column of the parent. With columns, existing child columns reference the given parent columns. " +
                "Refused for views and, without columns, if the parent has no primary key. If a column name is taken, the new one gets a number: <parent>2_<column>; a table that references itself gets parent_<column>.",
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
            "drop_relationship", "Deletes a relationship (foreign key) between two tables, which stay; FK columns it created go along unless another one uses them, existing ones stay. Refused if several match, with a list of their FK columns to pick one.",
            props {
                string("parent", "Parent table")
                string("child", "Child table")
                strings("child_columns", "FK columns in the child, to pick one of several relationships")
            },
            listOf("parent", "child"), destructive = true,
        ) { host, a -> host.change { ModelOps.dropRelationship(it, a.string("parent"), a.string("child"), a.optStrings("child_columns")) } },
        Tool(
            "add_index",
            "Creates an index on columns of a table of the model, for faster queries; order matters. For a rule that values are unique use add_unique_constraint; " +
                "for all foreign keys without an index use add_foreign_key_indexes. If the name is taken, it gets a number. To change an index, drop it and create it anew.",
            props {
                string("table", "Table name")
                strings("columns", "Columns in order")
                boolean("unique", "Unique index")
                string("name", "Index name; default <table>_<columns>_idx")
                string("method", "Access method, e.g. btree, gin (PostgreSQL)")
                string("where", "Condition of a partial index, as SQL (PostgreSQL, SQLite, SQL Server; the others ignore it)")
            },
            listOf("table", "columns"),
        ) { host, a ->
            host.change { ModelOps.addIndex(it, a.string("table"), a.strings("columns"), a.optBoolean("unique") ?: false, a.optString("name"), a.optString("method"), a.optString("where")) }
        },
        Tool(
            "drop_index",
            "Deletes an index from a table of the model; the columns stay. Refused if the table has no index of that name, with a list of its indexes. " +
                "Not for unique constraints (drop_constraint) and the primary key (update_column).",
            props { string("table", "Table name"); string("index", "Index name, as describe_table shows it; upper and lower case do not matter") }, listOf("table", "index"), destructive = true,
        ) { host, a -> host.change { ModelOps.dropIndex(it, a.string("table"), a.string("index")) } },
        Tool(
            "add_foreign_key_indexes", "Creates the missing indexes on foreign key columns, of all tables, that validate_model reports. For a single one use add_index.",
            props {}, emptyList(),
        ) { host, _ -> host.change { ModelOps.addForeignKeyIndexes(it) } },
        Tool(
            "add_note",
            "Adds a note to the diagram, optionally connected to tables. For the reader of the diagram only: it is not part of the DDL; what belongs into the database is a comment (update_table, update_column). " +
                "It is placed below the content, move_elements moves it; its text can only be changed in the app.",
            props { string("text", "Note text, may have several lines"); strings("attach_to", "Tables or views a line leads to; refused if one does not exist") }, listOf("text"),
        ) { host, a -> host.change { ModelOps.addNote(it, a.string("text"), a.optStrings("attach_to").orEmpty()) } },
        Tool(
            "set_category", "Adds tables to a category (creating it when needed) or removes them from it. A category groups tables by topic as a named area in the diagram and has no effect on the DDL.",
            props {
                string("category", "Category name")
                strings("tables", "Table names")
                boolean("remove", "Remove the tables instead of adding them")
            },
            listOf("category", "tables"),
        ) { host, a -> host.change { ModelOps.setCategory(it, a.string("category"), a.strings("tables"), a.optBoolean("remove") ?: false) } },
        Tool(
            "add_view", "Creates a view in the model from a query; its columns follow from the query; describe_table shows them, none if it cannot be analyzed. " +
                "Refused if its schema has a table or view of that name; to change a view use update_view. The query is written into the DDL as it is. The view is placed below the existing content.",
            props {
                string("name", "View name")
                string("query", "The query after AS, e.g. SELECT id, email FROM customer")
                boolean("materialized", "Materialized view (where the database has them)")
                string("comment", "View comment")
                string("schema", "Schema, if the database has schemas and it is not the default one")
                boolean("security_invoker", SECURITY_INVOKER)
            },
            listOf("name", "query"),
        ) { host, a ->
            host.change { ModelOps.addView(it, a.string("name"), a.string("query"), a.optBoolean("materialized") ?: false, a.optString("comment") ?: "", a.optString("schema"), a.optBoolean("security_invoker") ?: false) }
        },
        Tool(
            "update_view", "Changes the query or the flags of an existing view; what is not given stays. A new query also gives the view its columns; the old ones stay if it cannot be analyzed, so look at them with describe_table. Rename, comment and schema: update_table. Refused for a table.",
            props {
                string("view", "View name")
                string("query", "New query")
                boolean("materialized", "Materialized view")
                boolean("security_invoker", SECURITY_INVOKER)
            },
            listOf("view"),
        ) { host, a -> host.change { ModelOps.updateView(it, a.string("view"), a.optString("query"), a.optBoolean("materialized"), a.optBoolean("security_invoker")) } },
        Tool(
            "set_row_security", "Turns row-level security of a table on or off (PostgreSQL). When it is on, rows are only accessible as far as a policy (set_policy) allows. Refused for views and other databases.",
            props {
                string("table", "Table name")
                boolean("enabled", "ENABLE ROW LEVEL SECURITY")
                boolean("forced", "FORCE ROW LEVEL SECURITY: also for the owner of the table")
            },
            listOf("table"),
        ) { host, a -> host.change { ModelOps.setRowSecurity(it, a.string("table"), a.optBoolean("enabled"), a.optBoolean("forced")) } },
        Tool(
            "set_policy", "Creates or changes a policy of row-level security (PostgreSQL); only the given properties change. The first policy of a table turns row-level security on. Refused for views and other databases.",
            props {
                string("table", "Table name")
                string("name", "Name of the policy")
                string("command", "all (default), select, insert, update or delete")
                strings("roles", "Roles it applies to, also current_user; empty: everyone (PUBLIC)")
                boolean("restrictive", "RESTRICTIVE: has to be fulfilled besides the others; default: one permissive policy is enough")
                string("using", "USING: condition for existing rows as SQL, e.g. tenant_id = current_tenant(); not for insert")
                string("check", "WITH CHECK: condition for new rows as SQL (default: that of using); not for select and delete")
                string("comment", "Comment")
                string("new_name", "Renames the policy")
            },
            listOf("table", "name"),
        ) { host, a ->
            host.change {
                ModelOps.setPolicy(
                    it, a.string("table"), a.string("name"), a.optString("command"), a.optStrings("roles"), a.optBoolean("restrictive"),
                    a.optString("using"), a.optString("check"), a.optString("comment"), a.optString("new_name"),
                )
            }
        },
        Tool(
            "delete_policy",
            "Deletes a policy of row-level security from a table (PostgreSQL). Whether row-level security is on stays as it is: if it is and no policy is left, PostgreSQL shows no rows " +
                "to anyone it applies to; set_row_security turns it off. To change a policy use set_policy. An unknown name is refused with a list of the table's policies.",
            props { string("table", "Table name"); string("name", "Name of the policy, exactly as describe_table shows it") }, listOf("table", "name"), destructive = true,
        ) { host, a -> host.change { ModelOps.dropPolicy(it, a.string("table"), a.string("name")) } },
        Tool(
            "add_unique_constraint", "Creates a unique constraint over columns of a table (for one column, unique in add_columns/update_column is simpler). Refused if these columns have one already.",
            props {
                string("table", "Table name")
                strings("columns", "Columns in order")
                string("name", "Constraint name; empty lets the database name it")
            },
            listOf("table", "columns"),
        ) { host, a -> host.change { ModelOps.addUniqueConstraint(it, a.string("table"), a.strings("columns"), a.optString("name")) } },
        Tool(
            "add_check_constraint",
            "Creates a check constraint, a condition every row has to fulfil, e.g. price >= 0. It may use several columns of the table. The condition is written into the DDL without a check of its SQL. " +
                "For NOT NULL and unique columns use update_column. To change a constraint, drop it (drop_constraint) and create it anew.",
            props {
                string("table", "Table name")
                string("expression", "Condition as SQL, without CHECK")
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
            "get_layout", "Positions and sizes of tables, views, notes and category areas as text, one line each: name, x, y, width, height (model coordinates, x to the right, y down), and of the whole diagram. " +
                "Use it before move_elements; to see the diagram use show_diagram.",
            props {}, emptyList(), readOnly = true,
        ) { host, _ -> host.read { layout(it) } },
        Tool(
            "move_elements", "Puts tables, views and notes at positions (top left corner, as get_layout gives them); the others stay. Overlaps are not prevented: check with get_layout or show_diagram. " +
                "To lay out the whole diagram use auto_arrange.",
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
            "auto_arrange", "Arranges the whole diagram anew: tables in layers along their foreign keys, unconnected tables and views to the right. Replaces the positions of all tables and views and the course of the lines; notes stay where they are. To move single elements use move_elements.",
            props {}, emptyList(),
        ) { host, _ -> host.change { OpResult(AutoArrange.arrange(it, renderer.style), "Arranged ${it.tables.size} table(s) and view(s).") } },
        Tool(
            "convert_model",
            "Saves a copy of the model for another database as a new .erm2 file; the open model stays unchanged. Column types, " +
                "key generation and names are translated, what the target database lacks is removed, SQL text is kept and listed " +
                "for checking. The answer is the report and the choices: rules where several types make sense, with numbered " +
                "options (the one used is marked); pass choices to pick others. Call it with dry_run first to see the report.",
            props {
                putJsonObject("database") {
                    put("type", "string")
                    put("description", "Target database")
                    putJsonArray("enum") { Database.entries.forEach { add(JsonPrimitive(it.id)) } }
                }
                string("path", "Path of the new .erm2 file; $RELATIVE_PATHS. Default: " +
                    "<model name>-<database>.erm2 next to the model's file (needed when the model has no file yet)")
                putJsonObject("choices") {
                    put("type", "object")
                    put("description", "Rule → option number, as the report lists them, e.g. {\"text\": 2, \"timestamptz\": 1}")
                    putJsonObject("additionalProperties") { put("type", "integer") }
                }
                boolean("dry_run", "Only report, write nothing")
                boolean("overwrite", "Replace an existing file at path")
            },
            listOf("database"),
        ) { host, a -> convert(host, a) },
        Tool(
            "import_ddl",
            "Adds tables, views, indexes, foreign keys and row-level security from SQL DDL (CREATE TABLE, CREATE INDEX, ALTER TABLE … ADD FOREIGN KEY, " +
                "COMMENT ON, CREATE VIEW) written for the model's database. Foreign keys may reference tables of the model; " +
                "tables that exist already are not changed. Functions, types, sequences, triggers, roles and grants become own SQL (get_own_sql). " +
                "Statements that are not understood come back as warnings.",
            props { string("sql", "The DDL script") },
            listOf("sql"),
        ) { host, a ->
            host.change { d ->
                // the importer's warnings in English, whatever language the app shows
                val result = Texts.inLanguage(Language.ENGLISH) { DdlImporter.import(a.string("sql"), d.database, existing = d.tables, defaultSchema = d.defaultSchema) }
                ModelOps.addImported(d, result.diagram, result.warnings)
            }
        },
    )

    /** Longer side of [show_diagram]'s image: enough to read the names, small enough for an AI's context. */
    const val MAX_SHOWN_PIXELS = 2000f

    private fun JsonObjectBuilder.ddlOptions() = ddlOptionArguments.forEach { (arg, _, description) ->
        boolean(arg, "$description; only where the model's database offers it (default: the option stored in the model; a value given here is not stored)")
    }

    /** The model's export options with those of the call; an option the model's database does not offer is refused with the offered ones. */
    private fun Args.ddlOptions(d: Diagram): DdlOptions {
        val offered = DialectConfig.of(d.database).export.options
        var o = d.exportOptions
        ddlOptionArguments.forEach { (arg, key, _) ->
            val value = optBoolean(arg) ?: return@forEach
            if (key !in offered) {
                val names = ddlOptionArguments.filter { it.second in offered }.joinToString { it.first }
                throw AiOpException("${DialectConfig.of(d.database).name} offers no \"$arg\"; its options: $names.")
            }
            o = when (key) {
                "dropTables" -> o.copy(dropTables = value)
                "createSchemas" -> o.copy(createSchemas = value)
                "extensions" -> o.copy(extensions = value)
                "foreignKeys" -> o.copy(foreignKeys = value)
                "indexes" -> o.copy(indexes = value)
                "comments" -> o.copy(comments = value)
                "ownSql" -> o.copy(ownSql = value)
                else -> o.copy(serialAsIdentity = value)
            }
        }
        return o
    }

    /**
     * The file an export writes: `path` (relative to the model's folder) or `<model name>.<extension>` next to the
     * model's file; only the [allowed] extensions, never the model itself or a link, an existing file only with `overwrite`.
     */
    private suspend fun target(host: ModelHost, a: Args, extension: String, allowed: Set<String>): Path {
        val modelFile = host.file()?.toAbsolutePath()?.normalize()
        val file = (a.optString("path")?.trim()?.ifEmpty { null }?.let { p -> modelFile?.parent?.resolve(p) ?: Path.of(p) }
            ?: modelFile?.resolveSibling(modelFile.fileName.toString().substringBeforeLast('.') + ".$extension")
            ?: throw AiOpException("The model has no file yet; give path for the file."))
            .toAbsolutePath().normalize()
        if (allowed.none { file.extension.equals(it, ignoreCase = true) }) {
            throw AiOpException("The file must end in " + allowed.joinToString(" or ") { ".$it" } + ": $file")
        }
        if (Files.isSymbolicLink(file)) throw AiOpException("$file is a symbolic link; give the path of a plain file.")
        if (Files.isDirectory(file)) throw AiOpException("$file is a folder; give the path of a file.")
        if (Files.exists(file) && a.optBoolean("overwrite") != true) throw AiOpException("$file exists already; pass overwrite: true or another path.")
        return file
    }

    private fun write(file: Path, bytes: ByteArray) {
        file.parent?.let { Files.createDirectories(it) }
        Files.write(file, bytes)
    }

    /** [answer] from the older version in the file [path], what was repaired in it, and the model. */
    private suspend fun withOlder(host: ModelHost, path: String, answer: (Diagram, String?, Diagram) -> String): String {
        val file = (host.file()?.toAbsolutePath()?.normalize()?.parent?.resolve(path) ?: Path.of(path)).toAbsolutePath().normalize()
        // all of it on the host's thread (the UI thread in the app): checking the file and its messages switch the language
        return host.read { d ->
            val old = Texts.inLanguage(Language.ENGLISH) { FileHost.load(file) }
            val problems = Texts.inLanguage(Language.ENGLISH) { old.problems.map { it.message } }
            answer(old.diagram, if (problems.isEmpty()) null else "Repaired on loading $file: ${problems.joinToString("; ")}.", d)
        }
    }

    private suspend fun convert(host: ModelHost, a: Args): String {
        val id = a.string("database").trim().lowercase()
        val target = Database.ofId(id)
            ?: throw IllegalArgumentException("Unknown database \"$id\"; use one of " + Database.entries.joinToString(", ") { it.id } + ".")
        val name = DialectConfig.of(target).name
        val choices = a.intMap("choices")
        // on the host's thread (the UI thread in the app), where the report's language may be switched
        val result = host.read { diagram ->
            if (diagram.database == target) throw AiOpException("The model is already for $name; pick another database.")
            Texts.inLanguage(Language.ENGLISH) { DatabaseConversion.convert(diagram, target, choices) }
        }
        val report = listOfNotNull(ignoredChoices(result, choices), conversionReport(result)).joinToString("\n")
        if (a.optBoolean("dry_run") == true) return "Dry run for $name, nothing written.\n$report"
        val modelFile = host.file()?.toAbsolutePath()?.normalize()
        val file = (a.optString("path")?.let { p -> modelFile?.parent?.resolve(p) ?: Path.of(p) }
            ?: modelFile?.resolveSibling(NativeFormat.fileNameFor(modelFile.fileName.toString(), target))
            ?: throw AiOpException("The model has no file yet; give path for the new file."))
            .toAbsolutePath().normalize()
        if (!file.extension.equals(NativeFormat.EXTENSION, ignoreCase = true)) throw AiOpException("The new file must end in .${NativeFormat.EXTENSION}: $file")
        if (file == modelFile || (modelFile != null && Files.exists(file) && Files.exists(modelFile) && Files.isSameFile(file, modelFile))) {
            throw AiOpException("The model for $name needs a file of its own; $file is the open model.")
        }
        // the extension check is about the link's name; writing would replace the file it points to
        if (Files.isSymbolicLink(file)) throw AiOpException("$file is a symbolic link; give the path of a plain file.")
        if (Files.exists(file) && a.optBoolean("overwrite") != true) throw AiOpException("$file exists already; pass overwrite: true or another path.")
        file.parent?.let { Files.createDirectories(it) }
        NativeFormat.write(result.diagram, file)
        return "Saved the model for $name to $file; the open model is unchanged.\n$report"
    }

    /** Choices that match no rule or option of [result]: named, so that a typo does not silently take the default. */
    private fun ignoredChoices(result: DatabaseConversion.Result, choices: Map<String, Int>): String? {
        val rules = result.rules.associateBy { it.key }
        val ignored = choices.mapNotNull { (key, value) ->
            val rule = rules[key]
            when {
                rule == null -> "$key (no such rule)"
                value !in rule.options.indices -> "$key: $value (options 0 to ${rule.options.size - 1})"
                else -> null
            }
        }
        if (ignored.isEmpty()) return null
        val known = if (rules.isEmpty()) "this conversion has no rules" else "rules: " + rules.keys.joinToString()
        return "Ignored choices: ${ignored.joinToString("; ")}; $known."
    }

    /** The report of a conversion: choices with numbered options, then errors, things to check, removed and changed. */
    private fun conversionReport(result: DatabaseConversion.Result): String = buildString {
        if (result.rules.isNotEmpty()) {
            appendLine("Choices (pass \"choices\": {rule: number} to change them; * = used):")
            result.rules.forEach { r ->
                val options = r.options.mapIndexed { i, o -> "$i = ${o.type}${o.note?.let { " ($it)" } ?: ""}${if (i == r.chosen) " *" else ""}" }
                appendLine("- ${r.key}: ${r.label}, ${r.columns} column(s): ${options.joinToString("; ")}")
            }
        }
        val errors = result.issues.filter { it.isError }.map { it.message }
        val groups = listOf(
            "Errors in the result" to errors,
            "Please check" to result.notes.filter { it.kind == DatabaseConversion.NoteKind.CHECK }.map { it.message },
            "Removed" to result.notes.filter { it.kind == DatabaseConversion.NoteKind.REMOVED }.map { it.message },
            "Changed" to result.notes.filter { it.kind == DatabaseConversion.NoteKind.CHANGED }.map { it.message },
        ).filter { it.second.isNotEmpty() }
        if (groups.isEmpty()) appendLine("Nothing is lost or changed beyond the type names.")
        groups.forEach { (title, lines) ->
            appendLine("$title (${lines.size}):")
            lines.forEach { appendLine("- $it") }
        }
    }.trimEnd()

    /** Runs [block]; without the system's graphics libraries (a server, a container) it refuses and names what is missing (#207). */
    internal inline fun <T> drawing(block: () -> T): T =
        try {
            block()
        } catch (e: LinkageError) {
            throw AiOpException(missingLibrary(e) ?: throw e)
        }

    /** Why Skiko's library could not be loaded the first time: later Java only says that the class is not there. */
    @Volatile
    internal var loadError: String? = null

    /** What to say about [error] if Skiko's library could not be loaded. */
    internal fun missingLibrary(error: LinkageError): String? {
        val messages = generateSequence<Throwable>(error) { it.cause }.take(10).mapNotNull { it.message }.toList()
        if (messages.none { "skiko" in it || "org.jetbrains.ski" in it }) return null
        // Skiko's own exception comes first and only says that loading failed; the reason is in its cause
        val reason = loadError ?: messages.last().also { loadError = it }
        val library = MISSING_LIBRARY.find(reason)?.groupValues?.get(1)
        if (library == null) return "The diagram cannot be drawn, the graphics library cannot be loaded: $reason"
        return "The diagram cannot be drawn: the system library $library is missing." +
            " On Linux drawing needs libGL, libX11 and libfontconfig (Debian, Ubuntu: apt-get install libgl1 libx11-6 libfontconfig1;" +
            " Fedora: dnf install libglvnd-glx libX11 fontconfig). Start ERMaster2 again afterwards. Everything that does not draw works without them."
    }

    /** As the dynamic linker writes it: the library that was to be loaded, the missing one, the reason in the system's language. */
    private val MISSING_LIBRARY = Regex("""libskiko[^:]*: (lib[\w.+-]+\.so[\w.]*): """)

    /** Same layout as the editor's (default style). */
    private val renderer by lazy { DiagramRenderer() }

    /** Positions and sizes as the editor draws them. */
    private fun layout(d: Diagram): String = buildString {
        val layout = renderer.layout(d)
        fun box(r: org.jetbrains.skia.Rect) = "x=${r.left.roundToInt()} y=${r.top.roundToInt()} width=${r.width.roundToInt()} height=${r.height.roundToInt()}"
        appendLine("Tables and views:")
        d.tables.forEach { t -> layout.tables[t.id]?.let { appendLine("- ${d.displayName(t)}: ${box(it.rect)}") } }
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
