package com.nexustools.genericui.ext.speech2text

import com.nexustools.genericui.ext.speech2text.linux.LinuxSpeech2TextProvider

/**
 * Linux native (`linuxX64` / `linuxArm64`) [Speech2TextProviderFactory] probing offline CLI
 * speech recognition engines (`vosk-transcriber`, `pocketsphinx_continuous`, `pocketsphinx`,
 * `whisper-cli`) and audio capture tools.
 */
actual object Speech2TextProviderFactory {
    actual fun createProvider(): Speech2TextProvider = LinuxSpeech2TextProvider()
}
