package com.nexustools.genericui.ext.media.audio

/**
 * Entrypoint for creating and managing low-latency [AudioOutputStream] instances.
 */
object AudioOutputStreams {
    fun create(config: AudioOutputConfig = AudioOutputConfig()): AudioOutputStream =
        createPlatformAudioOutputStream(config)

    fun isSupported(): Boolean = isPlatformAudioOutputSupported()

    fun resumeFromUserGesture(stream: AudioOutputStream? = null) {
        resumePlatformAudioOutputFromUserGesture(stream)
    }
}
