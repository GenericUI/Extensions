package com.nexustools.genericui.ext.text2speech

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Global convenience entry point for probing runtime text-to-speech support and speaking with
 * a shared default [Text2SpeechEngine].
 */
object Text2Speech {
    private val lock = KNodePlatformLock()
    private var cachedEngine: Text2SpeechEngine? = null
    private var cachedBackendTarget: BackendTarget? = null
    private var cachedFactoryRef: (() -> Text2SpeechNativeImpl)? = null

    /**
     * Returns `true` if text-to-speech is supported on the active backend and host runtime.
     * Never throws.
     */
    fun isSupported(): Boolean = try {
        capabilities().isSupported
    } catch (_: Throwable) {
        false
    }

    /**
     * Probes and returns the active platform's [Text2SpeechCapabilities]. Never throws.
     */
    fun capabilities(): Text2SpeechCapabilities = try {
        defaultEngine().capabilities
    } catch (t: Throwable) {
        Text2SpeechCapabilities(
            isSupported = false,
            backendId = GenericUI.activeFactory?.backendTarget?.id ?: "error",
            unavailableReason = t.message ?: "Failed to probe text-to-speech capabilities."
        )
    }

    /**
     * Ensures text-to-speech is supported or fails fast with [Text2SpeechUnsupportedException].
     */
    fun requireSupported() {
        Text2SpeechStateSupport.ensureSupported(capabilities())
    }

    /**
     * Returns the lazily created shared [Text2SpeechEngine] for the current backend and registry.
     */
    fun defaultEngine(): Text2SpeechEngine {
        var staleEngine: Text2SpeechEngine? = null
        val resolved = lock.withLock {
            val currentBackend = GenericUI.activeFactory?.backendTarget
            val currentFactory = Text2SpeechRegistry.factory
            val existing = cachedEngine
            if (
                existing != null &&
                !existing.isDisposed &&
                cachedBackendTarget == currentBackend &&
                cachedFactoryRef === currentFactory
            ) {
                existing
            } else {
                staleEngine = existing
                val created = Text2SpeechEngine()
                cachedEngine = created
                cachedBackendTarget = currentBackend
                cachedFactoryRef = currentFactory
                created
            }
        }
        try {
            staleEngine?.dispose()
        } catch (_: Throwable) {
        }
        return resolved
    }

    /**
     * Creates a new independent [Text2SpeechEngine] instance.
     */
    fun createEngine(): Text2SpeechEngine = Text2SpeechEngine()

    /**
     * Disposes and clears the cached default engine so the next call recreates it.
     */
    fun resetDefaultEngine() {
        val previous = lock.withLock {
            val existing = cachedEngine
            cachedEngine = null
            cachedBackendTarget = null
            cachedFactoryRef = null
            existing
        }
        try {
            previous?.dispose()
        } catch (_: Throwable) {
        }
    }

    fun speak(
        text: String,
        options: SpeechOptions = SpeechOptions()
    ): SpeechUtteranceHandle {
        requireSupported()
        return defaultEngine().speak(text, options)
    }

    suspend fun speakAsync(
        text: String,
        options: SpeechOptions = SpeechOptions()
    ): SpeechUtteranceStatus {
        requireSupported()
        return defaultEngine().speakAsync(text, options)
    }

    fun stop() {
        requireSupported()
        defaultEngine().stop()
    }

    fun listVoices(): List<SpeechVoice> {
        requireSupported()
        return defaultEngine().listVoices()
    }

    fun defaultVoice(): SpeechVoice? {
        requireSupported()
        return defaultEngine().defaultVoice()
    }

    fun defaultSettings(): SpeechDefaultSettings {
        requireSupported()
        return defaultEngine().defaultSettings()
    }
}
