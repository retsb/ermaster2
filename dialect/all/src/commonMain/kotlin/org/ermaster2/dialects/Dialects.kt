package org.ermaster2.dialects

import org.ermaster2.dialect.Dialect
import org.ermaster2.model.Database
import org.ermaster2.postgres.PostgresDialect

/** All databases ERMaster2 supports, each with its dialect module. */
object Dialects {
    fun of(database: Database): Dialect = when (database) {
        Database.POSTGRESQL -> PostgresDialect
    }
}
