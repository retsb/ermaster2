package org.ermaster2.dbimport

import org.ermaster2.model.Diagram

/** Result of reading a database or an SQL file: the model (all tables at 0,0 – arrange them afterwards) and notes for the user. */
data class DbImportResult(val diagram: Diagram, val warnings: List<String>)
