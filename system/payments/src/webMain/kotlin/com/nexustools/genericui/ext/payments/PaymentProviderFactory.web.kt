package com.nexustools.genericui.ext.payments

import com.nexustools.genericui.ext.payments.web.WebPaymentsProvider

actual object PaymentProviderFactory {
    actual fun createDefaultProvider(): PaymentProvider = WebPaymentsProvider()
}
