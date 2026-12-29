package org.ermaster2.dialects

import org.ermaster2.dialect.Dialect
import org.ermaster2.edit.MigrationGenerator
import org.ermaster2.h2.H2Dialect
import org.ermaster2.h2.H2Migration
import org.ermaster2.model.Database
import org.ermaster2.mysql.MariadbDialect
import org.ermaster2.mysql.MysqlDialect
import org.ermaster2.mysql.MysqlMigration
import org.ermaster2.oracle.OracleDialect
import org.ermaster2.oracle.OracleMigration
import org.ermaster2.postgres.PostgresDialect
import org.ermaster2.postgres.PostgresMigration
import org.ermaster2.sqlite.SqliteDialect
import org.ermaster2.sqlite.SqliteMigration
import org.ermaster2.sqlserver.SqlServerDialect
import org.ermaster2.sqlserver.SqlServerMigration

/** All databases ERMaster2 supports, each with its dialect module. */
object Dialects {
    fun of(database: Database): Dialect = when (database) {
        Database.POSTGRESQL -> PostgresDialect
        Database.SQLITE -> SqliteDialect
        Database.MYSQL -> MysqlDialect
        Database.MARIADB -> MariadbDialect
        Database.H2 -> H2Dialect
        Database.ORACLE -> OracleDialect
        Database.SQLSERVER -> SqlServerDialect
    }

    /** What writes migration scripts for [database]. */
    fun migration(database: Database): MigrationGenerator = when (database) {
        Database.POSTGRESQL -> PostgresMigration
        Database.MYSQL, Database.MARIADB -> MysqlMigration
        Database.H2 -> H2Migration
        Database.SQLSERVER -> SqlServerMigration
        Database.ORACLE -> OracleMigration
        Database.SQLITE -> SqliteMigration
    }
}
