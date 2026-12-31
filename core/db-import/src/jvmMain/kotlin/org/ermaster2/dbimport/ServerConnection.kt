package org.ermaster2.dbimport

/** Where a database server is and who logs in; the password is never stored. */
data class ServerConnection(
    val host: String = "localhost",
    val port: Int,
    val database: String = "",
    val user: String = "",
    val password: String = "",
) {
    /** Host for a JDBC URL: IPv6 addresses in brackets. */
    internal val urlHost: String get() = if (':' in host) "[$host]" else host
}
