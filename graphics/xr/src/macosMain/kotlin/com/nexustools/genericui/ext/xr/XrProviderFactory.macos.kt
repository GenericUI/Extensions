package com.nexustools.genericui.ext.xr

import com.nexustools.genericui.ext.xr.macos.MacosOpenXrProvider

actual object XrProviderFactory {
    actual fun createDefaultProvider(): XrProvider = MacosOpenXrProvider()
}
