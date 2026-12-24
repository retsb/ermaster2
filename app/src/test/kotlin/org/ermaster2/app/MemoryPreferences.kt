package org.ermaster2.app

import java.util.prefs.AbstractPreferences
import java.util.prefs.Preferences
import java.util.prefs.PreferencesFactory

/**
 * Settings of the app in memory: the tests neither read nor change those of the user who runs them. Java takes the class
 * from the system property `java.util.prefs.PreferencesFactory` (`app/build.gradle.kts`).
 */
class MemoryPreferences : PreferencesFactory {
    override fun userRoot(): Preferences = USER
    override fun systemRoot(): Preferences = SYSTEM

    private class Node(parent: AbstractPreferences?, name: String) : AbstractPreferences(parent, name) {
        private val values = mutableMapOf<String, String>()
        override fun putSpi(key: String, value: String) { values[key] = value }
        override fun getSpi(key: String): String? = values[key]
        override fun removeSpi(key: String) { values.remove(key) }
        override fun keysSpi(): Array<String> = values.keys.toTypedArray()
        override fun childrenNamesSpi(): Array<String> = emptyArray() // AbstractPreferences knows the children in memory itself
        override fun childSpi(name: String): AbstractPreferences = Node(this, name)
        override fun removeNodeSpi() = Unit
        override fun syncSpi() = Unit
        override fun flushSpi() = Unit
    }

    companion object {
        private val USER = Node(null, "")
        private val SYSTEM = Node(null, "")

        /** Forgets every stored setting. The nodes stay, since [AppSettings] holds on to them. */
        fun clear() = clear(USER)

        private fun clear(node: Preferences) {
            node.clear()
            node.childrenNames().forEach { clear(node.node(it)) }
        }
    }
}
