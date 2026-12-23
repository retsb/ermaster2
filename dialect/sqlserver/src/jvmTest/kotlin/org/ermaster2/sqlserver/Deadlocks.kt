package org.ermaster2.sqlserver

import java.sql.SQLException

/** SQL Server's error for the transaction it ends to resolve a deadlock ("Rerun the transaction"). */
private const val DEADLOCK_VICTIM = 1205

/** Whether SQL Server chose this work as the victim of a deadlock, also when the error is only the cause of another one. */
internal fun Throwable.isDeadlock(): Boolean =
    generateSequence(this) { it.cause }.any { it is SQLException && it.errorCode == DEADLOCK_VICTIM }

/**
 * Runs [block] again when it became the victim of a deadlock, up to [attempts] times in all; every other error passes at once.
 * SQL Server does this now and then even to the only user of a database (#126). [block] must be able to start over:
 * a single statement, or work that begins with a new database.
 */
internal fun <T> retryDeadlock(attempts: Int = 3, block: () -> T): T {
    repeat(attempts - 1) { i ->
        try {
            return block()
        } catch (e: Throwable) {
            if (!e.isDeadlock()) throw e
            println("Deadlock, attempt ${i + 1} of $attempts: ${e.message}")
        }
    }
    return block()
}
