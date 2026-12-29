package org.ermaster2.edit

import org.ermaster2.model.Diagram
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Txt

/** Editing steps for the model's own SQL ([Diagram.sqlBlocks]). */
object SqlBlockEdits {

    /** New empty block behind the others; returns diagram and ID. */
    fun add(d: Diagram, position: SqlPosition = SqlPosition.BEFORE_TABLES): Pair<Diagram, String> {
        val taken = d.sqlBlocks.map { it.name }.toSet()
        val name = generateSequence(1) { it + 1 }.map { Txt.sqlBlockEdits.newName(number = it) }.first { it !in taken }
        val block = SqlBlock(DiagramEdits.newId("s"), name, position)
        return d.copy(sqlBlocks = d.sqlBlocks + block) to block.id
    }

    fun update(d: Diagram, id: String, f: (SqlBlock) -> SqlBlock): Diagram = d.copy(sqlBlocks = d.sqlBlocks.map { if (it.id == id) f(it) else it })

    /** Moves a block by [by] places among those of its position (the others keep their places). */
    fun move(d: Diagram, id: String, by: Int): Diagram {
        val block = d.sqlBlocks.firstOrNull { it.id == id } ?: return d
        val same = d.sqlBlocks.filter { it.position == block.position }.toMutableList()
        val from = same.indexOf(block)
        val to = (from + by).coerceIn(same.indices)
        same.add(to, same.removeAt(from))
        val next = same.iterator()
        return d.copy(sqlBlocks = d.sqlBlocks.map { if (it.position == block.position) next.next() else it })
    }
}
