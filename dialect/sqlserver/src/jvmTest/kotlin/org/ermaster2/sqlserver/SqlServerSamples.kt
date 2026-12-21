package org.ermaster2.sqlserver

import org.ermaster2.model.Bounds
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition

/** Model with the SQL Server features (all of SQL Server 2019); used by [SqlServerDdlGeneratorTest] and [SqlServerDatabaseTest]. */
internal object SqlServerSamples {
    val customer = Table(
        "t1", "customer", Bounds(0, 0), schema = "shop", comment = "Customers\nof the shop – 顧客", primaryKeyName = "customer_pk",
        columns = listOf(
            Column("c1", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.AUTOINCREMENT),
            Column("c2", "email", "nvarchar(200)", notNull = true, unique = true, uniqueName = "customer_email_uq", comment = "login"),
            Column("c3", "created", "datetime2", default = ColumnDefault.Expression("CURRENT_TIMESTAMP")),
            Column("c4", "status", "varchar(10)", default = ColumnDefault.Literal("new")),
            Column("c5", "Order", "int"),
            Column("c6", "value", "decimal(10,2)"),
            Column("c7", "active", "bit", notNull = true, default = ColumnDefault.Expression("1")),
            Column("c8", "profile", "nvarchar(max)"),
            Column("c9", "uid", "uniqueidentifier", notNull = true, default = ColumnDefault.Expression("NEWID()")),
            Column("c10", "nick", "nvarchar(30)", collation = "Latin1_General_CS_AS", default = ColumnDefault.Literal("Kunde ä")),
            Column("c11", "born", "date"),
            Column("c12", "photo", "varbinary(max)"),
        ),
        indexes = listOf(
            Index(
                "i1", "customer_status", comment = "for the status list", columns = listOf(IndexColumn("c4"), IndexColumn("c3", descending = true)),
                includeColumnIds = listOf("c11"), options = "fillfactor = 90",
            ),
            Index("i2", "customer_nick", unique = true, columns = listOf(IndexColumn("c10")), where = "nick IS NOT NULL"),
        ),
        checkConstraints = listOf(CheckConstraint("k1", "customer_status_known", "status IN ('new', 'active', 'gone')")),
    )
    val purchase = Table(
        "t2", "purchase", Bounds(300, 0), schema = "shop",
        columns = listOf(
            Column("o1", "id", "int", notNull = true, primaryKey = true, identity = Identity.AUTOINCREMENT),
            Column("o2", "customer_id", "bigint", notNull = true),
            Column("o3", "amount", "decimal(10,2)"),
            Column("o4", "note", "varchar(max)"),
            Column("o5", "tag_name", "nvarchar(40)"),
            Column("o6", "paid", "datetimeoffset(3)"),
            Column("o7", "at", "time(0)"),
            Column("o8", "price", "float"),
            Column("o9", "data", "varbinary(16)"),
        ),
        indexes = listOf(Index("i3", "purchase_paid", method = "clustered", columns = listOf(IndexColumn("o6")))),
        uniqueConstraints = listOf(UniqueConstraint("u1", "purchase_customer_amount", listOf("o2", "o3"), nullsNotDistinct = true)),
    )
    val tag = Table(
        "t3", "tag", Bounds(600, 0), schema = "shop",
        columns = listOf(Column("g1", "name", "nvarchar(40)", notNull = true, primaryKey = true), Column("g2", "parent", "nvarchar(40)")),
    )
    val view = Table(
        "v1", "active_customer", Bounds(0, 300), schema = "shop", comment = "Who buys",
        columns = listOf(Column("a1", "id", "bigint", comment = "the customer")),
        view = ViewDefinition("SELECT c.id, c.email, c.created AS since FROM shop.customer c WHERE c.status = 'active'"),
    )
    val diagram = Diagram(
        tables = listOf(customer, purchase, tag, view),
        relationships = listOf(
            Relationship("r1", "purchase_customer", "t1", "t2", listOf(ColumnPair("o2", "c1")), onDelete = ReferentialAction.CASCADE),
            Relationship("r2", "purchase_tag", "t3", "t2", listOf(ColumnPair("o5", "g1")), onDelete = ReferentialAction.SET_NULL, onUpdate = ReferentialAction.CASCADE),
            Relationship("r3", null, "t3", "t3", listOf(ColumnPair("g2", "g1")), onDelete = ReferentialAction.NO_ACTION),
        ),
        database = Database.SQLSERVER,
    )
}
