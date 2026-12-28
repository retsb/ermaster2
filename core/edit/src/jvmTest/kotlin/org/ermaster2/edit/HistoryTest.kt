package org.ermaster2.edit

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame

class HistoryTest {

    @Test
    fun `undo and redo`() {
        val h = History("a").push("b").push("c")
        assertEquals("b", h.undo().present)
        assertEquals("a", h.undo().undo().present)
        assertEquals("c", h.undo().undo().redo().redo().present)
        assertFalse(h.canRedo)
        // a new change discards the redo future
        assertFalse(h.undo().push("x").canRedo)
    }

    @Test
    fun `same key merges typing, undo ends the group`() {
        val h = History("").push("a", "name").push("ab", "name").push("abc", "name")
        assertEquals("", h.undo().present)
        val other = h.push("abc!", "comment")
        assertEquals("abc", other.undo().present)
        val afterUndo = h.undo().push("x", "name").push("xy", "name")
        assertEquals("", afterUndo.undo().present)
    }

    @Test
    fun `unchanged state creates no step, limit is respected`() {
        val h = History("a")
        assertSame(h, h.push("a"))
        var limited = History(0, limit = 3)
        repeat(10) { limited = limited.push(it + 1) }
        assertEquals(7, limited.undo().undo().undo().present)
        assertFalse(limited.undo().undo().undo().canUndo)
    }

    @Test
    fun `a change taken back can be redone, and the step before still be extended`() {
        val start = History("a").push("b", "key")
        val back = start.withRedo("c")
        assertEquals("b", back.present)
        assertEquals("c", back.redo().present)
        assertEquals("a", back.push("d", "key").undo().present)
        assertEquals(start, start.withRedo("b"))
    }
}
