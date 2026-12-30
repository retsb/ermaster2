package org.ermaster2.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import java.util.concurrent.TimeUnit

/**
 * Whether the operating system prefers a dark appearance. On Linux Compose does not know it: the desktop portal
 * (`org.freedesktop.appearance color-scheme`, 1 = dark) answers for GNOME, KDE, Cinnamon and others; without it the
 * GNOME setting `color-scheme`. Windows and macOS: Compose's own answer.
 */
@Composable
fun systemPrefersDark(): Boolean {
    val composeAnswer = isSystemInDarkTheme()
    return if (System.getProperty("os.name").orEmpty().lowercase().startsWith("linux")) linuxPrefersDark ?: composeAnswer else composeAnswer
}

private val linuxPrefersDark: Boolean? by lazy {
    command(
        "gdbus", "call", "--session", "--dest", "org.freedesktop.portal.Desktop", "--object-path", "/org/freedesktop/portal/desktop",
        "--method", "org.freedesktop.portal.Settings.ReadOne", "org.freedesktop.appearance", "color-scheme",
    )?.let { Regex("""uint32 (\d)""").find(it)?.groupValues?.get(1) }?.let { if (it == "0") null else it == "1" }
        ?: command("gsettings", "get", "org.gnome.desktop.interface", "color-scheme")?.let { if ("dark" in it) true else null }
}

/** Output of a short command, `null` if it is missing, fails or takes too long. */
private fun command(vararg args: String): String? = runCatching {
    val process = ProcessBuilder(*args).redirectErrorStream(true).start()
    if (!process.waitFor(2, TimeUnit.SECONDS)) {
        process.destroy()
        return null
    }
    process.inputStream.bufferedReader().readText().takeIf { process.exitValue() == 0 }
}.getOrNull()
