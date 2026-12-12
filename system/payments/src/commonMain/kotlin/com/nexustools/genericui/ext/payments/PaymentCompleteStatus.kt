package com.nexustools.genericui.ext.payments

/**
 * Settlement outcome passed to `PaymentResponse.complete(result)`.
 */
enum class PaymentCompleteStatus(val wireValue: String) {
    SUCCESS("success"),
    FAIL("fail"),
    UNKNOWN("unknown");

    companion object {
        fun fromWireValue(raw: String?, backendName: String = "payments"): PaymentCompleteStatus =
            when (raw?.trim()?.lowercase()) {
                "success" -> SUCCESS
                "fail" -> FAIL
                "unknown", null, "" -> UNKNOWN
                else -> throw PaymentsUnsupportedException(
                    errorName = PaymentsUnsupportedException.TYPE_ERROR,
                    backendName = backendName,
                    message = "Invalid PaymentComplete status '$raw'."
                )
            }
    }
}
