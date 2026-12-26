@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.capture

import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionDefaultToSpeaker
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.setActive

internal actual fun activateAppleAudioCaptureSession() {
    val session = AVAudioSession.sharedInstance()
    session.setCategory(
        AVAudioSessionCategoryPlayAndRecord,
        withOptions = AVAudioSessionCategoryOptionDefaultToSpeaker,
        error = null
    )
    session.setActive(true, error = null)
}
