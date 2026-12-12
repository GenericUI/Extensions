package com.nexustools.genericui.ext.text2speech.remote

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.remote.RemoteExtension
import com.nexustools.genericui.ext.remote.peer.RemoteNativeFactory
import com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.text2speech.Text2SpeechEngine
import com.nexustools.genericui.ext.text2speech.Text2SpeechRegistry
import kotlin.concurrent.Volatile

/**
 * Companion installer registering [Text2SpeechRemoteProxyHandler] with `:extensions:ui:remote` and
 * wiring [Text2SpeechRegistry] so remote sessions automatically synthesize speech using the
 * connected client's native text-to-speech implementation and default settings.
 */
object Text2SpeechRemoteExtension {
    const val EXTENSION_KEY: String = "text2speech"
    const val SERVICE_ID: String = "text2speech_service"

    @Volatile
    private var installed: Boolean = false

    private val sharedHandler = Text2SpeechRemoteProxyHandler()

    fun install() {
        RemoteExtension.install()
        RemoteComponentRegistry.registerHandler(sharedHandler)
        if (!installed) {
            Text2SpeechRegistry.registerDriverFactory { previous ->
                {
                    val activeFactory = GenericUI.activeFactory
                    if (activeFactory is RemoteNativeFactory) {
                        RemoteText2SpeechDriver(activeFactory.session, sharedHandler)
                    } else {
                        previous()
                    }
                }
            }
            installed = true
        }
    }

    fun isInstalled(): Boolean = installed

    fun createEngineForSession(session: RemoteServerSessionBridge): Text2SpeechEngine =
        Text2SpeechRegistry.createEngine(RemoteText2SpeechDriver(session, sharedHandler))

    internal fun resetForTests() {
        installed = false
        sharedHandler.clear()
        RemoteComponentRegistry.unregisterByKey(EXTENSION_KEY)
        Text2SpeechRegistry.resetAll()
    }
}
