package org.ermaster2.edit

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame

class HistoryTest {

    @Test
    fun `Undo und Redo`() {
        val h = History("a").push("b").push("c")
        assertEquals("b", h.undo().present)
        assertEquals("a", h.undo().undo().present)
        assertEquals("c", h.undo().undo().redo().redo().present)
        assertFalse(h.canRedo)
        // neue Änderung verwirft die Redo-Zukunft
        assertFalse(h.undo().push("x").canRedo)
    }

    @Test
    fun `gleicher Schlüssel fasst Tippen zusammen, Undo beendet die Gruppe`() {
        val h = History("").push("a", "name").push("ab", "name").push("abc", "name")
        assertEquals("", h.undo().present)
        val other = h.push("abc!", "comment")
        assertEquals("abc", other.undo().present)
        val afterUndo = h.undo().push("x", "name").push("xy", "name")
        assertEquals("", afterUndo.undo().present)
    }

    @Test
    fun `unveränderter Zustand erzeugt keinen Schritt, Grenze wird eingehalten`() {
        val h = History("a")
        assertSame(h, h.push("a"))
        var limited = History(0, limit = 3)
        repeat(10) { limited = limited.push(it + 1) }
        assertEquals(7, limited.undo().undo().undo().present)
        assertFalse(limited.undo().undo().undo().canUndo)
    }
}
