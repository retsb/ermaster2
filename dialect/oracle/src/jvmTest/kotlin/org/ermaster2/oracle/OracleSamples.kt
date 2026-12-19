package org.ermaster2.oracle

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

/** Model with the Oracle features; used by [OracleDdlGeneratorTest] and [OracleDatabaseTest]. */
internal object OracleSamples {
    val customer = Table(
        "t1", "customer", Bounds(0, 0), schema = "shop", comment = "Customers\nof the shop", primaryKeyName = "customer_pk",
        columns = listOf(
            Column("c1", "id", "number(19)", notNull = true, primaryKey = true, identity = Identity.BY_DEFAULT),
            Column("c2", "email", "varchar2(200 char)", notNull = true, unique = true, uniqueName = "customer_email_uq", comment = "login"),
            Column("c3", "created", "timestamp", default = ColumnDefault.Expression("CURRENT_TIMESTAMP")),
            Column("c4", "status", "varchar2(10)", default = ColumnDefault.Literal("new")),
            Column("c5", "Order", "integer"),
            Column("c6", "value", "number(10,2)"),
            Column("c7", "active", "boolean", default = ColumnDefault.Expression("TRUE")),
            Column("c8", "profile", "json"),
            Column("c9", "uid", "raw(16)", notNull = true, default = ColumnDefault.Expression("SYS_GUID()")),
            Column("c10", "embedding", "vector(3, float32)"),
            Column("c11", "nick", "nvarchar2(30)"),
            Column("c12", "born", "date"),
        ),
        indexes = listOf(
            Index("i1", "customer_status", comment = "for the status list", columns = listOf(IndexColumn("c4"), IndexColumn("c3", descending = true))),
            Index("i2", "customer_nick_lower", unique = true, columns = listOf(IndexColumn(null, expression = "lower(nick)"))),
            Index("i3", "customer_active", method = "bitmap", columns = listOf(IndexColumn("c7"))),
        ),
        checkConstraints = listOf(CheckConstraint("k1", "customer_status_known", "status IN ('new', 'active', 'gone')")),
    )
    val purchase = Table(
        "t2", "purchase", Bounds(300, 0), schema = "shop",
        columns = listOf(
            Column("o1", "id", "number(10)", notNull = true, primaryKey = true, identity = Identity.ALWAYS),
            Column("o2", "customer_id", "number(19)", notNull = true),
            Column("o3", "amount", "number(10,2)"),
            Column("o4", "note", "clob"),
            Column("o5", "tag_name", "varchar2(40)"),
            Column("o6", "paid", "timestamp(3) with time zone"),
            Column("o7", "duration", "interval day(3) to second(2)"),
            Column("o8", "price", "binary_double"),
            Column("o9", "data", "blob"),
        ),
        uniqueConstraints = listOf(UniqueConstraint("u1", "purchase_customer_amount", listOf("o2", "o3"), deferrable = true, initiallyDeferred = true)),
    )
    val tag = Table(
        "t3", "tag", Bounds(600, 0), schema = "shop",
        columns = listOf(Column("g1", "name", "varchar2(40)", notNull = true, primaryKey = true), Column("g2", "parent", "varchar2(40)")),
    )
    val view = Table(
        "v1", "active_customer", Bounds(0, 300), schema = "shop", comment = "Who buys",
        columns = listOf(Column("a1", "id", "number(19)", comment = "the customer")),
        view = ViewDefinition("SELECT c.id, c.email, c.created AS since FROM shop.customer c WHERE c.status = 'active'"),
    )
    val totals = Table(
        "v2", "customer_total", Bounds(300, 300), schema = "shop", comment = "Turnover per customer",
        view = ViewDefinition("SELECT p.customer_id, SUM(p.amount) AS total FROM shop.purchase p GROUP BY p.customer_id", materialized = true),
    )
    val diagram = Diagram(
        tables = listOf(customer, purchase, tag, view, totals),
        relationships = listOf(
            Relationship("r1", "purchase_customer", "t1", "t2", listOf(ColumnPair("o2", "c1")), onDelete = ReferentialAction.CASCADE),
            Relationship("r2", "purchase_tag", "t3", "t2", listOf(ColumnPair("o5", "g1")), onDelete = ReferentialAction.SET_NULL),
            Relationship("r3", null, "t3", "t3", listOf(ColumnPair("g2", "g1")), onDelete = ReferentialAction.NO_ACTION),
        ),
        database = Database.ORACLE,
    )
}
