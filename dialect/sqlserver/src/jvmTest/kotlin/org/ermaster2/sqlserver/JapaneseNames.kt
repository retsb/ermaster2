package org.ermaster2.sqlserver

import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table

/**
 * Tables, columns, an index and a foreign key with Japanese names, and a column with an umlaut: the export writes
 * them without quotes, and the database must keep them as they are (#87).
 */
internal fun japaneseNames(database: Database, integer: String, text: String) = Diagram(
    tables = listOf(
        Table(
            "jt1", "顧客", Bounds(0, 0), comment = "日本語の名前",
            columns = listOf(
                Column("jc1", "顧客番号", integer, notNull = true, primaryKey = true),
                Column("jc2", "氏名", text, notNull = true, comment = "フルネーム"),
                Column("jc3", "kunde_ä", integer),
            ),
            indexes = listOf(Index("ji1", "顧客_氏名_idx", columns = listOf(IndexColumn("jc2")))),
        ),
        Table(
            "jt2", "注文", Bounds(300, 0),
            columns = listOf(Column("jo1", "注文番号", integer, notNull = true, primaryKey = true), Column("jo2", "顧客番号", integer)),
        ),
    ),
    relationships = listOf(Relationship("jr1", "注文_顧客_fk", "jt1", "jt2", listOf(ColumnPair("jo2", "jc1")))),
    database = database,
)
