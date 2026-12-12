package com.nexustools.genericui.ext.text2speech

import kotlin.math.roundToInt

/**
 * Pure-Kotlin parser and CLI argument builder for `espeak-ng` / `espeak` used by both JVM and
 * native Linux backends and covered by multiplatform unit tests.
 */
internal object EspeakVoiceParser {

    fun parseVoicesOutput(output: String): List<SpeechVoice> {
        if (output.isBlank()) return emptyList()
        val voices = mutableListOf<SpeechVoice>()
        for (rawLine in output.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.startsWith("Pty", ignoreCase = true) && trimmed.contains("Language")) continue

            val tokens = trimmed.split(Regex("\\s+"))
            if (tokens.size < 4) continue
            val priority = tokens[0].toIntOrNull() ?: continue
            val rawLanguage = tokens[1]
            val ageGender = tokens[2]
            val rawName = tokens[3]
            val fileId = if (tokens.size >= 5 && !tokens[4].startsWith("(")) tokens[4] else rawLanguage

            val gender = parseGender(ageGender)
            val normalizedLang = normalizeLanguageTag(rawLanguage)
            val displayName = rawName.replace('_', ' ')
            voices.add(
                SpeechVoice(
                    id = fileId,
                    name = displayName,
                    languageTag = normalizedLang,
                    gender = gender,
                    quality = SpeechVoiceQuality.DEFAULT,
                    isDefault = priority == 2 && (normalizedLang == "en" || normalizedLang == "en-US" || rawLanguage == "en"),
                    isNetworkRequired = false
                )
            )
        }
        if (voices.isNotEmpty() && voices.none { it.isDefault }) {
            val idx = voices.indexOfFirst { it.languageTag.startsWith("en", ignoreCase = true) }
                .takeIf { it >= 0 } ?: 0
            voices[idx] = voices[idx].copy(isDefault = true)
        }
        return voices
    }

    fun buildCliArgs(options: SpeechOptions, text: String): List<String> {
        val args = mutableListOf<String>()
        val voiceArg = options.voiceId?.trim()?.takeIf { it.isNotEmpty() }
            ?: options.languageTag?.trim()?.takeIf { it.isNotEmpty() }
        if (voiceArg != null) {
            args.add("-v")
            args.add(voiceArg)
        }
        options.rate?.let { rate ->
            val wpm = (175f * rate).roundToInt().coerceIn(80, 450)
            args.add("-s")
            args.add(wpm.toString())
        }
        options.pitch?.let { pitch ->
            val pitchVal = (50f * pitch).roundToInt().coerceIn(0, 99)
            args.add("-p")
            args.add(pitchVal.toString())
        }
        options.volume?.let { volume ->
            val amp = (100f * volume).roundToInt().coerceIn(0, 200)
            args.add("-a")
            args.add(amp.toString())
        }
        args.add("--")
        args.add(text)
        return args
    }

    private fun parseGender(ageGender: String): SpeechVoiceGender {
        val slash = ageGender.indexOf('/')
        val code = if (slash >= 0 && slash + 1 < ageGender.length) {
            ageGender.substring(slash + 1).trim().uppercase()
        } else {
            ageGender.trim().uppercase()
        }
        return when (code) {
            "M", "MALE" -> SpeechVoiceGender.MALE
            "F", "FEMALE" -> SpeechVoiceGender.FEMALE
            else -> SpeechVoiceGender.UNSPECIFIED
        }
    }

    private fun normalizeLanguageTag(raw: String): String {
        val parts = raw.trim().replace('_', '-').split('-')
        if (parts.isEmpty()) return raw
        return buildString {
            append(parts[0].lowercase())
            for (i in 1 until parts.size) {
                val p = parts[i]
                append('-')
                if (p.length == 2) append(p.uppercase()) else append(p.lowercase())
            }
        }
    }
}
