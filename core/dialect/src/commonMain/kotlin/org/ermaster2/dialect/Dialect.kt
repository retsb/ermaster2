package org.ermaster2.dialect

import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram

/**
 * One database: its configuration (data) and the DDL generator (code). The lookup by [org.ermaster2.model.Database]
 * lives in `dialect/all` (`Dialects`), which knows all dialect modules.
 */
interface Dialect {
    val config: DialectConfig

    /** The DDL of [diagram], by default with the options stored in the model. */
    fun generate(diagram: Diagram, options: DdlOptions = diagram.exportOptions): String
}
