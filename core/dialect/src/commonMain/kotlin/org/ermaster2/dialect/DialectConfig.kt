package org.ermaster2.dialect

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.ermaster2.model.Database
import org.ermaster2.model.Identity
import org.ermaster2.model.ReferentialAction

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
) {
    /** Column types of this database. */
    val typeSystem: TypeSystem by lazy { TypeSystem(this) }
    /** Quoting of names and literals. */
    val naming: Naming by lazy { Naming(this) }

    @Serializable
    data class IdentifierRules(
        /** Longer names are truncated by the database (UTF-8 bytes); `null` = no limit. */
        val maxBytes: Int? = null,
        /** Longer names are refused by the database (characters); `null` = no limit. */
        val maxChars: Int? = null,
        /** Regular expression for names that need no quotes. */
        val plain: String,
        val quote: String,
        /** Schema of tables without one; `null` = no schemas. */
        val defaultSchema: String? = null,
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
    )

    @Serializable
    data class TypeRules(
        val builtIn: List<String>,
        val aliases: Map<String, String> = emptyMap(),
        /** Built-in type → regular expression for spellings with extra words. */
        val patterns: Map<String, String> = emptyMap(),
        val arrays: Boolean = false,
        /** Every type name is accepted. */
        val freeNames: Boolean = false,
        /** No own types: an unknown type is an error. */
        val onlyBuiltIn: Boolean = false,
        /** Words after the type name and modifier, e.g. `unsigned`, allowed for some types. */
        val suffixes: List<SuffixRule> = emptyList(),
        /** Types that need a length, e.g. `varchar(255)`. */
        val lengthRequired: List<String> = emptyList(),
        /** Types that take no modifier in parentheses, e.g. `date`. */
        val noArguments: List<String> = emptyList(),
        /** Types whose modifier lists string values, e.g. `enum('a', 'b')`. */
        val stringArguments: List<String> = emptyList(),
        /**
         * Types that cannot be in keys, unique constraints, plain indexes and foreign keys (MySQL TEXT, BLOB, JSON); with
         * [Features.longTypeIndexes] only in primary and foreign keys.
         */
        val notInKeys: List<String> = emptyList(),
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
    )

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
        /** STRICT tables (SQLite). */
        val strictTables: Boolean = false,
        /** WITHOUT ROWID tables (SQLite). */
        val withoutRowid: Boolean = false,
        /** Key generation only on the single primary key column (SQLite AUTOINCREMENT). */
        val keyGenerationOnPrimaryKeyOnly: Boolean = false,
        /** Key generation on at most one column per table, the first column of a key or index (MySQL AUTO_INCREMENT). */
        val keyGenerationStartsKey: Boolean = false,
        /** The database creates an index for a foreign key without one (MySQL). */
        val foreignKeyIndexes: Boolean = false,
        /** Index names are unique per table only (MySQL); otherwise they share the names of tables and views. */
        val indexNamesPerTable: Boolean = false,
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
         * A column a foreign key changes (ON UPDATE CASCADE or SET NULL, ON DELETE SET NULL) cannot be part of a
         * CHECK constraint (MySQL, MariaDB).
         */
        val checksExcludeForeignKeyActions: Boolean = false,
        val referentialActions: List<ReferentialAction>,
    )

    @Serializable
    data class IndexMethods(
        val default: String? = null,
        val all: List<String>,
        /** Method → `any` (any number of columns) or `single` (one column only) for supporting a foreign key. */
        val foreignKey: Map<String, String> = emptyMap(),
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
    )

    /** SQL examples for placeholders; [tableOptions] `null` = free-text table options are unusual (field hidden when empty). */
    @Serializable
    data class Examples(val tableOptions: String? = null, val freeConstraint: String? = null)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val cache = mutableMapOf<Database, DialectConfig>()

        /** Configuration of [database]; parsed once. */
        fun of(database: Database): DialectConfig = cache.getOrPut(database) {
            val text = DialectSources.files[database.id] ?: error("No configuration file for ${database.id}")
            json.decodeFromString(serializer(), text).also { check(it.id == database.id) { "${database.id}.json has id ${it.id}" } }
        }
    }
}
