package com.nexustools.genericui.ext.xr

import com.nexustools.genericui.ext.xr.web.WebXrProvider

actual object XrProviderFactory {
    actual fun createDefaultProvider(): XrProvider = WebXrProvider()
}
