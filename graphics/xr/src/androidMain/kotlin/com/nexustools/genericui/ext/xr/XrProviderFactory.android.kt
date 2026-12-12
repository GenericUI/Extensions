package com.nexustools.genericui.ext.xr

import com.nexustools.genericui.ext.xr.android.AndroidXrProvider

actual object XrProviderFactory {
    actual fun createDefaultProvider(): XrProvider = AndroidXrProvider()
}
