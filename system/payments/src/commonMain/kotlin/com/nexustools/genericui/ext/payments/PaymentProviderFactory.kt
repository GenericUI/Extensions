package com.nexustools.genericui.ext.payments

/**
 * Resolves the native [PaymentProvider] implementation for the active platform target.
 */
expect object PaymentProviderFactory {
    fun createDefaultProvider(): PaymentProvider
}
