package com.nexustools.genericui.ext.text2speech

import com.nexustools.genericui.ext.text2speech.spi.Text2SpeechDriver

/**
 * Internal platform bridge implemented by each target-specific text-to-speech backend.
 */
internal interface Text2SpeechNativeImpl : Text2SpeechDriver
