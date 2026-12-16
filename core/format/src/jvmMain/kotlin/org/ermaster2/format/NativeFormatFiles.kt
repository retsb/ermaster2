package org.ermaster2.format

import org.ermaster2.model.Diagram
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** Writes the diagram to [path]: completely to a temporary file first, then replaced, so no half-written document remains on errors. */
fun NativeFormat.write(diagram: Diagram, path: Path) {
    val tmp = Files.createTempFile(path.toAbsolutePath().parent, ".${path.fileName}", ".tmp")
    try {
        Files.writeString(tmp, write(diagram))
        Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } finally {
        Files.deleteIfExists(tmp)
    }
}

fun NativeFormat.read(path: Path): Diagram = read(Files.readString(path))
