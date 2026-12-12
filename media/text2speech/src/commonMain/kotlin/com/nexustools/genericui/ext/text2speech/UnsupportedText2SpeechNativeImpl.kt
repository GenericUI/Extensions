package com.nexustools.genericui.ext.text2speech

/**
 * [Text2SpeechNativeImpl] used when the active backend or host lacks speech synthesis support
 * (for example Terminal Curses or Linux without eSpeak).
 */
internal class UnsupportedText2SpeechNativeImpl(
    private val backendId: String = "unsupported",
    private val reason: String = "Text-to-speech is not supported on backend '$backendId'."
) : Text2SpeechNativeImpl {

    private var disposed: Boolean = false

    override val capabilities: Text2SpeechCapabilities = Text2SpeechCapabilities(
        isSupported = false,
        backendId = backendId,
        supportsVoiceSelection = false,
        supportsLanguageSelection = false,
        supportsRate = false,
        supportsPitch = false,
        supportsVolume = false,
        supportsPauseResume = false,
        supportsQueueFlush = false,
        obeysSystemDefaults = true,
        unavailableReason = reason
    )

    override val status: SpeechStatus
        get() = SpeechStatus.UNSUPPORTED

    override val isDisposed: Boolean
        get() = disposed

    override fun setListener(listener: Text2SpeechListener?) {
        // No-op: unsupported backend emits no synthesis events.
    }

    override fun speak(utteranceId: String, text: String, options: SpeechOptions): Unit =
        throw unsupportedException("text2speech.speak")

    override fun cancelUtterance(utteranceId: String): Unit =
        throw unsupportedException("text2speech.cancel")

    override fun pause(): Unit =
        throw unsupportedException("text2speech.pause")

    override fun resume(): Unit =
        throw unsupportedException("text2speech.resume")

    override fun stop(): Unit =
        throw unsupportedException("text2speech.stop")

    override fun listVoices(): List<SpeechVoice> =
        throw unsupportedException("text2speech.listVoices")

    override fun defaultVoice(): SpeechVoice? =
        throw unsupportedException("text2speech.defaultVoice")

    override fun defaultSettings(): SpeechDefaultSettings =
        throw unsupportedException("text2speech.defaultSettings")

    override fun dispose() {
        disposed = true
    }

    private fun unsupportedException(capability: String): Text2SpeechUnsupportedException =
        Text2SpeechUnsupportedException(
            capability = capability,
            backendName = backendId,
            message = reason
        )
}
