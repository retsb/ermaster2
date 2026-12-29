package org.ermaster2.edit

import org.ermaster2.model.Diagram

/** Writes the script that changes a database from one version of a model to another; implemented by the dialects that can. */
interface MigrationGenerator {
    /** A draft to review, for a database in the state of [before]; both models are for the same database. */
    fun generate(before: Diagram, after: Diagram): String
}
