@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.audio

import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.setActive

internal actual fun activateAppleAudioOutputSession() {
    val session = AVAudioSession.sharedInstance()
    val currentCategory = session.category
    if (currentCategory != AVAudioSessionCategoryPlayAndRecord) {
        session.setCategory(AVAudioSessionCategoryPlayback, error = null)
    }
    session.setActive(true, error = null)
}
