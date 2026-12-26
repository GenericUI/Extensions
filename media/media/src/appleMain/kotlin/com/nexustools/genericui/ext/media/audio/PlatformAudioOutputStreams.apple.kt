package com.nexustools.genericui.ext.media.audio

internal actual fun createPlatformAudioOutputStream(config: AudioOutputConfig): AudioOutputStream =
    AppleAudioOutputStream(config)

internal actual fun isPlatformAudioOutputSupported(): Boolean = true

internal actual fun resumePlatformAudioOutputFromUserGesture(stream: AudioOutputStream?) = Unit
