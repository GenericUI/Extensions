package com.nexustools.genericui.ext.text2speech.remote

import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.remote.peer.RemoteNativeFactory
import com.nexustools.genericui.ext.remote.protocol.RemoteBinaryCodecHelpers
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechQueueMode
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.SpeechVoiceGender
import com.nexustools.genericui.ext.text2speech.SpeechVoiceQuality
import com.nexustools.genericui.ext.text2speech.Text2Speech
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent
import com.nexustools.genericui.ext.text2speech.Text2SpeechEventType
import com.nexustools.genericui.ext.text2speech.Text2SpeechException
import com.nexustools.genericui.ext.text2speech.Text2SpeechListener
import com.nexustools.genericui.ext.text2speech.Text2SpeechRegistry
import com.nexustools.genericui.ext.text2speech.Text2SpeechUnsupportedException
import com.nexustools.genericui.ext.text2speech.spi.Text2SpeechDriver
import com.nexustools.knode.codecs.ByteOrder
import com.nexustools.knode.codecs.WritableByteBuffer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.it
import com.nexustools.knode.jest.dsl.jestSuite

private class FakeServerBridge(
    override val sessionId: String,
    override val clientCapabilities: RemoteClientCapabilitiesSnapshot
) : RemoteServerSessionBridge {
    val emittedCommands = mutableListOf<Triple<String, String, ByteArray>>()
    private var nextId = 0

    override fun allocateComponentId(prefix: String): String = "$prefix-${++nextId}"
    override fun send(message: RemoteMessage) {}
    override fun registerEventListener(componentId: String, listener: (RemoteEventMessage) -> Unit) {}
    override fun unregisterEventListener(componentId: String) {}
    override fun emitCreateComponent(
        componentId: String,
        kind: RemoteComponentKind,
        classPrefix: String,
        htmlTag: String,
        extensionKey: String?,
        initProps: List<RemotePropEntry>
    ) {}
    override fun emitExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {
        emittedCommands.add(Triple(extensionKey, componentId, payload))
    }
}

private class FakeClientBridge : RemoteClientSessionBridge {
    val sentCommands = mutableListOf<Triple<String, String, ByteArray>>()
    override fun findComponent(componentId: String) = null
    override fun sendEvent(event: RemoteEventMessage) {}
    override fun sendExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {
        sentCommands.add(Triple(extensionKey, componentId, payload))
    }
}

private class ConfigurableRemoteTtsDriver : Text2SpeechDriver {
    var listenerState: Text2SpeechListener? = null
    var throwOnSpeak: Throwable? = null
    var lastSpokenUtteranceId: String? = null
    val cancelledIds = mutableListOf<String>()
    var disposedFlag = false

    override val capabilities: Text2SpeechCapabilities = Text2SpeechCapabilities(
        isSupported = true,
        backendId = "config-tts",
        supportsVoiceSelection = true,
        supportsLanguageSelection = true,
        supportsRate = true,
        supportsPitch = true,
        supportsVolume = true,
        supportsPauseResume = true,
        supportsQueueFlush = true,
        obeysSystemDefaults = true
    )

    override val status: SpeechStatus = SpeechStatus.IDLE
    override val isDisposed: Boolean get() = disposedFlag

    override fun setListener(listener: Text2SpeechListener?) {
        this.listenerState = listener
    }

    override fun speak(utteranceId: String, text: String, options: SpeechOptions) {
        throwOnSpeak?.let { throw it }
        lastSpokenUtteranceId = utteranceId
    }

    override fun cancelUtterance(utteranceId: String) {
        cancelledIds.add(utteranceId)
    }

    override fun pause() {}
    override fun resume() {}
    override fun stop() {}
    override fun listVoices(): List<SpeechVoice> = emptyList()
    override fun defaultVoice(): SpeechVoice? = null
    override fun defaultSettings(): SpeechDefaultSettings = SpeechDefaultSettings()
    override fun dispose() { disposedFlag = true }
}

@JestSuite
val wave7Text2SpeechRemoteSuite: JestSuiteNode = jestSuite("Wave7Text2SpeechRemoteTest") {

    it("testCodecUnknownEnumFallbacksAndDecodeError", timeoutMs = 10_000L) {
        // Unknown SpeechVoiceGender & SpeechVoiceQuality fall back cleanly
        val voicesPayload = WritableByteBuffer(128, ByteOrder.BIG_ENDIAN).apply {
            writeByte(Text2SpeechRemoteCommandOp.VOICES_SNAPSHOT.code)
            writeInt(1)
            RemoteBinaryCodecHelpers.writeUtf8(this, "v-unknown")
            RemoteBinaryCodecHelpers.writeUtf8(this, "Unknown Voice")
            RemoteBinaryCodecHelpers.writeUtf8(this, "en-GB")
            RemoteBinaryCodecHelpers.writeUtf8(this, "ALIEN_GENDER")
            RemoteBinaryCodecHelpers.writeUtf8(this, "ALIEN_QUALITY")
            writeBoolean(false)
            writeBoolean(false)
        }.toByteArray()
        Text2SpeechRemoteCodec.decode(voicesPayload) { op, r ->
            expect(op).toEqual(Text2SpeechRemoteCommandOp.VOICES_SNAPSHOT)
            val voices = Text2SpeechRemoteCodec.readVoices(r)
            expect(voices.size).toEqual(1)
            expect(voices[0].gender).toEqual(SpeechVoiceGender.UNSPECIFIED)
            expect(voices[0].quality).toEqual(SpeechVoiceQuality.DEFAULT)
        }

        // Unknown SpeechQueueMode falls back to QUEUE
        val speakPayload = WritableByteBuffer(128, ByteOrder.BIG_ENDIAN).apply {
            writeByte(Text2SpeechRemoteCommandOp.SPEAK.code)
            RemoteBinaryCodecHelpers.writeUtf8(this, "utt-unk")
            RemoteBinaryCodecHelpers.writeUtf8(this, "Hello")
            RemoteBinaryCodecHelpers.writeNullableUtf8(this, null)
            RemoteBinaryCodecHelpers.writeNullableUtf8(this, null)
            Text2SpeechRemoteCodec.writeNullableFloat(this, null)
            Text2SpeechRemoteCodec.writeNullableFloat(this, null)
            Text2SpeechRemoteCodec.writeNullableFloat(this, null)
            RemoteBinaryCodecHelpers.writeUtf8(this, "UNKNOWN_QUEUE_MODE")
        }.toByteArray()
        Text2SpeechRemoteCodec.decode(speakPayload) { _, r ->
            Text2SpeechRemoteCodec.decodeSpeak(r) { _, _, opts ->
                expect(opts.queueMode).toEqual(SpeechQueueMode.QUEUE)
            }
        }

        // Unknown EventType, Status, ErrorCode in readEvent and decodeError
        val eventPayload = WritableByteBuffer(128, ByteOrder.BIG_ENDIAN).apply {
            writeByte(Text2SpeechRemoteCommandOp.EVENT.code)
            RemoteBinaryCodecHelpers.writeUtf8(this, "NO_SUCH_EVENT")
            RemoteBinaryCodecHelpers.writeNullableUtf8(this, "u1")
            RemoteBinaryCodecHelpers.writeNullableUtf8(this, "txt")
            writeBoolean(false)
            writeBoolean(false)
            RemoteBinaryCodecHelpers.writeUtf8(this, "NO_SUCH_STATUS")
            RemoteBinaryCodecHelpers.writeNullableUtf8(this, null)
            RemoteBinaryCodecHelpers.writeNullableUtf8(this, null)
        }.toByteArray()
        Text2SpeechRemoteCodec.decode(eventPayload) { _, r ->
            val ev = Text2SpeechRemoteCodec.readEvent(r)
            expect(ev.type).toEqual(Text2SpeechEventType.STATUS_CHANGED)
            expect(ev.status).toEqual(SpeechStatus.IDLE)
        }

        val errPayload = WritableByteBuffer(128, ByteOrder.BIG_ENDIAN).apply {
            writeByte(Text2SpeechRemoteCommandOp.ERROR.code)
            RemoteBinaryCodecHelpers.writeNullableUtf8(this, null)
            RemoteBinaryCodecHelpers.writeUtf8(this, "UNKNOWN_ERR_CODE")
            RemoteBinaryCodecHelpers.writeUtf8(this, "boom")
        }.toByteArray()
        Text2SpeechRemoteCodec.decode(errPayload) { op, r ->
            expect(op).toEqual(Text2SpeechRemoteCommandOp.ERROR)
            Text2SpeechRemoteCodec.decodeError(r) { uid, code, msg ->
                expect(uid).toBeNull()
                expect(code).toEqual(Text2SpeechErrorCode.ENGINE_FAILURE)
                expect(msg).toEqual("boom")
            }
        }
    }

    it("testProxyHandlerEdgeCasesErrorsAndRemoteDriverPaths", timeoutMs = 10_000L) {
        Text2SpeechRemoteExtension.resetForTests()
        val driver = ConfigurableRemoteTtsDriver()
        Text2SpeechRegistry.registerDriverFactory { _ -> { driver } }
        val handler = Text2SpeechRemoteProxyHandler()
        val prevFactory = GenericUI.activeFactory

        try {
            val serverBridge = FakeServerBridge(
                sessionId = "srv-1",
                clientCapabilities = RemoteClientCapabilitiesSnapshot(
                    backendTarget = BackendTarget.Windows,
                    supportedExtensions = emptySet() // missing EXTENSION_KEY
                )
            )
            val clientBridge = FakeClientBridge()

            // Non-widget proxy hooks return false / null
            val dummyText = Text("dummy")
            expect(handler.supportsServerComponent(dummyText)).toBe(false)
            expect(handler.createServerNativeImpl(dummyText, serverBridge)).toBeNull()
            expect(handler.createClientComponent("c1", "p", "div", emptyList(), clientBridge)).toBeNull()

            // Unknown session query fallback + missing extension capability reason
            expect(handler.capabilitiesForSession("missing-session").isSupported).toBe(false)
            handler.onServerSessionStarted(serverBridge)
            val initCaps = handler.capabilitiesForSession("srv-1")
            expect(initCaps.isSupported).toBe(false)
            expect(initCaps.unavailableReason?.contains("installed")).toBe(true)

            // RemoteText2SpeechDriver unsupported pause/resume & defaultVoice fallback via defaultVoiceId
            val remoteDriver = RemoteText2SpeechDriver(serverBridge, handler)
            val events = mutableListOf<Text2SpeechEvent>()
            remoteDriver.setListener(Text2SpeechListener { events.add(it) })

            // Capabilities with backendId already starting with "remote(" and supportsPauseResume = false
            handler.handleServerExtensionCommand(
                componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeCapabilities(
                    Text2SpeechCapabilities(
                        isSupported = true,
                        backendId = "remote(custom-tts)",
                        supportsPauseResume = false
                    )
                ),
                session = serverBridge
            )
            expect(handler.capabilitiesForSession("srv-1").backendId).toEqual("remote(custom-tts)")

            var pauseThrew = false
            try { remoteDriver.pause() } catch (_: Text2SpeechUnsupportedException) { pauseThrew = true }
            expect(pauseThrew).toBe(true)

            var resumeThrew = false
            try { remoteDriver.resume() } catch (_: Text2SpeechUnsupportedException) { resumeThrew = true }
            expect(resumeThrew).toBe(true)

            // Voices with no isDefault = true falls back to defaultVoiceId
            handler.handleServerExtensionCommand(
                componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeVoices(
                    listOf(
                        SpeechVoice("v1", "One", "en-US", SpeechVoiceGender.FEMALE, SpeechVoiceQuality.DEFAULT, isDefault = false),
                        SpeechVoice("v2", "Two", "en-US", SpeechVoiceGender.MALE, SpeechVoiceQuality.DEFAULT, isDefault = false)
                    )
                ),
                session = serverBridge
            )
            handler.handleServerExtensionCommand(
                componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeDefaults(
                    SpeechDefaultSettings(defaultVoiceId = "v2")
                ),
                session = serverBridge
            )
            expect(remoteDriver.defaultVoice()?.id).toEqual("v2")

            // STATUS_CHANGED, BOUNDARY, ERROR, and unhandled op on server
            handler.handleServerExtensionCommand(
                componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeEvent(
                    Text2SpeechEvent(type = Text2SpeechEventType.STATUS_CHANGED, status = SpeechStatus.PAUSED)
                ),
                session = serverBridge
            )
            expect(remoteDriver.status).toEqual(SpeechStatus.PAUSED)

            handler.handleServerExtensionCommand(
                componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeEvent(
                    Text2SpeechEvent(type = Text2SpeechEventType.BOUNDARY, charIndex = 0, charLength = 3)
                ),
                session = serverBridge
            )
            expect(remoteDriver.status).toEqual(SpeechStatus.PAUSED)

            handler.handleServerExtensionCommand(
                componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeError("utt-1", Text2SpeechErrorCode.ENGINE_FAILURE, "offline"),
                session = serverBridge
            )
            expect(remoteDriver.status).toEqual(SpeechStatus.ERROR)

            // Unhandled op on server side hits else -> Unit
            handler.handleServerExtensionCommand(
                componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeSimple(Text2SpeechRemoteCommandOp.PAUSE),
                session = serverBridge
            )

            // Client side: connect, speak pending utterance, emit ERROR cleanup, and disconnect cancellation
            handler.onClientConnected(clientBridge)
            handler.handleClientExtensionCommand(
                componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                component = dummyText,
                payload = Text2SpeechRemoteCodec.encodeSpeak("srv-u1", "First", SpeechOptions()),
                session = clientBridge
            )
            // Error event clears utterance map
            driver.listenerState?.onText2SpeechEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.ERROR,
                    utteranceId = driver.lastSpokenUtteranceId,
                    status = SpeechStatus.ERROR,
                    errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                    errorMessage = "err"
                )
            )
            // Speak another utterance that remains pending so disconnect cancels it
            handler.handleClientExtensionCommand(
                componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                component = dummyText,
                payload = Text2SpeechRemoteCodec.encodeSpeak("srv-u1b", "Pending", SpeechOptions()),
                session = clientBridge
            )
            // Unhandled op on client side hits else -> Unit
            handler.handleClientServiceCommand(
                serviceId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeCapabilities(driver.capabilities),
                session = clientBridge
            )

            // Exception handling branches in handleClientServiceCommand
            driver.throwOnSpeak = Text2SpeechUnsupportedException(backendName = "config-tts", message = "no tts")
            handler.handleClientServiceCommand(
                serviceId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeSpeak("srv-u2", "Fail1", SpeechOptions()),
                session = clientBridge
            )
            driver.throwOnSpeak = Text2SpeechException("tts fail", Text2SpeechErrorCode.INVALID_OPTIONS)
            handler.handleClientServiceCommand(
                serviceId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeSpeak("srv-u3", "Fail2", SpeechOptions()),
                session = clientBridge
            )
            driver.throwOnSpeak = IllegalStateException("unexpected")
            handler.handleClientServiceCommand(
                serviceId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeSpeak("srv-u4", "Fail3", SpeechOptions()),
                session = clientBridge
            )
            driver.throwOnSpeak = null

            expect(clientBridge.sentCommands.size >= 4).toBe(true)

            // Disconnect cancels active utterances; second disconnect is no-op
            handler.onClientDisconnected(clientBridge)
            handler.onClientDisconnected(clientBridge)
            expect(driver.cancelledIds.isNotEmpty()).toBe(true)

            // Re-connect and clear() cleans up active client listener
            handler.onClientConnected(clientBridge)
            handler.clear()

            // Dispose remoteDriver and check IDLE status when disposed
            remoteDriver.dispose()
            remoteDriver.dispose()
            expect(remoteDriver.status).toEqual(SpeechStatus.IDLE)

            // Close unknown & known server sessions
            handler.onServerSessionClosed(serverBridge)
            handler.onServerSessionClosed(serverBridge)

            // Text2SpeechRemoteExtension.install() resolves RemoteNativeFactory when activeFactory is RemoteNativeFactory
            Text2SpeechRemoteExtension.install()
            val rnf = RemoteNativeFactory(serverBridge)
            GenericUI.initialize(rnf, "Wave7TtsRemoteFactory")
            val resolvedEngine = Text2Speech.defaultEngine()
            expect(resolvedEngine.isSupported).toBe(false)
            resolvedEngine.dispose()
        } finally {
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory, "Wave7TtsRestore")
            } else {
                GenericUI.activeFactory = null
            }
            Text2SpeechRemoteExtension.resetForTests()
        }
    }
}
