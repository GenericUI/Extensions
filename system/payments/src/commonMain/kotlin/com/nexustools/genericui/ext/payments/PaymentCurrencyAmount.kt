package com.nexustools.genericui.ext.payments

/**
 * Monetary currency and decimal amount (`PaymentCurrencyAmount`) per W3C Payment Request API.
 */
data class PaymentCurrencyAmount(
    val currency: String,
    val value: String
) {
    fun validate(backendName: String = "payments", allowNegative: Boolean = true) {
        val cur = currency.trim()
        if (cur.length != 3 || !cur.all { it in 'A'..'Z' || it in 'a'..'z' }) {
            throw PaymentsUnsupportedException(
                errorName = PaymentsUnsupportedException.RANGE_ERROR,
                backendName = backendName,
                message = "Invalid ISO 4217 currency code '$currency'."
            )
        }
        val v = value.trim()
        if (!AMOUNT_REGEX.matches(v)) {
            throw PaymentsUnsupportedException(
                errorName = PaymentsUnsupportedException.TYPE_ERROR,
                backendName = backendName,
                message = "Invalid monetary amount '$value'."
            )
        }
        if (!allowNegative && v.startsWith("-")) {
            throw PaymentsUnsupportedException(
                errorName = PaymentsUnsupportedException.TYPE_ERROR,
                backendName = backendName,
                message = "Total payment amount '$value' cannot be negative."
            )
        }
    }

    private companion object {
        val AMOUNT_REGEX = Regex("^-?[0-9]+(\\.[0-9]+)?$")
    }
}
