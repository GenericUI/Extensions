package com.nexustools.genericui.ext.xr

import com.nexustools.genericui.ext.xr.linux.LinuxOpenXrProvider

actual object XrProviderFactory {
    actual fun createDefaultProvider(): XrProvider = LinuxOpenXrProvider()
}
