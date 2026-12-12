package com.nexustools.genericui.ext.xr

import com.nexustools.genericui.ext.xr.ios.IosXrProvider

actual object XrProviderFactory {
    actual fun createDefaultProvider(): XrProvider = IosXrProvider()
}
