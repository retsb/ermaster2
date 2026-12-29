package org.ermaster2.edit

/**
 * Undo/redo history over immutable states.
 *
 * Consecutive changes with the same [push] key (e.g. typing in the same field)
 * are merged into one step. After undo/redo a new step always begins.
 */
class History<T> private constructor(
    private val past: List<T>,
    val present: T,
    private val future: List<T>,
    private val lastKey: Any?,
    private val limit: Int,
) {
    constructor(initial: T, limit: Int = 200) : this(emptyList(), initial, emptyList(), null, limit)

    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    fun push(next: T, mergeKey: Any? = null): History<T> = when {
        next == present -> this
        mergeKey != null && mergeKey == lastKey && past.isNotEmpty() -> History(past, next, emptyList(), mergeKey, limit)
        else -> History((past + present).takeLast(limit), next, emptyList(), mergeKey, limit)
    }

    /** State before the step that [push] with [mergeKey] would create or extend. */
    fun stepStart(mergeKey: Any? = null): T =
        if (mergeKey != null && mergeKey == lastKey && past.isNotEmpty()) past.last() else present

    fun undo(): History<T> = if (past.isEmpty()) this else History(past.dropLast(1), past.last(), listOf(present) + future, null, limit)

    /** The present stays, and redo leads to [next]: a change taken back as if it had not begun, so the step before can still be extended. */
    fun withRedo(next: T): History<T> = if (next == present) this else History(past, present, listOf(next), lastKey, limit)

    fun redo(): History<T> = if (future.isEmpty()) this else History(past + present, future.first(), future.drop(1), null, limit)
}
