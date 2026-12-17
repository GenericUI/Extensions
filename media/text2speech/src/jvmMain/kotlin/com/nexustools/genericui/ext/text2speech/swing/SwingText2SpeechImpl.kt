package com.nexustools.genericui.ext.text2speech.swing

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechException
import com.nexustools.genericui.ext.text2speech.Text2SpeechListener
import com.nexustools.genericui.ext.text2speech.Text2SpeechNativeImpl
import com.nexustools.genericui.ext.text2speech.Text2SpeechStateSupport
import com.nexustools.genericui.ext.text2speech.Text2SpeechUnsupportedException
import com.nexustools.genericui.threading.GenericUiThreading

private val catchLogger = NullLogger("genericui:text2speech")

/**
 * JVM Swing implementation of [Text2SpeechNativeImpl] delegating to the active host OS
 * [SwingHostTtsDriver] ([JvmWindowsSapiDriver], [JvmMacosSayDriver], or [JvmLinuxEspeakDriver]).
 */
internal class SwingText2SpeechImpl(
    private val driver: SwingHostTtsDriver? = detectHostDriver()
) : Text2SpeechNativeImpl {

    private val state = Text2SpeechStateSupport()

    override val capabilities: Text2SpeechCapabilities
        get() = driver?.capabilities ?: Text2SpeechCapabilities(
            isSupported = false,
            backendId = "swing-unsupported",
            obeysSystemDefaults = true,
            unavailableReason = "No supported host TTS driver found for OS '${System.getProperty("os.name")}'."
        )

    override val status: SpeechStatus
        get() = if (!capabilities.isSupported) SpeechStatus.UNSUPPORTED else state.status

    override val isDisposed: Boolean
        get() = state.isDisposed

    init {
        if (!capabilities.isSupported) {
            state.setStatus(SpeechStatus.UNSUPPORTED)
        }
    }

    override fun setListener(listener: Text2SpeechListener?) {
        state.setListener(listener)
    }

    override fun speak(utteranceId: String, text: String, options: SpeechOptions) {
        val activeDriver = requireDriver()
        activeDriver.speak(utteranceId, text, options) { event ->
            GenericUiThreading.runOnLogic {
                state.emitNativeEvent(event)
            }
        }
    }

    override fun cancelUtterance(utteranceId: String) {
        requireDriver().cancelUtterance(utteranceId)
    }

    override fun pause() {
        val activeDriver = requireDriver()
        if (!activeDriver.capabilities.supportsPauseResume) {
            throw Text2SpeechUnsupportedException(
                capability = "text2speech.pause",
                backendName = activeDriver.backendId,
                message = "Pause/resume is not supported on '${activeDriver.backendId}'."
            )
        }
        activeDriver.pause()
    }

    override fun resume() {
        val activeDriver = requireDriver()
        if (!activeDriver.capabilities.supportsPauseResume) {
            throw Text2SpeechUnsupportedException(
                capability = "text2speech.resume",
                backendName = activeDriver.backendId,
                message = "Pause/resume is not supported on '${activeDriver.backendId}'."
            )
        }
        activeDriver.resume()
    }

    override fun stop() {
        requireDriver().stop()
    }

    override fun listVoices(): List<SpeechVoice> = requireDriver().listVoices()

    override fun defaultVoice(): SpeechVoice? = requireDriver().defaultVoice()

    override fun defaultSettings(): SpeechDefaultSettings = requireDriver().defaultSettings()

    override fun dispose() {
        if (state.isDisposed) return
        try {
            driver?.dispose()
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        }
        state.markDisposed()
    }

    private fun requireDriver(): SwingHostTtsDriver {
        Text2SpeechStateSupport.ensureSupported(capabilities)
        if (state.isDisposed) {
            throw Text2SpeechException("SwingText2SpeechImpl has been disposed.", Text2SpeechErrorCode.DISPOSED)
        }
        return driver!!
    }

    companion object {
        internal fun detectHostDriver(): SwingHostTtsDriver? {
            val osName = System.getProperty("os.name").orEmpty().lowercase()
            return when {
                "win" in osName -> JvmWindowsSapiDriver()
                "mac" in osName || "darwin" in osName -> JvmMacosSayDriver()
                "nux" in osName || "nix" in osName || "aix" in osName -> JvmLinuxEspeakDriver()
                else -> null
            }
        }
    }
}
