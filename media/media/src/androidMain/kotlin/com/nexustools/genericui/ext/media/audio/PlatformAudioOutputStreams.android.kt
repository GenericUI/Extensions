package com.nexustools.genericui.ext.media.audio

import android.media.AudioFormat
import android.media.AudioTrack
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

internal actual fun createPlatformAudioOutputStream(config: AudioOutputConfig): AudioOutputStream {
    val mask = AndroidAudioOutputStream.resolveChannelMask(config.channels)
    val minBytes = AudioTrack.getMinBufferSize(config.sampleRate, mask, AudioFormat.ENCODING_PCM_FLOAT)
    if (minBytes <= 0) {
        throw UnsupportedBackendCapabilityException(
            capability = "audio.output",
            backendName = "Android",
            message = "Android AudioTrack does not support $config (minBytes=$minBytes)."
        )
    }
    return AndroidAudioOutputStream(config)
}

internal actual fun isPlatformAudioOutputSupported(): Boolean =
    AndroidAudioOutputStream.isSupported()

internal actual fun resumePlatformAudioOutputFromUserGesture(stream: AudioOutputStream?) = Unit
