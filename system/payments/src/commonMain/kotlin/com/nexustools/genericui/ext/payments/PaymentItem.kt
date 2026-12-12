package com.nexustools.genericui.ext.payments

/**
 * Line item (`PaymentItem`) displayed in a payment sheet summary.
 */
data class PaymentItem(
    val label: String,
    val amount: PaymentCurrencyAmount,
    val pending: Boolean = false
) {
    fun validate(backendName: String = "payments", allowNegative: Boolean = true) {
        amount.validate(backendName = backendName, allowNegative = allowNegative)
    }
}
