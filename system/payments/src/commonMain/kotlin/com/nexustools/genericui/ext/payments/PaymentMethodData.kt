package com.nexustools.genericui.ext.payments

/**
 * Accepted payment method identifier and configuration (`PaymentMethodData`).
 */
data class PaymentMethodData(
    val supportedMethods: String,
    val data: Map<String, Any?> = emptyMap()
) {
    fun validate(backendName: String = "payments") {
        if (supportedMethods.isBlank()) {
            throw PaymentsUnsupportedException(
                errorName = PaymentsUnsupportedException.RANGE_ERROR,
                backendName = backendName,
                message = "PaymentMethodData.supportedMethods must not be blank."
            )
        }
    }
}
