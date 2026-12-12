package com.nexustools.genericui.ext.payments

/**
 * Desktop (`jvmMain`, `mingwMain`, `linuxMain`) fallback [PaymentProvider].
 *
 * Desktop platforms without a browser Payment Handler or registered host confirmation sheet
 * (via [PaymentsExtension.registerPaymentHandler]) honestly report `canMakePayment() == false`
 * and fail [show] with [PaymentsUnsupportedException.NOT_SUPPORTED_ERROR].
 */
internal class DesktopPaymentsProvider(
    override val backendId: String = "desktop-payments"
) : PaymentProvider {
    override val isSupported: Boolean = false

    override suspend fun canMakePayment(methodData: List<PaymentMethodData>): Boolean = false

    override suspend fun show(
        requestId: String,
        methodData: List<PaymentMethodData>,
        details: PaymentDetailsInit,
        options: PaymentOptions
    ): PaymentResponse {
        throw PaymentsUnsupportedException(
            errorName = PaymentsUnsupportedException.NOT_SUPPORTED_ERROR,
            backendName = backendId,
            message = "No native payment sheet or PaymentHandler is registered on '$backendId'."
        )
    }
}
