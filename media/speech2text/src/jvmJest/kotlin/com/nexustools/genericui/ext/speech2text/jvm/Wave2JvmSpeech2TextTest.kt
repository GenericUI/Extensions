package com.nexustools.genericui.ext.speech2text.jvm

import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEvent
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEventKind
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

private class MockJvmHostSpeech2TextDriver(
    override val backendId: String = "mock-host-driver",
    override val isSupported: Boolean = true,
    override val unavailableReason: String? = null
) : JvmHostSpeech2TextDriver {
    val started = ArrayList<String>()
    val stopped = ArrayList<String>()
    val aborted = ArrayList<String>()
    var disposedCount: Int = 0

    override fun supportedLanguages(): List<String> = if (isSupported) listOf("en-US", "de-DE") else emptyList()

    override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
        started.add(sessionId)
        listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
        listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
    }

    override fun stop(sessionId: String) {
        stopped.add(sessionId)
    }

    override fun abort(sessionId: String) {
        aborted.add(sessionId)
    }

    override fun dispose() {
        disposedCount++
    }
}

private fun isWindowsHost(): Boolean =
    System.getProperty("os.name").orEmpty().lowercase().contains("win")

private fun isMacosHost(): Boolean =
    System.getProperty("os.name").orEmpty().lowercase().let { "mac" in it || "darwin" in it }

@JestSuite
val wave2JvmSpeech2TextSuite: JestSuiteNode = jestSuite("Wave2JvmSpeech2TextTest") {

    it("covers JvmSpeech2TextProvider with null and mock drivers", timeoutMs = 15_000L) {
        val unsupported = JvmSpeech2TextProvider(driver = null)
        expect(unsupported.backendId).toEqual("jvm-unsupported")
        expect(unsupported.isSupported).toBe(false)
        expect(unsupported.unavailableReason?.contains("No supported host speech-to-text driver")).toBe(true)
        expect(unsupported.supportedLanguages()).toEqual(emptyList<String>())

        val events = ArrayList<SpeechRecognitionEvent>()
        unsupported.start(
            sessionId = "s-null",
            config = SpeechRecognitionConfig(),
            listener = Speech2TextListener { events.add(it) }
        )
        expect(events.map { it.kind }).toEqual(listOf(SpeechRecognitionEventKind.ERROR, SpeechRecognitionEventKind.END))
        expect(events[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        unsupported.stop("s-null")
        unsupported.abort("s-null")
        unsupported.dispose()

        val mockDriver = MockJvmHostSpeech2TextDriver()
        val provider = JvmSpeech2TextProvider(driver = mockDriver)
        expect(provider.backendId).toEqual("mock-host-driver")
        expect(provider.isSupported).toBe(true)
        expect(provider.unavailableReason).toBeNull()
        expect(provider.supportedLanguages()).toEqual(listOf("en-US", "de-DE"))

        val mockEvents = ArrayList<SpeechRecognitionEvent>()
        provider.start("s-1", SpeechRecognitionConfig(), Speech2TextListener { mockEvents.add(it) })
        provider.stop("s-1")
        provider.abort("s-1")
        provider.dispose()
        expect(mockDriver.started).toEqual(listOf("s-1"))
        expect(mockDriver.stopped).toEqual(listOf("s-1"))
        expect(mockDriver.aborted).toEqual(listOf("s-1"))
        expect(mockDriver.disposedCount).toEqual(1)

        expect(JvmSpeech2TextProvider.detectHostDriver()).toBeNotNull()
    }

    it("covers JvmWindowsSpeech2TextDriver host probe and disposed lifecycle", timeoutMs = 15_000L) {
        val winDriver = JvmWindowsSpeech2TextDriver()
        expect(winDriver.backendId).toEqual("jvm-windows-sapi5")
        if (!isWindowsHost()) {
            expect(winDriver.isSupported).toBe(false)
            expect(winDriver.unavailableReason?.isNotBlank()).toBe(true)
            expect(winDriver.supportedLanguages()).toEqual(emptyList<String>())
        }
        winDriver.dispose()
        expect(winDriver.isSupported).toBe(false)

        val disposedDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val disposedEvents = ArrayList<SpeechRecognitionEvent>()
        winDriver.start(
            sessionId = "win-disposed",
            config = SpeechRecognitionConfig(),
            listener = Speech2TextListener { ev ->
                disposedEvents.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.END && !disposedDone.isCompleted) {
                    disposedDone.complete(disposedEvents.toList())
                }
            }
        )
        val disposedRes = withTimeout(5_000L) { disposedDone.await() }
        expect(disposedRes.map { it.kind }).toEqual(listOf(SpeechRecognitionEventKind.ERROR, SpeechRecognitionEventKind.END))
        expect(disposedRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        winDriver.stop("win-disposed")
        winDriver.abort("win-disposed")
        winDriver.dispose()
    }

    it("covers JvmLinuxSpeech2TextDriver and JvmMacosSpeech2TextDriver offline guard paths", timeoutMs = 15_000L) {
        val linuxDriver = JvmLinuxSpeech2TextDriver()
        expect(linuxDriver.backendId).toEqual("jvm-linux-native")
        expect(linuxDriver.isSupported).toBe(false)
        expect(linuxDriver.unavailableReason?.isNotBlank()).toBe(true)
        expect(linuxDriver.supportedLanguages()).toEqual(emptyList<String>())

        val linuxDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val linuxEvents = ArrayList<SpeechRecognitionEvent>()
        linuxDriver.start("lx-1", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            linuxEvents.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !linuxDone.isCompleted) {
                linuxDone.complete(linuxEvents.toList())
            }
        })
        val lx1Res = withTimeout(5_000L) { linuxDone.await() }
        expect(lx1Res.map { it.kind }).toEqual(listOf(SpeechRecognitionEventKind.ERROR, SpeechRecognitionEventKind.END))
        expect(lx1Res[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        linuxDriver.stop("lx-1")
        linuxDriver.abort("lx-1")
        linuxDriver.dispose()

        val macDriver = JvmMacosSpeech2TextDriver()
        expect(macDriver.backendId).toEqual("jvm-macos-speech")
        if (!isMacosHost()) {
            expect(macDriver.isSupported).toBe(false)
            expect(macDriver.unavailableReason?.contains("unavailable")).toBe(true)
            expect(macDriver.supportedLanguages()).toEqual(emptyList<String>())
        }
        macDriver.dispose()
        expect(macDriver.isSupported).toBe(false)

        val macDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val macEvents = ArrayList<SpeechRecognitionEvent>()
        macDriver.start("mac-1", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            macEvents.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !macDone.isCompleted) {
                macDone.complete(macEvents.toList())
            }
        })
        val macRes = withTimeout(5_000L) { macDone.await() }
        expect(macRes.map { it.kind }).toEqual(listOf(SpeechRecognitionEventKind.ERROR, SpeechRecognitionEventKind.END))
        expect(macRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        macDriver.stop("mac-1")
        macDriver.abort("mac-1")
        macDriver.dispose()
    }
}
