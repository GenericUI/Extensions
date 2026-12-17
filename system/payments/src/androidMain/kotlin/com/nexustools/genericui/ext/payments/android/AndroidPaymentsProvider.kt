package com.nexustools.genericui.ext.payments.android

import com.nexustools.genericui.ext.payments.PaymentDetailsInit
import com.nexustools.genericui.ext.payments.PaymentMethodData
import com.nexustools.genericui.ext.payments.PaymentOptions
import com.nexustools.genericui.ext.payments.PaymentProvider
import com.nexustools.genericui.ext.payments.PaymentResponse
import com.nexustools.genericui.ext.payments.PaymentsUnsupportedException

/**
 * Android (`androidMain`) default [PaymentProvider]. Native Google Pay / Play Billing
 * activity-result orchestration is not wired in this runtime, so [isSupported] reports `false`
 * unless the application registers a custom `PaymentHandler` on `PaymentRequestManager`.
 */
internal class AndroidPaymentsProvider : PaymentProvider {
    override val backendId: String = "android-googlepay-billing"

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
            message = "Android Google Pay / Play Billing UI approval is unavailable; register a PaymentHandler to present a custom sheet."
        )
    }
}
