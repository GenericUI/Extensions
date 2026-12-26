package com.nexustools.genericui.ext.media.audio

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

internal actual fun createPlatformAudioOutputStream(config: AudioOutputConfig): AudioOutputStream {
    if (!LinuxAudioOutputStream.hasAnyAudioLibrary()) {
        throw UnsupportedBackendCapabilityException(
            capability = "audio.output",
            backendName = "Linux",
            message = "Neither libasound.so.2 nor libpulse-simple.so.0 is available on this Linux host."
        )
    }
    return LinuxAudioOutputStream(config)
}

internal actual fun isPlatformAudioOutputSupported(): Boolean =
    LinuxAudioOutputStream.hasAnyAudioLibrary()

internal actual fun resumePlatformAudioOutputFromUserGesture(stream: AudioOutputStream?) = Unit
