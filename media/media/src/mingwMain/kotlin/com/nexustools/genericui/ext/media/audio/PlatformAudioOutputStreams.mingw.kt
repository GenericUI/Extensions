package com.nexustools.genericui.ext.media.audio

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

internal actual fun createPlatformAudioOutputStream(config: AudioOutputConfig): AudioOutputStream {
    if (!MingwAudioOutputStream.hasWaveOutDevices()) {
        throw UnsupportedBackendCapabilityException(
            capability = "audio.output",
            backendName = "Windows",
            message = "No WinMM audio output devices are available."
        )
    }
    return MingwAudioOutputStream(config)
}

internal actual fun isPlatformAudioOutputSupported(): Boolean =
    MingwAudioOutputStream.hasWaveOutDevices()

internal actual fun resumePlatformAudioOutputFromUserGesture(stream: AudioOutputStream?) = Unit
