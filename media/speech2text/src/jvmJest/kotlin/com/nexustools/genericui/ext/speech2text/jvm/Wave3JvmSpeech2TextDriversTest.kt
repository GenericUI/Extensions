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

@JestSuite
val wave3JvmSpeech2TextDriversSuite: JestSuiteNode = jestSuite("Wave3JvmSpeech2TextDriversTest") {

    it("covers JvmWindowsSpeech2TextDriver, JvmLinuxSpeech2TextDriver, and JvmMacosSpeech2TextDriver native lifecycle and disposed guards", timeoutMs = 20_000L) {
        // 1. Windows SAPI5 FFM COM driver
        val winDriver = JvmWindowsSpeech2TextDriver()
        expect(winDriver.backendId).toEqual("jvm-windows-sapi5")
        if (!System.getProperty("os.name").orEmpty().lowercase().contains("win")) {
            expect(winDriver.isSupported).toBe(false)
            expect(winDriver.unavailableReason?.isNotBlank()).toBe(true)
            expect(winDriver.supportedLanguages()).toEqual(emptyList<String>())
        }
        winDriver.stop("win-none")
        winDriver.abort("win-none")
        winDriver.dispose()
        winDriver.dispose()
        expect(winDriver.isSupported).toBe(false)
        expect(winDriver.supportedLanguages()).toEqual(emptyList<String>())

        val winDisposedDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val winDisposedEvents = ArrayList<SpeechRecognitionEvent>()
        winDriver.start("win-disposed", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            winDisposedEvents.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !winDisposedDone.isCompleted) {
                winDisposedDone.complete(winDisposedEvents.toList())
            }
        })
        val winDispRes = withTimeout(5_000L) { winDisposedDone.await() }
        expect(winDispRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        expect(winDispRes.last().kind).toEqual(SpeechRecognitionEventKind.END)

        // 2. Linux native driver (unsupported cleanly without CLI shell-outs)
        val linuxDriver = JvmLinuxSpeech2TextDriver()
        expect(linuxDriver.backendId).toEqual("jvm-linux-native")
        expect(linuxDriver.isSupported).toBe(false)
        expect(linuxDriver.supportedLanguages()).toEqual(emptyList<String>())

        val linuxDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val linuxEvents = ArrayList<SpeechRecognitionEvent>()
        linuxDriver.start("lx-1", SpeechRecognitionConfig(lang = "fr-FR", continuous = false), Speech2TextListener { ev ->
            linuxEvents.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !linuxDone.isCompleted) {
                linuxDone.complete(linuxEvents.toList())
            }
        })
        val lxRes = withTimeout(5_000L) { linuxDone.await() }
        expect(lxRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        expect(lxRes.last().kind).toEqual(SpeechRecognitionEventKind.END)

        linuxDriver.stop("lx-1")
        linuxDriver.abort("lx-1")
        linuxDriver.dispose()
        linuxDriver.dispose()
        expect(linuxDriver.isSupported).toBe(false)
        expect(linuxDriver.supportedLanguages()).toEqual(emptyList<String>())

        // 3. macOS Speech.framework FFM driver (strict Info.plist privacy precheck prevents TCC abort)
        val macDriver = JvmMacosSpeech2TextDriver()
        expect(macDriver.backendId).toEqual("jvm-macos-speech")
        macDriver.stop("mac-missing")
        macDriver.abort("mac-missing")
        macDriver.dispose()
        macDriver.dispose()
        expect(macDriver.isSupported).toBe(false)

        val macDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val macEvents = ArrayList<SpeechRecognitionEvent>()
        macDriver.start("mac-disposed", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            macEvents.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !macDone.isCompleted) {
                macDone.complete(macEvents.toList())
            }
        })
        val macRes = withTimeout(5_000L) { macDone.await() }
        expect(macRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        expect(macRes.last().kind).toEqual(SpeechRecognitionEventKind.END)
    }
}
