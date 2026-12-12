package com.nexustools.genericui.ext.payments

import com.nexustools.genericui.ext.payments.apple.ApplePaymentsProvider

actual object PaymentProviderFactory {
    actual fun createDefaultProvider(): PaymentProvider = ApplePaymentsProvider()
}
