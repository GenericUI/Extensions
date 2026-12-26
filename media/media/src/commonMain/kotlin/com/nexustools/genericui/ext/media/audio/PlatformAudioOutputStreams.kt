package com.nexustools.genericui.ext.media.audio

internal expect fun createPlatformAudioOutputStream(config: AudioOutputConfig): AudioOutputStream

internal expect fun isPlatformAudioOutputSupported(): Boolean

internal expect fun resumePlatformAudioOutputFromUserGesture(stream: AudioOutputStream?)
