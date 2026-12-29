package org.ermaster2.cli

import org.ermaster2.format.NativeFormat
import org.ermaster2.format.read
import org.ermaster2.mcp.FileHost
import org.ermaster2.mcp.StdioServer
import org.ermaster2.model.Database
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CliTest {

    @TempDir
    lateinit var dir: Path

    private data class Result(val code: Int, val out: String, val err: String)

    private fun cli(vararg args: String, input: String = ""): Result {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val code = Cli(PrintStream(out, true, Charsets.UTF_8), PrintStream(err, true, Charsets.UTF_8), input.byteInputStream(), dir).run(args.toList())
        return Result(code, out.toString(Charsets.UTF_8).replace("\r\n", "\n"), err.toString(Charsets.UTF_8).replace("\r\n", "\n"))
    }

    private fun ok(vararg args: String, input: String = ""): String {
        val result = cli("shop.erm2", *args, input = input)
        assertEquals(0, result.code, result.err)
        assertEquals("", result.err)
        return result.out
    }

    private val file get() = dir.resolve("shop.erm2")
    private fun model() = NativeFormat.read(file)

    private fun shop(database: String = "postgresql") {
        ok("new-model", database)
        ok("add-table", "customer", "id bigint primary key", "email text not null unique comment 'the ''login'''")
        ok("add-table", "orders", "id bigint primary key", "--comment", "what was bought")
    }

    @Test
    fun `the command line offers the same operations as the MCP tools`() {
        val tools = StdioServer.tools(FileHost()).map { it.name }
        assertTrue(tools.containsAll(Cli.WITHOUT_COMMAND))
        assertEquals(tools.filter { it !in Cli.WITHOUT_COMMAND }.map { it.replace('_', '-') }, Cli.commands.map { it.name })
        val arguments = Cli.commands.flatMap { it.tool.properties.keys }.filter { '_' in it }.toSet()
        val overview = cli("--help").out
        Cli.commands.forEach { command ->
            assertContains(overview, "  ${command.name} ")
            // a list takes all remaining arguments, so it has to be the last one
            assertTrue(command.tool.required.dropLast(1).none { command.type(it) == "array" }, command.name)
            val help = cli(command.name, "--help")
            assertEquals(0, help.code)
            command.tool.properties.keys.forEach { assertContains(help.out, it.replace('_', '-')) }
            assertFalse(Regex("\\b(${tools.filter { '_' in it }.joinToString("|")})\\b").containsMatchIn(help.out), help.out)
            Cli.WITHOUT_COMMAND.forEach { assertFalse(it.replace('_', '-') in help.out, help.out) }
            arguments.forEach { assertFalse(Regex("\\b$it\\b").containsMatchIn(help.out), "$it: ${help.out}") }
            // the overview shows the first sentence only
            assertTrue(command.summary.split(" ").size > 2, command.summary)
            assertFalse("next to the model's file;" in help.out || "{\"" in help.out, help.out)
        }
    }

    @Test
    fun `a model is made from the command line`() {
        shop()
        ok("add-relationship", "customer", "orders", "--on-delete", "cascade")
        ok("add-columns", "orders", "note text", "price numeric(10, 2) not null default 0", "paid_at timestamp with time zone default now()")
        ok("update-column", "customer", "email", "--not-null=false", "--comment=")
        ok("add-index", "orders", "price", "note", "--unique", "--name", "orders_price")
        ok("add-check-constraint", "orders", "price >= 0")
        ok("add-view", "names", "-", input = "\uFEFFSELECT id FROM customer")
        ok("update-view", "names", "--query", "-", input = "SELECT id, email FROM customer")
        assertContains(ok("describe-table", "names"), "email")
        ok("add-note", "Grüße 顧客", "--attach-to", "customer", "--attach-to", "orders")
        ok("set-category", "sales", "customer", "orders")
        ok("move-elements", "customer=-10,20", "note 1=300,400")

        val d = model()
        val customer = d.tables.first { it.name == "customer" }
        val orders = d.tables.first { it.name == "orders" }
        assertEquals("what was bought", orders.comment)
        assertEquals(listOf("id", "customer_id", "note", "price", "paid_at"), orders.columns.map { it.name })
        assertContains(orders.columns.first { it.name == "price" }.default.toString(), "0")
        assertEquals(false to "", customer.columns.first { it.name == "email" }.let { it.notNull to it.comment })
        assertEquals("orders_price", orders.indexes.single().name)
        assertEquals(-10 to 20, customer.bounds.x to customer.bounds.y)
        assertEquals("Grüße 顧客", d.notes.single().text)
        assertEquals(1, d.relationships.size)
        assertContains(ok("describe-table", "orders"), "price")
        assertContains(ok("generate-ddl", "--drop-tables", "--comments=false"), "DROP TABLE IF EXISTS")
    }

    @Test
    fun `existing columns are paired for a relationship`() {
        shop()
        ok("add-columns", "orders", "buyer bigint")
        ok("add-relationship", "customer", "orders", "--columns", "buyer=id")
        assertEquals(listOf("id", "buyer"), model().tables.first { it.name == "orders" }.columns.map { it.name })
        assertEquals(1, model().relationships.size)
    }

    @Test
    fun `SQL comes from a file or stdin`() {
        ok("new_model", "sqlite")
        Files.writeString(dir.resolve("a.sql"), "CREATE TABLE a (id integer PRIMARY KEY);")
        ok("import-ddl", "--sql-file", "a.sql")
        ok("import-ddl", "-", input = "CREATE TABLE b (id integer PRIMARY KEY);")
        assertEquals(listOf("a", "b"), model().tables.map { it.name })
        assertEquals(3, cli("shop.erm2", "import-ddl", "--sql-file", "none.sql").code)
    }

    @Test
    fun `a dry run reports and writes nothing`() {
        shop()
        val before = Files.readString(file)
        assertContains(ok("drop-tables", "orders", "--dry-run"), "Dry run, nothing written.\n")
        assertEquals(before, Files.readString(file))
        assertEquals(1, cli("shop.erm2", "drop-tables", "nope", "--dry-run").code)
        assertContains(ok("convert-model", "sqlite", "--dry-run"), "Dry run for SQLite")
        assertEquals(2, cli("shop.erm2", "get-model", "--dry-run").code)
        assertEquals(2, cli("shop.erm2", "export-ddl", "--dry-run").code)
        assertEquals(setOf("shop.erm2"), dir.toFile().list()!!.toSet())
    }

    @Test
    fun `exports and conversion write files in the current folder`() {
        shop()
        Files.createDirectories(dir.resolve("models"))
        Files.move(file, dir.resolve("models/shop.erm2"))
        fun run(vararg args: String) = cli("models/shop.erm2", *args)
        assertEquals(0, run("export-ddl", "--path", "out.sql").code)
        assertTrue(Files.exists(dir.resolve("out.sql")))
        assertEquals(0, run("export-ddl").code)
        assertTrue(Files.exists(dir.resolve("models/shop.sql")), "without a path next to the model")
        val again = run("export-ddl")
        assertEquals(1, again.code)
        assertContains(again.err, "pass --overwrite or another path")
        assertEquals(0, run("export-image", "--path", "out.svg").code)
        assertEquals(0, run("export-image", "--path", "out.png", "--scale", "0.5").code)
        assertEquals(0, run("add-columns", "orders", "paid_at timestamptz").code)
        val converted = run("convert-model", "--database", "mysql", "--path", "my.erm2", "--choices", "timestamptz=1")
        assertEquals(0, converted.code, converted.err)
        assertContains(converted.out, "pass --choices rule=number")
        assertEquals(Database.MYSQL, NativeFormat.read(dir.resolve("my.erm2")).database)
    }

    @Test
    fun `exit codes tell refusals, wrong usage and file problems apart`() {
        shop()
        val before = Files.readString(file)
        fun check(code: Int, message: String, vararg args: String) {
            val result = cli(*args)
            assertEquals(code, result.code, result.toString())
            assertContains(result.err, message)
            assertEquals("", result.out)
        }
        check(1, "customer", "shop.erm2", "describe-table", "nope")
        check(1, "exists already", "shop.erm2", "new-model", "sqlite")
        check(2, "Usage:")
        check(2, "The command is missing", "shop.erm2")
        check(2, "The model file is missing", "get-model")
        check(2, "There is no command \"nope\"", "shop.erm2", "nope")
        check(2, "<table> is missing", "shop.erm2", "describe-table")
        check(2, "Too many arguments: b", "shop.erm2", "describe-table", "a", "b")
        check(2, "has no option --nope; it has: --table", "shop.erm2", "describe-table", "orders", "--nope")
        check(2, "--comment needs a value", "shop.erm2", "update-table", "orders", "--comment")
        check(2, "is true or false", "shop.erm2", "generate-ddl", "--comments=maybe")
        check(2, "needs a number", "shop.erm2", "export-image", "--scale", "NaN")
        check(2, "the type is missing", "shop.erm2", "add-columns", "orders", "note")
        check(2, "is not closed", "shop.erm2", "add-columns", "orders", "note varchar(3")
        check(2, "is not element=x,y", "shop.erm2", "move-elements", "orders=1")
        check(3, "There is no file", "none.erm2", "get-model")
        check(3, "Only .erm2 files", "old.erm", "get-model")
        check(3, "Only .erm2 files", "old.erm", "new-model", "sqlite")
        Files.writeString(dir.resolve("broken.erm2"), "{")
        check(3, "cannot be read", "broken.erm2", "get-model")
        assertEquals(before, Files.readString(file))
    }

    @Test
    fun `validation fails on errors, not on hints`() {
        shop()
        ok("add-relationship", "customer", "orders")
        assertContains(ok("validate-model"), "(add-foreign-key-indexes adds them)")
        cli("my.erm2", "new-model", "mysql")
        assertEquals(0, cli("my.erm2", "add-table", "t", "id bigint primary key", "broken nosuchtype").code)
        val result = cli("my.erm2", "validate-model")
        assertEquals(1, result.code, result.out)
        assertContains(result.out, "error: ")
    }

    @Test
    fun `columns are written as in SQL`() {
        fun parsed(text: String) = ColumnText.parse(text).toString()
        assertEquals("""{"name":"id","type":"bigint","primary_key":true,"identity":"always"}""", parsed("id bigint PRIMARY KEY identity always"))
        assertEquals("""{"name":"my col","type":"double precision","default":"null"}""", parsed("\"my col\" double precision default null"))
        assertEquals(
            """{"name":"a","type":"enum('not null', 'b')","default":"'a' || 'b c'","not_null":true}""",
            parsed("a enum('not null', 'b') default 'a' || 'b c' not null"),
        )
    }

    @Test
    fun `version and help need no file`() {
        assertContains(cli("--version").out, "ermaster2-cli ")
        assertContains(cli("add-columns", "--help").out, "Usage: ermaster2-cli <file.erm2> add-columns <table> <columns>… [options]")
        assertContains(cli("shop.erm2", "add-columns", "--help").out, "Usage:")
        assertEquals(0, cli("help", "add-columns").code)
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    fun `Windows gives out the command line as Unicode`() {
        assertContains(Arguments.windows().first().lowercase(), "java")
    }

    @Test
    fun `a forgotten value does not swallow the next option`() {
        shop()
        val before = Files.readString(file)
        val result = cli("shop.erm2", "update-table", "orders", "--comment", "--dry-run")
        assertEquals(2, result.code)
        assertContains(result.err, "--comment needs a value, but --dry-run follows")
        assertEquals(before, Files.readString(file))
        ok("update-table", "orders", "--comment=--dry-run")
        assertEquals("--dry-run", model().tables.first { it.name == "orders" }.comment)
    }

    @Test
    fun `SQL that is not UTF-8 is refused`() {
        shop()
        for (charset in listOf(Charsets.ISO_8859_1, Charsets.UTF_16)) {
            Files.write(dir.resolve("other.sql"), "CREATE TABLE a (id bigint); COMMENT ON TABLE a IS 'Größe'".toByteArray(charset))
            val result = cli("shop.erm2", "import-ddl", "--sql-file", "other.sql")
            assertEquals(3, result.code)
            assertContains(result.err, "is not UTF-8")
        }
        assertEquals(2, model().tables.size)
    }

    @Test
    fun `comparing with an older version has an exit code of its own`() {
        shop()
        Files.copy(file, dir.resolve("old.erm2"))
        assertEquals("No differences in the schema.\n", ok("compare-model", "old.erm2"))
        ok("add-note", "only a note")
        assertEquals("No differences in the schema.\n", ok("compare-model", "old.erm2"))
        ok("update-column", "customer", "email", "--new-name", "mail")
        ok("add-columns", "customer", "phone varchar(20) not null")
        ok("add-relationship", "customer", "orders", "--on-delete", "cascade")
        val before = Files.readString(file)
        val result = cli("shop.erm2", "compare-model", "old.erm2")
        assertEquals(4, result.code, result.toString())
        assertEquals("", result.err)
        assertContains(result.out, "~ table customer\n  ~ column mail: renamed from email\n  + column phone: type varchar(20); not null\n")
        assertContains(result.out, "+ relationship ")
        assertContains(result.out, "on delete CASCADE")
        assertEquals(before, Files.readString(file))
        // the other way round
        assertContains(cli("old.erm2", "compare-model", "shop.erm2").out, "  - column phone: type varchar(20); not null\n")

        assertEquals(3, cli("shop.erm2", "compare-model", "none.erm2").code)
        assertEquals(3, cli("shop.erm2", "compare-model", "schema.sql").code)
        assertEquals(2, cli("shop.erm2", "compare-model").code)
        assertEquals(0, cli("lite.erm2", "new-model", "sqlite").code)
        val other = cli("shop.erm2", "compare-model", "lite.erm2")
        assertEquals(1, other.code)
        assertContains(other.err, "The other model is for SQLite, this one for ")
        assertContains(cli("--help").out, "4 differences found by compare-model")

        // the script is no answer to "is it different": 0 also with differences
        assertContains(ok("generate-migration", "old.erm2"), "ALTER TABLE customer RENAME COLUMN email TO mail;\n")
        assertContains(cli("lite.erm2", "generate-migration", "lite.erm2").out, "Nothing changes for the database.")
    }

    @Test
    fun `validation fails on a damaged file`() {
        shop()
        ok("add-relationship", "customer", "orders")
        val parent = model().tables.first { it.name == "customer" }.id
        // the table's own ID changes, the relationship still names the old one
        Files.writeString(file, Files.readString(file).replaceFirst("\"$parent\"", "\"lost\""))
        val result = cli("shop.erm2", "validate-model")
        assertEquals(1, result.code, result.toString())
        assertContains(result.out, "error: repaired on loading: ")
        assertFalse("No problems found" in result.out)
        assertContains(cli("shop.erm2", "get-model").err, "warning: repaired on loading: ")
    }

    @Test
    fun `help is found after arguments`() {
        for (args in listOf(listOf("shop.erm2", "add-columns", "orders", "--help"), listOf("add-columns", "orders", "--help"), listOf("shop.erm2", "add-columns", "orders", "-h"))) {
            val result = cli(*args.toTypedArray())
            assertEquals(0, result.code, result.err)
            assertContains(result.out, "add-columns <table>")
        }
    }

    @Test
    fun `values outside the allowed ones are wrong usage`() {
        assertEquals(2, cli("shop.erm2", "new-model", "nosuch").code)
        shop()
        assertContains(cli("shop.erm2", "convert-model", "nosuch").err, "database is one of postgresql, ")
        assertEquals(2, cli("shop.erm2", "export-image", "--scale", "9").code)
        for (column in listOf("p numeric default 0 check (p > 0)", "p int check(p > 0)", "c bigint references customer(id)")) {
            val result = cli("shop.erm2", "add-columns", "orders", column)
            assertEquals(2, result.code, column)
            assertContains(result.err, "is not taken here, use add-")
        }
        for (column in listOf("n text collate x", "n text default 0 collate x", "id int identity(1,1) primary key")) {
            assertContains(cli("shop.erm2", "add-columns", "orders", column).err, "is not taken here")
        }
        assertContains(ColumnText.parse("id integer identity autoincrement").toString(), "\"identity\":\"autoincrement\"")
    }

    @Test
    fun `names of the model that look like a tool stay as they are`() {
        shop()
        ok("add-table", "add_note", "id bigint primary key")
        assertContains(cli("shop.erm2", "describe-table", "nope").err, "add_note")
        assertContains(cli("get_model.erm2", "get-model").err, "get_model.erm2")
    }

    @Test
    fun `output is UTF-8 except on a terminal`() {
        assertEquals(Charsets.UTF_8, outputCharset("Cp1252", "Cp1252", false))
        assertEquals("windows-1252", outputCharset("Cp1252", "Cp1252", true).name())
        assertEquals("IBM850", outputCharset("cp850", "Cp1252", false).name())
        assertEquals(Charsets.UTF_8, outputCharset(null, null, true))
    }

    @Test
    fun `lost output fails a reading command, not a saved change`() {
        shop()
        val full = object : java.io.OutputStream() {
            override fun write(b: Int): Unit = throw java.io.IOException("No space left on device")
        }
        fun run(vararg args: String): Pair<Int, String> {
            val err = ByteArrayOutputStream()
            return Cli(PrintStream(full, true), PrintStream(err, true), "".byteInputStream(), dir).run(args.toList()) to err.toString()
        }
        val (read, message) = run("shop.erm2", "generate-ddl")
        assertEquals(3, read)
        assertContains(message, "the output could not be written.")
        val (changed, note) = run("shop.erm2", "drop-tables", "orders")
        assertEquals(0, changed)
        assertContains(note, "done and saved")
        assertEquals(1, model().tables.size)
    }

    @Test
    fun `Linux arguments are read as UTF-8`() {
        assertEquals(listOf("cli", "", "Größe 顧客"), Arguments.linux("cli\u0000\u0000Größe 顧客\u0000".toByteArray()))
    }

    @Test
    fun `the examples of the manuals work`() {
        for (manual in listOf("manual.md", "manual.en.md")) {
            Files.deleteIfExists(file)
            Files.deleteIfExists(dir.resolve("shop-sqlite.erm2"))
            Files.writeString(dir.resolve("more.sql"), "CREATE TABLE more (id bigint PRIMARY KEY);")
            val examples = Files.readAllLines(Path.of("../docs", manual)).filter { it.startsWith("ermaster2-cli shop.erm2 ") }
            assertTrue(examples.size > 5)
            examples.forEach { line ->
                val args = Regex("\"([^\"]*)\"|(\\S+)").findAll(line.substringBefore(" > ")).map { m -> m.groupValues[1] + m.groupValues[2] }.drop(1).toList()
                // the older version, which the manual takes from git
                if ("shop-old.erm2" in args) Files.copy(file, dir.resolve("shop-old.erm2"), StandardCopyOption.REPLACE_EXISTING)
                val result = cli(*args.toTypedArray())
                assertEquals(0, result.code, "$line\n${result.err}")
            }
        }
    }

    @Test
    fun `comparing answers as the manuals show`() {
        ok("new-model", "postgresql")
        ok("add-table", "customer", "id bigint primary key", "email varchar(50)", "fax text")
        ok("add-table", "orders", "id bigint primary key", "customer_id bigint")
        Files.copy(file, dir.resolve("shop-old.erm2"))
        ok("update-column", "customer", "email", "--new-name", "mail", "--type", "varchar(100)")
        ok("add-columns", "customer", "phone varchar(20) not null")
        ok("drop-columns", "customer", "fax")
        ok("add-relationship", "customer", "orders", "--columns", "customer_id=id", "--on-delete", "cascade")
        val answer = cli("shop.erm2", "compare-model", "shop-old.erm2").out
        for (manual in listOf("manual.md", "manual.en.md")) {
            val shown = Files.readString(Path.of("../docs", manual)).replace("\r\n", "\n").substringAfter("\n```\n4 difference(s):").substringBefore("```")
            assertEquals("4 difference(s):$shown", answer, manual)
            val script = Files.readString(Path.of("../docs", manual)).replace("\r\n", "\n").substringAfter("\n```sql\n/* Draft of a migration").substringBefore("```")
            assertEquals("/* Draft of a migration$script", ok("generate-migration", "shop-old.erm2").replace("\t", "    "), manual)
        }
    }
}
