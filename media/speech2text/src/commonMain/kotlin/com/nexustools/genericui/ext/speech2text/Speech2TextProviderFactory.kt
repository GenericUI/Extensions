package com.nexustools.genericui.ext.speech2text

/**
 * Platform factory creating the native [Speech2TextProvider] for the active GenericUI target.
 */
expect object Speech2TextProviderFactory {
    fun createProvider(): Speech2TextProvider
}
