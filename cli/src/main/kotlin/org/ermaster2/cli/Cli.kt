package org.ermaster2.cli

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.ermaster2.aiops.AiOpException
import org.ermaster2.aiops.ModelOps
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.mcp.FileHost
import org.ermaster2.mcp.McpTools
import org.ermaster2.mcp.ModelFileException
import org.ermaster2.mcp.StdioServer
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import java.io.IOException
import java.io.InputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** The command line itself is wrong (unknown command or option, missing or malformed value). */
internal class UsageException(message: String) : Exception(message)

/**
 * The command line `ermaster2-cli <file.erm2> <command> …`: a third way to the MCP tools ([McpTools]), next to the
 * app's HTTP server and the stdio server. Commands, arguments and help texts come from the tools' definitions, with `-`
 * instead of `_`: required arguments are given by position, all of them as `--name value`. Works on the file like the
 * stdio server ([FileHost]): read before the command, written at once.
 */
class Cli(private val out: PrintStream, private val err: PrintStream, private val input: InputStream, private val folder: Path) {

    /** Runs one command and returns the exit code. */
    fun run(args: List<String>): Int {
        Texts.language = Language.ENGLISH
        return try {
            execute(args)
        } catch (e: UsageException) {
            fail(USAGE, e.message)
        } catch (e: InvalidPathException) {
            fail(USAGE, "Not a path: ${e.message}")
        } catch (e: ModelFileException) {
            fail(FILE, e.message)
        } catch (e: IOException) {
            fail(FILE, "${e.javaClass.simpleName}: ${e.message}")
        } catch (e: AiOpException) {
            fail(REFUSED, e.message)
        } catch (e: IllegalArgumentException) {
            // a value the tool does not take, e.g. a scale out of range
            fail(USAGE, e.message)
        }
    }

    /** The same line end everywhere; a text that ends with one gets no second one. */
    private fun PrintStream.line(text: String) = print(text.removeSuffix("\n") + "\n")

    private fun fail(code: Int, message: String?): Int {
        err.line("error: " + phrases(message ?: "failed"))
        return code
    }

    private fun execute(args: List<String>): Int {
        val first = args.firstOrNull()
        if (first == null) {
            err.line(overview())
            return USAGE
        }
        if (first == "--version") {
            out.line("ermaster2-cli ${StdioServer.version()}")
            return OK
        }
        // ermaster2-cli --help, <command> … --help or <file> <command> … --help
        if (first in HELP || first == "help") return help(args.getOrNull(1))
        if (args.getOrNull(1) in HELP) return help(first.takeIf { find(it) != null })
        if ((args.last() == "--help" && "--" !in args) || (args.last() == "-h" && args.size > 2 && !args[args.size - 2].startsWith("--"))) return help(if (find(args[1]) == null && find(first) != null) first else args[1])
        val name = args.getOrNull(1) ?: throw UsageException(
            if (find(first) != null) "The model file is missing: $PROGRAM <file.erm2> $first …" else "The command is missing; $PROGRAM --help lists them.",
        )
        val command = command(name)
        val file = folder.resolve(first).normalize()
        val (json, dryRun) = arguments(command, args.drop(2))
        return runBlocking { call(command, file, json, dryRun) }
    }

    private suspend fun call(command: Command, file: Path, json: JsonObject, dryRun: Boolean): Int {
        val host = FileHost(file, dryRun)
        val tool = command.tool
        var damaged = false
        if (tool.name == NEW_MODEL) {
            if (Files.exists(file)) throw AiOpException("$file exists already.")
        } else {
            val problems = host.problems(file)
            damaged = problems.isNotEmpty()
            val repaired = "repaired on loading: ${problems.joinToString("; ")}"
            // part of the findings for validate-model, a warning beside the answer for all others
            if (damaged) if (tool.name == VALIDATE) out.line("error: $repaired") else err.line("warning: $repaired")
        }
        val answer = tool.run(host, McpTools.Args(json))
        if (dryRun) out.line("Dry run, nothing written.")
        if (!damaged || answer != NO_PROBLEMS) out.line(if (tool.name in REPORTS) phrases(answer) else answer)
        // PrintStream swallows write errors: a full disk behind "> schema.sql" must not look like success
        if (out.checkError()) {
            val written = !tool.readOnly && !dryRun && json[DRY_RUN]?.jsonPrimitive?.content != "true"
            err.line("error: the output could not be written" + if (written) "; the command itself is done and saved." else ".")
            return if (written) OK else FILE
        }
        if (tool.name == COMPARE) return if (answer.endsWith(ModelOps.NO_DIFFERENCES)) OK else DIFFERENT
        // for CI: a model with errors fails the command, also one whose file is damaged (repaired on loading)
        return if (tool.name == VALIDATE && (damaged || host.read { d -> ModelCheck.check(d).any { it.isError } })) REFUSED else OK
    }

    // ------------------------------------------------------------ Arguments

    /** The command's arguments as the tool's JSON, and whether `--dry-run` was given for a change. */
    private fun arguments(command: Command, args: List<String>): Pair<JsonObject, Boolean> {
        val values = linkedMapOf<String, MutableList<String>>()
        val positional = mutableListOf<String>()
        var dryRun = false
        var i = 0
        while (i < args.size) {
            val arg = args[i++]
            if (arg == "--") {
                positional += args.drop(i)
                break
            }
            if (!arg.startsWith("--")) {
                positional += arg
                continue
            }
            val option = arg.removePrefix("--").substringBefore('=')
            val key = option.replace('-', '_')
            val inline = if ('=' in arg) arg.substringAfter('=') else null
            fun value(): String {
                if (inline != null) return inline
                val next = args.getOrNull(i++) ?: throw UsageException("--$option needs a value (an empty one: --$option=).")
                // a forgotten value must not swallow the next option, least of all --dry-run
                if (next.replace('_', '-').substringBefore('=') in command.options()) {
                    throw UsageException("--$option needs a value, but $next follows; if that is the value, write --$option=$next.")
                }
                return next
            }
            val fromFile = key.removeSuffix("_file")
            when {
                key == DRY_RUN && command.changes -> dryRun = boolean(option, inline)
                key in command.properties && command.type(key) == "boolean" -> values.add(key, boolean(option, inline).toString())
                key in command.properties -> values.add(key, sql(command, key, value()))
                key != fromFile && fromFile in command.sqlTexts -> values.add(fromFile, text(folder.resolve(value())))
                else -> throw UsageException("${command.name} has no option --$option; it has: ${command.options().joinToString()}.")
            }
        }
        val open = command.tool.required.filter { it !in values }
        open.forEach { key ->
            if (positional.isEmpty()) throw UsageException("<${kebab(key)}> is missing: ${command.usage()}")
            if (command.type(key) == "array") {
                values[key] = positional.toMutableList()
                positional.clear()
            } else {
                val value = positional.removeAt(0)
                values[key] = mutableListOf(sql(command, key, value))
            }
        }
        if (positional.isNotEmpty()) throw UsageException("Too many arguments: ${positional.joinToString(" ")}. Usage: ${command.usage()}")
        return JsonObject(values.mapValues { (key, given) -> json(command, key, given) }) to dryRun
    }

    private fun MutableMap<String, MutableList<String>>.add(key: String, value: String) {
        getOrPut(key) { mutableListOf() } += value
    }

    /** For SQL texts, `-` stands for stdin. */
    private fun sql(command: Command, key: String, value: String): String = if (value == "-" && key in command.sqlTexts) text(null) else value

    private fun boolean(option: String, value: String?): Boolean = when (value?.lowercase()) {
        null, "true" -> true
        "false" -> false
        else -> throw UsageException("--$option is true or false, not \"$value\".")
    }

    /** UTF-8 text of a file, or of stdin without one. */
    private fun text(file: Path?): String {
        if (file != null && !Files.isRegularFile(file)) throw ModelFileException("There is no file $file.")
        val bytes = if (file != null) Files.readAllBytes(file) else input.readAllBytes()
        return try {
            bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
        } catch (_: CharacterCodingException) {
            throw ModelFileException("${file ?: "The standard input"} is not UTF-8.")
        }
    }

    private fun json(command: Command, key: String, given: List<String>): JsonElement {
        val type = command.type(key)
        if (type != "array" && type != "object" && given.size > 1) throw UsageException("--${kebab(key)} is given more than once.")
        return when (type) {
            "array" -> JsonArray(given.map { item(command, key, it) })
            "object" -> JsonObject(given.flatMap { it.split(',') }.associate { pair ->
                val number = pair.substringAfter('=', "").trim().toIntOrNull() ?: throw UsageException("--${kebab(key)}: \"$pair\" is not rule=number.")
                pair.substringBefore('=').trim() to JsonPrimitive(number)
            })
            "boolean" -> JsonPrimitive(given.single().toBoolean())
            "number", "integer" -> JsonPrimitive(
                given.single().toDoubleOrNull()?.takeIf { it.isFinite() } ?: throw UsageException("--${kebab(key)} needs a number, not \"${given.single()}\"."),
            )
            else -> JsonPrimitive(if (command.values(key)?.contains(given.single().trim().lowercase()) == false) {
                throw UsageException("${kebab(key)} is one of ${command.values(key)!!.joinToString()}, not \"${given.single()}\".")
            } else if (key == PATH) folder.resolve(given.single()).normalize().toString() else given.single())
        }
    }

    private fun item(command: Command, key: String, value: String): JsonElement = when (command.itemKeys(key)) {
        null -> JsonPrimitive(value)
        setOf("child", "parent") -> {
            val (child, parent) = value.split('=').takeIf { it.size == 2 } ?: throw UsageException("--${kebab(key)}: \"$value\" is not child=parent.")
            buildJsonObject { put("child", child.trim()); put("parent", parent.trim()) }
        }
        setOf("element", "x", "y") -> {
            val numbers = value.substringAfterLast('=', "").split(',').map { it.trim().toIntOrNull() }
            val x = numbers.getOrNull(0)
            val y = numbers.getOrNull(1)
            if (numbers.size != 2 || x == null || y == null) throw UsageException("Position \"$value\" is not element=x,y.")
            buildJsonObject { put("element", value.substringBeforeLast('=').trim()); put("x", x); put("y", y) }
        }
        else -> ColumnText.parse(value)
    }

    // ------------------------------------------------------------ Help

    private fun help(name: String?): Int {
        out.line(if (name == null) overview() else commandHelp(command(name)))
        return OK
    }

    private fun overview(): String = buildString {
        appendLine("Reads and changes ERMaster2 models (.erm2 files); every change is saved at once.")
        appendLine()
        appendLine("Usage: $PROGRAM <file.erm2> <command> [arguments]")
        appendLine("       $PROGRAM <command> --help")
        appendLine()
        appendLine("Commands:")
        val width = commands.maxOf { it.name.length }
        commands.forEach { appendLine("  ${it.name.padEnd(width)}  ${it.summary}") }
        appendLine()
        append("Exit codes: $OK done, $REFUSED refused or errors found by validate-model, $USAGE wrong usage, $FILE file problem, $DIFFERENT differences found by compare-model")
    }

    private fun commandHelp(command: Command): String = buildString {
        appendLine("Usage: ${command.usage()}")
        appendLine()
        appendLine(command.description)
        val width = command.options().maxOfOrNull { it.length } ?: 0
        fun line(name: String, text: String) = appendLine("  ${name.padEnd(width)}  $text")
        if (command.tool.required.isNotEmpty()) {
            appendLine()
            appendLine("Arguments (also as --name value):")
            command.tool.required.forEach { line(kebab(it), command.describe(it)) }
        }
        val optional = command.properties.keys - command.tool.required.toSet()
        if (optional.isNotEmpty() || command.sqlTexts.isNotEmpty() || command.changes) {
            appendLine()
            appendLine("Options:")
            optional.forEach { line("--${kebab(it)}", command.describe(it)) }
            command.sqlTexts.forEach { line("--${kebab(it)}-file", "Read ${kebab(it)} from this file (UTF-8)") }
            if (command.changes) line("--dry-run", "Only check and report the change, write nothing")
        }
    }.trimEnd()

    /** A tool as a command of the command line. */
    internal class Command(val tool: McpTools.Tool, val description: String) {
        val name = kebab(tool.name)
        val properties = tool.properties
        val summary = description.replace(Regex(" \\([^)]*\\)"), "").substringBefore(", e.g.").split(". ", "; ", ": ").first().removeSuffix(".")

        /** Changes the model itself; the exports and the conversion write other files. */
        val changes = !tool.readOnly && tool.name !in WRITE_OTHER_FILES && tool.name != NEW_MODEL

        /** Longer SQL texts, which may also come from a file or from stdin (`-`). */
        val sqlTexts = properties.keys.filter { it == "sql" || it == "query" }

        fun type(key: String): String = properties.getValue(key).jsonObject.getValue("type").jsonPrimitive.content

        /** The properties of an array's objects; `null` for plain texts. */
        fun itemKeys(key: String): Set<String>? = properties.getValue(key).jsonObject["items"]?.jsonObject?.get("properties")?.jsonObject?.keys

        /** The only values allowed; `null` for any. */
        fun values(key: String): List<String>? = (properties.getValue(key).jsonObject["enum"] as? JsonArray)?.map { it.jsonPrimitive.content }

        fun options(): List<String> = properties.keys.map { "--${kebab(it)}" } + sqlTexts.map { "--${kebab(it)}-file" } + if (changes) listOf("--dry-run") else emptyList()

        fun usage(): String {
            val required = tool.required.joinToString("") { " <${kebab(it)}>" + if (type(it) == "array") "…" else "" }
            return "$PROGRAM <file.erm2> $name$required" + if (options().size > tool.required.size) " [options]" else ""
        }

        fun describe(key: String): String {
            val schema = properties.getValue(key).jsonObject
            val text = shellWording(schema["description"]?.jsonPrimitive?.content.orEmpty()).replace(McpTools.RELATIVE_PATHS, "relative paths start in the current folder")
            val values = values(key)?.joinToString()
            val syntax = when {
                values != null -> values
                key in sqlTexts -> "- reads stdin"
                type(key) == "boolean" -> "=false switches it off"
                type(key) == "object" -> "rule=number[,rule=number]"
                type(key) == "array" -> when (itemKeys(key)) {
                    null -> null
                    setOf("child", "parent") -> "child=parent"
                    setOf("element", "x", "y") -> "element=x,y"
                    else -> "each as ${ColumnText.SYNTAX}"
                }
                else -> null
            }
            val repeat = if (type(key) == "array" && key !in tool.required) "; repeat the option for several" else ""
            return text + repeat + if (syntax == null) "" else " ($syntax)"
        }
    }

    companion object {
        const val OK = 0
        const val REFUSED = 1
        const val USAGE = 2
        const val FILE = 3

        /** `compare-model` found differences: neither a success nor a failure of the command. */
        const val DIFFERENT = 4

        private const val PROGRAM = "ermaster2-cli"
        private const val NEW_MODEL = "new_model"
        private const val VALIDATE = "validate_model"
        private const val COMPARE = "compare_model"
        private const val NO_PROBLEMS = "No problems found."
        private const val PATH = "path"
        private const val DRY_RUN = "dry_run"
        private val HELP = setOf("--help", "-h")
        private val WRITE_OTHER_FILES = setOf("export_ddl", "export_image", "convert_model")

        /** Answers that name tools or arguments; all others are given out untouched, they hold names of the model. */
        private val REPORTS = setOf(VALIDATE, "convert_model")

        /** Tools without a command: the file is an argument here, and the image goes to a file (`export-image`). */
        internal val WITHOUT_COMMAND = setOf("open_model", "show_diagram")

        // before the commands, whose descriptions use it
        private val toolNames by lazy {
            Regex("(?<![\"\\w.-])(" + StdioServer.tools(FileHost()).joinToString("|") { it.name } + ")(?![\"\\w])")
        }

        internal val commands: List<Command> = StdioServer.tools(FileHost()).filter { it.name !in WITHOUT_COMMAND }.map { tool ->
            if (tool.name == NEW_MODEL) newModel(tool) else Command(tool, shellWording(tool.description))
        }

        /** The new file is the one the command line names, not an argument of the command. */
        private fun newModel(tool: McpTools.Tool) = Command(
            McpTools.Tool(tool.name, tool.description, JsonObject(tool.properties - PATH), tool.required - PATH) { host, a ->
                val file = (host as FileHost).path!!
                tool.run(host, McpTools.Args(buildJsonObject { put(PATH, file.toString()); put("database", a.string("database")) }))
            },
            "Creates an empty model for a database in the new file. Refused if the file exists. The database decides which types and features the model offers; convert-model makes a copy for another one.",
        )

        private fun find(name: String): Command? = commands.firstOrNull { it.name == kebab(name) }

        private fun command(name: String): Command = find(name)
            ?: throw UsageException("There is no command \"$name\"; the commands: ${commands.joinToString { it.name }}.")

        private fun kebab(name: String) = name.replace('_', '-')

        /** Help texts written for the MCP tools in the words of the command line. */
        private fun shellWording(text: String): String = phrases(text)
            .replace(", e.g. {\"text\": 2, \"timestamptz\": 1}", "")
            .replace("with dry_run", "with --dry-run")
            .replace(" (needed when the model has no file yet)", "")
            .replace("show_diagram", "export_image")
            .replace(toolNames) { kebab(it.value) }

        /** The same for answers: only fixed phrases, since names of the model may look like a tool's. */
        private fun phrases(text: String): String = text
            .replace("(add_foreign_key_indexes adds them)", "(add-foreign-key-indexes adds them)")
            .replace("pass overwrite: true", "pass --overwrite")
            .replace("pass \"choices\": {rule: number}", "pass --choices rule=number")
            .replace("the open model", "the model")
    }
}
