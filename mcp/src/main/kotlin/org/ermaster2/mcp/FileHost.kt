package org.ermaster2.mcp

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.ermaster2.aiops.AiOpException
import org.ermaster2.aiops.OpResult
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.edit.DiagramValidator
import org.ermaster2.format.NativeFormat
import org.ermaster2.format.read
import org.ermaster2.format.write
import org.ermaster2.model.Diagram
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension

/** The model's file is missing, unreadable or of the wrong kind. */
class ModelFileException(message: String) : AiOpException(message)

/**
 * A model in an `.erm2` file, for the stdio server: every call reads the file anew and every change is written
 * at once (atomically), so the file is the only state. Changes made meanwhile by the app or by hand are never
 * overwritten, and an app that has the file open shows the AI's changes through its file watcher.
 * With [dryRun] a change is carried out and reported, but not written.
 */
class FileHost(file: Path? = null, private val dryRun: Boolean = false) : ModelHost {
    private val lock = Mutex()

    /** The open file; `null` until [open] or [create]. */
    var path: Path? = file?.toAbsolutePath()?.normalize()
        private set

    override suspend fun name(): String = path?.toString() ?: "none"

    override suspend fun file(): Path? = path

    override suspend fun <T> read(block: (Diagram) -> T): T = lock.withLock { block(load()) }

    override suspend fun change(block: (Diagram) -> OpResult): String = lock.withLock {
        val result = block(load())
        val changed = ViewColumns.refresh(result.diagram)
        if (!dryRun) NativeFormat.write(changed, path!!)
        result.message
    }

    /** Opens an existing `.erm2` file; problems the app would repair on loading are reported. */
    suspend fun open(file: Path): String = lock.withLock {
        val target = checked(file)
        val problems = problemsOf(target)
        path = target
        "Opened $target." + if (problems.isEmpty()) "" else " Problems the app repairs on loading: ${problems.joinToString("; ")}."
    }

    /** What is repaired when [file] is loaded (and stays repaired with the next change); refuses a file that is no readable model. */
    suspend fun problems(file: Path): List<String> = lock.withLock { problemsOf(checked(file)) }

    private fun problemsOf(target: Path): List<String> {
        val problems = load(target).problems
        return english { problems.map { it.message } }
    }

    /** Creates a new, empty `.erm2` file (refused if it exists) and opens it. */
    suspend fun create(file: Path, diagram: Diagram): String = lock.withLock {
        val target = checked(file)
        if (Files.exists(target)) fail("$target exists already; open it with open_model.")
        target.parent?.let { Files.createDirectories(it) }
        NativeFormat.write(diagram, target)
        path = target
        "Created $target."
    }

    private fun load(): Diagram {
        val file = path ?: fail("No model is open; use open_model or new_model first.")
        if (!Files.isRegularFile(file)) fail("The file $file is gone; open another one with open_model.")
        return ViewColumns.refresh(repaired(file).diagram)
    }

    companion object {
        /** The model in [file] and what was repaired in it; refuses a file that is missing or no readable model. */
        internal fun load(file: Path): DiagramValidator.Result {
            val target = checked(file)
            if (!Files.isRegularFile(target)) fail("There is no file $target.")
            return repaired(target)
        }

        private fun repaired(file: Path): DiagramValidator.Result =
            try {
                DiagramValidator.repair(NativeFormat.read(file))
            } catch (e: Exception) {
                fail("$file cannot be read: ${e.message}")
            }

        private fun checked(file: Path): Path {
            val target = file.toAbsolutePath().normalize()
            if (!target.extension.equals(NativeFormat.EXTENSION, ignoreCase = true)) {
                fail("Only .${NativeFormat.EXTENSION} files can be used here (.erm files are imported in the app): $target")
            }
            return target
        }

        private fun fail(message: String): Nothing = throw ModelFileException(message)

        private fun <T> english(block: () -> T): T = Texts.inLanguage(Language.ENGLISH, block)
    }
}
