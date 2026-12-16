package org.ermaster2.erm

import org.ermaster2.model.Bounds
import org.ermaster2.model.Diagram
import org.ermaster2.model.Note
import org.ermaster2.model.Table
import org.w3c.dom.Element
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Liest ERMaster-Dateien (*.erm, Formatstand 1.0) in das neue Modell ein. Nur Lesen, nie Schreiben.
 *
 * Stand Projektgerüst: Tabellen (Name, Position, Größe) und Notizen.
 * Spalten (Wörterbuch-Auflösung, FK-Vererbung), Indizes, Beziehungen usw. folgen,
 * siehe docs/bestandsanalyse.md, Abschnitt 4.
 */
object ErmImporter {

    fun import(path: Path): Diagram = Files.newInputStream(path).use { import(it) }

    fun import(input: InputStream): Diagram {
        val root = parse(input)
        require(root.tagName == "diagram") { "Keine ERMaster-Datei: Wurzelelement ist <${root.tagName}>" }

        val contents = root.child("contents") ?: return Diagram()
        val tables = contents.children("table").map { e ->
            Table(
                id = e.text("id"),
                name = e.text("physical_name"),
                bounds = e.bounds(),
                comment = e.text("description"),
            )
        }
        val notes = contents.children("note").map { e ->
            Note(id = e.text("id"), text = e.text("text"), bounds = e.bounds())
        }
        return Diagram(tables = tables, notes = notes)
    }

    private fun parse(input: InputStream): Element {
        val factory = DocumentBuilderFactory.newInstance().apply {
            // Keine DTDs und externen Entitäten (XXE-Schutz)
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            isExpandEntityReferences = false
        }
        return factory.newDocumentBuilder().parse(input).documentElement
    }

    private fun Element.bounds() = Bounds(
        x = int("x") ?: 0,
        y = int("y") ?: 0,
        // ERMaster speichert -1 für "automatische Größe"
        width = int("width")?.takeIf { it > 0 },
        height = int("height")?.takeIf { it > 0 },
    )
}

// Bewusst nur direkte Kinder; der Original-Loader sucht in allen Nachfahren (siehe Analyse 4.2, Punkt 5).
internal fun Element.children(tag: String): List<Element> {
    val nodes = childNodes
    return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }.filter { it.tagName == tag }
}

internal fun Element.child(tag: String): Element? = children(tag).firstOrNull()

internal fun Element.text(tag: String): String = child(tag)?.textContent.orEmpty()

internal fun Element.int(tag: String): Int? = child(tag)?.textContent?.trim()?.toIntOrNull()
