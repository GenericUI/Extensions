package com.nexustools.genericui.ext.payments

actual object PaymentProviderFactory {
    actual fun createDefaultProvider(): PaymentProvider =
        DesktopPaymentsProvider(backendId = "windows-desktop-payments")
}
