package com.nexustools.genericui.ext.payments

import com.nexustools.genericui.ext.payments.android.AndroidPaymentsProvider

actual object PaymentProviderFactory {
    actual fun createDefaultProvider(): PaymentProvider = AndroidPaymentsProvider()
}
