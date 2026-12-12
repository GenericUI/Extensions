package com.nexustools.genericui.ext.text2speech

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.text2speech.windows.WindowsText2SpeechImpl

internal actual fun defaultPlatformText2SpeechFactory(): (() -> Text2SpeechNativeImpl)? = {
    if (GenericUI.activeFactory?.backendTarget == BackendTarget.Curses) {
        UnsupportedText2SpeechNativeImpl(
            backendId = "curses",
            reason = "Terminal Curses backend does not support audio text-to-speech."
        )
    } else {
        WindowsText2SpeechImpl()
    }
}
