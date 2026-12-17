package com.nexustools.genericui.ext.text2speech

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.core.Disposable
import com.nexustools.knode.runtime.KNodePlatformLock

private val catchLogger = NullLogger("genericui:text2speech")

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
            if (t is CancellationException) throw t
            if (t is Error) throw t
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
            } catch (caughtEx1: Throwable) {
                if (caughtEx1 is CancellationException) throw caughtEx1
                if (caughtEx1 is Error) throw caughtEx1
                catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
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
            if (t is CancellationException) throw t
            if (t is Error) throw t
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
        } catch (caughtEx2: Throwable) {
            if (caughtEx2 is CancellationException) throw caughtEx2
            if (caughtEx2 is Error) throw caughtEx2
            catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
        }
        try {
            nativeImpl.dispose()
        } catch (caughtEx3: Throwable) {
            if (caughtEx3 is CancellationException) throw caughtEx3
            if (caughtEx3 is Error) throw caughtEx3
            catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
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
