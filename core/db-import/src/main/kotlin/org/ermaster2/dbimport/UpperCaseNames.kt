package org.ermaster2.dbimport

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.Naming

/**
 * Names of a database that stores unquoted names in upper case (H2, Oracle), as the model keeps them: `CUSTOMER`
 * becomes `customer`, because the export writes `customer` unquoted and the database stores it in upper case again.
 * Other names (`Order`, `customer` created with quotes, reserved words) stay as they are and are quoted by the export.
 */
internal class UpperCaseNames(private val config: DialectConfig) {
    private val naming = Naming(config)

    fun modelName(name: String): String {
        val lower = name.lowercase()
        return if (name == name.uppercase() && naming.isPlain(lower) && name !in config.identifiers.reserved) lower else name
    }

    /**
     * A name the database keeps in lower case (quoted when created): the export writes it unquoted, so it would come
     * back in upper case. Names without case (Japanese) come back as they are.
     */
    fun keptLowerCase(name: String) = naming.isPlain(name) && name != name.uppercase()

    /** SQL text as the database writes it, with `"NAME"` as `name` wherever [modelName] folds the name. */
    fun modelSql(sql: String): String {
        val tokens = SqlTokens.tokenize(sql)
        val out = StringBuilder()
        var at = 0
        for (t in tokens) {
            if (t.kind != Token.Kind.QUOTED || !(t.text.startsWith("\"") || t.text.startsWith("U&\"", ignoreCase = true))) continue
            val folded = modelName(t.name)
            if (folded == t.name) continue
            out.append(sql, at, t.start).append(folded)
            at = t.end
        }
        return out.append(sql, at, sql.length).toString()
    }
}
