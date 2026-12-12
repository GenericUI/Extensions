package com.nexustools.genericui.ext.speech2text

/**
 * Event types emitted by a [SpeechRecognizer] session, aligned 1:1 with W3C `SpeechRecognition` events.
 */
enum class SpeechRecognitionEventKind(
    val w3cName: String
) {
    START("start"),
    AUDIO_START("audiostart"),
    SOUND_START("soundstart"),
    SPEECH_START("speechstart"),
    RESULT("result"),
    NOMATCH("nomatch"),
    SPEECH_END("speechend"),
    SOUND_END("soundend"),
    AUDIO_END("audioend"),
    ERROR("error"),
    END("end")
}
