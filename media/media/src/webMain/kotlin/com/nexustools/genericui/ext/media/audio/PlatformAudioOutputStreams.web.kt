package com.nexustools.genericui.ext.media.audio

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

internal actual fun createPlatformAudioOutputStream(config: AudioOutputConfig): AudioOutputStream {
    if (!WebAudioOutputInterop.isAudioWorkletOutputSupported()) {
        throw UnsupportedBackendCapabilityException(
            capability = "audio.output",
            backendName = "Web",
            message = "Web Audio AudioContext / AudioWorkletNode is unavailable in this environment."
        )
    }
    return WebAudioOutputStream(config)
}

internal actual fun isPlatformAudioOutputSupported(): Boolean =
    WebAudioOutputInterop.isAudioWorkletOutputSupported()

internal actual fun resumePlatformAudioOutputFromUserGesture(stream: AudioOutputStream?) {
    val id = (stream as? WebAudioOutputStream)?.streamId
    WebAudioOutputInterop.resumeAudioContext(id)
}
