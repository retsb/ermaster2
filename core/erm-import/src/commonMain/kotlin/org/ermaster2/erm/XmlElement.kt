package org.ermaster2.erm

/** An element of an XML file, as far as the importer needs it: read by the JDK on the desktop and by the browser in the web viewer. */
internal class XmlElement(val tagName: String, val childElements: List<XmlElement>, text: () -> String) {
    /** The text of the element and everything in it. */
    val textContent: String by lazy(LazyThreadSafetyMode.NONE, text)

    // Deliberately only direct children; the original loader searches all descendants (see analysis 4.2, item 5).
    fun children(tag: String): List<XmlElement> = childElements.filter { it.tagName == tag }

    fun child(tag: String): XmlElement? = childElements.firstOrNull { it.tagName == tag }

    fun text(tag: String): String = child(tag)?.textContent.orEmpty()

    fun texts(tag: String): List<String> = children(tag).map { it.textContent.trim() }

    fun int(tag: String): Int? = child(tag)?.textContent?.trim()?.toIntOrNull()
}

/** The root element of [xml]. Throws if it is not well-formed or has a DTD (no external entities). */
internal expect fun parseXml(xml: String): XmlElement
