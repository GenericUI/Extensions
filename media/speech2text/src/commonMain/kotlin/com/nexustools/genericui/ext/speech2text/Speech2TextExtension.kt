package com.nexustools.genericui.ext.speech2text

import com.nexustools.genericui.core.Disposable
import com.nexustools.knode.runtime.KNodePlatformLock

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
        } catch (_: Throwable) {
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
    } catch (_: Throwable) {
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
        } catch (_: Throwable) {
        }
    }
}
