package org.ermaster2.cli

import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_CHAR
import java.lang.foreign.ValueLayout.JAVA_INT
import java.nio.file.Files
import java.nio.file.Path

/**
 * Java gets the arguments in the system's encoding: on Windows the ANSI code page, on Linux that of the locale (ASCII in
 * many containers and CI jobs). Characters it lacks (`顧客` on a Western system) arrive as `?` and would be written into
 * the model like that. So they are read from the system itself.
 */
internal object Arguments {

    /** [args] with all their characters; unchanged where the system does not give them out. */
    fun restore(args: List<String>): List<String> {
        val full = runCatching {
            when {
                // started by java.exe, the command line also holds Java's own options
                System.getProperty("os.name").startsWith("Windows") -> if (System.getProperty("jpackage.app-path") == null) args else windows().drop(1)
                Files.exists(PROC) -> linux(Files.readAllBytes(PROC)).takeLast(args.size)
                else -> args
            }
        }.getOrDefault(args)
        return if (full.size == args.size) full else args
    }

    private val PROC = Path.of("/proc/self/cmdline")

    /** Every argument ends with a zero byte; throws if they are not UTF-8. */
    fun linux(bytes: ByteArray): List<String> = bytes.decodeToString(throwOnInvalidSequence = true).split('\u0000').dropLast(1)

    /** The words of this process's command line, the program first. */
    fun windows(): List<String> = Arena.ofConfined().use { arena ->
        val linker = Linker.nativeLinker()
        val kernel = SymbolLookup.libraryLookup("kernel32", arena)
        val shell = SymbolLookup.libraryLookup("shell32", arena)
        fun call(library: SymbolLookup, name: String, type: FunctionDescriptor, vararg values: Any): MemorySegment =
            linker.downcallHandle(library.find(name).orElseThrow(), type).invokeWithArguments(*values) as MemorySegment
        val line = call(kernel, "GetCommandLineW", FunctionDescriptor.of(ADDRESS))
        val count = arena.allocate(JAVA_INT)
        val words = call(shell, "CommandLineToArgvW", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS), line, count)
        check(words.address() != 0L) { "CommandLineToArgvW failed" }
        try {
            val n = count.get(JAVA_INT, 0)
            val list = words.reinterpret(ADDRESS.byteSize() * n)
            List(n) { i -> text(list.getAtIndex(ADDRESS, i.toLong())) }
        } finally {
            call(kernel, "LocalFree", FunctionDescriptor.of(ADDRESS, ADDRESS), words)
        }
    }

    private fun text(address: MemorySegment): String = buildString {
        val memory = address.reinterpret(Long.MAX_VALUE)
        var i = 0L
        while (true) {
            val c = memory.getAtIndex(JAVA_CHAR, i++)
            if (c == '\u0000') break
            append(c)
        }
    }
}
