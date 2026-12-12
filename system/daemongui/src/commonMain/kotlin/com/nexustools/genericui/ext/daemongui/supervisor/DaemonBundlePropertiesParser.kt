package com.nexustools.genericui.ext.daemongui.supervisor

/**
 * Lightweight cross-platform parser for `daemongui-bundle.properties`.
 */
internal object DaemonBundlePropertiesParser {

    fun parse(content: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) continue
            val eqIdx = line.indexOf('=')
            if (eqIdx <= 0) continue
            val key = line.substring(0, eqIdx).trim()
            val value = line.substring(eqIdx + 1).trim()
            if (key.isNotEmpty()) {
                result[key] = value
            }
        }
        return result
    }
}
