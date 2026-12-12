package com.nexustools.genericui.ext.text2speech

/**
 * Resolves the built-in [Text2SpeechNativeImpl] factory for the active target platform.
 */
internal expect fun defaultPlatformText2SpeechFactory(): (() -> Text2SpeechNativeImpl)?
