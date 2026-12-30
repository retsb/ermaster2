package org.ermaster2.app

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.edit.DiagramValidator
import org.ermaster2.format.NativeFormat
import org.ermaster2.format.read
import org.ermaster2.model.Database
import org.ermaster2.model.Txt
import java.nio.file.Path

/** Directory for file dialogs: that of the saved or imported file. */
val EditorState.directory: Path? get() = (path ?: importedFrom)?.toAbsolutePath()?.parent

/** Throws with a message for the user if the file cannot be read or is for another database than [database]. */
fun OlderVersion.Companion.read(file: Path, database: Database): OlderVersion {
    val result = DiagramValidator.repair(NativeFormat.read(file))
    require(result.diagram.database == database) {
        Txt.compare.otherDatabase(older = DialectConfig.of(result.diagram.database).name, open = DialectConfig.of(database).name)
    }
    return OlderVersion(file, ViewColumns.refresh(result.diagram), result.problems.size)
}
