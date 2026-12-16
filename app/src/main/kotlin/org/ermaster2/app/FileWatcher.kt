package org.ermaster2.app

import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.nio.file.WatchService
import java.util.concurrent.TimeUnit

/**
 * Watches one file and reports its new content after it was changed (also when replaced by a rename,
 * as editors and the app's own saving do). Several events in quick succession are combined.
 * Runs on a daemon thread; [onChange] is called on that thread.
 */
class FileWatcher(file: Path, private val onChange: (String) -> Unit) : AutoCloseable {
    private val path = file.toAbsolutePath()
    private val service: WatchService = FileSystems.getDefault().newWatchService()
    private var last: String? = runCatching { Files.readString(path) }.getOrNull()

    private val thread = Thread({ run() }, "file-watcher").apply {
        isDaemon = true
        path.parent.register(service, ENTRY_MODIFY, ENTRY_CREATE)
        start()
    }

    private fun run() {
        try {
            while (true) {
                val key = service.take()
                var relevant = key.pollEvents().any { (it.context() as? Path)?.fileName == path.fileName }
                key.reset()
                if (!relevant) continue
                // let the writer finish, collect further events
                while (true) {
                    val more = service.poll(DEBOUNCE_MS, TimeUnit.MILLISECONDS) ?: break
                    relevant = more.pollEvents().isNotEmpty() || relevant
                    more.reset()
                }
                val text = runCatching { Files.readString(path) }.getOrNull() ?: continue
                if (text == last) continue
                last = text
                onChange(text)
            }
        } catch (_: InterruptedException) {
        } catch (_: java.nio.file.ClosedWatchServiceException) {
        }
    }

    override fun close() {
        service.close()
        thread.interrupt()
    }

    private companion object {
        const val DEBOUNCE_MS = 300L
    }
}
