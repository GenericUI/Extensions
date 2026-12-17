package com.nexustools.genericui.ext.speech2text.jvm

import com.nexustools.genericui.ext.speech2text.Speech2TextEventSupport
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * JVM Linux host driver for speech-to-text.
 *
 * Linux hosts do not expose a standard OS speech recognition system library; reports
 * [isSupported] = `false` and fails cleanly with [SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED]
 * without shell-outs.
 */
internal class JvmLinuxSpeech2TextDriver : JvmHostSpeech2TextDriver {

    override val backendId: String = "jvm-linux-native"

    private val lock = KNodePlatformLock()
    private var disposed: Boolean = false

    override val isSupported: Boolean = false

    override val unavailableReason: String =
        "No standard native Linux system speech-to-text library is available on this platform."

    override fun supportedLanguages(): List<String> = emptyList()

    override fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        val reason = lock.withLock {
            if (disposed) "JvmLinuxSpeech2TextDriver has been disposed." else unavailableReason
        }
        GenericUiThreading.runOnLogic {
            Speech2TextEventSupport.emitErrorAndEnd(
                listener = listener,
                errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                errorMessage = reason
            )
        }
    }

    override fun stop(sessionId: String) = Unit

    override fun abort(sessionId: String) = Unit

    override fun dispose() {
        lock.withLock {
            disposed = true
        }
    }
}
