package org.ermaster2.erm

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
import kotlin.io.path.readText

/**
 * The test corpus in `corpus/` (system property `ermaster2.corpus`): `erm/` holds ERMaster models with the DDL
 * ERMaster made for them (anonymized real-world models); `showcase/` a native model that uses
 * about every feature of the model, with the PostgreSQL DDL it is imported from.
 */
object TestCorpus {
    val dir: Path = Path.of(System.getProperty("ermaster2.corpus"))

    /** The ERMaster models (`.erm` in `erm/`), sorted. */
    fun ermFiles(): List<Path> = files("erm")

    /** All models: the ERMaster ones, then the native ones (`.erm2`), sorted. */
    fun modelFiles(): List<Path> = files("erm", "erm2")

    /** The model in [file], imported (`.erm`) or read (`.erm2`). */
    fun load(file: Path): Diagram =
        if (file.extension == "erm2") NativeFormat.read(file.readText()) else ErmImporter.import(file).diagram

    /**
     * The model in [file] saved for [database] as the app does it, without what its report lists for checking by hand:
     * views and free-text constraints (PostgreSQL SQL; one model has a constraint over a column that does not exist)
     * and columns of types without a counterpart there, which the conversion keeps as they are.
     */
    fun loadFor(file: Path, database: Database): Diagram {
        val converted = DatabaseConversion.convert(load(file), database).diagram
        val types = DialectConfig.of(database).typeSystem
        var d = converted.copy(tables = converted.tables.filter { !it.isView }.map { it.copy(rawConstraints = emptyList()) })
        for (t in d.tables) {
            val unknown = t.columns.filter { types.classify(it.type) !is TypeCheck.Known }.mapTo(HashSet()) { it.id }
            d = DiagramEdits.deleteColumns(d, t.id, unknown)
        }
        return d
    }

    private fun files(vararg extensions: String): List<Path> = Files.walk(dir).use { s ->
        s.filter { Files.isRegularFile(it) && it.extension in extensions }
            .sorted(compareBy({ extensions.indexOf(it.extension) }, { dir.relativize(it).invariantSeparatorsPathString }))
            .toList()
    }
}
