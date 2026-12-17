package com.nexustools.genericui.ext.speech2text.jvm

import com.nexustools.genericui.ext.speech2text.Speech2TextException
import com.nexustools.genericui.ext.speech2text.Speech2TextExtension
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.Speech2TextProvider
import com.nexustools.genericui.ext.speech2text.Speech2TextState
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEvent
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEventKind
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionResultItem
import com.nexustools.genericui.ext.speech2text.SpeechRecognizer
import com.nexustools.genericui.ext.speech2text.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.speech2text.res.R
import com.nexustools.genericui.ext.speech2text.res.RC
import com.nexustools.genericui.ext.speech2text.res.Resource
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

private class W11DefaultSpeech2TextProvider : Speech2TextProvider {
    override val isSupported: Boolean = true
    override val backendId: String = "w11-default-iface"
    override val unavailableReason: String? = null
    override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {}
    override fun stop(sessionId: String) {}
    override fun abort(sessionId: String) {}
}

@JestSuite
val wave11JvmSpeech2TextSuite: JestSuiteNode = jestSuite("Wave11JvmSpeech2TextTest") {

    afterEach {
        Speech2TextExtension.resetForTesting()
    }

    it("covers Speech2TextProvider defaults, Speech2TextException/Event models, Speech2TextExtension, and SpeechRecognizer branches", timeoutMs = 15_000L) {
        // Speech2TextProvider default interface methods
        val defaultProv: Speech2TextProvider = W11DefaultSpeech2TextProvider()
        expect(defaultProv.supportedLanguages()).toEqual(emptyList<String>())
        defaultProv.dispose()

        // Speech2TextException default args & getter
        val exDefault = Speech2TextException("boom")
        expect(exDefault.errorCode).toBe(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        val exFull = Speech2TextException("boom2", SpeechRecognitionErrorCode.NETWORK, RuntimeException("root"))
        expect(exFull.errorCode).toBe(SpeechRecognitionErrorCode.NETWORK)

        // SpeechRecognitionEvent.resultIndex and SpeechRecognitionEventKind.w3cName
        val ev = SpeechRecognitionEvent(SpeechRecognitionEventKind.RESULT, resultIndex = 2)
        expect(ev.resultIndex).toBe(2)
        for (kind in SpeechRecognitionEventKind.entries) {
            expect(kind.w3cName.isNotEmpty()).toBe(true)
        }

        // Speech2TextExtension.currentProvider() caching & idle resetForTesting
        val pA = Speech2TextExtension.currentProvider()
        val pB = Speech2TextExtension.currentProvider()
        expect(pA === pB).toBe(true)
        Speech2TextExtension.resetForTesting()

        // SpeechRecognizer: unsupported provider, duplicate listener, double disposable.dispose(), idle stop/abort/dispose
        val unsupProv = object : Speech2TextProvider {
            override val isSupported: Boolean = false
            override val backendId: String = "w11-unsup"
            override val unavailableReason: String = "nope"
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {}
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {}
        }
        val unsupRec = SpeechRecognizer(injectedProvider = unsupProv)
        expect(unsupRec.isSupported).toBe(false)
        unsupRec.stop()
        unsupRec.abort()
        val dupListener = Speech2TextListener {}
        val d1 = unsupRec.addListener(dupListener)
        val d2 = unsupRec.addListener(dupListener)
        d1.dispose()
        d1.dispose()
        d2.dispose()
        unsupRec.dispose()
        expect(unsupRec.isSupported).toBe(false)
        unsupRec.stop()
        unsupRec.abort()
        val postDisposeDisp = unsupRec.addListener(dupListener)
        postDisposeDisp.dispose()
        unsupRec.dispose()

        // SpeechRecognizer.shared dispose when IDLE
        SpeechRecognizer.shared.dispose()
        expect(SpeechRecognizer.shared.state).toBe(Speech2TextState.IDLE)

        // start() synchronously emits END then throws (activeRunToken != runToken branch), plus start() throwing null-message Throwable
        val syncEndThenThrowProv = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "w11-sync-end-throw"
            override val unavailableReason: String? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
                throw RuntimeException(null as String?)
            }
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {}
        }
        val recSync = SpeechRecognizer(injectedProvider = syncEndThenThrowProv)
        val syncEvents = ArrayList<SpeechRecognitionEvent>()
        recSync.addListener { syncEvents.add(it) }
        recSync.start()
        expect(recSync.state).toBe(Speech2TextState.IDLE)
        expect(syncEvents.any { it.kind == SpeechRecognitionEventKind.ERROR }).toBe(true)
        recSync.dispose()

        // stop() and abort() throwing null-message RuntimeException and Speech2TextException, plus STOPPING guard
        var throwSpeechExOnStop = false
        val stopAbortThrowProv = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "w11-stop-abort-throw"
            override val unavailableReason: String? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
            }
            override fun stop(sessionId: String) {
                if (throwSpeechExOnStop) {
                    throw Speech2TextException("stop-typed", SpeechRecognitionErrorCode.NETWORK)
                }
                throw RuntimeException(null as String?)
            }
            override fun abort(sessionId: String) {
                throw RuntimeException(null as String?)
            }
        }
        val recThrow = SpeechRecognizer(injectedProvider = stopAbortThrowProv)
        val throwEvents = ArrayList<SpeechRecognitionEvent>()
        recThrow.addListener { throwEvents.add(it) }
        recThrow.start()
        recThrow.stop()
        expect(throwEvents.any { it.errorCode == SpeechRecognitionErrorCode.ABORTED }).toBe(true)

        throwEvents.clear()
        throwSpeechExOnStop = true
        recThrow.start()
        recThrow.stop()
        expect(throwEvents.any { it.errorCode == SpeechRecognitionErrorCode.NETWORK }).toBe(true)

        throwEvents.clear()
        recThrow.start()
        recThrow.abort()
        expect(throwEvents.any { it.errorCode == SpeechRecognitionErrorCode.ABORTED }).toBe(true)

        // STOPPING guard on stop()
        val holdProv = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "w11-hold"
            override val unavailableReason: String? = null
            var lastListener: Speech2TextListener? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                lastListener = listener
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
            }
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {}
        }
        val recHold = SpeechRecognizer(injectedProvider = holdProv)
        recHold.start()
        recHold.stop()
        expect(recHold.state).toBe(Speech2TextState.STOPPING)
        recHold.stop()
        holdProv.lastListener?.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
        recHold.dispose()

        // recognizeOnce() default args + interim result + post-completion RESULT/NOMATCH/ERROR
        val multiEventProv = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "w11-multi"
            override val unavailableReason: String? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
                listener.onSpeechRecognitionEvent(
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.RESULT,
                        results = listOf(SpeechRecognitionResultItem(isFinal = false, alternatives = emptyList()))
                    )
                )
                listener.onSpeechRecognitionEvent(
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.RESULT,
                        results = listOf(SpeechRecognitionResultItem(isFinal = true, alternatives = emptyList()))
                    )
                )
                listener.onSpeechRecognitionEvent(
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.RESULT,
                        results = listOf(SpeechRecognitionResultItem(isFinal = true, alternatives = emptyList()))
                    )
                )
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.NOMATCH))
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.ERROR))
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
            }
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {}
        }
        val recMulti = SpeechRecognizer(injectedProvider = multiEventProv)
        val onceItem = recMulti.recognizeOnce()
        expect(onceItem.isFinal).toBe(true)
        recMulti.dispose()

        // recognizeOnce() NOMATCH with null errorMessage & ERROR with null errorCode/errorMessage
        val nullNomatchProv = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "w11-nomatch"
            override val unavailableReason: String? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.NOMATCH, errorMessage = null))
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
            }
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {}
        }
        val recNm = SpeechRecognizer(injectedProvider = nullNomatchProv)
        var nmErr: Speech2TextException? = null
        try {
            recNm.recognizeOnce()
        } catch (e: Speech2TextException) {
            nmErr = e
        }
        expect(nmErr?.errorCode).toBe(SpeechRecognitionErrorCode.NO_SPEECH)
        recNm.dispose()

        val nullErrProv = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "w11-nullerr"
            override val unavailableReason: String? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.ERROR, errorCode = null, errorMessage = null))
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
            }
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {}
        }
        val recNe = SpeechRecognizer(injectedProvider = nullErrProv)
        var neErr: Speech2TextException? = null
        try {
            recNe.recognizeOnce()
        } catch (e: Speech2TextException) {
            neErr = e
        }
        expect(neErr?.errorCode).toBe(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        recNe.dispose()
    }

    it("covers JvmSpeech2TextProvider null driver and detectHostDriver OS branches", timeoutMs = 10_000L) {
        val nullDriverProv = JvmSpeech2TextProvider(driver = null)
        expect(nullDriverProv.isSupported).toBe(false)
        expect(nullDriverProv.supportedLanguages()).toEqual(emptyList<String>())
        val events = ArrayList<SpeechRecognitionEvent>()
        nullDriverProv.start("s-null", SpeechRecognitionConfig(), Speech2TextListener { events.add(it) })
        expect(events.size).toBe(2)
        expect(events[0].kind).toBe(SpeechRecognitionEventKind.ERROR)
        expect(events[1].kind).toBe(SpeechRecognitionEventKind.END)
        nullDriverProv.stop("s-null")
        nullDriverProv.abort("s-null")
        nullDriverProv.dispose()

        val prevOs = System.getProperty("os.name")
        try {
            System.setProperty("os.name", "Mac OS X")
            expect(JvmSpeech2TextProvider.detectHostDriver() is JvmMacosSpeech2TextDriver).toBe(true)

            System.setProperty("os.name", "Darwin")
            expect(JvmSpeech2TextProvider.detectHostDriver() is JvmMacosSpeech2TextDriver).toBe(true)

            System.setProperty("os.name", "Linux")
            expect(JvmSpeech2TextProvider.detectHostDriver() is JvmLinuxSpeech2TextDriver).toBe(true)

            System.setProperty("os.name", "AIX")
            expect(JvmSpeech2TextProvider.detectHostDriver() is JvmLinuxSpeech2TextDriver).toBe(true)

            System.setProperty("os.name", "SunOS")
            expect(JvmSpeech2TextProvider.detectHostDriver()).toBeNull()

            System.clearProperty("os.name")
            expect(JvmSpeech2TextProvider.detectHostDriver()).toBeNull()
        } finally {
            if (prevOs != null) {
                System.setProperty("os.name", prevOs)
            } else {
                System.clearProperty("os.name")
            }
        }
    }

    it("covers JvmLinuxSpeech2TextDriver, JvmWindowsSpeech2TextDriver, and JvmMacosSpeech2TextDriver native lifecycle and dispose guards", timeoutMs = 20_000L) {
        val linuxDriver = JvmLinuxSpeech2TextDriver()
        expect(linuxDriver.backendId).toEqual("jvm-linux-native")
        expect(linuxDriver.isSupported).toBe(false)
        expect(linuxDriver.supportedLanguages()).toEqual(emptyList<String>())
        linuxDriver.stop("s-missing")
        linuxDriver.abort("s-missing")
        linuxDriver.dispose()
        linuxDriver.dispose()

        val lxDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val lxEvents = ArrayList<SpeechRecognitionEvent>()
        linuxDriver.start("lx-disp", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            lxEvents.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !lxDone.isCompleted) {
                lxDone.complete(lxEvents.toList())
            }
        })
        val lxRes = withTimeout(5_000L) { lxDone.await() }
        expect(lxRes[0].errorCode).toBe(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        expect(lxRes.last().kind).toBe(SpeechRecognitionEventKind.END)

        val winDriver = JvmWindowsSpeech2TextDriver()
        expect(winDriver.backendId).toEqual("jvm-windows-sapi5")
        winDriver.stop("w-missing")
        winDriver.abort("w-missing")
        winDriver.dispose()
        winDriver.dispose()
        expect(winDriver.isSupported).toBe(false)
        expect(winDriver.supportedLanguages()).toEqual(emptyList<String>())

        val winDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val winEvents = ArrayList<SpeechRecognitionEvent>()
        winDriver.start("win-disp", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            winEvents.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !winDone.isCompleted) {
                winDone.complete(winEvents.toList())
            }
        })
        val winRes = withTimeout(5_000L) { winDone.await() }
        expect(winRes[0].errorCode).toBe(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        expect(winRes.last().kind).toBe(SpeechRecognitionEventKind.END)

        val macDriver = JvmMacosSpeech2TextDriver()
        expect(macDriver.backendId).toEqual("jvm-macos-speech")
        macDriver.stop("m-missing")
        macDriver.abort("m-missing")
        macDriver.dispose()
        macDriver.dispose()
        expect(macDriver.isSupported).toBe(false)
        expect(macDriver.supportedLanguages()).toEqual(emptyList<String>())

        val macDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val macEvents = ArrayList<SpeechRecognitionEvent>()
        macDriver.start("mac-disp", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            macEvents.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !macDone.isCompleted) {
                macDone.complete(macEvents.toList())
            }
        })
        val macRes = withTimeout(5_000L) { macDone.await() }
        expect(macRes[0].errorCode).toBe(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        expect(macRes.last().kind).toBe(SpeechRecognitionEventKind.END)
    }

    it("covers generated R, RC, Resource, and GeneratedResourceRegistry for speech2text", timeoutMs = 10_000L) {
        GeneratedResourceRegistry.ensureInitialized()
        expect(R === Resource).toBe(true)
        expect(RC.drawable === Resource.drawable).toBe(true)
        expect(RC.string === Resource.string).toBe(true)
        expect(RC.color === Resource.color).toBe(true)
        expect(RC.dimen === Resource.dimen).toBe(true)
        expect(RC.integer === Resource.integer).toBe(true)
        expect(RC.bool === Resource.bool).toBe(true)
        expect(RC.raw === Resource.raw).toBe(true)
        expect(RC.font === Resource.font).toBe(true)
        expect(RC.xml === Resource.xml).toBe(true)
        expect(RC.style === Resource.style).toBe(true)

        val strId = ResourceID(0x709F0921, ResourceType.STRING, "w11_s2t_str")
        val rawId = ResourceID(0x709F0922, ResourceType.RAW, "w11_s2t_raw")
        expect(Resource.getString(strId)).toEqual("w11_s2t_str")
        expect(Resource.getString(strId, "arg1")).toEqual("w11_s2t_str")
        expect(RC.getString(strId)).toEqual("w11_s2t_str")
        expect(RC.getString(strId, "arg1")).toEqual("w11_s2t_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toBe(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toBe(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}
