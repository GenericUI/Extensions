package com.nexustools.genericui.ext.speech2text

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.core.Disposable
import com.nexustools.knode.runtime.KNodePlatformLock

private val catchLogger = NullLogger("genericui:speech2text")

/**
 * Extension coordinator for `:extensions:media:speech2text` managing platform [Speech2TextProvider]
 * resolution, test overrides, and shared [SpeechRecognizer] access.
 */
object Speech2TextExtension {
    private val lock = KNodePlatformLock()
    private var providerOverride: Speech2TextProvider? = null
    private var defaultProvider: Speech2TextProvider? = null

    val isSupported: Boolean
        get() = try {
            currentProvider().isSupported
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
            false
        }

    val shared: SpeechRecognizer
        get() = SpeechRecognizer.shared

    fun currentProvider(): Speech2TextProvider = lock.withLock {
        providerOverride ?: defaultProvider ?: Speech2TextProviderFactory.createProvider().also {
            defaultProvider = it
        }
    }

    fun supportedLanguages(): List<String> = try {
        currentProvider().supportedLanguages()
    } catch (caughtEx2: Throwable) {
        if (caughtEx2 is CancellationException) throw caughtEx2
        if (caughtEx2 is Error) throw caughtEx2
        catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
        emptyList()
    }

    fun createRecognizer(provider: Speech2TextProvider? = null): SpeechRecognizer =
        SpeechRecognizer(injectedProvider = provider)

    fun addListener(listener: Speech2TextListener): Disposable =
        SpeechRecognizer.shared.addListener(listener)

    fun start(config: SpeechRecognitionConfig = SpeechRecognizer.shared.config) {
        SpeechRecognizer.shared.start(config)
    }

    fun stop() {
        SpeechRecognizer.shared.stop()
    }

    fun abort() {
        SpeechRecognizer.shared.abort()
    }

    suspend fun recognizeOnce(
        config: SpeechRecognitionConfig = SpeechRecognizer.shared.config
    ): SpeechRecognitionResultItem = SpeechRecognizer.shared.recognizeOnce(config)

    fun installProviderOverrideForTests(override: Speech2TextProvider?) {
        lock.withLock {
            providerOverride = override
        }
    }

    fun resetForTesting() {
        SpeechRecognizer.shared.resetSharedForTesting()
        val oldDefault = lock.withLock {
            providerOverride = null
            val prev = defaultProvider
            defaultProvider = null
            prev
        }
        try {
            oldDefault?.dispose()
        } catch (caughtEx3: Throwable) {
            if (caughtEx3 is CancellationException) throw caughtEx3
            if (caughtEx3 is Error) throw caughtEx3
            catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
        }
    }
}
