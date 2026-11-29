package com.nexustools.genericui.ext.webview.desktop.devtools

import com.nexustools.knode.codecs.BinaryValue

/**
 * Tracks parsed `<script>` and `<style>`/`<link>` resources alongside NJS/GUIC cache status
 * and serves CDP `Debugger.scriptParsed` / `Debugger.getScriptSource` / `Sources.*` queries.
 */
internal class DevToolsSourcesDomain(
    private val emitEvent: (method: String, params: BinaryValue) -> Unit
) {
    private class SourceRecord(
        val scriptId: String,
        val url: String,
        val sourceText: String,
        val sourceType: String,
        val cacheStatus: String,
        val startLine: Int = 0
    ) {
        fun toMetadata(): BinaryValue = BinaryValue.ofObject(
            linkedMapOf(
                "scriptId" to BinaryValue.ofString(scriptId),
                "url" to BinaryValue.ofString(url),
                "sourceType" to BinaryValue.ofString(sourceType),
                "cacheStatus" to BinaryValue.ofString(cacheStatus),
                "length" to BinaryValue.ofInt(sourceText.length),
                "startLine" to BinaryValue.ofInt(startLine)
            )
        )
    }

    private var nextScriptId: Int = 1
    private val records = LinkedHashMap<String, SourceRecord>()
    var debuggerEnabled: Boolean = false
        private set

    fun clearForNewDocument() {
        records.clear()
        nextScriptId = 1
    }

    fun recordSource(
        url: String,
        sourceText: String,
        sourceType: String,
        cacheStatus: String
    ): String {
        val existing = records.values.firstOrNull { it.url == url && it.sourceType == sourceType && it.sourceText == sourceText }
        if (existing != null) {
            return existing.scriptId
        }
        val scriptId = "src-${nextScriptId++}"
        val rec = SourceRecord(
            scriptId = scriptId,
            url = url,
            sourceText = sourceText,
            sourceType = sourceType,
            cacheStatus = cacheStatus
        )
        records[scriptId] = rec
        if (debuggerEnabled) {
            emitEvent("Debugger.scriptParsed", rec.toMetadata())
        }
        return scriptId
    }

    fun handle(method: String, params: BinaryValue): BinaryValue = when (method) {
        "Debugger.enable" -> {
            debuggerEnabled = true
            for (rec in records.values) {
                emitEvent("Debugger.scriptParsed", rec.toMetadata())
            }
            BinaryValue.ofObject(mapOf("debuggerId" to BinaryValue.ofString("njs-devtools-1")))
        }
        "Debugger.disable" -> {
            debuggerEnabled = false
            BinaryValue.ofObject(emptyMap())
        }
        "Debugger.getScriptSource", "Sources.getScriptSource" -> {
            val id = params["scriptId"]?.asString().orEmpty()
            val text = records[id]?.sourceText ?: ""
            BinaryValue.ofObject(mapOf("scriptSource" to BinaryValue.ofString(text)))
        }
        "Sources.listSources" -> {
            BinaryValue.ofObject(
                mapOf("sources" to BinaryValue.ofArray(records.values.map { it.toMetadata() }))
            )
        }
        else -> BinaryValue.Null
    }
}
