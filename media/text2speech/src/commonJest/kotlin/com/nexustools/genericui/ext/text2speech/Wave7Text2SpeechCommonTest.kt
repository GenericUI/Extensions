package com.nexustools.genericui.ext.text2speech

import com.nexustools.genericui.ext.text2speech.spi.Text2SpeechDriver
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.it
import com.nexustools.knode.jest.dsl.jestSuite

private class FaultyText2SpeechNativeImpl(
    var throwOnCapabilities: Boolean = false,
    var throwOnStatus: Boolean = false,
    var throwOnSetListenerNull: Boolean = false,
    var throwOnDispose: Boolean = false,
    var emitCancelOnCancelUtterance: Boolean = false
) : Text2SpeechNativeImpl {
    val state = Text2SpeechStateSupport()

    override val capabilities: Text2SpeechCapabilities
        get() {
            if (throwOnCapabilities) throw IllegalStateException("caps boom")
            return Text2SpeechCapabilities(
                isSupported = true,
                backendId = "faulty-test",
                supportsVoiceSelection = true,
                supportsLanguageSelection = true,
                supportsRate = true,
                supportsPitch = true,
                supportsVolume = true,
                supportsPauseResume = true,
                supportsQueueFlush = true
            )
        }

    override val status: SpeechStatus
        get() {
            if (throwOnStatus) throw IllegalStateException("status boom")
            return state.status
        }

    override val isDisposed: Boolean
        get() = state.isDisposed

    override fun setListener(listener: Text2SpeechListener?) {
        if (listener == null && throwOnSetListenerNull) {
            throw IllegalStateException("setListener null boom")
        }
        state.setListener(listener)
    }

    override fun speak(utteranceId: String, text: String, options: SpeechOptions) {
        state.emitNativeEvent(
            Text2SpeechEvent(
                type = Text2SpeechEventType.STARTED,
                utteranceId = utteranceId,
                text = text,
                status = SpeechStatus.SPEAKING
            )
        )
    }

    override fun cancelUtterance(utteranceId: String) {
        if (emitCancelOnCancelUtterance) {
            state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = utteranceId,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    override fun pause() {}
    override fun resume() {}
    override fun stop() {}
    override fun listVoices(): List<SpeechVoice> = emptyList()
    override fun defaultVoice(): SpeechVoice? = null
    override fun defaultSettings(): SpeechDefaultSettings = SpeechDefaultSettings()

    override fun dispose() {
        state.markDisposed()
        if (throwOnDispose) throw IllegalStateException("dispose boom")
    }
}

private class PlainDriverForAdapter : Text2SpeechDriver {
    var stopped = false
    var disposedFlag = false
    override val capabilities: Text2SpeechCapabilities = Text2SpeechCapabilities(
        isSupported = true,
        backendId = "plain-adapter"
    )
    override val status: SpeechStatus = SpeechStatus.PAUSED
    override val isDisposed: Boolean get() = disposedFlag
    override fun setListener(listener: Text2SpeechListener?) {}
    override fun speak(utteranceId: String, text: String, options: SpeechOptions) {}
    override fun cancelUtterance(utteranceId: String) {}
    override fun pause() {}
    override fun resume() {}
    override fun stop() { stopped = true }
    override fun listVoices(): List<SpeechVoice> = emptyList()
    override fun defaultVoice(): SpeechVoice? = null
    override fun defaultSettings(): SpeechDefaultSettings = SpeechDefaultSettings()
    override fun dispose() { disposedFlag = true }
}

@JestSuite
val wave7Text2SpeechCommonSuite: JestSuiteNode = jestSuite("Wave7Text2SpeechCommonTest") {
    afterEach {
        Text2SpeechRegistry.resetAll()
    }

    it("testEngineFaultFallbacksAndListenerDisposableState", timeoutMs = 10_000L) {
        val faulty = FaultyText2SpeechNativeImpl()
        val engine = Text2SpeechEngine(faulty)
        try {
            val events = mutableListOf<Text2SpeechEvent>()
            val listenerDisp = engine.addListener(Text2SpeechListener { events.add(it) })
            expect(listenerDisp.isDisposed).toBe(false)

            // When cancelUtterance is a no-op, handle.cancel() triggers Text2SpeechStateSupport.cancelSingleHandle -> emits CANCELLED to engine listeners
            val handle = engine.speak("Cancel single")
            handle.cancel()
            expect(handle.status).toEqual(SpeechUtteranceStatus.CANCELLED)
            expect(events.any { it.type == Text2SpeechEventType.CANCELLED && it.utteranceId == handle.id }).toBe(true)

            listenerDisp.dispose()
            listenerDisp.dispose() // idempotent
            expect(listenerDisp.isDisposed).toBe(true)

            // capabilities and status catch blocks
            faulty.throwOnCapabilities = true
            expect(engine.capabilities.isSupported).toBe(false)
            expect(engine.capabilities.backendId).toEqual("error")
            expect(engine.capabilities.unavailableReason).toEqual("caps boom")
            faulty.throwOnCapabilities = false

            faulty.throwOnStatus = true
            expect(engine.status).toEqual(SpeechStatus.ERROR)
            faulty.throwOnStatus = false

            // dispose catches errors from nativeImpl.setListener(null) and nativeImpl.dispose()
            faulty.throwOnSetListenerNull = true
            faulty.throwOnDispose = true
            engine.dispose()
            engine.dispose() // idempotent
            expect(engine.isDisposed).toBe(true)
        } finally {
            faulty.throwOnDispose = false
            faulty.throwOnSetListenerNull = false
            engine.dispose()
        }
    }

    it("testRegistryUnregisteredFactoryDriverAdapterAndDefaultProvider", timeoutMs = 10_000L) {
        // Null platformFactory falls back to UnsupportedText2SpeechNativeImpl("unregistered")
        Text2SpeechRegistry.factory = null
        val unregisteredImpl = Text2SpeechRegistry.createPlatformNativeImpl()
        expect(unregisteredImpl.capabilities.isSupported).toBe(false)
        expect(unregisteredImpl.capabilities.backendId).toEqual("unregistered")
        unregisteredImpl.dispose()

        // DriverNativeAdapter status, isDisposed, and stop()
        val plain = PlainDriverForAdapter()
        val adaptedEngine = Text2SpeechRegistry.createEngine(plain)
        expect(adaptedEngine.status).toEqual(SpeechStatus.PAUSED)
        expect(adaptedEngine.nativeImpl.isDisposed).toBe(false)
        adaptedEngine.stop()
        expect(plain.stopped).toBe(true)
        adaptedEngine.dispose()
        expect(plain.isDisposed).toBe(true)

        // UnsupportedText2SpeechProvider default arguments
        UnsupportedText2SpeechProvider.register()
        expect(Text2Speech.isSupported()).toBe(false)
        val defaultUnsupported = UnsupportedText2SpeechProvider.createEngine()
        expect(defaultUnsupported.capabilities.backendId).toEqual("unsupported")
        defaultUnsupported.dispose()

        // Text2Speech.defaultEngine & resetDefaultEngine swallow dispose failure from stale engine
        val throwingStale = FaultyText2SpeechNativeImpl(throwOnDispose = true)
        Text2SpeechRegistry.factory = { throwingStale }
        val cached = Text2Speech.defaultEngine()
        expect(cached.isSupported).toBe(true)
        Text2Speech.resetDefaultEngine()

        // Also trigger stale engine replacement when factory changes while cachedEngine exists
        val throwingStale2 = FaultyText2SpeechNativeImpl(throwOnDispose = true)
        Text2SpeechRegistry.factory = { throwingStale2 }
        Text2Speech.defaultEngine()
        Text2SpeechRegistry.factory = { FaultyText2SpeechNativeImpl() }
        val replaced = Text2Speech.defaultEngine()
        expect(replaced.isSupported).toBe(true)
        Text2Speech.resetDefaultEngine()

        // Text2SpeechStateSupport.ensureSupported with null unavailableReason & Text2SpeechUnsupportedException defaults
        var threw = false
        try {
            Text2SpeechStateSupport.ensureSupported(
                Text2SpeechCapabilities(isSupported = false, backendId = "null-reason", unavailableReason = null)
            )
        } catch (ex: Text2SpeechUnsupportedException) {
            threw = true
            expect(ex.capability).toEqual("text2speech")
        }
        expect(threw).toBe(true)

        val defaultEx = Text2SpeechUnsupportedException(backendName = "b")
        expect(defaultEx.capability).toEqual("text2speech")
    }
}
