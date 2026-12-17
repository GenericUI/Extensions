package com.nexustools.genericui.ext.speech2text.linux

import com.nexustools.genericui.ext.speech2text.Speech2TextEventSupport
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.Speech2TextProvider
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Linux native (`linuxX64` & `linuxArm64`) [Speech2TextProvider].
 *
 * Linux does not provide a standard native OS speech-to-text system service or shared library;
 * reports [isSupported] = `false` and fails cleanly without spawning external CLI binaries.
 */
internal class LinuxSpeech2TextProvider : Speech2TextProvider {

    override val backendId: String = "linux-native"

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
            if (disposed) "LinuxSpeech2TextProvider has been disposed." else unavailableReason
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
