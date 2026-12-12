package com.nexustools.genericui.ext.xr

/**
 * Resolves the default [XrProvider] implementation for the active platform target.
 */
expect object XrProviderFactory {
    fun createDefaultProvider(): XrProvider
}
