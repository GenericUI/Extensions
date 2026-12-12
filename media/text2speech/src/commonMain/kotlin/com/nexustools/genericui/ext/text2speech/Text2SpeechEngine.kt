package com.nexustools.genericui.ext.text2speech

import com.nexustools.genericui.core.Disposable
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * High-level text-to-speech synthesis controller bound to a platform [Text2SpeechNativeImpl].
 */
class Text2SpeechEngine internal constructor(
    internal val nativeImpl: Text2SpeechNativeImpl
) : Disposable {

    constructor() : this(Text2SpeechRegistry.createNativeImpl())

    private val lock = KNodePlatformLock()
    private val state = Text2SpeechStateSupport()
    private var disposed: Boolean = false

    val isSupported: Boolean
        get() = !isDisposed && capabilities.isSupported

    val capabilities: Text2SpeechCapabilities
        get() = try {
            nativeImpl.capabilities
        } catch (t: Throwable) {
            Text2SpeechCapabilities(
                isSupported = false,
                backendId = "error",
                unavailableReason = t.message ?: "Failed to probe text-to-speech capabilities."
            )
        }

    val status: SpeechStatus
        get() = if (isDisposed) {
            SpeechStatus.IDLE
        } else {
            try {
                nativeImpl.status
            } catch (_: Throwable) {
                SpeechStatus.ERROR
            }
        }

    val isSpeaking: Boolean
        get() = status == SpeechStatus.SPEAKING

    val isPaused: Boolean
        get() = status == SpeechStatus.PAUSED

    override val isDisposed: Boolean
        get() = lock.withLock { disposed }

    init {
        nativeImpl.setListener(Text2SpeechListener { event ->
            state.handleEngineEvent(event)
        })
    }

    /**
     * Submits [text] for asynchronous speech synthesis using [options].
     */
    fun speak(text: String, options: SpeechOptions = SpeechOptions()): SpeechUtteranceHandle {
        ensureNotDisposed()
        ensureSupported()
        val utteranceId = state.nextUtteranceId()
        val handle = SpeechUtteranceHandle(
            id = utteranceId,
            text = text,
            options = options,
            onCancel = { id ->
                if (!isDisposed && isSupported) {
                    nativeImpl.cancelUtterance(id)
                    state.cancelSingleHandle(id)
                }
            }
        )
        if (options.queueMode == SpeechQueueMode.FLUSH) {
            state.cancelPendingHandles(excludeId = utteranceId)
        }
        state.registerHandle(handle)
        try {
            nativeImpl.speak(utteranceId, text, options)
        } catch (t: Throwable) {
            val code = (t as? Text2SpeechException)?.errorCode ?: Text2SpeechErrorCode.ENGINE_FAILURE
            handle.markError(code, t.message)
            state.cancelSingleHandle(utteranceId)
            throw t
        }
        return handle
    }

    /**
     * Submits [text] for speech synthesis and suspends until the utterance completes, is cancelled,
     * or fails.
     */
    suspend fun speakAsync(
        text: String,
        options: SpeechOptions = SpeechOptions()
    ): SpeechUtteranceStatus = speak(text, options).awaitCompletion()

    /**
     * Pauses active speech synthesis if supported by the backend.
     */
    fun pause() {
        ensureNotDisposed()
        val caps = ensureSupported()
        if (!caps.supportsPauseResume) {
            throw Text2SpeechUnsupportedException(
                capability = "text2speech.pause",
                backendName = caps.backendId,
                message = "Pause/resume is not supported on backend '${caps.backendId}'."
            )
        }
        nativeImpl.pause()
    }

    /**
     * Resumes paused speech synthesis if supported by the backend.
     */
    fun resume() {
        ensureNotDisposed()
        val caps = ensureSupported()
        if (!caps.supportsPauseResume) {
            throw Text2SpeechUnsupportedException(
                capability = "text2speech.resume",
                backendName = caps.backendId,
                message = "Pause/resume is not supported on backend '${caps.backendId}'."
            )
        }
        nativeImpl.resume()
    }

    /**
     * Stops active speech synthesis and purges any queued utterances.
     */
    fun stop() {
        ensureNotDisposed()
        ensureSupported()
        nativeImpl.stop()
        state.cancelPendingHandles()
    }

    /**
     * Lists voices available on the active platform text-to-speech engine.
     */
    fun listVoices(): List<SpeechVoice> {
        ensureNotDisposed()
        ensureSupported()
        return nativeImpl.listVoices()
    }

    /**
     * Returns the platform's currently configured default voice, or `null` if unavailable.
     */
    fun defaultVoice(): SpeechVoice? {
        ensureNotDisposed()
        ensureSupported()
        return nativeImpl.defaultVoice()
    }

    /**
     * Returns a snapshot of the platform's system-configured default synthesis settings.
     */
    fun defaultSettings(): SpeechDefaultSettings {
        ensureNotDisposed()
        ensureSupported()
        return nativeImpl.defaultSettings()
    }

    /**
     * Registers a [Text2SpeechListener] and returns a [Disposable] handle to unregister it.
     */
    fun addListener(listener: Text2SpeechListener): Disposable {
        ensureNotDisposed()
        state.addEngineListener(listener)
        return object : Disposable {
            private var removed = false
            override val isDisposed: Boolean
                get() = removed

            override fun dispose() {
                if (!removed) {
                    removed = true
                    state.removeEngineListener(listener)
                }
            }
        }
    }

    override fun dispose() {
        val shouldDispose = lock.withLock {
            if (disposed) {
                false
            } else {
                disposed = true
                true
            }
        }
        if (!shouldDispose) return
        try {
            nativeImpl.setListener(null)
        } catch (_: Throwable) {
        }
        try {
            nativeImpl.dispose()
        } catch (_: Throwable) {
        }
        state.markDisposed()
    }

    private fun ensureNotDisposed() {
        if (isDisposed) {
            throw Text2SpeechException(
                message = "Text2SpeechEngine has already been disposed.",
                errorCode = Text2SpeechErrorCode.DISPOSED
            )
        }
    }

    private fun ensureSupported(): Text2SpeechCapabilities {
        val caps = capabilities
        Text2SpeechStateSupport.ensureSupported(caps)
        return caps
    }
}
