package com.nexustools.genericui.ext.text2speech.remote

import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent
import com.nexustools.genericui.ext.text2speech.Text2SpeechEventType
import com.nexustools.genericui.ext.text2speech.Text2SpeechListener
import com.nexustools.genericui.ext.text2speech.Text2SpeechUnsupportedException
import com.nexustools.genericui.ext.text2speech.spi.Text2SpeechDriver
import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock

/**
 * Server-side [Text2SpeechDriver] forwarding synthesis calls to the connected remote client over
 * `:extensions:ui:remote` and reflecting the client's runtime [Text2SpeechCapabilities].
 */
internal class RemoteText2SpeechDriver(
    private val session: RemoteServerSessionBridge,
    private val proxyHandler: Text2SpeechRemoteProxyHandler
) : Text2SpeechDriver {

    private val lock = KNodeMutableDriverLock()
    private var listener: Text2SpeechListener? = null
    private var currentStatus: SpeechStatus = SpeechStatus.IDLE
    private var disposed: Boolean = false

    init {
        proxyHandler.bindServerDriver(session.sessionId, this)
    }

    override val capabilities: Text2SpeechCapabilities
        get() = proxyHandler.capabilitiesForSession(session.sessionId)

    override val status: SpeechStatus
        get() {
            if (isDisposed) return SpeechStatus.IDLE
            if (!capabilities.isSupported) return SpeechStatus.UNSUPPORTED
            return lock.withLock { currentStatus }
        }

    override val isDisposed: Boolean
        get() = lock.withLock { disposed }

    override fun setListener(listener: Text2SpeechListener?) {
        lock.withLock {
            this.listener = listener
        }
    }

    override fun speak(utteranceId: String, text: String, options: SpeechOptions) {
        ensureSupported()
        lock.withLock { currentStatus = SpeechStatus.SPEAKING }
        session.emitExtensionCommand(
            extensionKey = Text2SpeechRemoteExtension.EXTENSION_KEY,
            componentId = Text2SpeechRemoteExtension.SERVICE_ID,
            payload = Text2SpeechRemoteCodec.encodeSpeak(utteranceId, text, options)
        )
    }

    override fun cancelUtterance(utteranceId: String) {
        ensureSupported()
        session.emitExtensionCommand(
            extensionKey = Text2SpeechRemoteExtension.EXTENSION_KEY,
            componentId = Text2SpeechRemoteExtension.SERVICE_ID,
            payload = Text2SpeechRemoteCodec.encodeCancelUtterance(utteranceId)
        )
    }

    override fun pause() {
        val caps = ensureSupported()
        if (!caps.supportsPauseResume) {
            throw Text2SpeechUnsupportedException(
                capability = "text2speech.pause",
                backendName = caps.backendId,
                message = "Pause/resume is not supported on remote backend '${caps.backendId}'."
            )
        }
        session.emitExtensionCommand(
            extensionKey = Text2SpeechRemoteExtension.EXTENSION_KEY,
            componentId = Text2SpeechRemoteExtension.SERVICE_ID,
            payload = Text2SpeechRemoteCodec.encodeSimple(Text2SpeechRemoteCommandOp.PAUSE)
        )
    }

    override fun resume() {
        val caps = ensureSupported()
        if (!caps.supportsPauseResume) {
            throw Text2SpeechUnsupportedException(
                capability = "text2speech.resume",
                backendName = caps.backendId,
                message = "Pause/resume is not supported on remote backend '${caps.backendId}'."
            )
        }
        session.emitExtensionCommand(
            extensionKey = Text2SpeechRemoteExtension.EXTENSION_KEY,
            componentId = Text2SpeechRemoteExtension.SERVICE_ID,
            payload = Text2SpeechRemoteCodec.encodeSimple(Text2SpeechRemoteCommandOp.RESUME)
        )
    }

    override fun stop() {
        ensureSupported()
        lock.withLock { currentStatus = SpeechStatus.IDLE }
        session.emitExtensionCommand(
            extensionKey = Text2SpeechRemoteExtension.EXTENSION_KEY,
            componentId = Text2SpeechRemoteExtension.SERVICE_ID,
            payload = Text2SpeechRemoteCodec.encodeSimple(Text2SpeechRemoteCommandOp.STOP)
        )
    }

    override fun listVoices(): List<SpeechVoice> {
        ensureSupported()
        return proxyHandler.voicesForSession(session.sessionId)
    }

    override fun defaultVoice(): SpeechVoice? {
        ensureSupported()
        val voices = proxyHandler.voicesForSession(session.sessionId)
        val defaultId = proxyHandler.defaultsForSession(session.sessionId).defaultVoiceId
        return voices.firstOrNull { it.isDefault }
            ?: defaultId?.let { id -> voices.firstOrNull { it.id == id } }
    }

    override fun defaultSettings(): SpeechDefaultSettings {
        ensureSupported()
        return proxyHandler.defaultsForSession(session.sessionId)
    }

    internal fun onRemoteEvent(event: Text2SpeechEvent) {
        val target = lock.withLock {
            if (disposed) return
            currentStatus = when (event.type) {
                Text2SpeechEventType.STARTED,
                Text2SpeechEventType.RESUMED -> SpeechStatus.SPEAKING
                Text2SpeechEventType.PAUSED -> SpeechStatus.PAUSED
                Text2SpeechEventType.COMPLETED,
                Text2SpeechEventType.CANCELLED -> SpeechStatus.IDLE
                Text2SpeechEventType.ERROR -> SpeechStatus.ERROR
                Text2SpeechEventType.STATUS_CHANGED -> event.status
                Text2SpeechEventType.BOUNDARY -> currentStatus
            }
            listener
        }
        target?.onText2SpeechEvent(event)
    }

    internal fun onRemoteError(utteranceId: String?, code: Text2SpeechErrorCode, message: String) {
        onRemoteEvent(
            Text2SpeechEvent(
                type = Text2SpeechEventType.ERROR,
                utteranceId = utteranceId,
                status = SpeechStatus.ERROR,
                errorCode = code,
                errorMessage = message
            )
        )
    }

    private fun ensureSupported(): Text2SpeechCapabilities {
        val caps = capabilities
        if (!caps.isSupported) {
            throw Text2SpeechUnsupportedException(
                capability = "text2speech",
                backendName = caps.backendId,
                message = caps.unavailableReason
                    ?: "Remote client backend '${caps.backendId}' does not support text-to-speech."
            )
        }
        return caps
    }

    override fun dispose() {
        val shouldDispose = lock.withLock {
            if (disposed) false else {
                disposed = true
                listener = null
                true
            }
        }
        if (shouldDispose) {
            proxyHandler.unbindServerDriver(session.sessionId, this)
        }
    }

    private class KNodeMutableDriverLock {
        private val delegate = PlatformReentrantLock()
        inline fun <T> withLock(block: () -> T): T = delegate.withLock(block)
    }
}
