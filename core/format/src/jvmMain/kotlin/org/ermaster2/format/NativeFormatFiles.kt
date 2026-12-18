package org.ermaster2.format

import org.ermaster2.model.Diagram
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermission
import kotlin.random.Random

/**
 * Writes the diagram to [path]: completely to a temporary file next to it first, then moved over it, so no
 * half-written document remains on errors. The file keeps what it had: an existing file its POSIX permissions
 * (a symbolic link stays a link, its target is replaced), a new file the usual permissions of the user (umask),
 * unlike a file from `Files.createTempFile`, which only its owner could read.
 */
fun NativeFormat.write(diagram: Diagram, path: Path) {
    val target = if (Files.exists(path)) path.toRealPath() else path.toAbsolutePath()
    val permissions: Set<PosixFilePermission>? =
        if (Files.exists(target)) runCatching { Files.getPosixFilePermissions(target) }.getOrNull() else null
    val tmp = target.resolveSibling(".${target.fileName}.${Random.nextLong().toULong().toString(16)}.tmp")
    try {
        Files.writeString(tmp, write(diagram), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        if (permissions != null) Files.setPosixFilePermissions(tmp, permissions)
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } finally {
        Files.deleteIfExists(tmp)
    }
}

fun NativeFormat.read(path: Path): Diagram = read(Files.readString(path))
