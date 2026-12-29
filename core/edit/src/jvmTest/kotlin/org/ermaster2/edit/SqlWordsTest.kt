package org.ermaster2.edit

import org.ermaster2.model.Database
import kotlin.test.Test
import kotlin.test.assertEquals

class SqlWordsTest {
    @Test
    fun `quoted names are read as the database knows them`() {
        assertEquals(listOf("a]b", "c\"d", "e"), SqlWords(Database.SQLSERVER).words("[a]]b] \"c\"\"d\" e").map { it.first }.toList())
        assertEquals(listOf("a`b", "C"), SqlWords(Database.MYSQL).words("`a``b` C").map { it.first }.toList())
    }

    /** One step of the regular expression per character ended in a StackOverflowError (#216). */
    @Test
    fun `a quoted name may have any length`() {
        val name = "a".repeat(200_000)
        for ((database, sql) in listOf(Database.SQLSERVER to "[$name]", Database.POSTGRESQL to "\"$name\"", Database.MYSQL to "`$name`")) {
            assertEquals(name, SqlWords(database).words(sql).single().first, "$database")
        }
    }
}
