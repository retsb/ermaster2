package org.ermaster2.erm

import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.edit.DatabaseConversion
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.name
import kotlin.io.path.readText

/**
 * The test corpus in `corpus/` (system property `ermaster2.corpus`): `erm/` holds ERMaster models with the DDL
 * ERMaster made for them (anonymized real-world models); `showcase/` a native model that uses
 * about every feature of the model, with the PostgreSQL DDL it is imported from; `public/<database>/` DDL scripts of
 * other projects, `public/erm/` their ERMaster models.
 */
object TestCorpus {
    val dir: Path = Path.of(System.getProperty("ermaster2.corpus"))

    /** The ERMaster models (`.erm` in `erm/` and `public/erm/`), sorted. */
    fun ermFiles(): List<Path> = files("erm")

    /** All models: the ERMaster ones, then the native ones (`.erm2`), sorted. */
    fun modelFiles(): List<Path> = files("erm", "erm2")

    /** The DDL scripts other projects wrote for [database] (`public/<database>/`), sorted (#111). */
    fun scripts(database: Database): List<Path> = files("sql").filter { it.startsWith(dir.resolve("public").resolve(database.id)) }

    /** Every model a database test runs in [database]: all models, saved for it, and the scripts written for it ([loadFor]). */
    fun filesFor(database: Database): List<Path> = modelFiles() + scripts(database)

    /** Name of a test or an output file for [file]; several scripts may have the name of a model or of each other. */
    fun label(file: Path): String = if (file.extension == "sql") "public-${file.name}" else file.name

    /** The model in [file], imported (`.erm`, a script in `public/<database>/`) or read (`.erm2`). */
    fun load(file: Path): Diagram = when (file.extension) {
        "erm2" -> NativeFormat.read(file.readText())
        "sql" -> DdlImporter.import(file.readText(), Database.entries.single { it.id == file.parent.name }).diagram
        else -> ErmImporter.import(file).diagram
    }

    /**
     * The model in [file] saved for [database] as the app does it, without what its report lists for checking by hand:
     * views and free-text constraints of tables and columns (PostgreSQL SQL, MySQL's `SRID 4326`; one model has a
     * constraint over a column that does not exist) and columns of types without a counterpart there, which the
     * conversion keeps as they are, with the checks over them, and the known gaps
     * of the conversion ([conversionGaps]). A model that is already for [database] (a showcase of that database)
     * comes as it is, except for the known gaps; a script for [database] comes without its views and free-text constraints, which may need functions
     * the model does not hold. Own SQL stays out in any case: it is run by the real client of the database ([OwnSqlScripts]), and an import from the
     * database only reports what it created.
     */
    fun loadFor(file: Path, database: Database): Diagram {
        val model = load(file).copy(sqlBlocks = emptyList())
        if (model.database == database && file.extension != "sql") return withoutGaps(model, file, database)
        val converted = withoutGaps(if (model.database == database) model else DatabaseConversion.convert(model, database).diagram, file, database)
        val types = DialectConfig.of(database).typeSystem
        var d = converted.copy(
            tables = converted.tables.filter { !it.isView }.map { t -> t.copy(rawConstraints = emptyList(), columns = t.columns.map { it.copy(rawConstraint = "") }) },
        )
        for (t in d.tables) {
            val unknown = t.columns.filter { types.classify(it.type) !is TypeCheck.Known }
            d = DiagramEdits.deleteColumns(d, t.id, unknown.mapTo(HashSet()) { it.id })
            // and the checks over them (free text, which deleting a column does not touch)
            val words = unknown.map { Regex("""\b${Regex.escape(it.name)}\b""", RegexOption.IGNORE_CASE) }
            d = d.copy(tables = d.tables.map { u -> if (u.id != t.id) u else u.copy(checkConstraints = u.checkConstraints.filterNot { k -> words.any { it.containsMatchIn(k.expression) } }) })
        }
        return d
    }

    /**
     * Gaps of "save for another database" the corpus runs into (#107), from `known-differences-conversion.tsv`:
     * (and what a script in `public/` holds that the model does not keep; its `<model file>` is the path in `corpus/`),
     * `<model file><TAB><target databases, comma-separated><TAB><element><TAB><why>`, where the element is
     * `check <table>: <expression>` (a check of the table), `default <table>.<column>`, `index <table>.<index>`, `options <table>.` (the table options), `column <table>.<column>` or
     * `unique <table>: <column>, …` (a unique constraint or a unique column, with the foreign keys to it); `<table>` is `<schema>.<table>` where the converted table has a schema.
     */
    private val conversionGaps: List<List<String>> by lazy {
        val file = dir.resolve("known-differences-conversion.tsv")
        if (!Files.isRegularFile(file)) return@lazy emptyList()
        Files.readAllLines(file).filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
            line.split('\t').also { require(it.size == 4) { "$file: expected <model><TAB><databases><TAB><element><TAB><why>: $line" } }
        }
    }

    /** [d] without the known gaps of its conversion from [file] to [database]; an entry that matches nothing fails. */
    private fun withoutGaps(d: Diagram, file: Path, database: Database): Diagram {
        var result = d
        for ((model, databases, element) in conversionGaps) {
            if (model != (if (file.extension == "sql") dir.relativize(file).invariantSeparatorsPathString else file.name) || database.id !in databases.split(',').map { it.trim() }) continue
            val (kind, what) = element.split(' ', limit = 2)
            // the table, with its schema where it has one: <schema.table>: … or <schema.table>.<name>
            val table = if (kind == "check" || kind == "unique") what.substringBefore(':').trim() else what.substringBeforeLast('.').trim()
            val name = (if (kind == "check" || kind == "unique") what.substringAfter(':') else what.substringAfterLast('.')).trim()
            val before = result
            var unique: Pair<String, List<String>>? = null
            result = result.copy(
                tables = result.tables.map { t ->
                    if (table != t.name && table != "${result.schemaOf(t)}.${t.name}") {
                        t
                    } else {
                        when (kind) {
                            "check" -> t.copy(checkConstraints = t.checkConstraints.filterNot { it.expression.trim() == name })
                            "default" -> t.copy(columns = t.columns.map { c -> if (c.name == name) c.copy(default = null) else c })
                            "index" -> t.copy(indexes = t.indexes.filterNot { it.name == name })
                            "options" -> t.copy(rawOptions = "")
                            "column" -> t.copy(columns = t.columns.filterNot { it.name == name })
                            "unique" -> {
                                val names = name.split(',').map { it.trim() }
                                val ids = names.map { n -> t.columns.single { it.name == n }.id }
                                t.copy(
                                    columns = t.columns.map { c -> if (names == listOf(c.name)) c.copy(unique = false, uniqueName = null) else c },
                                    uniqueConstraints = t.uniqueConstraints.filterNot { it.columnIds == ids },
                                ).also { parent -> unique = parent.id to ids }
                            }
                            else -> error("unknown element in known-differences-conversion.tsv: $element")
                        }
                    }
                },
            )
            // a foreign key needs the unique key it points to
            unique?.let { (parent, ids) ->
                result = result.copy(relationships = result.relationships.filterNot { r -> r.parentTableId == parent && r.columns.map { it.parentColumnId } == ids })
            }
            check(result != before) { "known-differences-conversion.tsv: $model to ${database.id}: $element matches nothing" }
        }
        return result
    }

    private fun files(vararg extensions: String): List<Path> = Files.walk(dir).use { s ->
        s.filter { Files.isRegularFile(it) && it.extension in extensions }
            .sorted(compareBy({ extensions.indexOf(it.extension) }, { dir.relativize(it).invariantSeparatorsPathString }))
            .toList()
    }
}
