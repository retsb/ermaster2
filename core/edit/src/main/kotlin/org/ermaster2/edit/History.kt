package org.ermaster2.edit

/**
 * Undo/Redo-Verlauf über unveränderliche Zustände.
 *
 * Aufeinanderfolgende Änderungen mit gleichem [push]-Schlüssel (z. B. Tippen im selben Feld)
 * werden zu einem Schritt zusammengefasst. Nach Undo/Redo beginnt immer ein neuer Schritt.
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

    fun undo(): History<T> = if (past.isEmpty()) this else History(past.dropLast(1), past.last(), listOf(present) + future, null, limit)

    fun redo(): History<T> = if (future.isEmpty()) this else History(past + present, future.first(), future.drop(1), null, limit)
}
