package com.nexustools.genericui.ext.webviewdevtools

/**
 * Snapshot of a DOM node returned by `DOM.getDocument` and live mutation events.
 */
data class DevToolsDomNodeSnapshot(
    val nodeId: Int,
    val nodeType: Int,
    val nodeName: String,
    val localName: String = "",
    val nodeValue: String = "",
    val attributes: Map<String, String> = emptyMap(),
    val children: List<DevToolsDomNodeSnapshot> = emptyList()
) {
    fun displayLabel(): String {
        if (nodeType == 3) {
            val snippet = nodeValue.trim().replace("\n", " ")
            return if (snippet.length > 48) "\"${snippet.take(45)}...\"" else "\"$snippet\""
        }
        if (nodeType == 9) {
            return "#document"
        }
        val tag = localName.ifEmpty { nodeName.lowercase() }
        val idPart = attributes["id"]?.takeIf { it.isNotEmpty() }?.let { "#$it" }.orEmpty()
        val classPart = attributes["class"]?.trim()?.takeIf { it.isNotEmpty() }
            ?.split(Regex("\\s+"))
            ?.take(2)
            ?.joinToString("") { ".$it" }
            .orEmpty()
        return "<$tag$idPart$classPart>"
    }
}
