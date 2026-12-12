package com.nexustools.genericui.ext.text2speech

import com.nexustools.genericui.ext.text2speech.spi.Text2SpeechDriver

/**
 * Registry that supplies the active platform's or companion extension's [Text2SpeechDriver] factory.
 */
object Text2SpeechRegistry {
    private var platformFactory: (() -> Text2SpeechNativeImpl)? = defaultPlatformText2SpeechFactory()
    private var driverWrapper: ((() -> Text2SpeechDriver) -> () -> Text2SpeechDriver)? = null

    internal var factory: (() -> Text2SpeechNativeImpl)?
        get() = platformFactory
        set(value) {
            platformFactory = value
        }

    fun registerDriverFactory(
        wrapper: (previousFactory: () -> Text2SpeechDriver) -> () -> Text2SpeechDriver
    ) {
        val priorWrapper = driverWrapper
        driverWrapper = { baseFactory ->
            val priorFactory: () -> Text2SpeechDriver = if (priorWrapper != null) {
                priorWrapper(baseFactory)
            } else {
                baseFactory
            }
            wrapper(priorFactory)
        }
        Text2Speech.resetDefaultEngine()
    }

    fun clearDriverWrapper() {
        driverWrapper = null
        Text2Speech.resetDefaultEngine()
    }

    fun resetToPlatformDefault() {
        platformFactory = defaultPlatformText2SpeechFactory()
        Text2Speech.resetDefaultEngine()
    }

    fun resetAll() {
        driverWrapper = null
        platformFactory = defaultPlatformText2SpeechFactory()
        Text2Speech.resetDefaultEngine()
    }

    internal fun createPlatformNativeImpl(): Text2SpeechNativeImpl =
        platformFactory?.invoke() ?: UnsupportedText2SpeechNativeImpl(
            backendId = "unregistered",
            reason = "No Text2SpeechNativeImpl factory registered for the active platform."
        )

    internal fun createNativeImpl(): Text2SpeechNativeImpl {
        val wrapper = driverWrapper ?: return createPlatformNativeImpl()
        val wrappedDriver = wrapper { createPlatformNativeImpl() }.invoke()
        return (wrappedDriver as? Text2SpeechNativeImpl) ?: DriverNativeAdapter(wrappedDriver)
    }

    fun createEngine(driver: Text2SpeechDriver): Text2SpeechEngine {
        val native = (driver as? Text2SpeechNativeImpl) ?: DriverNativeAdapter(driver)
        return Text2SpeechEngine(nativeImpl = native)
    }

    private class DriverNativeAdapter(
        private val delegate: Text2SpeechDriver
    ) : Text2SpeechNativeImpl {
        override val capabilities: Text2SpeechCapabilities get() = delegate.capabilities
        override val status: SpeechStatus get() = delegate.status
        override val isDisposed: Boolean get() = delegate.isDisposed
        override fun setListener(listener: Text2SpeechListener?) = delegate.setListener(listener)
        override fun speak(utteranceId: String, text: String, options: SpeechOptions) =
            delegate.speak(utteranceId, text, options)
        override fun cancelUtterance(utteranceId: String) = delegate.cancelUtterance(utteranceId)
        override fun pause() = delegate.pause()
        override fun resume() = delegate.resume()
        override fun stop() = delegate.stop()
        override fun listVoices(): List<SpeechVoice> = delegate.listVoices()
        override fun defaultVoice(): SpeechVoice? = delegate.defaultVoice()
        override fun defaultSettings(): SpeechDefaultSettings = delegate.defaultSettings()
        override fun dispose() = delegate.dispose()
    }
}
