package com.nexustools.genericui.ext.payments

/**
 * Payer and shipping collection preferences (`PaymentOptions`) for a payment request.
 */
data class PaymentOptions(
    val requestPayerName: Boolean = false,
    val requestPayerEmail: Boolean = false,
    val requestPayerPhone: Boolean = false,
    val requestShipping: Boolean = false,
    val shippingType: String = "shipping"
) {
    fun validate(backendName: String = "payments") {
        if (shippingType !in VALID_SHIPPING_TYPES) {
            throw PaymentsUnsupportedException(
                errorName = PaymentsUnsupportedException.TYPE_ERROR,
                backendName = backendName,
                message = "Invalid shippingType '$shippingType'. Expected 'shipping', 'delivery', or 'pickup'."
            )
        }
    }

    private companion object {
        val VALID_SHIPPING_TYPES = setOf("shipping", "delivery", "pickup")
    }
}
