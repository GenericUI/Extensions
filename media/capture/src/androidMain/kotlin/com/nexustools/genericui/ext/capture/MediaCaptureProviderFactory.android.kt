package com.nexustools.genericui.ext.capture

actual object MediaCaptureProviderFactory {
    actual fun createProvider(): MediaCaptureProvider = AndroidMediaCaptureProvider()
}
