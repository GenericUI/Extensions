package com.nexustools.genericui.ext.xr

import com.nexustools.genericui.ext.xr.mingw.WindowsOpenXrProvider

actual object XrProviderFactory {
    actual fun createDefaultProvider(): XrProvider = WindowsOpenXrProvider()
}
