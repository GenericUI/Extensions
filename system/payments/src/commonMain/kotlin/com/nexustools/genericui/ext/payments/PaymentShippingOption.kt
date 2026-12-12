package com.nexustools.genericui.ext.payments

/**
 * Shipping option (`PaymentShippingOption`) selectable by the user in a payment sheet.
 */
data class PaymentShippingOption(
    val id: String,
    val label: String,
    val amount: PaymentCurrencyAmount,
    val selected: Boolean = false
) {
    fun validate(backendName: String = "payments") {
        if (id.isEmpty()) {
            throw PaymentsUnsupportedException(
                errorName = PaymentsUnsupportedException.TYPE_ERROR,
                backendName = backendName,
                message = "PaymentShippingOption.id must not be empty."
            )
        }
        amount.validate(backendName = backendName, allowNegative = false)
    }
}
