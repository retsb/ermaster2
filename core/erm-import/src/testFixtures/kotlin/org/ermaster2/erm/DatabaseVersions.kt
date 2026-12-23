package org.ermaster2.erm

/**
 * Versions the database tests run against (#144): the newest one, or all with `-PdatabaseVersions=all` (weekly and for
 * a release; system property `ermaster2.databaseVersions`).
 */
object DatabaseVersions {
    val all: Boolean = System.getProperty("ermaster2.databaseVersions") == "all"

    /** The [images] to test, given with the oldest supported version first. */
    fun of(images: List<String>): List<String> = if (all) images else images.takeLast(1)
}
