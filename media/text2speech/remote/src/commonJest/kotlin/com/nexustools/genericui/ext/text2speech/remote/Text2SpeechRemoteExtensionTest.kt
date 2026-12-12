package com.nexustools.genericui.ext.text2speech.remote

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechQueueMode
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechUtteranceStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.SpeechVoiceGender
import com.nexustools.genericui.ext.text2speech.SpeechVoiceQuality
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent
import com.nexustools.genericui.ext.text2speech.Text2SpeechEventType
import com.nexustools.genericui.ext.text2speech.Text2SpeechListener
import com.nexustools.genericui.ext.text2speech.Text2SpeechRegistry
import com.nexustools.genericui.ext.text2speech.Text2SpeechUnsupportedException
import com.nexustools.genericui.ext.text2speech.UnsupportedText2SpeechProvider
import com.nexustools.genericui.ext.text2speech.spi.Text2SpeechDriver
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.it
import com.nexustools.knode.jest.dsl.jestSuite

private class RemoteClientFakeTtsDriver : Text2SpeechDriver {
    var lastSpokenText: String? = null
    var lastSpokenOptions: SpeechOptions? = null
    var pausedCount: Int = 0
    var resumedCount: Int = 0
    var stoppedCount: Int = 0
    var cancelledUtteranceIds = mutableListOf<String>()
    var autoCompleteOnSpeak: Boolean = true
    var emitErrorOnNextSpeak: Boolean = false
    var supportsPauseResumeFlag: Boolean = true
    private var listener: Text2SpeechListener? = null
    private var currentStatus: SpeechStatus = SpeechStatus.IDLE

    override val capabilities: Text2SpeechCapabilities
        get() = Text2SpeechCapabilities(
            isSupported = true,
            backendId = "fake-client",
            supportsVoiceSelection = true,
            supportsLanguageSelection = true,
            supportsRate = true,
            supportsPitch = true,
            supportsVolume = true,
            supportsPauseResume = supportsPauseResumeFlag,
            supportsQueueFlush = true,
            obeysSystemDefaults = true
        )

    override val status: SpeechStatus
        get() = currentStatus

    override val isDisposed: Boolean = false

    override fun setListener(listener: Text2SpeechListener?) {
        this.listener = listener
    }

    override fun speak(utteranceId: String, text: String, options: SpeechOptions) {
        lastSpokenText = text
        lastSpokenOptions = options
        if (emitErrorOnNextSpeak) {
            emitErrorOnNextSpeak = false
            currentStatus = SpeechStatus.ERROR
            listener?.onText2SpeechEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.ERROR,
                    utteranceId = utteranceId,
                    text = text,
                    status = SpeechStatus.ERROR,
                    errorCode = Text2SpeechErrorCode.VOICE_NOT_FOUND,
                    errorMessage = "Remote client voice missing"
                )
            )
            return
        }
        currentStatus = SpeechStatus.SPEAKING
        listener?.onText2SpeechEvent(
            Text2SpeechEvent(
                type = Text2SpeechEventType.STARTED,
                utteranceId = utteranceId,
                text = text,
                status = SpeechStatus.SPEAKING
            )
        )
        if (autoCompleteOnSpeak) {
            currentStatus = SpeechStatus.IDLE
            listener?.onText2SpeechEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.COMPLETED,
                    utteranceId = utteranceId,
                    text = text,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    override fun cancelUtterance(utteranceId: String) {
        cancelledUtteranceIds.add(utteranceId)
        currentStatus = SpeechStatus.IDLE
        listener?.onText2SpeechEvent(
            Text2SpeechEvent(
                type = Text2SpeechEventType.CANCELLED,
                utteranceId = utteranceId,
                status = SpeechStatus.IDLE
            )
        )
    }

    override fun pause() {
        pausedCount++
        currentStatus = SpeechStatus.PAUSED
        listener?.onText2SpeechEvent(
            Text2SpeechEvent(type = Text2SpeechEventType.PAUSED, status = SpeechStatus.PAUSED)
        )
    }

    override fun resume() {
        resumedCount++
        currentStatus = SpeechStatus.SPEAKING
        listener?.onText2SpeechEvent(
            Text2SpeechEvent(type = Text2SpeechEventType.RESUMED, status = SpeechStatus.SPEAKING)
        )
    }

    override fun stop() {
        stoppedCount++
        currentStatus = SpeechStatus.IDLE
    }

    override fun listVoices(): List<SpeechVoice> = listOf(
        SpeechVoice(
            id = "client.default",
            name = "Client Default Voice",
            languageTag = "en-US",
            gender = SpeechVoiceGender.FEMALE,
            quality = SpeechVoiceQuality.ENHANCED,
            isDefault = true
        )
    )

    override fun defaultVoice(): SpeechVoice = listVoices().first()

    override fun defaultSettings(): SpeechDefaultSettings = SpeechDefaultSettings(
        defaultVoiceId = "client.default",
        defaultLanguageTag = "en-US",
        rate = 1.0f,
        pitch = 1.0f,
        volume = 1.0f
    )

    override fun dispose() {}
}

@JestSuite
val text2SpeechRemoteExtensionSuite: JestSuiteNode = jestSuite("Text2SpeechRemoteExtensionTest") {

    it("Text2SpeechRemoteCodec round-trips capabilities, voices, defaults, nullable SpeechOptions, and events") {
        val caps = Text2SpeechCapabilities(
            isSupported = true,
            backendId = "macos",
            supportsVoiceSelection = true,
            supportsLanguageSelection = true,
            supportsRate = true,
            supportsPitch = true,
            supportsVolume = true,
            supportsPauseResume = true,
            supportsQueueFlush = true,
            obeysSystemDefaults = true
        )
        val capsBytes = Text2SpeechRemoteCodec.encodeCapabilities(caps)
        Text2SpeechRemoteCodec.decode(capsBytes) { op, r ->
            expect(op).toBe(Text2SpeechRemoteCommandOp.CAPABILITIES_SNAPSHOT)
            expect(Text2SpeechRemoteCodec.readCapabilities(r)).toEqual(caps)
        }

        val speakBytes = Text2SpeechRemoteCodec.encodeSpeak(
            utteranceId = "utt-9",
            text = "Preserve nulls",
            options = SpeechOptions(voiceId = null, languageTag = null, rate = null, pitch = 1.2f, volume = null, queueMode = SpeechQueueMode.FLUSH)
        )
        Text2SpeechRemoteCodec.decode(speakBytes) { op, r ->
            expect(op).toBe(Text2SpeechRemoteCommandOp.SPEAK)
            Text2SpeechRemoteCodec.decodeSpeak(r) { id, text, opts ->
                expect(id).toBe("utt-9")
                expect(text).toBe("Preserve nulls")
                expect(opts.voiceId).toBe(null)
                expect(opts.languageTag).toBe(null)
                expect(opts.rate).toBe(null)
                expect(opts.pitch).toBe(1.2f)
                expect(opts.volume).toBe(null)
                expect(opts.queueMode).toBe(SpeechQueueMode.FLUSH)
            }
        }

        val ev = Text2SpeechEvent(
            type = Text2SpeechEventType.ERROR,
            utteranceId = "utt-9",
            status = SpeechStatus.ERROR,
            errorCode = Text2SpeechErrorCode.VOICE_NOT_FOUND,
            errorMessage = "Missing voice"
        )
        val evBytes = Text2SpeechRemoteCodec.encodeEvent(ev)
        Text2SpeechRemoteCodec.decode(evBytes) { op, r ->
            expect(op).toBe(Text2SpeechRemoteCommandOp.EVENT)
            expect(Text2SpeechRemoteCodec.readEvent(r)).toEqual(ev)
        }

        val voices = listOf(
            SpeechVoice("v1", "Alex", "en-US", SpeechVoiceGender.MALE, SpeechVoiceQuality.PREMIUM, isDefault = true, isNetworkRequired = false),
            SpeechVoice("v2", "Siri", "fr-FR", SpeechVoiceGender.FEMALE, SpeechVoiceQuality.ENHANCED, isDefault = false, isNetworkRequired = true)
        )
        Text2SpeechRemoteCodec.decode(Text2SpeechRemoteCodec.encodeVoices(voices)) { op, r ->
            expect(op).toBe(Text2SpeechRemoteCommandOp.VOICES_SNAPSHOT)
            expect(Text2SpeechRemoteCodec.readVoices(r)).toEqual(voices)
        }

        val defaults = SpeechDefaultSettings("v1", "en-US", 1.15f, 0.95f, 0.8f)
        Text2SpeechRemoteCodec.decode(Text2SpeechRemoteCodec.encodeDefaults(defaults)) { op, r ->
            expect(op).toBe(Text2SpeechRemoteCommandOp.DEFAULTS_SNAPSHOT)
            expect(Text2SpeechRemoteCodec.readDefaults(r)).toEqual(defaults)
        }

        val boundaryEvent = Text2SpeechEvent(
            type = Text2SpeechEventType.BOUNDARY,
            utteranceId = "utt-10",
            text = "Boundary text",
            charIndex = 4,
            charLength = 5,
            status = SpeechStatus.SPEAKING
        )
        Text2SpeechRemoteCodec.decode(Text2SpeechRemoteCodec.encodeEvent(boundaryEvent)) { op, r ->
            expect(op).toBe(Text2SpeechRemoteCommandOp.EVENT)
            expect(Text2SpeechRemoteCodec.readEvent(r)).toEqual(boundaryEvent)
        }

        Text2SpeechRemoteCodec.decode(Text2SpeechRemoteCodec.encodeCancelUtterance("utt-cancel")) { op, r ->
            expect(op).toBe(Text2SpeechRemoteCommandOp.CANCEL_UTTERANCE)
            expect(Text2SpeechRemoteCodec.readCancelUtteranceId(r)).toEqual("utt-cancel")
        }

        Text2SpeechRemoteCodec.decode(
            Text2SpeechRemoteCodec.encodeError("utt-err", Text2SpeechErrorCode.NOT_INITIALIZED, "Offline")
        ) { op, r ->
            expect(op).toBe(Text2SpeechRemoteCommandOp.ERROR)
            Text2SpeechRemoteCodec.decodeError(r) { uid, code, msg ->
                expect(uid).toEqual("utt-err")
                expect(code).toEqual(Text2SpeechErrorCode.NOT_INITIALIZED)
                expect(msg).toEqual("Offline")
            }
        }

        for (simpleOp in listOf(
            Text2SpeechRemoteCommandOp.REQUEST_SNAPSHOT,
            Text2SpeechRemoteCommandOp.PAUSE,
            Text2SpeechRemoteCommandOp.RESUME,
            Text2SpeechRemoteCommandOp.STOP
        )) {
            Text2SpeechRemoteCodec.decode(Text2SpeechRemoteCodec.encodeSimple(simpleOp)) { decodedOp, _ ->
                expect(decodedOp).toEqual(simpleOp)
            }
        }

        var badOpThrew = false
        try {
            Text2SpeechRemoteCommandOp.fromCode(99.toByte())
        } catch (_: IllegalArgumentException) {
            badOpThrew = true
        }
        expect(badOpThrew).toBe(true)
    }

    it("relays pause, resume, defaultVoice, single-utterance cancel, and error events over remote session") {
        Text2SpeechRemoteExtension.resetForTests()
        val fakeClientDriver = RemoteClientFakeTtsDriver()
        Text2SpeechRegistry.registerDriverFactory { _ -> { fakeClientDriver } }
        Text2SpeechRemoteExtension.install()
        expect(Text2SpeechRemoteExtension.isInstalled()).toBe(true)

        val endpoint = "tts-remote-lifecycle-test"
        val server = RemoteUiServer(
            config = RemoteServerConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = endpoint
            )
        ) {
            Fragment().apply {
                addChild(Text("Remote TTS Lifecycle"))
            }
        }
        server.start()

        val client = RemoteUiClient(
            config = RemoteConnectConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = endpoint
            ),
            capabilities = RemoteClientCapabilitiesSnapshot(
                backendTarget = BackendTarget.Windows,
                supportedExtensions = RemoteComponentRegistry.registeredExtensionKeys()
            )
        )
        try {
            client.connect()
            val session = server.activeSessions().single()
            val serverEngine = Text2SpeechRemoteExtension.createEngineForSession(session)

            expect(serverEngine.defaultVoice()?.id).toBe("client.default")

            fakeClientDriver.autoCompleteOnSpeak = false
            val h1 = serverEngine.speak("Pending remote speech", SpeechOptions(rate = 1.25f, pitch = 0.9f, volume = 0.8f))
            expect(h1.status).toBe(SpeechUtteranceStatus.SPEAKING)
            expect(serverEngine.status).toBe(SpeechStatus.SPEAKING)

            serverEngine.pause()
            expect(fakeClientDriver.pausedCount).toBe(1)
            expect(serverEngine.status).toBe(SpeechStatus.PAUSED)

            serverEngine.resume()
            expect(fakeClientDriver.resumedCount).toBe(1)
            expect(serverEngine.status).toBe(SpeechStatus.SPEAKING)

            h1.cancel()
            expect(fakeClientDriver.cancelledUtteranceIds.size).toBe(1)
            expect(h1.status).toBe(SpeechUtteranceStatus.CANCELLED)

            fakeClientDriver.emitErrorOnNextSpeak = true
            val hErr = serverEngine.speak("Trigger remote error")
            expect(hErr.status).toBe(SpeechUtteranceStatus.ERROR)
            expect(hErr.errorCode).toBe(Text2SpeechErrorCode.VOICE_NOT_FOUND)

            serverEngine.dispose()
        } finally {
            client.close()
            server.close()
            Text2SpeechRemoteExtension.resetForTests()
        }
    }

    it("Text2SpeechRemoteExtension relays supported client TTS capabilities, voices, nullable options, and events") {
        Text2SpeechRemoteExtension.resetForTests()
        val fakeClientDriver = RemoteClientFakeTtsDriver()
        Text2SpeechRegistry.registerDriverFactory { _ -> { fakeClientDriver } }
        Text2SpeechRemoteExtension.install()

        val endpoint = "tts-remote-supported-test"
        val server = RemoteUiServer(
            config = RemoteServerConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = endpoint
            )
        ) {
            Fragment().apply {
                addChild(Text("Remote TTS Host"))
            }
        }
        server.start()

        val client = RemoteUiClient(
            config = RemoteConnectConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = endpoint
            ),
            capabilities = RemoteClientCapabilitiesSnapshot(
                backendTarget = BackendTarget.MacOS,
                supportedExtensions = RemoteComponentRegistry.registeredExtensionKeys()
            )
        )
        try {
            client.connect()
            val session = server.activeSessions().single()
            val serverEngine = Text2SpeechRemoteExtension.createEngineForSession(session)

            expect(serverEngine.isSupported).toBe(true)
            expect(serverEngine.capabilities.backendId).toBe("remote(fake-client)")
            expect(serverEngine.listVoices().map { it.id }).toEqual(listOf("client.default"))
            expect(serverEngine.defaultSettings().defaultLanguageTag).toBe("en-US")

            val seen = mutableListOf<Text2SpeechEventType>()
            serverEngine.addListener { ev -> seen.add(ev.type) }

            val handle = serverEngine.speak("Hello remote world", SpeechOptions())
            expect(fakeClientDriver.lastSpokenText).toBe("Hello remote world")
            expect(fakeClientDriver.lastSpokenOptions).toEqual(SpeechOptions())
            expect(handle.status).toBe(SpeechUtteranceStatus.COMPLETED)
            expect(seen).toEqual(listOf(Text2SpeechEventType.STARTED, Text2SpeechEventType.COMPLETED))

            serverEngine.stop()
            expect(fakeClientDriver.stoppedCount).toBe(1)
            serverEngine.dispose()
        } finally {
            client.close()
            server.close()
            Text2SpeechRemoteExtension.resetForTests()
        }
    }

    it("RemoteText2SpeechDriver fails fast with Text2SpeechUnsupportedException when connected client lacks TTS support") {
        Text2SpeechRemoteExtension.resetForTests()
        UnsupportedText2SpeechProvider.register("curses", "Curses terminal has no TTS.")
        Text2SpeechRemoteExtension.install()

        val endpoint = "tts-remote-unsupported-test"
        val server = RemoteUiServer(
            config = RemoteServerConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = endpoint
            )
        ) {
            Fragment()
        }
        server.start()

        val client = RemoteUiClient(
            config = RemoteConnectConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = endpoint
            ),
            capabilities = RemoteClientCapabilitiesSnapshot(
                backendTarget = BackendTarget.Curses,
                supportedExtensions = RemoteComponentRegistry.registeredExtensionKeys()
            )
        )
        try {
            client.connect()
            val session = server.activeSessions().single()
            val serverEngine = Text2SpeechRemoteExtension.createEngineForSession(session)

            expect(serverEngine.isSupported).toBe(false)
            expect(serverEngine.status).toBe(SpeechStatus.UNSUPPORTED)

            var speakThrew = false
            try { serverEngine.speak("fail") } catch (_: Text2SpeechUnsupportedException) { speakThrew = true }
            expect(speakThrew).toBe(true)

            var voicesThrew = false
            try { serverEngine.listVoices() } catch (_: Text2SpeechUnsupportedException) { voicesThrew = true }
            expect(voicesThrew).toBe(true)

            var defaultsThrew = false
            try { serverEngine.defaultSettings() } catch (_: Text2SpeechUnsupportedException) { defaultsThrew = true }
            expect(defaultsThrew).toBe(true)

            var stopThrew = false
            try { serverEngine.stop() } catch (_: Text2SpeechUnsupportedException) { stopThrew = true }
            expect(stopThrew).toBe(true)

            serverEngine.dispose()
        } finally {
            client.close()
            server.close()
            Text2SpeechRemoteExtension.resetForTests()
        }
    }
}
