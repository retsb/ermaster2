package org.ermaster2.app

import java.awt.Desktop
import java.awt.Dialog
import java.awt.Window
import java.awt.desktop.OpenFilesHandler
import java.nio.file.Files
import java.nio.file.Path

/**
 * macOS hands over a file opened in the Finder as an event, also at the start of the app (AWT keeps the event until a
 * handler is set); Windows and Linux start the app with the file as its first argument. Does nothing where the system
 * has no such event.
 */
internal fun onSystemOpen(open: (Path) -> Unit) {
    if (!Desktop.isDesktopSupported()) return
    val desktop = Desktop.getDesktop()
    if (desktop.isSupported(Desktop.Action.APP_OPEN_FILE)) desktop.setOpenFileHandler(openFilesHandler(open))
}

/** Opens the first of the files: the window shows one model. */
internal fun openFilesHandler(open: (Path) -> Unit) = OpenFilesHandler { event -> event.files.firstOrNull()?.let { open(it.toPath()) } }

/** Whether [path] is the file that is [open] already: loading it again would lose the undo history. */
internal fun isSameFile(open: Path?, path: Path): Boolean = open != null && runCatching { Files.isSameFile(open, path) }.getOrDefault(false)

/** Whether a dialog waits for an answer. */
internal fun modalDialogOpen(): Boolean = Window.getWindows().any { it is Dialog && it.isModal && it.isVisible }
