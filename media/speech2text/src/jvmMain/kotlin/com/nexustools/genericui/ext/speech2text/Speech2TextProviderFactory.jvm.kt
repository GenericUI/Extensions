package com.nexustools.genericui.ext.speech2text

import com.nexustools.genericui.ext.speech2text.jvm.JvmSpeech2TextProvider

/**
 * JVM desktop [Speech2TextProviderFactory] selecting Windows SAPI5, macOS Speech, or Linux CLI
 * recognition drivers based on the host OS.
 */
actual object Speech2TextProviderFactory {
    actual fun createProvider(): Speech2TextProvider = JvmSpeech2TextProvider()
}
