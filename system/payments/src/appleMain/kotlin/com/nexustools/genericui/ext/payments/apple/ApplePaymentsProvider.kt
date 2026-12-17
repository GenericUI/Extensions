package com.nexustools.genericui.ext.payments.apple

import com.nexustools.genericui.ext.payments.PaymentDetailsInit
import com.nexustools.genericui.ext.payments.PaymentMethodData
import com.nexustools.genericui.ext.payments.PaymentOptions
import com.nexustools.genericui.ext.payments.PaymentProvider
import com.nexustools.genericui.ext.payments.PaymentResponse
import com.nexustools.genericui.ext.payments.PaymentsUnsupportedException

/**
 * Apple (`macosArm64`, `iosArm64`, `iosSimulatorArm64`) default [PaymentProvider].
 * PassKit authorization UI (`PKPaymentAuthorizationControllerDelegate`) is not wired natively
 * here without merchant entitlements, so [isSupported] reports `false` unless a custom
 * `PaymentHandler` is registered on `PaymentRequestManager`.
 */
internal class ApplePaymentsProvider : PaymentProvider {
    override val backendId: String = "apple-passkit"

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
            message = "Native PassKit payment authorization UI is unavailable without a registered PaymentHandler."
        )
    }
}
