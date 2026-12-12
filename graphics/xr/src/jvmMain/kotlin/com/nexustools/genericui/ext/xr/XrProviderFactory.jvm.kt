package com.nexustools.genericui.ext.xr

import com.nexustools.genericui.ext.xr.jvm.JvmOpenXrProvider

actual object XrProviderFactory {
    actual fun createDefaultProvider(): XrProvider = JvmOpenXrProvider()
}
