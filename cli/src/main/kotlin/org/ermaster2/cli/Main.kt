package org.ermaster2.cli

import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.PrintStream
import java.nio.charset.Charset
import java.nio.file.Path
import kotlin.system.exitProcess

/** Entry point of the launcher `ermaster2-cli`. */
fun main(args: Array<String>) {
    System.setProperty("java.awt.headless", "true")
    val out = stream(FileDescriptor.out, "stdout.encoding", System.console()?.isTerminal == true)
    val err = stream(FileDescriptor.err, "stderr.encoding", false)
    // stdout holds the result only: anything a library prints goes to stderr instead
    System.setOut(System.err)
    val code = Cli(out, err, System.`in`, Path.of("").toAbsolutePath()).run(Arguments.restore(args.toList()))
    exitProcess(code)
}

private fun stream(descriptor: FileDescriptor, property: String, terminal: Boolean) =
    PrintStream(FileOutputStream(descriptor), true, outputCharset(System.getProperty(property), System.getProperty("native.encoding"), terminal))

/**
 * A terminal gets its own encoding; files and pipes always get UTF-8 (Windows would give them its ANSI code page).
 * Java names the terminal's encoding in [encoding], and the system's one, [native], when the stream is no terminal;
 * [terminal]: known to be one, although both are the same.
 */
internal fun outputCharset(encoding: String?, native: String?, terminal: Boolean): Charset =
    encoding?.takeIf { terminal || it != native }?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
