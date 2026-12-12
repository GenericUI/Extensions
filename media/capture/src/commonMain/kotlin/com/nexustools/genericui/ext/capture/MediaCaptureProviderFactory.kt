package com.nexustools.genericui.ext.capture

/**
 * Per-platform factory creating the native [MediaCaptureProvider] for the active GenericUI target.
 */
expect object MediaCaptureProviderFactory {
    fun createProvider(): MediaCaptureProvider
}
