package org.ermaster2.dialect

import org.ermaster2.model.Diagram
import org.ermaster2.model.Table

/** Column of a view as derived from its query; [type] `null` = not derivable (e.g. a computed expression). */
data class DerivedColumn(val name: String, val type: String?)

/** Result of analyzing a view's query. */
sealed interface ViewAnalysis {
    /** The columns, plus hints on things that could not be resolved completely (e.g. unknown tables). */
    data class Columns(val columns: List<DerivedColumn>, val hints: List<String> = emptyList()) : ViewAnalysis

    /** The query could not be analyzed; the stored columns stay as they are. */
    data class Failed(val message: String) : ViewAnalysis
}

/** Derives the columns of a view from its query, without a database. Only on the JVM, whose parser it needs; in the browser the stored columns stay. */
expect object ViewColumns {
    fun analyze(d: Diagram, view: Table): ViewAnalysis

    /**
     * Updates the columns of every view whose query can be analyzed. Columns keep their ID and comment
     * by name, and a type entered by hand stays where the query yields none. Other views stay unchanged.
     * Columns of the same view in [before] (the state before the current editing step) are a fallback, so
     * that a comment survives when typing in the query drops a column for a moment.
     */
    fun refresh(d: Diagram, before: Diagram? = null): Diagram
}
