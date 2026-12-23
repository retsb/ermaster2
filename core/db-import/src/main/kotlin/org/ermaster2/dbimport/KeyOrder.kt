package org.ermaster2.dbimport

import org.ermaster2.model.Column
import org.ermaster2.model.Txt

/**
 * The columns of [table] with those of the primary key, [key] (ids in the key's order), marked and in that order: they
 * change places among themselves, the others stay. The model has no order of its own for the key (#130), and the export
 * writes the key in the order of the columns; this way the diagram shows the key as it is. [warn] tells when they moved.
 */
internal fun inKeyOrder(table: String, columns: List<Column>, key: List<String>, warn: (String) -> Unit): List<Column> {
    val byId = columns.associateBy { it.id }
    val members = key.distinct().mapNotNull { byId[it] }
    val ids = members.mapTo(HashSet()) { it.id }
    val next = members.iterator()
    val ordered = columns.map { if (it.id in ids) next.next().copy(primaryKey = true) else it }
    if (ordered.map { it.id } != columns.map { it.id }) {
        warn(Txt.common.primaryKeyColumnsMoved(table = table, columns = members.joinToString(", ") { it.name }))
    }
    return ordered
}
