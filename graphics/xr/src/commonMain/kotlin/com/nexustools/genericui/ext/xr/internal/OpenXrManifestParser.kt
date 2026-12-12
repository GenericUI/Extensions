package com.nexustools.genericui.ext.xr.internal

/**
 * Parses Khronos OpenXR `active_runtime.json` manifests to extract `library_path` and `name`.
 */
internal object OpenXrManifestParser {
    data class ManifestEntry(
        val libraryPath: String?,
        val runtimeName: String?
    )

    private val libraryPathRegex = Regex("\"library_path\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val nameRegex = Regex("\"name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")

    fun parse(jsonText: String): ManifestEntry {
        val libMatch = libraryPathRegex.find(jsonText)?.groupValues?.getOrNull(1)?.let(::unescapeJsonString)
        val nameMatch = nameRegex.find(jsonText)?.groupValues?.getOrNull(1)?.let(::unescapeJsonString)
        return ManifestEntry(
            libraryPath = libMatch?.takeIf { it.isNotBlank() },
            runtimeName = nameMatch?.takeIf { it.isNotBlank() }
        )
    }

    private fun unescapeJsonString(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                when (val next = raw[i + 1]) {
                    '\\' -> sb.append('\\')
                    '"' -> sb.append('"')
                    '/' -> sb.append('/')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}
