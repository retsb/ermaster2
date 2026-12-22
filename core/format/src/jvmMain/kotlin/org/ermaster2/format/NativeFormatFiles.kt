package org.ermaster2.format

import org.ermaster2.model.Diagram
import java.nio.file.AccessDeniedException
import java.nio.file.FileSystemException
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
        replace(tmp, target)
    } finally {
        // a file that cannot be deleted right now must not hide the error above
        runCatching { Files.deleteIfExists(tmp) }
    }
}

private val WINDOWS = System.getProperty("os.name").startsWith("Windows")

/**
 * Moves [tmp] over [target]. On Windows this is refused while another program has one of the two open; virus scanners and
 * the search index do that for a moment after every change, so it is tried again for about a second. A write-protected
 * target is refused at once.
 */
internal fun replace(tmp: Path, target: Path) {
    var wait = 10L
    while (true) {
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            return
        } catch (e: FileSystemException) {
            // Windows reports an open target as "access denied" and an open source without a type of its own
            val inUse = e is AccessDeniedException || e.javaClass == FileSystemException::class.java
            val writable = !Files.exists(target) || Files.isWritable(target)
            if (!WINDOWS || !inUse || !writable || wait > 640) throw e
            Thread.sleep(wait)
            wait *= 2
        }
    }
}

fun NativeFormat.read(path: Path): Diagram = read(Files.readString(path))
