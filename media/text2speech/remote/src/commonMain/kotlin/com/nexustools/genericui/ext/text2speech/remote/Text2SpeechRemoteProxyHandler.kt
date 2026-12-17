package com.nexustools.genericui.ext.text2speech.remote

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteComponentProxyHandler
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechUtteranceHandle
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2Speech
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent
import com.nexustools.genericui.ext.text2speech.Text2SpeechEventType
import com.nexustools.genericui.ext.text2speech.Text2SpeechException
import com.nexustools.genericui.ext.text2speech.Text2SpeechListener
import com.nexustools.genericui.ext.text2speech.Text2SpeechUnsupportedException
import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock
import com.nexustools.knode.nulllogger.NullLogger
import kotlin.coroutines.cancellation.CancellationException

/**
 * [RemoteComponentProxyHandler] bridging non-widget `text2speech` service commands, OS default
 * capability snapshots, voice listings, and utterance events between a Remote UI server session and
 * the connected client's local [Text2Speech] engine.
 */
class Text2SpeechRemoteProxyHandler : RemoteComponentProxyHandler {
    override val extensionKey: String
        get() = Text2SpeechRemoteExtension.EXTENSION_KEY

    private class ServerSessionState(
        val session: RemoteServerSessionBridge
    ) {
        var capabilities: Text2SpeechCapabilities = defaultUnsupportedCapabilities(session)
        var voices: List<SpeechVoice> = emptyList()
        var defaults: SpeechDefaultSettings = SpeechDefaultSettings()
        val drivers: MutableList<RemoteText2SpeechDriver> = mutableListOf()
    }

    private class ClientSessionState(
        val session: RemoteClientSessionBridge
    ) {
        var listenerDisposable: Disposable? = null
        val utteranceIdToHandle: MutableMap<String, SpeechUtteranceHandle> = linkedMapOf()
        val handleIdToServerUtteranceId: MutableMap<String, String> = linkedMapOf()
    }

    private val lock = PlatformReentrantLock()
    private val serverSessions = linkedMapOf<String, ServerSessionState>()
    private val clientStates = mutableListOf<ClientSessionState>()

    override fun supportsServerComponent(component: AbstractComponent): Boolean = false

    override fun createServerNativeImpl(
        component: AbstractComponent,
        session: RemoteServerSessionBridge
    ): NativeImpl<*>? = null

    override fun createClientComponent(
        componentId: String,
        classPrefix: String,
        htmlTag: String,
        initProps: List<RemotePropEntry>,
        session: RemoteClientSessionBridge
    ): AbstractComponent? = null

    override fun handleClientExtensionCommand(
        componentId: String,
        component: AbstractComponent,
        payload: ByteArray,
        session: RemoteClientSessionBridge
    ) {
        handleClientServiceCommand(componentId, payload, session)
    }

    override fun onServerSessionStarted(session: RemoteServerSessionBridge) {
        val state = ServerSessionState(session)
        lock.withLock {
            serverSessions[session.sessionId] = state
        }
        if (Text2SpeechRemoteExtension.EXTENSION_KEY in session.clientCapabilities.supportedExtensions) {
            session.emitExtensionCommand(
                extensionKey = Text2SpeechRemoteExtension.EXTENSION_KEY,
                componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeSimple(Text2SpeechRemoteCommandOp.REQUEST_SNAPSHOT)
            )
        }
    }

    override fun onServerSessionClosed(session: RemoteServerSessionBridge) {
        val removed = lock.withLock {
            serverSessions.remove(session.sessionId)
        } ?: return
        removed.drivers.clear()
    }

    override fun handleServerExtensionCommand(
        componentId: String,
        payload: ByteArray,
        session: RemoteServerSessionBridge
    ) {
        val state = lock.withLock { serverSessions.getOrPut(session.sessionId) { ServerSessionState(session) } }
        Text2SpeechRemoteCodec.decode(payload) { op, reader ->
            when (op) {
                Text2SpeechRemoteCommandOp.CAPABILITIES_SNAPSHOT -> {
                    val caps = Text2SpeechRemoteCodec.readCapabilities(reader)
                    val remoteCaps = caps.copy(
                        backendId = if (caps.backendId.startsWith("remote(")) {
                            caps.backendId
                        } else {
                            "remote(${caps.backendId})"
                        }
                    )
                    lock.withLock {
                        state.capabilities = remoteCaps
                    }
                }
                Text2SpeechRemoteCommandOp.VOICES_SNAPSHOT -> {
                    val voices = Text2SpeechRemoteCodec.readVoices(reader)
                    lock.withLock { state.voices = voices }
                }
                Text2SpeechRemoteCommandOp.DEFAULTS_SNAPSHOT -> {
                    val defaults = Text2SpeechRemoteCodec.readDefaults(reader)
                    lock.withLock { state.defaults = defaults }
                }
                Text2SpeechRemoteCommandOp.EVENT -> {
                    val event = Text2SpeechRemoteCodec.readEvent(reader)
                    val targets = lock.withLock { state.drivers.toList() }
                    for (driver in targets) {
                        driver.onRemoteEvent(event)
                    }
                }
                Text2SpeechRemoteCommandOp.ERROR -> {
                    Text2SpeechRemoteCodec.decodeError(reader) { uttId, code, message ->
                        val targets = lock.withLock { state.drivers.toList() }
                        for (driver in targets) {
                            driver.onRemoteError(uttId, code, message)
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    override fun onClientConnected(session: RemoteClientSessionBridge) {
        val engine = Text2Speech.defaultEngine()
        val state = ClientSessionState(session)
        lock.withLock {
            clientStates.removeAll { it.session === session }
            clientStates.add(state)
        }
        val listener = Text2SpeechListener { event ->
            val mappedUtteranceId = event.utteranceId?.let { localId ->
                lock.withLock { state.handleIdToServerUtteranceId[localId] }
            }
            if (mappedUtteranceId != null) {
                val mappedEvent = event.copy(utteranceId = mappedUtteranceId)
                session.sendExtensionCommand(
                    extensionKey = Text2SpeechRemoteExtension.EXTENSION_KEY,
                    componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                    payload = Text2SpeechRemoteCodec.encodeEvent(mappedEvent)
                )
                if (
                    event.type == Text2SpeechEventType.COMPLETED ||
                    event.type == Text2SpeechEventType.CANCELLED ||
                    event.type == Text2SpeechEventType.ERROR
                ) {
                    val localUtteranceId = event.utteranceId
                    lock.withLock {
                        state.utteranceIdToHandle.remove(mappedUtteranceId)
                        if (localUtteranceId != null) {
                            state.handleIdToServerUtteranceId.remove(localUtteranceId)
                        }
                    }
                }
            } else {
                session.sendExtensionCommand(
                    extensionKey = Text2SpeechRemoteExtension.EXTENSION_KEY,
                    componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                    payload = Text2SpeechRemoteCodec.encodeEvent(event)
                )
            }
        }
        if (engine.isSupported) {
            state.listenerDisposable = engine.addListener(listener)
        }
        pushClientSnapshots(session)
    }

    override fun onClientDisconnected(session: RemoteClientSessionBridge) {
        val state = lock.withLock {
            val found = clientStates.firstOrNull { it.session === session }
            if (found != null) clientStates.remove(found)
            found
        } ?: return
        state.listenerDisposable?.dispose()
        state.listenerDisposable = null
        val handles = lock.withLock {
            val copy = state.utteranceIdToHandle.values.toList()
            state.utteranceIdToHandle.clear()
            state.handleIdToServerUtteranceId.clear()
            copy
        }
        for (h in handles) {
            try {
                h.cancel()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Error) {
                throw e
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                logger.warn("Remote client utterance cancel failed: ${t.message}")
            }
        }
    }

    override fun handleClientServiceCommand(
        serviceId: String,
        payload: ByteArray,
        session: RemoteClientSessionBridge
    ) {
        val state = lock.withLock { clientStates.firstOrNull { it.session === session } }
        var currentServerUtteranceId: String? = null
        try {
            val engine = Text2Speech.defaultEngine()
            Text2SpeechRemoteCodec.decode(payload) { op, reader ->
                when (op) {
                    Text2SpeechRemoteCommandOp.REQUEST_SNAPSHOT -> {
                        pushClientSnapshots(session)
                    }
                    Text2SpeechRemoteCommandOp.SPEAK -> {
                        Text2SpeechRemoteCodec.decodeSpeak(reader) { serverUtteranceId, text, options ->
                            currentServerUtteranceId = serverUtteranceId
                            val handle = engine.speak(text, options)
                            if (state != null) {
                                lock.withLock {
                                    state.utteranceIdToHandle[serverUtteranceId] = handle
                                    state.handleIdToServerUtteranceId[handle.id] = serverUtteranceId
                                }
                            }
                        }
                    }
                    Text2SpeechRemoteCommandOp.CANCEL_UTTERANCE -> {
                        val serverUtteranceId = Text2SpeechRemoteCodec.readCancelUtteranceId(reader)
                        currentServerUtteranceId = serverUtteranceId
                        val handle = state?.let { s ->
                            lock.withLock { s.utteranceIdToHandle.remove(serverUtteranceId) }
                        }
                        handle?.cancel()
                    }
                    Text2SpeechRemoteCommandOp.PAUSE -> engine.pause()
                    Text2SpeechRemoteCommandOp.RESUME -> engine.resume()
                    Text2SpeechRemoteCommandOp.STOP -> engine.stop()
                    else -> Unit
                }
            }
        } catch (u: Text2SpeechUnsupportedException) {
            pushClientSnapshots(session)
            session.sendExtensionCommand(
                extensionKey = Text2SpeechRemoteExtension.EXTENSION_KEY,
                componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeError(
                    utteranceId = currentServerUtteranceId,
                    code = Text2SpeechErrorCode.UNSUPPORTED,
                    message = u.message ?: "Text-to-speech unsupported on remote client."
                )
            )
        } catch (t: Text2SpeechException) {
            session.sendExtensionCommand(
                extensionKey = Text2SpeechRemoteExtension.EXTENSION_KEY,
                componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeError(
                    utteranceId = currentServerUtteranceId,
                    code = t.errorCode,
                    message = t.message ?: "Text-to-speech command failed."
                )
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            session.sendExtensionCommand(
                extensionKey = Text2SpeechRemoteExtension.EXTENSION_KEY,
                componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeError(
                    utteranceId = currentServerUtteranceId,
                    code = Text2SpeechErrorCode.ENGINE_FAILURE,
                    message = t.message ?: "Text-to-speech command failed."
                )
            )
        }
    }

    private fun pushClientSnapshots(session: RemoteClientSessionBridge) {
        val engine = Text2Speech.defaultEngine()
        val caps = engine.capabilities
        session.sendExtensionCommand(
            extensionKey = Text2SpeechRemoteExtension.EXTENSION_KEY,
            componentId = Text2SpeechRemoteExtension.SERVICE_ID,
            payload = Text2SpeechRemoteCodec.encodeCapabilities(caps)
        )
        if (caps.isSupported) {
            val voices = try {
                engine.listVoices()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Error) {
                throw e
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                logger.warn("Remote text2speech listVoices snapshot failed: ${t.message}")
                emptyList()
            }
            val defaults = try {
                engine.defaultSettings()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Error) {
                throw e
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                logger.warn("Remote text2speech defaultSettings snapshot failed: ${t.message}")
                SpeechDefaultSettings()
            }
            session.sendExtensionCommand(
                extensionKey = Text2SpeechRemoteExtension.EXTENSION_KEY,
                componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeVoices(voices)
            )
            session.sendExtensionCommand(
                extensionKey = Text2SpeechRemoteExtension.EXTENSION_KEY,
                componentId = Text2SpeechRemoteExtension.SERVICE_ID,
                payload = Text2SpeechRemoteCodec.encodeDefaults(defaults)
            )
        }
    }

    internal fun bindServerDriver(sessionId: String, driver: RemoteText2SpeechDriver) {
        lock.withLock {
            val state = serverSessions[sessionId] ?: return
            if (driver !in state.drivers) {
                state.drivers.add(driver)
            }
        }
    }

    internal fun unbindServerDriver(sessionId: String, driver: RemoteText2SpeechDriver) {
        lock.withLock {
            serverSessions[sessionId]?.drivers?.remove(driver)
        }
    }

    internal fun capabilitiesForSession(sessionId: String): Text2SpeechCapabilities = lock.withLock {
        serverSessions[sessionId]?.capabilities
            ?: Text2SpeechCapabilities(
                isSupported = false,
                backendId = "remote",
                unavailableReason = "Remote session '$sessionId' is not active or does not support text2speech."
            )
    }

    internal fun voicesForSession(sessionId: String): List<SpeechVoice> = lock.withLock {
        serverSessions[sessionId]?.voices.orEmpty()
    }

    internal fun defaultsForSession(sessionId: String): SpeechDefaultSettings = lock.withLock {
        serverSessions[sessionId]?.defaults ?: SpeechDefaultSettings()
    }

    internal fun clear() {
        lock.withLock {
            serverSessions.clear()
            for (c in clientStates) {
                c.listenerDisposable?.dispose()
            }
            clientStates.clear()
        }
    }

    companion object {
        private val logger = NullLogger("genericui:text2speech:remote")

        private fun defaultUnsupportedCapabilities(
            session: RemoteServerSessionBridge
        ): Text2SpeechCapabilities {
            val remoteId = "remote(${session.clientCapabilities.backendTarget.id})"
            val clientDeclared =
                Text2SpeechRemoteExtension.EXTENSION_KEY in session.clientCapabilities.supportedExtensions
            val reason = if (clientDeclared) {
                "Remote client backend '${session.clientCapabilities.backendTarget.id}' does not support text-to-speech."
            } else {
                "Connected remote client does not have ':extensions:media:text2speech:remote' installed."
            }
            return Text2SpeechCapabilities(
                isSupported = false,
                backendId = remoteId,
                unavailableReason = reason
            )
        }
    }
}
