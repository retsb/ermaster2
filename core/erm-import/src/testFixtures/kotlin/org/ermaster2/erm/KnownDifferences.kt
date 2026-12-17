package org.ermaster2.erm

import java.nio.file.Files
import java.nio.file.Path

/**
 * Differences between a test model and its reference SQL that are expected, e.g. because the SQL file is older than
 * the model. They name parts of the local test corpus, so they live in a file inside `testdata/`, not in the code.
 *
 * Format: one difference per line, `<file.sql><TAB><difference>`; empty lines and lines starting with `#` are skipped.
 * A missing file means no known differences.
 */
object KnownDifferences {
    fun read(file: Path): Map<String, Set<String>> {
        if (!Files.isRegularFile(file)) return emptyMap()
        return Files.readAllLines(file)
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line ->
                val tab = line.indexOf('\t')
                require(tab > 0) { "$file: expected <file.sql><TAB><difference>: $line" }
                line.substring(0, tab) to line.substring(tab + 1)
            }
            .groupBy({ it.first }, { it.second })
            .mapValues { it.value.toSet() }
    }
}
