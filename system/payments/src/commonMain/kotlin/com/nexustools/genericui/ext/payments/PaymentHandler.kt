package com.nexustools.genericui.ext.payments

/**
 * Application-provided handler presenting a native payment confirmation sheet or checkout UI.
 */
fun interface PaymentHandler {
    suspend fun handlePaymentRequest(
        requestId: String,
        methodData: List<PaymentMethodData>,
        details: PaymentDetailsInit,
        options: PaymentOptions
    ): PaymentResponse

    fun canMakePayment(methodData: List<PaymentMethodData>): Boolean = true

    suspend fun completePayment(requestId: String, status: PaymentCompleteStatus) {}

    suspend fun abortPayment(requestId: String) {}
}
