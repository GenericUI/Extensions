package com.nexustools.genericui.ext.speech2text.jvm

import com.nexustools.genericui.ext.speech2text.Speech2TextEventSupport
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.Speech2TextProvider
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode

/**
 * JVM desktop [Speech2TextProvider] delegating to [JvmWindowsSpeech2TextDriver],
 * [JvmMacosSpeech2TextDriver], or [JvmLinuxSpeech2TextDriver].
 */
internal class JvmSpeech2TextProvider(
    private val driver: JvmHostSpeech2TextDriver? = detectHostDriver()
) : Speech2TextProvider {

    override val backendId: String
        get() = driver?.backendId ?: "jvm-unsupported"

    override val isSupported: Boolean
        get() = driver?.isSupported == true

    override val unavailableReason: String?
        get() = if (driver == null) {
            "No supported host speech-to-text driver found for OS '${System.getProperty("os.name")}'."
        } else {
            driver.unavailableReason
        }

    override fun supportedLanguages(): List<String> = driver?.supportedLanguages().orEmpty()

    override fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        val active = driver
        if (active == null) {
            Speech2TextEventSupport.emitErrorAndEnd(
                listener = listener,
                errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                errorMessage = unavailableReason ?: "Speech recognition is unavailable on this JVM host."
            )
            return
        }
        active.start(sessionId, config, listener)
    }

    override fun stop(sessionId: String) {
        driver?.stop(sessionId)
    }

    override fun abort(sessionId: String) {
        driver?.abort(sessionId)
    }

    override fun dispose() {
        driver?.dispose()
    }

    companion object {
        internal fun detectHostDriver(): JvmHostSpeech2TextDriver? {
            val osName = System.getProperty("os.name").orEmpty().lowercase()
            return when {
                "mac" in osName || "darwin" in osName -> JvmMacosSpeech2TextDriver()
                "win" in osName -> JvmWindowsSpeech2TextDriver()
                "nux" in osName || "nix" in osName || "aix" in osName -> JvmLinuxSpeech2TextDriver()
                else -> null
            }
        }
    }
}
