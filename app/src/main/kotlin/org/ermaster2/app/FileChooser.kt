package org.ermaster2.app

import java.awt.Dialog
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Window
import java.nio.file.Path

/**
 * Native open and save dialogs, owned by the calling window and starting in [directory].
 *
 * Known limitation on Linux: AWT opens a GTK dialog without a transient-for hint, so window managers
 * such as Cinnamon's muffin may place it behind the application windows. A Swing JFileChooser would stay
 * in front but looks dated; the native dialog was preferred.
 */
internal object FileChooser {

    fun open(owner: Window, title: String, directory: Path?, extensions: List<String>): Path? =
        show(owner, title, directory, null, extensions, FileDialog.LOAD)

    /** Save dialog; the native dialogs ask before overwriting an existing file. */
    fun save(owner: Window, title: String, directory: Path?, fileName: String, extensions: List<String>): Path? =
        show(owner, title, directory, fileName, extensions, FileDialog.SAVE)

    private fun show(owner: Window, title: String, directory: Path?, fileName: String?, extensions: List<String>, mode: Int): Path? {
        val dialog = if (owner is Dialog) FileDialog(owner, title, mode) else FileDialog(owner as Frame, title, mode)
        directory?.let { dialog.directory = it.toString() }
        if (fileName != null) dialog.file = fileName
        else if (extensions.isNotEmpty() && System.getProperty("os.name").startsWith("Windows")) dialog.file = extensions.joinToString(";") { "*.$it" }
        // no extensions: every file (e.g. SQLite databases, whose names end in anything)
        if (extensions.isNotEmpty()) dialog.setFilenameFilter { _, name -> extensions.any { name.endsWith(".$it", ignoreCase = true) } }
        dialog.isVisible = true
        return dialog.file?.let { Path.of(dialog.directory, it) }
    }
}
