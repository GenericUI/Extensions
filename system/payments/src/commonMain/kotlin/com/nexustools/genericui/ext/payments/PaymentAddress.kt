package com.nexustools.genericui.ext.payments

/**
 * Physical postal address (`PaymentAddress`) returned in payment responses or shipping changes.
 */
data class PaymentAddress(
    val country: String = "",
    val addressLine: List<String> = emptyList(),
    val region: String = "",
    val city: String = "",
    val dependentLocality: String = "",
    val postalCode: String = "",
    val sortingCode: String = "",
    val organization: String = "",
    val recipient: String = "",
    val phone: String = ""
)
