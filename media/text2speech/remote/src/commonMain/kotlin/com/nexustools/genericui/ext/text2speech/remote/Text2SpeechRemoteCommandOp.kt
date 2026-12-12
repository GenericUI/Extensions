package com.nexustools.genericui.ext.text2speech.remote

/**
 * Binary command opcodes exchanged over `:extensions:ui:remote` for `:extensions:media:text2speech:remote`.
 */
enum class Text2SpeechRemoteCommandOp(val code: Byte) {
    REQUEST_SNAPSHOT(1),
    CAPABILITIES_SNAPSHOT(2),
    VOICES_SNAPSHOT(3),
    DEFAULTS_SNAPSHOT(4),
    SPEAK(5),
    CANCEL_UTTERANCE(6),
    PAUSE(7),
    RESUME(8),
    STOP(9),
    EVENT(10),
    ERROR(11);

    companion object {
        fun fromCode(code: Byte): Text2SpeechRemoteCommandOp =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("Unknown Text2Speech remote opcode: $code")
    }
}
