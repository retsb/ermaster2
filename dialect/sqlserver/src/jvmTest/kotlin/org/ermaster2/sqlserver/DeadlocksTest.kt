package org.ermaster2.sqlserver

import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DeadlocksTest {

    private val deadlock = SQLException("chosen as the deadlock victim", "40001", 1205)
    private var runs = 0

    @Test
    fun `the victim of a deadlock runs again, also when the error is wrapped`() {
        val result = retryDeadlock {
            when (++runs) {
                1 -> throw deadlock
                2 -> throw AssertionError("with the batch", deadlock)
                else -> "done"
            }
        }
        assertEquals("done" to 3, result to runs)
    }

    @Test
    fun `a deadlock every time is an error in the end`() {
        assertFailsWith<SQLException> { retryDeadlock { runs++; throw deadlock } }
        assertEquals(3, runs)
    }

    @Test
    fun `other errors pass at once`() {
        assertFailsWith<SQLException> { retryDeadlock { runs++; throw SQLException("There is already an object", "S0001", 2714) } }
        assertFailsWith<AssertionError> { retryDeadlock { runs++; throw AssertionError("expected something else") } }
        assertEquals(2, runs)
    }
}
