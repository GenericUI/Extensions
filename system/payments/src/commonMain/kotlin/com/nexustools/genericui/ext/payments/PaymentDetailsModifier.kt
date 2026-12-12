package com.nexustools.genericui.ext.payments

/**
 * Method-specific overrides (`PaymentDetailsModifier`) applied when a payment method matches.
 */
data class PaymentDetailsModifier(
    val supportedMethods: String,
    val total: PaymentItem? = null,
    val additionalDisplayItems: List<PaymentItem> = emptyList(),
    val data: Map<String, Any?> = emptyMap()
) {
    fun validate(backendName: String = "payments") {
        if (supportedMethods.isBlank()) {
            throw PaymentsUnsupportedException(
                errorName = PaymentsUnsupportedException.RANGE_ERROR,
                backendName = backendName,
                message = "PaymentDetailsModifier.supportedMethods must not be blank."
            )
        }
        total?.validate(backendName = backendName, allowNegative = false)
        for (item in additionalDisplayItems) {
            item.validate(backendName = backendName, allowNegative = true)
        }
    }
}
