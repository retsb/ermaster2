package org.ermaster2.app

import org.ermaster2.model.Database
import java.nio.file.Files
import java.nio.file.Path

/** Directory for file dialogs: that of the saved or imported file. */
val EditorState.directory: Path? get() = (path ?: importedFrom)?.toAbsolutePath()?.parent

/** Throws with a message for the user if the file cannot be read or is for another database than [database]. */
fun OlderVersion.Companion.read(file: Path, database: Database): OlderVersion = read(file, Files.readString(file), database)
