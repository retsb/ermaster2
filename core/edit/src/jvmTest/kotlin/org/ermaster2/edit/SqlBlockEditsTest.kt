package org.ermaster2.edit

import org.ermaster2.edit.DatabaseConversion.NoteKind
import org.ermaster2.model.Category
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import kotlin.test.Test
import kotlin.test.assertEquals

class SqlBlockEditsTest {

    private val d = Diagram(
        sqlBlocks = listOf(
            SqlBlock("a", "a", SqlPosition.BEFORE_TABLES, "CREATE TYPE a"), SqlBlock("b", "b", SqlPosition.AT_END, "GRANT b"),
            SqlBlock("c", "c", SqlPosition.BEFORE_TABLES, "CREATE TYPE c"),
        ),
    )

    @Test
    fun `a block moves among those of its position`() {
        assertEquals("cba", SqlBlockEdits.move(d, "a", 1).sqlBlocks.joinToString("") { it.name })
        assertEquals("cba", SqlBlockEdits.move(d, "c", -1).sqlBlocks.joinToString("") { it.name })
        assertEquals(d, SqlBlockEdits.move(d, "b", -1))
        assertEquals(d, SqlBlockEdits.move(d, "c", 1))
    }

    @Test
    fun `new blocks get a free name, deleting removes them`() {
        val (one, id) = SqlBlockEdits.add(d)
        val two = SqlBlockEdits.add(one).first
        assertEquals(listOf("SQL 1", "SQL 2"), two.sqlBlocks.takeLast(2).map { it.name })
        assertEquals(d, DiagramEdits.delete(one, setOf(id)))
    }

    @Test
    fun `search, comparison and a category's view know the blocks`() {
        assertEquals(listOf(DiagramSearch.Match("b", "Eigenes SQL b (Text)")), DiagramSearch.find(d, "grant"))
        assertEquals(listOf(DiagramSearch.Match("b", "Eigenes SQL b")), DiagramSearch.find(d, "b"))
        assertEquals("+3 SQL-Block/-Blöcke", DiagramDiff.of(Diagram(), d).summary)
        assertEquals("Reihenfolge der SQL-Blöcke geändert", DiagramDiff.of(d, SqlBlockEdits.move(d, "a", 1)).summary)
        assertEquals(d.sqlBlocks, CategoryEdits.view(d.copy(categories = listOf(Category("k", "k", emptyList()))), "k").sqlBlocks)
    }

    @Test
    fun `saving for another database keeps the blocks and asks to check them`() {
        val result = DatabaseConversion.convert(d, Database.ORACLE)
        assertEquals(d.sqlBlocks, result.diagram.sqlBlocks)
        assertEquals(listOf("a", "b", "c").map { "Eigenes SQL „$it“ bitte prüfen: Es bleibt unverändert." }, result.notes.filter { it.kind == NoteKind.CHECK }.map { it.message })
        assertEquals(emptyList(), DatabaseConversion.convert(d.copy(database = Database.MYSQL), Database.MARIADB).notes)
    }
}
