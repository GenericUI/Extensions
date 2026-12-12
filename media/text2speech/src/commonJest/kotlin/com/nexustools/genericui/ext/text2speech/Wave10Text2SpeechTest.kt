package com.nexustools.genericui.ext.text2speech

import com.nexustools.genericui.ext.text2speech.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.text2speech.res.R
import com.nexustools.genericui.ext.text2speech.res.RC
import com.nexustools.genericui.ext.text2speech.res.Resource
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W10ThrowingDisposeNativeImpl : Text2SpeechNativeImpl {
    override val capabilities: Text2SpeechCapabilities = Text2SpeechCapabilities(
        isSupported = true,
        backendId = "w10-throw-dispose"
    )
    override val status: SpeechStatus = SpeechStatus.IDLE
    override var isDisposed: Boolean = false
    override fun setListener(listener: Text2SpeechListener?) {}
    override fun speak(utteranceId: String, text: String, options: SpeechOptions) {}
    override fun cancelUtterance(utteranceId: String) {}
    override fun pause() {}
    override fun resume() {}
    override fun stop() {}
    override fun listVoices(): List<SpeechVoice> = emptyList()
    override fun defaultVoice(): SpeechVoice? = null
    override fun defaultSettings(): SpeechDefaultSettings = SpeechDefaultSettings()
    override fun dispose() {
        isDisposed = true
        throw IllegalStateException("dispose fail")
    }
}

@JestSuite
val wave10Text2SpeechSuite: JestSuiteNode = jestSuite("Wave10Text2SpeechTest") {

    afterEach {
        Text2SpeechRegistry.resetAll()
        Text2Speech.resetDefaultEngine()
    }

    it("covers EspeakVoiceParser, SpeechUtteranceHandle, Text2SpeechStateSupport, Text2Speech dispose catches, and generated resources", timeoutMs = 10_000L) {
        // EspeakVoiceParser edge branches
        expect(EspeakVoiceParser.parseVoicesOutput("")).toEqual(emptyList<SpeechVoice>())
        val parsed = EspeakVoiceParser.parseVoicesOutput(
            """
            Pty Language       Age/Gender VoiceName          File                 Other Languages
            
            short
            badpri en-us --/M Voice_One (extra)
            5  fr_FR  30/F  French_Voice  fr/fr-fr
            3  de     --    Neutral_De
            """.trimIndent()
        )
        expect(parsed.size).toEqual(2)
        expect(parsed[0].isDefault).toBe(true)
        expect(parsed[0].languageTag).toEqual("fr-FR")
        expect(parsed[1].gender).toEqual(SpeechVoiceGender.UNSPECIFIED)

        // SpeechUtteranceHandle errorMessage, terminal guards, and markError(null, msg)
        var cancelledId: String? = null
        val h1 = SpeechUtteranceHandle("u1", "hi", SpeechOptions()) { cancelledId = it }
        expect(h1.errorMessage).toBeNull()
        h1.markSpeaking()
        expect(h1.markError(null, "err-msg")).toBe(true)
        expect(h1.errorCode).toEqual(Text2SpeechErrorCode.ENGINE_FAILURE)
        expect(h1.errorMessage).toEqual("err-msg")
        h1.cancel()
        expect(cancelledId).toBeNull()
        h1.markSpeaking()
        h1.markPaused()
        h1.markResumed()
        expect(h1.status).toEqual(SpeechUtteranceStatus.ERROR)

        // Text2SpeechStateSupport handleEngineEvent branches
        val state = Text2SpeechStateSupport()
        val hSpeak = SpeechUtteranceHandle("u2", "a", SpeechOptions()) {}
        val hQueued = SpeechUtteranceHandle("u3", "b", SpeechOptions()) {}
        hSpeak.markSpeaking()
        state.registerHandle(hSpeak)
        state.registerHandle(hQueued)
        state.handleEngineEvent(Text2SpeechEvent(type = Text2SpeechEventType.PAUSED, utteranceId = null, status = SpeechStatus.PAUSED))
        expect(hSpeak.status).toEqual(SpeechUtteranceStatus.PAUSED)
        expect(hQueued.status).toEqual(SpeechUtteranceStatus.QUEUED)
        state.handleEngineEvent(Text2SpeechEvent(type = Text2SpeechEventType.RESUMED, utteranceId = null, status = SpeechStatus.SPEAKING))
        expect(hSpeak.status).toEqual(SpeechUtteranceStatus.SPEAKING)
        state.handleEngineEvent(Text2SpeechEvent(type = Text2SpeechEventType.COMPLETED, utteranceId = "missing"))
        state.handleEngineEvent(Text2SpeechEvent(type = Text2SpeechEventType.CANCELLED, utteranceId = "missing"))
        state.handleEngineEvent(Text2SpeechEvent(type = Text2SpeechEventType.ERROR, utteranceId = "missing"))
        state.handleEngineEvent(Text2SpeechEvent(type = Text2SpeechEventType.BOUNDARY, utteranceId = "u2", charIndex = 0, charLength = 1))
        state.cancelPendingHandles(excludeId = "u2")
        expect(hQueued.status).toEqual(SpeechUtteranceStatus.CANCELLED)

        // Text2Speech.defaultEngine stale dispose catch & resetDefaultEngine catch
        Text2SpeechRegistry.factory = { W10ThrowingDisposeNativeImpl() }
        val e1 = Text2Speech.defaultEngine()
        Text2SpeechRegistry.factory = { W10ThrowingDisposeNativeImpl() }
        val e2 = Text2Speech.defaultEngine()
        expect(e1 !== e2).toBe(true)
        Text2Speech.resetDefaultEngine()

        // UnsupportedText2SpeechNativeImpl default reason arg
        val unsupDefault = UnsupportedText2SpeechNativeImpl("w10-backend")
        expect(unsupDefault.capabilities.unavailableReason).toContain("w10-backend")

        // Generated R / RC / Resource / GeneratedResourceRegistry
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

        val strId = ResourceID(0x709F0901, ResourceType.STRING, "w10_tts_str")
        val rawId = ResourceID(0x709F0902, ResourceType.RAW, "w10_tts_raw")
        expect(Resource.getString(strId)).toEqual("w10_tts_str")
        expect(RC.getString(strId)).toEqual("w10_tts_str")
        expect(RC.getString(strId, "arg1")).toEqual("w10_tts_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toEqual(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toEqual(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(rawId.getUrl()).toEqual(Resource.getUrl(rawId))
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}
