package org.ermaster2.h2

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

/** Model with the H2 features; used by [H2DdlGeneratorTest] and [H2DatabaseTest]. */
internal object H2Samples {
    val customer = Table(
        "t1", "customer", Bounds(0, 0), schema = "shop", comment = "Customers\nof the shop", primaryKeyName = "customer_pk",
        columns = listOf(
            Column("c1", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.BY_DEFAULT),
            Column("c2", "email", "varchar(200)", notNull = true, unique = true, uniqueName = "customer_email_uq", comment = "login"),
            Column("c3", "created", "timestamp", default = ColumnDefault.Expression("CURRENT_TIMESTAMP")),
            Column("c4", "status", "varchar(10)", default = ColumnDefault.Literal("new")),
            Column("c5", "Order", "integer"),
            Column("c6", "value", "numeric(10,2)"),
            Column("c7", "tags", "varchar(20) array"),
            Column("c8", "mood", "enum('happy','sad')"),
            Column("c9", "profile", "json"),
            Column("c10", "uid", "uuid", notNull = true, default = ColumnDefault.Expression("RANDOM_UUID()")),
            Column("c11", "place", "geometry"),
            Column("c12", "nick", "varchar_ignorecase(30)"),
        ),
        indexes = listOf(
            Index("i1", "customer_status", comment = "for the status list", columns = listOf(IndexColumn("c4"), IndexColumn("c3", descending = true))),
            Index("i2", "customer_uid", unique = true, method = "hash", columns = listOf(IndexColumn("c10"))),
            Index("i3", "customer_nick", unique = true, nullsNotDistinct = true, columns = listOf(IndexColumn("c12"))),
            Index("i4", "customer_place", method = "spatial", columns = listOf(IndexColumn("c11"))),
        ),
        checkConstraints = listOf(CheckConstraint("k1", "customer_status_known", "status IN ('new', 'active', 'gone')")),
    )
    val purchase = Table(
        "t2", "purchase", Bounds(300, 0), schema = "shop",
        columns = listOf(
            Column("o1", "id", "integer", notNull = true, primaryKey = true, identity = Identity.ALWAYS),
            Column("o2", "customer_id", "bigint", notNull = true),
            Column("o3", "amount", "numeric(10,2)"),
            Column("o4", "note", "clob"),
            Column("o5", "tag_name", "varchar(40)", default = ColumnDefault.Literal("none")),
            Column("o6", "paid", "timestamp with time zone"),
            Column("o7", "duration", "interval day to second"),
        ),
        uniqueConstraints = listOf(UniqueConstraint("u1", "purchase_customer_amount", listOf("o2", "o3"), nullsNotDistinct = true)),
    )
    val tag = Table(
        "t3", "tag", Bounds(600, 0), schema = "shop",
        columns = listOf(Column("g1", "name", "varchar(40)", notNull = true, primaryKey = true), Column("g2", "parent", "varchar(40)")),
    )
    val view = Table(
        "v1", "active_customer", Bounds(0, 300), schema = "shop", comment = "Who buys",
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
            Relationship("r2", "purchase_tag", "t3", "t2", listOf(ColumnPair("o5", "g1")), onDelete = ReferentialAction.SET_DEFAULT),
            Relationship("r3", null, "t3", "t3", listOf(ColumnPair("g2", "g1")), onUpdate = ReferentialAction.CASCADE, onDelete = ReferentialAction.SET_NULL),
        ),
        database = Database.H2,
    )
}
