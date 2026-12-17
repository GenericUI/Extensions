package com.nexustools.genericui.ext.speech2text

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.core.Disposable
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CompletableDeferred

private val catchLogger = NullLogger("genericui:speech2text")

/**
 * Speech-to-text recognizer session controller supporting both the shared singleton ([shared])
 * and isolated instantiable sessions with optional injected [Speech2TextProvider] for testing.
 */
class SpeechRecognizer(
    private val injectedProvider: Speech2TextProvider? = null
) : Disposable {

    private class ListenerDisposable(
        private val onDisposeAction: () -> Unit
    ) : Disposable {
        override var isDisposed: Boolean = false
            private set

        override fun dispose() {
            if (isDisposed) return
            isDisposed = true
            onDisposeAction()
        }
    }

    private val lock = KNodePlatformLock()
    private val listeners = mutableListOf<Speech2TextListener>()
    private var currentState: Speech2TextState = Speech2TextState.IDLE
    private var currentConfig: SpeechRecognitionConfig = SpeechRecognitionConfig()
    private var disposedFlag: Boolean = false
    private var activeProviderForRun: Speech2TextProvider? = null
    private var activeRunToken: Long = 0L

    val sessionId: String = nextSessionId()

    var config: SpeechRecognitionConfig
        get() = lock.withLock { currentConfig }
        set(value) {
            lock.withLock { currentConfig = value }
        }

    var lang: String
        get() = config.lang
        set(value) {
            lock.withLock { currentConfig = currentConfig.copy(lang = value) }
        }

    var continuous: Boolean
        get() = config.continuous
        set(value) {
            lock.withLock { currentConfig = currentConfig.copy(continuous = value) }
        }

    var interimResults: Boolean
        get() = config.interimResults
        set(value) {
            lock.withLock { currentConfig = currentConfig.copy(interimResults = value) }
        }

    var maxAlternatives: Int
        get() = config.maxAlternatives
        set(value) {
            lock.withLock { currentConfig = currentConfig.copy(maxAlternatives = value) }
        }

    var grammars: List<SpeechGrammar>
        get() = config.grammars
        set(value) {
            lock.withLock { currentConfig = currentConfig.copy(grammars = value) }
        }

    val state: Speech2TextState
        get() = lock.withLock { currentState }

    val isSupported: Boolean
        get() = !isDisposed && resolveProvider().isSupported

    val isListening: Boolean
        get() = when (state) {
            Speech2TextState.STARTING,
            Speech2TextState.LISTENING -> true
            Speech2TextState.IDLE,
            Speech2TextState.STOPPING -> false
        }

    val backendId: String
        get() = resolveProvider().backendId

    val unavailableReason: String?
        get() = resolveProvider().unavailableReason

    override val isDisposed: Boolean
        get() = lock.withLock { disposedFlag }

    fun supportedLanguages(): List<String> = resolveProvider().supportedLanguages()

    fun addListener(listener: Speech2TextListener): Disposable {
        lock.withLock {
            if (!disposedFlag && listener !in listeners) {
                listeners.add(listener)
            }
        }
        return ListenerDisposable { removeListener(listener) }
    }

    fun removeListener(listener: Speech2TextListener) {
        lock.withLock {
            listeners.remove(listener)
        }
    }

    fun start(overrideConfig: SpeechRecognitionConfig = config) {
        val provider = resolveProvider()
        val runToken = lock.withLock {
            if (disposedFlag) {
                throw Speech2TextException(
                    message = "SpeechRecognizer '$sessionId' has already been disposed.",
                    errorCode = SpeechRecognitionErrorCode.ABORTED
                )
            }
            if (currentState != Speech2TextState.IDLE) {
                throw Speech2TextException(
                    message = "SpeechRecognizer '$sessionId' has already started (state=$currentState).",
                    errorCode = SpeechRecognitionErrorCode.ABORTED
                )
            }
            currentConfig = overrideConfig
            currentState = Speech2TextState.STARTING
            activeProviderForRun = provider
            activeRunToken += 1L
            activeRunToken
        }

        val sessionListener = Speech2TextListener { event ->
            handleProviderEvent(runToken, event)
        }

        try {
            provider.start(sessionId, overrideConfig, sessionListener)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            val code = (t as? Speech2TextException)?.errorCode ?: SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED
            lock.withLock {
                if (activeRunToken == runToken) {
                    currentState = Speech2TextState.IDLE
                    activeProviderForRun = null
                }
            }
            dispatchToListeners(
                SpeechRecognitionEvent(
                    kind = SpeechRecognitionEventKind.ERROR,
                    errorCode = code,
                    errorMessage = t.message ?: "Speech recognition failed to start."
                )
            )
            dispatchToListeners(SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.END))
        }
    }

    fun stop() {
        val provider = lock.withLock {
            if (disposedFlag || currentState == Speech2TextState.IDLE || currentState == Speech2TextState.STOPPING) {
                return@withLock null
            }
            currentState = Speech2TextState.STOPPING
            activeProviderForRun ?: resolveProvider()
        } ?: return
        try {
            provider.stop(sessionId)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            handleProviderEvent(
                runToken = lock.withLock { activeRunToken },
                event = SpeechRecognitionEvent(
                    kind = SpeechRecognitionEventKind.ERROR,
                    errorCode = (t as? Speech2TextException)?.errorCode ?: SpeechRecognitionErrorCode.ABORTED,
                    errorMessage = t.message ?: "Speech recognition stop failed."
                )
            )
            handleProviderEvent(
                runToken = lock.withLock { activeRunToken },
                event = SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.END)
            )
        }
    }

    fun abort() {
        val provider = lock.withLock {
            if (disposedFlag || currentState == Speech2TextState.IDLE) {
                return@withLock null
            }
            currentState = Speech2TextState.STOPPING
            activeProviderForRun ?: resolveProvider()
        } ?: return
        try {
            provider.abort(sessionId)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            handleProviderEvent(
                runToken = lock.withLock { activeRunToken },
                event = SpeechRecognitionEvent(
                    kind = SpeechRecognitionEventKind.ERROR,
                    errorCode = SpeechRecognitionErrorCode.ABORTED,
                    errorMessage = t.message ?: "Speech recognition aborted."
                )
            )
            handleProviderEvent(
                runToken = lock.withLock { activeRunToken },
                event = SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.END)
            )
        }
    }

    suspend fun recognizeOnce(overrideConfig: SpeechRecognitionConfig = config): SpeechRecognitionResultItem {
        val deferred = CompletableDeferred<SpeechRecognitionResultItem>()
        var lastError: Speech2TextException? = null
        val disposable = addListener { event ->
            when (event.kind) {
                SpeechRecognitionEventKind.RESULT -> {
                    val finalItem = event.results.lastOrNull { it.isFinal }
                    if (finalItem != null && !deferred.isCompleted) {
                        deferred.complete(finalItem)
                    }
                }
                SpeechRecognitionEventKind.NOMATCH -> {
                    if (!deferred.isCompleted) {
                        lastError = Speech2TextException(
                            message = event.errorMessage ?: "No speech recognition match found.",
                            errorCode = SpeechRecognitionErrorCode.NO_SPEECH
                        )
                    }
                }
                SpeechRecognitionEventKind.ERROR -> {
                    if (!deferred.isCompleted) {
                        val code = event.errorCode ?: SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED
                        lastError = Speech2TextException(
                            message = event.errorMessage ?: "Speech recognition error: ${code.w3cName}",
                            errorCode = code
                        )
                    }
                }
                SpeechRecognitionEventKind.END -> {
                    if (!deferred.isCompleted) {
                        deferred.completeExceptionally(
                            lastError ?: Speech2TextException(
                                message = "Speech recognition ended without a final result.",
                                errorCode = SpeechRecognitionErrorCode.NO_SPEECH
                            )
                        )
                    }
                }
                else -> Unit
            }
        }
        try {
            start(overrideConfig)
            return deferred.await()
        } finally {
            disposable.dispose()
        }
    }

    override fun dispose() {
        val (providerToAbort, wasActive) = lock.withLock {
            if (this === sharedInstance) {
                val active = currentState != Speech2TextState.IDLE
                val prov = activeProviderForRun
                if (active) {
                    currentState = Speech2TextState.STOPPING
                }
                prov to active
            } else {
                if (disposedFlag) {
                    null to false
                } else {
                    disposedFlag = true
                    val active = currentState != Speech2TextState.IDLE
                    val prov = activeProviderForRun
                    currentState = Speech2TextState.IDLE
                    activeProviderForRun = null
                    listeners.clear()
                    prov to active
                }
            }
        }
        if (wasActive && providerToAbort != null) {
            try {
                providerToAbort.abort(sessionId)
            } catch (caughtEx1: Throwable) {
                if (caughtEx1 is CancellationException) throw caughtEx1
                if (caughtEx1 is Error) throw caughtEx1
                catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
            }
        }
    }

    internal fun resetSharedForTesting() {
        val (providerToAbort, wasActive) = lock.withLock {
            val active = currentState != Speech2TextState.IDLE
            val prov = activeProviderForRun
            currentState = Speech2TextState.IDLE
            currentConfig = SpeechRecognitionConfig()
            activeProviderForRun = null
            listeners.clear()
            prov to active
        }
        if (wasActive && providerToAbort != null) {
            try {
                providerToAbort.abort(sessionId)
            } catch (caughtEx2: Throwable) {
                if (caughtEx2 is CancellationException) throw caughtEx2
                if (caughtEx2 is Error) throw caughtEx2
                catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
            }
        }
    }

    private fun handleProviderEvent(runToken: Long, event: SpeechRecognitionEvent) {
        val shouldForward = lock.withLock {
            if (activeRunToken != runToken) {
                false
            } else {
                when (event.kind) {
                    SpeechRecognitionEventKind.START,
                    SpeechRecognitionEventKind.AUDIO_START,
                    SpeechRecognitionEventKind.SOUND_START,
                    SpeechRecognitionEventKind.SPEECH_START,
                    SpeechRecognitionEventKind.RESULT,
                    SpeechRecognitionEventKind.NOMATCH -> {
                        if (currentState == Speech2TextState.STARTING) {
                            currentState = Speech2TextState.LISTENING
                        }
                    }
                    SpeechRecognitionEventKind.SPEECH_END,
                    SpeechRecognitionEventKind.SOUND_END,
                    SpeechRecognitionEventKind.AUDIO_END -> {
                        // Keep current state until END completes lifecycle.
                    }
                    SpeechRecognitionEventKind.ERROR -> {
                        // Do not clear activeRunToken yet so trailing END from provider is still delivered.
                    }
                    SpeechRecognitionEventKind.END -> {
                        currentState = Speech2TextState.IDLE
                        activeProviderForRun = null
                        activeRunToken += 1L
                    }
                }
                true
            }
        }
        if (shouldForward) {
            dispatchToListeners(event)
        }
    }

    private fun dispatchToListeners(event: SpeechRecognitionEvent) {
        val snapshot = lock.withLock { listeners.toList() }
        for (listener in snapshot) {
            listener.onSpeechRecognitionEvent(event)
        }
    }

    private fun resolveProvider(): Speech2TextProvider =
        injectedProvider ?: Speech2TextExtension.currentProvider()

    companion object {
        private val idLock = KNodePlatformLock()
        private var nextSessionOrdinal: Long = 1L

        private fun nextSessionId(): String = idLock.withLock {
            "s2t-session-${nextSessionOrdinal++}"
        }

        private val sharedInstance: SpeechRecognizer by lazy { SpeechRecognizer() }

        val shared: SpeechRecognizer
            get() = sharedInstance
    }
}
