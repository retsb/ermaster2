@file:OptIn(ExperimentalWasmJsInterop::class)

package org.ermaster2.erm

import org.ermaster2.model.Txt

/** An element of the browser's DOM. */
private external interface DomElement : JsAny {
    val tagName: String
    val textContent: String?
    val firstElementChild: DomElement?
    val nextElementSibling: DomElement?
}

/** The browser's parser loads no external entities; a file with a DTD is refused all the same, as on the desktop. `null` if [xml] is not usable. */
private fun parseDocument(xml: String): DomElement? = js(
    """{
        const document = new DOMParser().parseFromString(xml, 'application/xml');
        return document.doctype || document.getElementsByTagName('parsererror').length ? null : document.documentElement;
    }""",
)

internal actual fun parseXml(xml: String): XmlElement =
    requireNotNull(parseDocument(xml)) { Txt.ermImporter.notReadableXml }.toXmlElement()

private fun DomElement.toXmlElement(): XmlElement {
    val children = generateSequence(firstElementChild) { it.nextElementSibling }.map { it.toXmlElement() }.toList()
    return XmlElement(tagName, children) { textContent.orEmpty() }
}
