package com.nexustools.genericui.ext.payments

/**
 * Authorized payment instrument & contact details (`PaymentResponse`) returned from [PaymentRequestManager.show].
 */
data class PaymentResponse(
    val requestId: String,
    val methodName: String,
    val details: Map<String, Any?> = emptyMap(),
    val shippingAddress: PaymentAddress? = null,
    val shippingOption: String? = null,
    val payerName: String? = null,
    val payerEmail: String? = null,
    val payerPhone: String? = null
)
