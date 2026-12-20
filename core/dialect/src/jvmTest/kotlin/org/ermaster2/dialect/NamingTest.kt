package org.ermaster2.dialect

import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which names the export writes without quotes; probed against each database for #87. */
class NamingTest {

    private fun plain(database: Database, vararg names: String) = names.filter { DialectConfig.of(database).naming.isPlain(it) }

    @Test
    fun `Japanese names need no quotes in any database`() {
        Database.entries.forEach { db ->
            assertEquals(listOf("顧客", "顧客番号", "メールアドレス", "ステータス区分", "顧客_id"), plain(db, "顧客", "顧客番号", "メールアドレス", "ステータス区分", "顧客_id"), db.id)
        }
    }

    @Test
    fun `punctuation and full-width digits beyond ASCII stay quoted`() {
        // H2 and Oracle refuse ・ unquoted; the others take it, but quoting is always safe
        Database.entries.forEach { db -> assertEquals(emptyList(), plain(db, "ステータス・区分", "全角１", "a b", "顧客-名"), db.id) }
    }

    @Test
    fun `lower-case umlauts are plain, upper-case ones only where the database keeps the case`() {
        // PostgreSQL folds ASCII letters only; MySQL, MariaDB and SQLite keep names as written
        listOf(Database.POSTGRESQL, Database.MYSQL, Database.MARIADB, Database.SQLITE).forEach { db ->
            assertEquals(listOf("kunde_ä", "größe"), plain(db, "kunde_ä", "größe"), db.id)
        }
        assertEquals(listOf("Äpfel"), plain(Database.MYSQL, "Äpfel"))
        assertEquals(listOf("Äpfel"), plain(Database.POSTGRESQL, "Äpfel"))
        // H2 and Oracle store unquoted names in upper case: Ä would come back as ä, ß as SS (H2)
        listOf(Database.H2, Database.ORACLE).forEach { db ->
            assertEquals(listOf("kunde_ä"), plain(db, "kunde_ä", "größe", "Äpfel"), db.id)
        }
    }

    @Test
    fun `ASCII rules are unchanged`() {
        assertEquals(listOf("customer", "order_item"), plain(Database.POSTGRESQL, "customer", "Customer", "order_item", "order", "1st"))
        assertEquals("\"Customer\"", DialectConfig.of(Database.POSTGRESQL).naming.quote("Customer"))
        assertEquals("顧客", DialectConfig.of(Database.POSTGRESQL).naming.quote("顧客"))
        // PostgreSQL folds unquoted names for ASCII letters only
        assertEquals("order_Äpfel", "ORDER_Äpfel".lowercaseAscii())
    }

    @Test
    fun `the model check no longer asks to quote Japanese names`() {
        Database.entries.forEach { db ->
            val table = Table("t", "顧客", Bounds(0, 0), columns = listOf(Column("c", "顧客番号", "integer", primaryKey = true, notNull = true), Column("d", "Name", "integer")))
            val quoting = ModelCheck.check(Diagram(tables = listOf(table), database = db)).filter { "Anführungszeichen" in it.message }
            // only the column with an upper-case ASCII letter is left (MySQL, MariaDB and SQLite ignore the case)
            val expected = if (DialectConfig.of(db).identifiers.caseInsensitive) emptyList() else listOf("d")
            assertEquals(expected, quoting.map { it.columnId }, db.id)
        }
    }
}
