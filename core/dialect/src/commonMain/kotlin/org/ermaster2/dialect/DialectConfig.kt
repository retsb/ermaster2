package org.ermaster2.dialect

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Table

/**
 * What ERMaster2 knows about one database, read from its configuration file `src/commonMain/dialects/<id>.json`
 * (schema: `dialect.schema.json` next to it). Logic built on it: [typeSystem], [naming], [ModelCheck];
 * the DDL syntax is code in the dialect modules ([Dialect]).
 */
@Serializable
data class DialectConfig(
    val id: String,
    val name: String,
    /**
     * Databases of one family share their SQL syntax, DDL generator and importers (`mysql`: MySQL and MariaDB);
     * `null` = a family of its own.
     */
    val family: String? = null,
    val identifiers: IdentifierRules,
    val types: TypeRules,
    val strings: StringRules = StringRules(),
    /** How the database writes common SQL in checks, index expressions and defaults; saving for another database rewrites it. */
    val sql: SqlRules = SqlRules(),
    /** How statements begin; the check of the model's own SQL finds typing errors with it. */
    val statements: Statements,
    /** Extensions (PostgreSQL `CREATE EXTENSION`) whose types and index methods the configuration knows. */
    val extensions: List<Extension> = emptyList(),
    /** Further extensions a model may need, offered for its list ([Diagram.extensions]); nothing more is known about them. */
    val suggestedExtensions: List<String> = emptyList(),
    /** Kinds of generated keys; empty = the database has no identity columns. */
    val keyGeneration: List<Identity> = emptyList(),
    /** How the DDL writes [Identity.AUTOINCREMENT]. */
    val autoIncrementKeyword: String = "AUTOINCREMENT",
    val features: Features,
    val indexMethods: IndexMethods,
    val newTable: NewTable,
    val export: Export,
    val examples: Examples = Examples(),
    /** Words highlighted in the DDL preview. */
    val keywords: Set<String> = emptySet(),
    /** Regular expressions (case ignored) typical of DDL for this database; the SQL file import guesses the database with them. */
    val ddlMarkers: List<String> = emptyList(),
    /**
     * Regular expressions (case ignored) of table options only this database of its [family] knows (MariaDB
     * `WITH SYSTEM VERSIONING`): saving for another database of the family removes them.
     */
    val ownTableOptions: List<String> = emptyList(),
) {
    /** Column types of this database. */
    val typeSystem: TypeSystem by lazy { TypeSystem(this) }

    /** Quoting of names and literals. */
    val naming: Naming by lazy { Naming(this) }

    /**
     * Which of [named], tables of [d] with the same name, `schema.name` or (with [schema] `null`) `name` means: the ones
     * in that schema or, unqualified, in the default one. Only if there are none, a looser reading: a table whose schema
     * is not known is found under the usual one ([IdentifierRules.defaultSchema]), and an unqualified name in any schema.
     */
    fun inSchema(d: Diagram, named: List<Table>, schema: String?, ignoreCase: Boolean = identifiers.caseInsensitive): List<Table> {
        if (!features.schemas) return named
        val wanted = schema ?: d.defaultSchema?.ifBlank { null }
        named.filter { d.schemaOf(it).equals(wanted, ignoreCase) }.ifEmpty { null }?.let { return it }
        return if (schema == null) named else named.filter { d.schemaOf(it) == null && schema.equals(identifiers.defaultSchema, ignoreCase) }
    }

    /** Whether [c] is a computed column that has no type of its own; one that is given is for information only. */
    fun isComputed(c: Column): Boolean = features.computedColumnsWithoutType && COMPUTED.containsMatchIn(c.rawConstraint)

    /** Schemas a script for [tables] (with their schemas resolved) creates: all but the one every database has. */
    fun schemasToCreate(tables: List<Table>): List<String> = tables.mapNotNull { it.schema?.ifBlank { null } }.distinct()
        .filterNot { it.equals(identifiers.defaultSchema, ignoreCase = identifiers.caseInsensitive) }

    /** The database has extensions a script creates (PostgreSQL `CREATE EXTENSION`). */
    val hasExtensions: Boolean get() = extensions.isNotEmpty()

    /** The name of an extension as the model keeps it, [written] as in SQL: without quotes in lower case. */
    fun extensionName(written: String): String = written.trim().let { name ->
        if (name.length > 1 && name.startsWith('"') && name.endsWith('"')) name.substring(1, name.length - 1).replace("\"\"", "\"") else name.lowercase()
    }

    /** Extensions to choose from for the list of [diagram]: those the export would not create yet, sorted. */
    fun extensionChoices(diagram: Diagram): List<String> =
        ((extensions.map { it.name } + suggestedExtensions).distinct() - extensionsUsed(diagram).map { it.name }.toSet()).sorted()

    /** Extensions the export of [diagram] creates: those its tables use ([extensionsDetected]) and those it lists itself. */
    fun extensionsUsed(diagram: Diagram): List<Extension> {
        if (!hasExtensions) return emptyList()
        val detected = extensionsDetected(diagram)
        val listed = diagram.extensions.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return extensions.filter { it in detected || it.name in listed } + listed.filter { name -> extensions.none { it.name == name } }.map { Extension(it) }
    }

    /**
     * Extensions the tables of [diagram] use, in configuration order: a column has one of their types (also as an array), or
     * an index or `EXCLUDE` constraint one of their methods or operator classes, or needs the default operator class
     * they give a type. View columns do not count, they are not part of the DDL.
     */
    fun extensionsDetected(diagram: Diagram): List<Extension> {
        if (!hasExtensions) return emptyList()
        val tables = diagram.tables.filter { !it.isView }
        val types = tables.flatMap { t -> t.columns.mapNotNull { (typeSystem.classify(it.type) as? TypeCheck.Known)?.base } }.toSet()
        val elements = tables.flatMap(::indexElements)
        val methods = elements.map { it.method }.toSet()
        val classes = elements.mapNotNull { it.operatorClass }.toSet()
        return extensions.filter { e ->
            e.types.any { it.lowercase() in types } || e.indexMethods.any { it.lowercase() in methods } || e.operatorClasses.any { it.lowercase() in classes } ||
                e.defaultClasses?.let { d -> elements.any { it.needsDefault(d) } } == true
        }
    }

    /** An element of an index or an `EXCLUDE` constraint; [type]: of its column, `null` for an expression; [equality]: excluded `WITH =`. */
    private class IndexElement(val method: String, val operatorClass: String?, val type: String?, val equality: Boolean = false)

    private fun IndexElement.needsDefault(d: DefaultClasses): Boolean {
        if (method != d.method || operatorClass != null || type == null || typeSystem.isArray(type)) return false
        return when (val check = typeSystem.classify(type)) {
            is TypeCheck.Known -> d.types.any { it.equals(check.base, ignoreCase = true) }
            // an enum or a domain; not in an index, where it may as well be a type with a class of its own (PostGIS geometry)
            TypeCheck.Unknown -> equality
            else -> false
        }
    }

    private fun indexElements(t: Table): List<IndexElement> {
        val columns = t.columns.associateBy { it.id }
        val byName = t.columns.associateBy { it.name.lowercase() }
        fun className(written: String) = written.substringBefore('(').trim().substringAfterLast('.').trim('"').lowercase().ifEmpty { null }
        val ofIndexes = t.indexes.flatMap { i ->
            val method = i.method?.trim()?.lowercase()?.ifEmpty { null } ?: indexMethods.default.orEmpty()
            i.columns.map { IndexElement(method, it.operatorClass?.let(::className), columns[it.columnId]?.type) }
        }
        return ofIndexes + (t.rawConstraints + t.columns.map { it.rawConstraint }).flatMap(ExcludeConstraint::parse).map {
            IndexElement(it.method, it.operatorClass?.let(::className), it.column?.let { name -> byName[name.lowercase()]?.type }, it.equality)
        }
    }

    /** An extension: [name] as in `CREATE EXTENSION`, [label] for display (pgvector for `vector`). */
    @Serializable
    data class Extension(
        val name: String,
        val label: String? = null,
        val types: List<String> = emptyList(),
        val indexMethods: List<String> = emptyList(),
        /** Operator classes that are named in an index (`gin_trgm_ops`). */
        val operatorClasses: List<String> = emptyList(),
        val defaultClasses: DefaultClasses? = null,
    ) {
        val displayName: String get() = label ?: name
    }

    /** The extension makes the index [method] take columns of [types] without naming an operator class (`btree_gist`). */
    @Serializable
    data class DefaultClasses(val method: String, val types: List<String>)

    @Serializable
    data class IdentifierRules(
        /** Longer names are truncated by the database (UTF-8 bytes); `null` = no limit. */
        val maxBytes: Int? = null,
        /** Longer names are refused by the database (characters); `null` = no limit. */
        val maxChars: Int? = null,
        /** Names longer than [maxBytes] are refused, not truncated (Oracle). */
        val maxBytesRefused: Boolean = false,
        /** Regular expression for names that need no quotes. */
        val plain: String,
        val quote: String,
        /** Schema every database has and connections usually work in (`public`, `dbo`); `null` = none of a fixed name. */
        val defaultSchema: String? = null,
        /** Names of the database's own tables start with it (SQLite `sqlite_sequence` …); imports skip them. */
        val internalPrefix: String? = null,
        /** Foreign key names are unique in the whole database, not per table (MySQL; older MariaDB such as 10.11). */
        val foreignKeyNamesPerDatabase: Boolean = false,
        /** Check constraint names are unique in the whole database, not per table (MySQL). */
        val checkNamesPerDatabase: Boolean = false,
        /** The constraints of a table (primary key, unique, check, foreign key) share one set of names (PostgreSQL). */
        val constraintNamesPerTable: Boolean = false,
        /** A check constraint's name differs from the table's other checks, unique constraints and foreign keys (MariaDB). */
        val checkNamesApartFromConstraints: Boolean = false,
        /** Primary key and unique constraint names are index names: unique in the schema with indexes, tables and views (PostgreSQL). */
        val keyNamesPerSchema: Boolean = false,
        /** All constraints of a schema (primary key, unique, check, foreign key) share one set of names (H2, Oracle). */
        val constraintNamesPerSchema: Boolean = false,
        /**
         * Primary key and unique constraint names are the names of their indexes: unique in the schema together with the
         * indexes, but apart from tables and views (Oracle).
         */
        val keyNamesAreIndexNames: Boolean = false,
        /**
         * Constraint names (primary key, unique, check, foreign key) share the names of the schema's tables and views
         * (SQL Server: all of them are objects of the schema).
         */
        val constraintNamesAmongTables: Boolean = false,
        /** `a` and `A` are the same name, even quoted (SQLite). */
        val caseInsensitive: Boolean = false,
        /** How the database stores unquoted names: `lower` (PostgreSQL), `upper`, `null` = as written. */
        val unquotedCase: String? = null,
        val reserved: Set<String> = emptySet(),
    )

    @Serializable
    data class StringRules(
        /** A backslash starts an escape sequence in string literals (MySQL); it is doubled to stand for itself. */
        val backslashEscapes: Boolean = false,
        /**
         * Prefix of literals with characters beyond ASCII, so that the database keeps them as Unicode (SQL Server
         * `N'…'`); `null` = none.
         */
        val nationalPrefix: String? = null,
        /**
         * A date or timestamp compared with a string needs a typed literal, `DATE '1900-01-01'` (Oracle reads the
         * string by the session's date format otherwise).
         */
        val typedDateLiterals: Boolean = false,
    )

    /**
     * Common SQL spelled the database's way. The source side is recognized ([castOperator], [anyArray],
     * [regexOperator], [droppedDefaults]), the target side written ([charLength], [regexMatch], [concat]).
     */
    @Serializable
    data class SqlRules(
        /** `x::text` casts (PostgreSQL): casts to text types are removed, others are left for the user to check. */
        val castOperator: Boolean = false,
        /** `x = ANY (ARRAY[…])` and `x <> ALL (ARRAY[…])` (PostgreSQL) mean `x IN (…)` and `x NOT IN (…)`. */
        val anyArray: Boolean = false,
        /** Functions for the length in characters; the first is written (MySQL `char_length`, SQL Server `len`). */
        val charLength: List<String> = emptyList(),
        /** The operator of a regular expression match the database writes (PostgreSQL `~`). */
        val regexOperator: String? = null,
        /** How the database writes a regular expression match of `{0}` against `{1}`; `null` = it has none. */
        val regexMatch: String? = null,
        /** The function that joins texts where `||` means something else (MySQL `CONCAT`, SQL Server); `null` = `||`. */
        val concat: String? = null,
        /** Array values are written as text in braces, `'{a,b}'` (PostgreSQL); elsewhere they become JSON arrays. */
        val arrayLiterals: Boolean = false,
        /** Regular expressions of defaults that mean nothing elsewhere and are removed (PostgreSQL `nextval(…)`). */
        val droppedDefaults: List<String> = emptyList(),
    )

    /** Words in upper case. The lists rather name too much: what is missing gives a wrong warning. */
    @Serializable
    data class Statements(
        /** First words of statements, also those of the command line client. */
        val first: Set<String>,
        /** Words that may stand between `CREATE`, `ALTER` or `DROP` and the kind of object. */
        val modifiers: Set<String> = emptySet(),
        /** Kinds of objects behind `CREATE`, `ALTER` and `DROP`, the first word of each. */
        val objects: Set<String>,
        /** What may follow `CREATE TYPE … AS`; empty = not checked. */
        val typeAs: List<String> = emptyList(),
    )

    @Serializable
    data class TypeRules(
        /** Type of a column just added in the editor. */
        val newColumn: String,
        val builtIn: List<String>,
        val aliases: Map<String, String> = emptyMap(),
        /** Built-in type → regular expression for spellings with extra words. */
        val patterns: Map<String, String> = emptyMap(),
        val arrays: Boolean = false,
        /** How an array type is written after its element type: `[]` (PostgreSQL) or ` array` (H2). */
        val arraySuffix: String = "[]",
        /** Every type name is accepted. */
        val freeNames: Boolean = false,
        /** No own types: an unknown type is an error. */
        val onlyBuiltIn: Boolean = false,
        /** The database has `CREATE TYPE` or `CREATE DOMAIN`: types the model's own SQL creates are known ([OwnSql.createdTypes]). */
        val createTypes: Boolean = false,
        /** Words after the type name and modifier, e.g. `unsigned`, allowed for some types. */
        val suffixes: List<SuffixRule> = emptyList(),
        /** Types that need a length, e.g. `varchar(255)`. */
        val lengthRequired: List<String> = emptyList(),
        /** Types that take no modifier in parentheses, e.g. `date`. */
        val noArguments: List<String> = emptyList(),
        /** Types whose modifier lists string values, e.g. `enum('a', 'b')`. */
        val stringArguments: List<String> = emptyList(),
        /** Types whose modifier holds words, not checked, e.g. `geometry(point, 4326)` (H2). */
        val freeArguments: List<String> = emptyList(),
        /** Type → words its length may carry, e.g. `varchar2(10 char)` (Oracle). */
        val lengthUnits: Map<String, List<String>> = emptyMap(),
        /** Type → words that may stand instead of its length, e.g. `varchar(max)` (SQL Server). */
        val wordArguments: Map<String, List<String>> = emptyMap(),
        /**
         * Type → the arguments it has when written without them, e.g. `decimal` → `18,0` (SQL Server); used where
         * types have to be identical ([Features.foreignKeyTypesIdentical]).
         */
        val defaultArguments: Map<String, String> = emptyMap(),
        /** Type → the oldest version of the database that has it, e.g. `json` → `2025` (SQL Server). */
        val minimumVersions: Map<String, String> = emptyMap(),
        /**
         * Types that cannot be in keys, unique constraints, plain indexes and foreign keys (MySQL TEXT, BLOB, JSON); with
         * [Features.longTypeIndexes] only in primary and foreign keys. A base name, or a type with its argument such as
         * `varchar(max)` (SQL Server).
         */
        val notInKeys: List<String> = emptyList(),
        /** Types whose column is NOT NULL unless the script says `NULL` (SQL Server `sysname`). */
        val notNullByDefault: List<String> = emptyList(),
        /**
         * Types that cannot be part of a primary key or a unique constraint or index, and so of a foreign key → the type
         * saving for the database uses there instead (Oracle: `timestamp with time zone` → `timestamp with local time zone`).
         */
        val notInUniqueKeys: Map<String, String> = emptyMap(),
        /** Types a check constraint cannot compare (Oracle LOBs): a column a check uses must not have them. */
        val notInChecks: List<String> = emptyList(),
        /** Types that take a default only as an expression in parentheses (MySQL TEXT, BLOB, JSON, geometry). */
        val expressionDefaultOnly: List<String> = emptyList(),
        /** Key-generating type → base type. */
        val autoIncrement: Map<String, String> = emptyMap(),
        val identityTypes: List<String> = emptyList(),
        val compatible: List<Set<String>> = emptyList(),
        /**
         * Type affinity (SQLite): the first rule whose text occurs in the type name gives the affinity, otherwise
         * [defaultAffinity]. With rules, foreign key columns are compatible when their affinities are equal.
         */
        val affinity: List<AffinityRule> = emptyList(),
        val defaultAffinity: String? = null,
        /** Types allowed in STRICT tables. */
        val strictTypes: List<String> = emptyList(),
        /** Types with one numeric modifier → smallest and largest value, e.g. `vector` → 1, 16000. */
        val argumentRanges: Map<String, List<Int>> = emptyMap(),
        /** Translation of types to and from other databases; `null` = not described. */
        val portable: PortableRules? = null,
    )

    /** Types of this database in neutral terms ([PortableKind]), for saving a model for another database. */
    @Serializable
    data class PortableRules(
        /** Base type (lower case, as [TypeSystem.classify] names it), or a type with a word argument such as `varchar(max)` → kind. */
        val from: PortableSources = emptyMap(),
        /** Kind → type of this database. */
        val to: PortableTargets = emptyMap(),
        /** Built-in types without a kind: kept as written and reported. */
        val withoutEquivalent: List<String> = emptyList(),
        /** A decimal with scale 0 and up to 18 digits is an integer kind: `number(10)` → int64 (Oracle has no integer types). */
        val decimalIntegers: Boolean = false,
        /** Suffix words of integer types that need the next wider kind, e.g. `unsigned` (MySQL). */
        val widerWith: List<String> = emptyList(),
        /** Standard expressions of defaults (`currentTimestamp` …) → spellings; the first is written, all are recognized. */
        val expressions: Map<String, List<String>> = emptyMap(),
        /** Standard expressions that take the fractional seconds of their column: `CURRENT_TIMESTAMP(6)` for `datetime(6)` (MySQL). */
        val precisionExpressions: List<String> = emptyList(),
        /** How a boolean default is written: the values for true and false (SQL Server `1`, `0`); empty = `TRUE`, `FALSE`. */
        val booleans: List<String> = emptyList(),
    )

    /** The kind of a type of this database, and what the type has that the kind does not. */
    @Serializable
    data class PortableSource(
        val kind: PortableKind,
        val loss: TypeLoss? = null,
        /** The modifier the kind gets where the type has none: `money` → decimal `(19, 2)`, `inet` → varchar `(43)`. */
        val arguments: List<String>? = null,
        /**
         * The type lists its values (`enum('a', 'b')`, `set(…)`): `longest` = a varchar as long as the longest value
         * (one value at a time), `all` = as long as all values with commas between them (several at once).
         */
        val values: String? = null,
    )

    /** A type of this database for a [PortableKind]. */
    @Serializable
    data class PortableTarget(
        val type: String,
        /** The modifier of the source type is kept, e.g. `(20)` of `varchar(20)`. */
        val arguments: Boolean = true,
        /** Used when the source type has no modifier, e.g. `varchar(255)` where a length is required. */
        val withoutArguments: String? = null,
        /** What [withoutArguments] loses, e.g. [TypeLoss.LENGTH] for `varchar(255)` from a `varchar` without length. */
        val withoutArgumentsLoss: TypeLoss? = null,
        /** Largest value, shown with the choices, e.g. `4 GB`. */
        val size: String? = null,
        val loss: TypeLoss? = null,
        /** Other types the user can choose instead; this target is the default. */
        val alternatives: List<PortableTarget> = emptyList(),
    ) {
        /** This target and its alternatives: the choices of a rule, the default first. */
        val choices: List<PortableTarget> get() = listOf(this) + alternatives
    }

    @Serializable
    data class AffinityRule(val contains: String, val affinity: String)

    /** [pattern] (regular expression on the end of the lower-case type) is allowed after [types]; [significant]: FK columns must agree on it. */
    @Serializable
    data class SuffixRule(val pattern: String, val types: List<String>, val significant: Boolean = false)

    @Serializable
    data class Features(
        val schemas: Boolean = false,
        val comments: Boolean = false,
        val materializedViews: Boolean = false,
        val collation: Boolean = false,
        val operatorClasses: Boolean = false,
        val indexInclude: Boolean = false,
        val partialIndexes: Boolean = false,
        val nullsNotDistinct: Boolean = false,
        val deferrableUnique: Boolean = false,
        /** Storage parameters of an index (`WITH (…)`). */
        val indexOptions: Boolean = false,
        /** STRICT tables (SQLite). */
        val strictTables: Boolean = false,
        /** WITHOUT ROWID tables (SQLite). */
        val withoutRowid: Boolean = false,
        /** Row-level security of tables with policies (PostgreSQL). */
        val rowSecurity: Boolean = false,
        /** Views that read with the rights of who uses them, `security_invoker` (PostgreSQL). */
        val securityInvokerViews: Boolean = false,
        /** Key generation only on the single primary key column (SQLite AUTOINCREMENT). */
        val keyGenerationOnPrimaryKeyOnly: Boolean = false,
        /** Key generation on at most one column per table, the first column of a key or index (MySQL AUTO_INCREMENT). */
        val keyGenerationStartsKey: Boolean = false,
        /** The database creates an index for a foreign key without one (MySQL). */
        val foreignKeyIndexes: Boolean = false,
        /** Index names are unique per table only (MySQL); otherwise they share the names of tables and views. */
        val indexNamesPerTable: Boolean = false,
        /** Index names are unique per schema among the indexes only, apart from tables and views (H2). */
        val indexNamesApartFromTables: Boolean = false,
        /** The primary key constraint can have a name of its own. */
        val namedPrimaryKey: Boolean = true,
        /** Index elements can be expressions, e.g. `lower(name)` (not MariaDB). */
        val expressionIndexes: Boolean = true,
        /**
         * Unique constraints and plain indexes take the [TypeRules.notInKeys] types too (MariaDB: unique as a hash, an
         * index over a prefix); primary and foreign keys do not.
         */
        val longTypeIndexes: Boolean = false,
        /**
         * A unique constraint over one column comes back as a unique column (MySQL, MariaDB: both are a unique index;
         * Oracle: its import reads it so); saving for this database makes it a unique column. Deferrable ones stay.
         */
        val uniqueConstraintIsColumn: Boolean = false,
        /**
         * A column a foreign key changes (ON UPDATE CASCADE or SET NULL, ON DELETE SET NULL) cannot be part of a
         * CHECK constraint (MySQL, MariaDB).
         */
        val checksExcludeForeignKeyActions: Boolean = false,
        /** A computed column (free text `AS (…)`) has no type: the database derives it and refuses a written one (SQL Server). */
        val computedColumnsWithoutType: Boolean = false,
        /** Key generation on one column per table only, and not together with a default (Oracle). */
        val singleKeyGeneration: Boolean = false,
        /**
         * Two indexes or keys may have the same columns in the same order; `false`: the database refuses an index or
         * unique constraint whose column list another index, the primary key or a unique constraint has already (Oracle).
         */
        val sameColumnIndexes: Boolean = true,
        /** A foreign key column must have the base type of its parent column, otherwise the database refuses the key (Oracle). */
        val foreignKeyTypesMatch: Boolean = false,
        /** The empty string is stored as NULL (Oracle). */
        val emptyStringIsNull: Boolean = false,
        /**
         * A foreign key column must have exactly the type of its parent column, with the same length, precision and
         * collation (SQL Server); stricter than [foreignKeyTypesMatch].
         */
        val foreignKeyTypesIdentical: Boolean = false,
        /**
         * A unique constraint or index admits a single NULL: NULLs count as equal, as with NULLS NOT DISTINCT, which is
         * therefore not written (SQL Server).
         */
        val uniqueNullsEqual: Boolean = false,
        /**
         * Foreign keys whose action changes the child (CASCADE, SET NULL, SET DEFAULT) must not form a cycle, reference
         * their own table or reach a table on two paths, separately for ON DELETE and ON UPDATE (SQL Server).
         */
        val singleCascadePaths: Boolean = false,
        /** The parent of a foreign key named without a schema is looked for in the child's schema, not in the current one (H2). */
        val parentInChildSchema: Boolean = false,

        /** ON DELETE/UPDATE SET DEFAULT needs a default on every NOT NULL column of the foreign key (SQL Server). */
        val setDefaultNeedsDefault: Boolean = false,
        /** Actions for `ON DELETE`, and for `ON UPDATE` unless [updateActions] is given. */
        val referentialActions: List<ReferentialAction>,
        /** Actions for `ON UPDATE`; `null` = [referentialActions] (Oracle: none but NO ACTION, which is not written). */
        val updateActions: List<ReferentialAction>? = null,
    ) {
        /** Actions allowed for `ON UPDATE`. */
        val onUpdateActions: List<ReferentialAction> get() = updateActions ?: referentialActions
    }

    @Serializable
    data class IndexMethods(
        val default: String? = null,
        val all: List<String>,
        /** Method → `any` (any number of columns) or `single` (one column only) for supporting a foreign key. */
        val foreignKey: Map<String, String> = emptyMap(),
        /** What an index of a method can do; methods without rules can do everything. */
        val rules: Map<String, MethodRules> = emptyMap(),
    ) {
        /** Rules of [method] (`null` = the default method), if the configuration has some. */
        fun rulesOf(method: String?): MethodRules? = rules[method?.trim()?.lowercase()?.ifEmpty { null } ?: default]
    }

    /** What an index of one method can do; `false` = the method refuses it. */
    @Serializable
    data class MethodRules(
        val unique: Boolean = true,
        val multiColumn: Boolean = true,
        val include: Boolean = true,
        /** `DESC` on an element. */
        val order: Boolean = true,
        /** The indexed columns must be NOT NULL (MySQL SPATIAL). */
        val notNull: Boolean = false,
        /** Storage parameters → range of a numeric value (`null` = any value); `null` = not checked. */
        val options: Map<String, List<Int>?>? = null,
        /** Placeholder of the options field. */
        val example: String? = null,
        /** Column types the method indexes (base names); `null` = any. */
        val types: Map<String, TypeRule>? = null,
        /** Most indexes of the method per table, e.g. one clustered index (SQL Server); `null` = any number. */
        val perTable: Int? = null,
    )

    /** How a method indexes one column type. */
    @Serializable
    data class TypeRule(
        /** The column type needs its modifier, e.g. `vector(3)`. */
        val needsDimensions: Boolean = false,
        val maxDimensions: Int? = null,
        /** Empty = the method takes no operator class (H2 SPATIAL). */
        val operatorClasses: List<String> = emptyList(),
        /** Used when an element names no operator class; `null` = one has to be named. */
        val defaultOperatorClass: String? = null,
    )

    @Serializable
    data class NewTable(val primaryKey: PrimaryKey) {
        @Serializable
        data class PrimaryKey(val name: String, val type: String, val keyGeneration: Identity? = null)
    }

    @Serializable
    data class Export(
        val options: Set<String>,
        /** Option → short SQL hint in the export dialog. */
        val hints: Map<String, String> = emptyMap(),
    ) {
        /** [o] with the defaults for what the database does not offer. */
        fun offered(o: DdlOptions): DdlOptions {
            val default = DdlOptions()
            fun pick(key: String, value: (DdlOptions) -> Boolean) = value(if (key in options) o else default)
            return DdlOptions(
                dropTables = pick("dropTables") { it.dropTables },
                extensions = pick("extensions") { it.extensions },
                createSchemas = pick("createSchemas") { it.createSchemas },
                foreignKeys = pick("foreignKeys") { it.foreignKeys },
                indexes = pick("indexes") { it.indexes },
                comments = pick("comments") { it.comments },
                serialAsIdentity = pick("serialAsIdentity") { it.serialAsIdentity },
                ownSql = pick("ownSql") { it.ownSql },
            )
        }
    }

    /** SQL examples for placeholders; [tableOptions] `null` = free-text table options are unusual (field hidden when empty). */
    @Serializable
    data class Examples(val tableOptions: String? = null, val freeConstraint: String? = null, val indexOptions: String? = null)

    companion object {
        private val COMPUTED = Regex("""^\s*AS\b""", RegexOption.IGNORE_CASE)

        private val json = Json { ignoreUnknownKeys = true }

        /** One lazy value per database: parsed on first use, safe when several threads ask at once (MCP server, tests). */
        private val cache: Map<Database, Lazy<DialectConfig>> = Database.entries.associateWith { database ->
            lazy {
                val text = DialectSources.files[database.id] ?: error("No configuration file for ${database.id}")
                json.decodeFromString(serializer(), text).also { check(it.id == database.id) { "${database.id}.json has id ${it.id}" } }
            }
        }

        /** Configuration of [database]; parsed once. */
        fun of(database: Database): DialectConfig = cache.getValue(database).value
    }
}
