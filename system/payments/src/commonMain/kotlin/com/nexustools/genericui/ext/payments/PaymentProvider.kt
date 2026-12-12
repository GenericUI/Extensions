package com.nexustools.genericui.ext.payments

/**
 * Platform backend contract for Payment Request availability, sheet presentation, and settlement.
 */
interface PaymentProvider {
    val backendId: String
    val isSupported: Boolean

    suspend fun canMakePayment(methodData: List<PaymentMethodData>): Boolean

    suspend fun hasEnrolledInstrument(methodData: List<PaymentMethodData>): Boolean =
        canMakePayment(methodData)

    suspend fun show(
        requestId: String,
        methodData: List<PaymentMethodData>,
        details: PaymentDetailsInit,
        options: PaymentOptions
    ): PaymentResponse

    suspend fun complete(requestId: String, status: PaymentCompleteStatus) {}

    suspend fun abort(requestId: String) {}

    fun dispose() {}
}
