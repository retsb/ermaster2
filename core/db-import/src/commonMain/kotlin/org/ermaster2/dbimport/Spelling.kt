package org.ermaster2.dbimport

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database

/*
 * How each database spells types, names and expressions: shared by the import from a database, which reads that spelling, and the import of SQL
 * files, which brings hand-written SQL into it, so that both give the same model.
 */

/** How H2 spells types, names and expressions. */
internal object H2Spelling {
    val config = DialectConfig.of(Database.H2)

    val names = UpperCaseNames(config)

    /**
     * The model's name for a name H2 stores: `CUSTOMER` becomes `customer`, because the export writes `customer`
     * unquoted and H2 stores it in upper case again. Other names stay as they are and are quoted by the export.
     */
    fun modelName(name: String): String = names.modelName(name)

    /** SQL text as H2 writes it, with `"NAME"` as `name` wherever [modelName] folds the name. */
    fun modelSql(sql: String): String = names.modelSql(sql)

    /**
     * A type as written in SQL (by H2's `SCRIPT` or by hand) in the spelling of the catalog import: lower case outside
     * strings, H2's standard names short (`CHARACTER VARYING(20) ARRAY` → `varchar(20) array`), no space after commas.
     */
    fun typeOf(written: String): String {
        val text = StringBuilder()
        for (t in SqlTokens.tokenize(written).filter { !it.isComment }) {
            val piece = if (t.kind == Token.Kind.STRING) t.text else t.text.lowercase()
            val glue = text.isNotEmpty() && t.kind != Token.Kind.SYMBOL && text.last() !in "(,[."
            if (glue) text.append(' ')
            text.append(piece)
        }
        return LONG_NAMES.entries.fold(text.toString()) { type, (long, short) -> type.replace(Regex("^$long\\b"), short) }
    }

    val LONG_NAMES = linkedMapOf(
        "character varying" to "varchar", "char varying" to "varchar", "character large object" to "clob", "char large object" to "clob",
        "binary large object" to "blob", "binary varying" to "varbinary", "character" to "char",
    )
}

/** How MySQL and MariaDB spells types, names and expressions. */
internal object MysqlSpelling {
    /**
     * MySQL's text of an expression, as people write it: without the quotes it puts around every name (where the
     * name needs none), without character set introducers (`_utf8mb4'x'`) and without the database in front of names.
     */
    fun cleanExpression(sql: String, schema: String?, database: Database = Database.MYSQL): String {
        val naming = DialectConfig.of(database).naming
        val tokens = SqlTokens.tokenize(sql, mysql = true)
        val out = StringBuilder()
        var at = 0
        var k = 0
        while (k < tokens.size) {
            val t = tokens[k]
            val next = tokens.getOrNull(k + 1)
            when {
                // `db`.`table`.`column` → table.column
                t.kind == Token.Kind.QUOTED && t.name == schema && next?.isSymbol(".") == true && tokens.getOrNull(k + 2)?.kind == Token.Kind.QUOTED -> {
                    out.append(sql, at, t.start)
                    at = next.end
                    k += 2
                    continue
                }
                t.kind == Token.Kind.WORD && INTRODUCER.matches(t.text) && next?.kind == Token.Kind.STRING && next.start == t.end -> {
                    out.append(sql, at, t.start)
                    at = t.end
                }
                t.kind == Token.Kind.QUOTED && t.text.startsWith("`") -> {
                    out.append(sql, at, t.start).append(naming.quote(t.name))
                    at = t.end
                }
            }
            k++
        }
        return out.append(sql, at, sql.length).toString().trim()
    }

    /** Name MySQL gives a unique key or the index of a foreign key without a name: its first column, possibly with `_2` … */
    fun generatedKeyName(name: String, firstColumn: String) = Regex("${Regex.escape(firstColumn)}(_\\d+)?", RegexOption.IGNORE_CASE).matches(name)

    /**
     * `tinyint(1)` is what MySQL and MariaDB make of `boolean`. MariaDB writes display widths; the default ones
     * (`int(11)`, `bigint(20) unsigned` …) go, as the type means the same without them.
     */
    fun type(columnType: String, mariadb: Boolean = false): String {
        if (columnType.equals("tinyint(1)", ignoreCase = true)) return "boolean"
        if (!mariadb) return columnType
        val m = Regex("""(?i)(tinyint|smallint|mediumint|int|bigint)\((\d+)\)( unsigned)?""").matchEntire(columnType) ?: return columnType
        val (base, width, unsigned) = m.destructured
        val default = (if (unsigned.isEmpty()) DISPLAY_WIDTH else UNSIGNED_DISPLAY_WIDTH)[base.lowercase()]
        return if (width.toInt() == default) base + unsigned else columnType
    }

    val DISPLAY_WIDTH = mapOf("tinyint" to 4, "smallint" to 6, "mediumint" to 9, "int" to 11, "bigint" to 20)

    val UNSIGNED_DISPLAY_WIDTH = mapOf("tinyint" to 3, "smallint" to 5, "mediumint" to 8, "int" to 10, "bigint" to 20)

    /** A default value of a numeric column is a number, not a string (MySQL reports `'0.00'` for `DEFAULT 0`). */
    fun numeric(type: String) = (DialectConfig.of(Database.MYSQL).typeSystem.classify(type) as? TypeCheck.Known)?.base in NUMERIC + "boolean"

    val INTRODUCER = Regex("_[A-Za-z0-9]+")

    val NUMERIC = setOf("tinyint", "smallint", "mediumint", "int", "bigint", "decimal", "float", "double", "bit")
}

/** How Oracle spells types, names and expressions. */
internal object OracleSpelling {
    val config = DialectConfig.of(Database.ORACLE)

    val names = UpperCaseNames(config)

    /**
     * A type as written in SQL (by the export, `DBMS_METADATA` or by hand) in the spelling of the catalog import: lower
     * case, defaults left out (`number(19,0)` → `number(19)`, `timestamp(6)` → `timestamp`, `varchar2(10 byte)` →
     * `varchar2(10)`), `number(*,0)` as `integer`, vectors as `vector(3, float32)`.
     */
    fun typeOf(written: String): String {
        val text = StringBuilder()
        for (t in SqlTokens.tokenize(written).filter { !it.isComment }) {
            val piece = if (t.kind == Token.Kind.QUOTED) t.name else t.text.lowercase()
            val glue = text.isNotEmpty() && t.kind != Token.Kind.SYMBOL && text.last() !in "(,."
            if (glue) text.append(' ')
            text.append(piece)
        }
        var type = text.toString()
        VECTOR.matchEntire(type)?.let { m ->
            val args = m.groupValues[1].split(',').map { it.trim() }.toMutableList()
            if (args.lastOrNull() == "dense") args.removeAt(args.size - 1)
            while (args.lastOrNull() == "*") args.removeAt(args.size - 1)
            return if (args.isEmpty()) "vector" else "vector(${args.joinToString(", ")})"
        }
        for ((pattern, replacement) in SPELLING) type = pattern.replace(type, replacement)
        return type
    }

    /**
     * The column behind an index expression Oracle writes itself: `"CREATED"` for a descending column,
     * `SYS_EXTRACT_UTC("CREATED")` for a column with time zone in a unique index; `null` for other expressions.
     */
    fun indexedColumn(expression: String): String? =
        (INDEXED_COLUMN.matchEntire(expression.trim()) ?: UTC_COLUMN.matchEntire(expression.trim()))?.groupValues?.get(1)

    val INDEXED_COLUMN = Regex("\"([^\"]+)\"")

    val UTC_COLUMN = Regex("(?i)SYS_EXTRACT_UTC\\(\\s*\"([^\"]+)\"\\s*\\)")

    val VECTOR = Regex("""vector\((.*)\)""")

    val SPELLING = listOf(
        Regex("""^number\(\*,0\)$""") to "integer",
        Regex("""^number\(\*\)$""") to "number",
        Regex("""^number\((\d+),0\)$""") to "number($1)",
        Regex("""^float\(126\)$""") to "float",
        Regex("""\((\d+) byte\)""") to "($1)",
        Regex("""^timestamp\(6\)""") to "timestamp",
        Regex("""^interval year\(2\)""") to "interval year",
        Regex("""^interval day\(2\)""") to "interval day",
        Regex("""to second\(6\)$""") to "to second",
        Regex("""^urowid\(4000\)$""") to "urowid",
    )
}

/** How PostgreSQL spells types, names and expressions. */
internal object PostgresSpelling {
    /** The extension every database has. */
    const val LANGUAGE_EXTENSION = "plpgsql"

    /**
     * Name PostgreSQL gives a constraint without a name: `table_col1_col2_key`, `table_col_fkey`, `table_col_check`,
     * possibly with a number against duplicates; for checks the column is optional ([columns] `null`).
     */
    fun generatedName(name: String, table: String, columns: List<String>?, suffix: String): Boolean {
        val stem = if (columns == null) Regex.escape(table) + "(_.+)?" else Regex.escape((listOf(table) + columns).joinToString("_"))
        return Regex("${stem}_$suffix\\d*").matches(name)
    }

    /** Name PostgreSQL gives the sequence of a `serial` column. */
    fun serialSequence(table: String, column: String) = "${table}_${column}_seq"

    /** The usual short spelling of what `format_type` writes out, e.g. `character varying(32)` → `varchar(32)`. */
    fun shortType(type: String): String = type
        .replace(Regex("""^character varying\b"""), "varchar")
        .replace(Regex("""^character\b"""), "char")
        .replace(Regex("""^(timestamp|time)(\(\d+\))? without time zone"""), "$1$2")
        .replace(Regex("""^bit varying\b"""), "varbit")
}

/** How SQLite spells types, names and expressions. */
internal object SqliteSpelling {
    /** `(x)` → `x` if the parentheses enclose the whole text. */
    fun stripParentheses(sql: String): String {
        val tokens = SqlTokens.tokenize(sql)
        return if (tokens.size >= 2 && tokens.first().isSymbol("(") && SqlTokens.closing(tokens, 0) == tokens.lastIndex) {
            sql.substring(tokens.first().end, tokens.last().start).trim()
        } else sql
    }
}

/** How SQL Server spells types, names and expressions. */
internal object SqlServerSpelling {
    val config = DialectConfig.of(Database.SQLSERVER)

    /** Names SQL Server gives constraints itself: `PK__customer__3213E83F…`, `FK__tag__parent__693CA210`. */
    val GENERATED_NAME = Regex("(PK|UQ|FK|CK|DF)__.*__[0-9A-F]{8,}")

    /** A name SQL Server chose itself. */
    fun generatedName(name: String) = GENERATED_NAME.matches(name)

    /**
     * A type as written in SQL (by the export, SSMS or by hand) in the spelling of the catalog import: lower case,
     * aliases as the built-in type (`integer` → `int`), defaults left out (`datetime2(7)` → `datetime2`, `decimal(18,0)` →
     * `decimal`, `float(53)` → `float`), except for the types that need a length (`varchar(1)`); brackets off.
     */
    fun typeOf(written: String): String {
        val text = StringBuilder()
        for (t in SqlTokens.tokenize(written).filter { !it.isComment }) {
            val piece = if (t.kind == Token.Kind.QUOTED) t.name.lowercase() else t.text.lowercase()
            val glue = text.isNotEmpty() && t.kind != Token.Kind.SYMBOL && text.last() !in "(,."
            if (glue) text.append(' ')
            text.append(piece)
        }
        val type = text.toString().replace(" (", "(")
        val base = type.substringBefore('(').trim()
        val canonical = config.types.aliases[base]?.lowercase() ?: base
        val args = type.substringAfter('(', "").removeSuffix(")").takeIf { '(' in type }
        if (args != null && canonical !in config.types.lengthRequired && config.types.defaultArguments[canonical]?.replace(" ", "") == args) return canonical
        // float(1) to float(24) is real
        if (canonical == "float" && args?.toIntOrNull()?.let { it <= 24 } == true) return "real"
        return if (args == null) canonical else "$canonical($args)"
    }

    /** Index options with SQL Server's default values: left out, as the catalog import leaves them out. */
    val DEFAULT_OPTIONS = setOf(
        "pad_index = off", "statistics_norecompute = off", "sort_in_tempdb = off", "drop_existing = off", "online = off",
        "allow_row_locks = on", "allow_page_locks = on", "optimize_for_sequential_key = off", "ignore_dup_key = off",
        "fillfactor = 0", "fillfactor = 100", "data_compression = none", "statistics_incremental = off", "resumable = off",
    )

    /** Index options as written (`FILLFACTOR = 90, PAD_INDEX = OFF`) in the spelling of the catalog import: defaults left out. */
    fun indexOptions(written: List<String>): String =
        DdlImporter.indexOptions(written).split(", ").filter { it.isNotEmpty() }.map { it.lowercase() }.filter { it !in DEFAULT_OPTIONS }.joinToString(", ")

    /**
     * SQL text as SQL Server stores it (defaults, checks, filters) in the model's spelling: outer parentheses off,
     * names in brackets as the export writes them (`[status]` → `status`, `[Order]` → `"Order"`).
     */
    fun modelSql(sql: String): String {
        val text = unwrapped(sql)
        val out = StringBuilder()
        var at = 0
        for (t in SqlTokens.tokenize(text)) {
            if (t.kind == Token.Kind.QUOTED && t.text.startsWith("[")) {
                out.append(text, at, t.start).append(config.naming.quote(t.name))
                at = t.end
            }
        }
        return out.append(text, at, text.length).toString()
    }

    /** The free text of a computed column, in one spelling for scripts and the catalog. */
    fun computed(expression: String, persisted: Boolean): String {
        val text = modelSql(expression)
        // without a comment at the end, which would swallow the parenthesis
        return "AS (${SqlTokens.text(text, SqlTokens.tokenize(text))})" + if (persisted) " PERSISTED" else ""
    }

    /** [sql] without the parentheses SQL Server puts around what it stores: `((1))` → `1`. */
    fun unwrapped(sql: String): String {
        val tokens = SqlTokens.tokenize(sql)
        // the closing parenthesis of each opening one, found in one pass: a script may nest thousands
        val closing = IntArray(tokens.size) { -1 }
        val open = ArrayDeque<Int>()
        tokens.forEachIndexed { i, t ->
            if (t.isSymbol("(")) open.addLast(i)
            if (t.isSymbol(")")) open.removeLastOrNull()?.let { closing[it] = i }
        }
        var first = 0
        var last = tokens.lastIndex
        while (first < last && closing[first] == last) { first++; last-- }
        return if (first == 0) sql.trim() else sql.substring(tokens[first - 1].end, tokens[last + 1].start).trim()
    }

    /**
     * A default as SQL Server stores it: `('text')` and `(N'text')` become a value, `(getdate())` `CURRENT_TIMESTAMP`,
     * `CONVERT([date],getdate())` `CAST(GETDATE() AS date)`, anything else an expression without its outer parentheses.
     */
    fun defaultOf(sql: String): ColumnDefault {
        val types = config.typeSystem
        // the standard expressions in the spelling the export writes; SQL Server's own spelling has brackets
        val standard = (types.standardExpression(unwrapped(sql)) ?: types.standardExpression(modelSql(sql)))?.let { types.expression(it) }
        if (standard != null) return ColumnDefault.Expression(standard)
        val text = modelSql(sql)
        val tokens = SqlTokens.tokenize(text).filter { !it.isComment }
        val string = tokens.singleOrNull()
        if (string?.kind == Token.Kind.STRING && (string.text.startsWith("'") || string.text.startsWith("N'", ignoreCase = true))) return ColumnDefault.Literal(string.name)
        return ColumnDefault.Expression(text)
    }
}

/** A boolean option as PostgreSQL reads it: also `t`, `tr`, `y` …; it keeps the text as it was written. */
internal fun postgresTrue(value: String): Boolean = value.lowercase().let { it in setOf("on", "1") || (it.isNotEmpty() && ("true".startsWith(it) || "yes".startsWith(it))) }
