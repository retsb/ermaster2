package org.ermaster2.erm

import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

fun ErmImporter.import(path: Path): ErmImportResult = Files.newInputStream(path).use { import(it) }

/** Reads the file in the encoding its XML declaration names. */
fun ErmImporter.import(input: InputStream): ErmImportResult = import(parseXml(InputSource(input)))

internal actual fun parseXml(xml: String): XmlElement = parseXml(InputSource(xml.reader()))

private fun parseXml(source: InputSource): XmlElement {
    val factory = DocumentBuilderFactory.newInstance().apply {
        // no DTDs and external entities (XXE protection)
        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        isExpandEntityReferences = false
    }
    return factory.newDocumentBuilder().parse(source).documentElement.toXmlElement()
}

private fun Element.toXmlElement(): XmlElement {
    val nodes = childNodes
    val children = (0 until nodes.length).mapNotNull { (nodes.item(it) as? Element)?.toXmlElement() }
    return XmlElement(tagName, children) { textContent }
}
