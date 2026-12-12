package com.nexustools.genericui.ext.media.webview

/**
 * RFC 6381 MIME type and `codecs="..."` parameter parser and capability evaluator for
 * `HTMLMediaElement.canPlayType()` and `MediaSource.isTypeSupported()`.
 */
object WebMediaCodecCapabilities {

    private data class ParsedMime(
        val essence: String,
        val hasCodecsParam: Boolean,
        val codecs: List<String>,
        val hasInvalidCodecSyntax: Boolean
    )

    private val VIDEO_CONTAINER_CODECS: Map<String, Pair<Set<String>, Set<String>>> = mapOf(
        "video/mp4" to (
            setOf("avc1", "avc3", "hev1", "hvc1", "mp4v", "av01", "vp09", "vp9") to
                setOf("mp4a", "opus", "flac", "ac-3", "ec-3", "mp3")
            ),
        "video/webm" to (
            setOf("vp8", "vp9", "vp09", "av01") to
                setOf("opus", "vorbis")
            ),
        "video/ogg" to (
            setOf("theora", "vp8") to
                setOf("vorbis", "opus", "flac", "speex")
            ),
        "video/x-matroska" to (
            setOf("avc1", "avc3", "hev1", "hvc1", "mp4v", "vp8", "vp9", "vp09", "av01", "theora") to
                setOf("opus", "vorbis", "flac", "mp3", "mp4a", "ac-3", "ec-3", "1", "pcm")
            )
    )

    private val AUDIO_CONTAINER_CODECS: Map<String, Set<String>> = mapOf(
        "audio/mp4" to setOf("mp4a", "opus", "flac", "ac-3", "ec-3", "mp3"),
        "audio/webm" to setOf("opus", "vorbis"),
        "audio/ogg" to setOf("vorbis", "opus", "flac", "speex"),
        "audio/mpeg" to setOf("mp3", "mp4a"),
        "audio/wav" to setOf("1", "pcm"),
        "audio/wave" to setOf("1", "pcm"),
        "audio/x-wav" to setOf("1", "pcm"),
        "audio/flac" to setOf("flac"),
        "audio/aac" to setOf("mp4a", "aac")
    )

    private val SINGLE_CODEC_AUDIO_CONTAINERS: Set<String> = setOf(
        "audio/mpeg",
        "audio/flac",
        "audio/aac"
    )

    private val MSE_REQUIRING_EXPLICIT_CODECS: Set<String> = setOf(
        "video/mp4",
        "audio/mp4",
        "video/webm",
        "audio/webm",
        "video/x-matroska"
    )

    private val MSE_ELEMENTARY_AUDIO: Set<String> = setOf(
        "audio/mpeg",
        "audio/aac"
    )

    private val AVC_HEX_REGEX = Regex("^avc[13]\\.[0-9a-fA-F]{6}$")
    private val HEVC_REGEX = Regex("^(hev1|hvc1)\\.[A-Za-z0-9]+(\\.[A-Za-z0-9]+){1,5}$")
    private val MP4V_REGEX = Regex("^mp4v\\.[0-9a-fA-F]+(\\.[0-9]+)*$")
    private val AV01_REGEX = Regex("^av01\\.[0-2]\\.[0-9]{2}[MHmh]\\.(08|10|12)(\\.[0-9A-Za-z]+)*$")
    private val VP09_REGEX = Regex("^vp09\\.[0-9]{2}\\.[0-9]{2}\\.[0-9]{2}(\\.[0-9]{2})*$")
    private val MP4A_REGEX = Regex("^mp4a\\.[0-9a-fA-F]{2}(\\.[0-9]{1,3})?$")

    /**
     * Evaluates `HTMLMediaElement.canPlayType(rawMime)` returning `"probably"`, `"maybe"`, or `""`.
     */
    fun canPlayType(rawMime: String): String {
        val parsed = parseMime(rawMime) ?: return ""
        if (parsed.hasInvalidCodecSyntax) return ""
        if (parsed.hasCodecsParam && parsed.codecs.isEmpty()) return ""

        val videoSpec = VIDEO_CONTAINER_CODECS[parsed.essence]
        if (videoSpec != null) {
            if (!parsed.hasCodecsParam) return "maybe"
            val (allowedVideo, allowedAudio) = videoSpec
            for (codec in parsed.codecs) {
                val family = classifyValidCodecFamily(codec) ?: return ""
                if (family !in allowedVideo && family !in allowedAudio) return ""
            }
            return "probably"
        }

        val allowedAudio = AUDIO_CONTAINER_CODECS[parsed.essence] ?: return ""
        if (!parsed.hasCodecsParam) {
            return if (parsed.essence in SINGLE_CODEC_AUDIO_CONTAINERS) "probably" else "maybe"
        }
        for (codec in parsed.codecs) {
            val family = classifyValidCodecFamily(codec, allowBareAac = parsed.essence == "audio/aac") ?: return ""
            if (isVideoCodecFamily(family)) return ""
            if (family !in allowedAudio) return ""
            if (parsed.essence == "audio/mpeg" && family == "mp4a") {
                val sub = codec.lowercase()
                if (sub != "mp4a.69" && sub != "mp4a.6b") return ""
            }
        }
        return "probably"
    }

    /**
     * Evaluates `MediaSource.isTypeSupported(rawMime)`.
     * Container byte-stream formats (`video/mp4`, `audio/mp4`, `video/webm`, `audio/webm`,
     * `video/x-matroska`) strictly require a non-empty valid `codecs="..."` parameter.
     */
    fun isMseTypeSupported(rawMime: String): Boolean {
        val parsed = parseMime(rawMime) ?: return false
        if (parsed.hasInvalidCodecSyntax) return false
        if (parsed.essence in MSE_REQUIRING_EXPLICIT_CODECS) {
            if (!parsed.hasCodecsParam || parsed.codecs.isEmpty()) return false
            return canPlayType(rawMime) == "probably"
        }
        if (parsed.essence in MSE_ELEMENTARY_AUDIO) {
            if (parsed.hasCodecsParam && parsed.codecs.isEmpty()) return false
            return canPlayType(rawMime) == "probably"
        }
        return false
    }

    internal fun hasVideoCodec(rawMime: String): Boolean {
        val parsed = parseMime(rawMime) ?: return false
        return parsed.codecs.any { token ->
            val family = classifyValidCodecFamily(token) ?: return@any false
            isVideoCodecFamily(family)
        }
    }

    internal fun hasAudioCodec(rawMime: String): Boolean {
        val parsed = parseMime(rawMime) ?: return false
        if (parsed.essence.startsWith("audio/") && !parsed.hasCodecsParam) return true
        return parsed.codecs.any { token ->
            val family = classifyValidCodecFamily(token, allowBareAac = parsed.essence == "audio/aac") ?: return@any false
            !isVideoCodecFamily(family)
        }
    }

    private fun isVideoCodecFamily(family: String): Boolean =
        family == "avc1" || family == "avc3" || family == "hev1" || family == "hvc1" ||
            family == "mp4v" || family == "av01" || family == "vp8" || family == "vp9" ||
            family == "vp09" || family == "theora"

    private fun classifyValidCodecFamily(rawToken: String, allowBareAac: Boolean = false): String? {
        val token = rawToken.trim()
        if (token.isEmpty()) return null
        val lower = token.lowercase()
        return when {
            lower.startsWith("avc1.") -> if (AVC_HEX_REGEX.matches(token)) "avc1" else null
            lower.startsWith("avc3.") -> if (AVC_HEX_REGEX.matches(token)) "avc3" else null
            lower.startsWith("hev1.") -> if (HEVC_REGEX.matches(token)) "hev1" else null
            lower.startsWith("hvc1.") -> if (HEVC_REGEX.matches(token)) "hvc1" else null
            lower.startsWith("mp4v.") -> if (MP4V_REGEX.matches(token)) "mp4v" else null
            lower.startsWith("av01.") -> if (AV01_REGEX.matches(token)) "av01" else null
            lower == "vp8" || lower == "vp8.0" -> "vp8"
            lower == "vp9" || lower == "vp9.0" -> "vp9"
            lower.startsWith("vp09.") -> if (VP09_REGEX.matches(lower)) "vp09" else null
            lower == "theora" -> "theora"
            lower.startsWith("mp4a.") -> if (MP4A_REGEX.matches(lower)) "mp4a" else null
            lower == "opus" -> "opus"
            lower == "vorbis" -> "vorbis"
            lower == "flac" -> "flac"
            lower == "mp3" -> "mp3"
            lower == "speex" -> "speex"
            lower == "ac-3" -> "ac-3"
            lower == "ec-3" -> "ec-3"
            lower == "1" -> "1"
            lower == "pcm" -> "pcm"
            allowBareAac && lower == "aac" -> "aac"
            else -> null
        }
    }

    private fun parseMime(rawMime: String): ParsedMime? {
        val trimmed = rawMime.trim()
        if (trimmed.isEmpty()) return null

        val segments = splitMimeSegments(trimmed)
        if (segments.isEmpty()) return null

        val essence = segments[0].trim().lowercase()
        val slashIdx = essence.indexOf('/')
        if (slashIdx <= 0 || slashIdx == essence.lastIndex) return null
        val typePart = essence.substring(0, slashIdx)
        val subtypePart = essence.substring(slashIdx + 1)
        if (!isValidMimeToken(typePart) || !isValidMimeToken(subtypePart)) return null

        var hasCodecsParam = false
        var codecsList: List<String> = emptyList()
        var invalidCodecSyntax = false

        for (i in 1 until segments.size) {
            val param = segments[i].trim()
            if (param.isEmpty()) continue
            val eqIdx = param.indexOf('=')
            if (eqIdx <= 0) continue
            val key = param.substring(0, eqIdx).trim().lowercase()
            if (key != "codecs") continue
            hasCodecsParam = true
            var rawVal = param.substring(eqIdx + 1).trim()
            if ((rawVal.startsWith('"') && rawVal.endsWith('"') && rawVal.length >= 2) ||
                (rawVal.startsWith('\'') && rawVal.endsWith('\'') && rawVal.length >= 2)
            ) {
                rawVal = rawVal.substring(1, rawVal.length - 1).trim()
            } else if (rawVal.contains('"') || rawVal.contains('\'')) {
                invalidCodecSyntax = true
                break
            }
            if (rawVal.isEmpty()) {
                codecsList = emptyList()
                invalidCodecSyntax = true
                break
            }
            val splitCodecs = rawVal.split(',').map { it.trim() }
            if (splitCodecs.any { it.isEmpty() }) {
                codecsList = emptyList()
                invalidCodecSyntax = true
                break
            }
            codecsList = splitCodecs
        }

        return ParsedMime(
            essence = essence,
            hasCodecsParam = hasCodecsParam,
            codecs = codecsList,
            hasInvalidCodecSyntax = invalidCodecSyntax
        )
    }

    private fun splitMimeSegments(input: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var quoteChar: Char? = null
        for (ch in input) {
            if (quoteChar != null) {
                if (ch == quoteChar) quoteChar = null
                sb.append(ch)
            } else {
                when (ch) {
                    '"', '\'' -> {
                        quoteChar = ch
                        sb.append(ch)
                    }
                    ';' -> {
                        out.add(sb.toString())
                        sb.setLength(0)
                    }
                    else -> sb.append(ch)
                }
            }
        }
        out.add(sb.toString())
        return out
    }

    private fun isValidMimeToken(token: String): Boolean {
        if (token.isEmpty()) return false
        for (ch in token) {
            val valid = ch.isLetterOrDigit() || ch == '-' || ch == '+' || ch == '.' || ch == '_'
            if (!valid) return false
        }
        return true
    }
}
