package com.nexustools.genericui.ext.payments

/**
 * Transaction details (`PaymentDetailsInit`) specifying total, line items, and shipping options.
 */
data class PaymentDetailsInit(
    val id: String? = null,
    val total: PaymentItem,
    val displayItems: List<PaymentItem> = emptyList(),
    val shippingOptions: List<PaymentShippingOption> = emptyList(),
    val modifiers: List<PaymentDetailsModifier> = emptyList()
) {
    fun validate(backendName: String = "payments") {
        total.validate(backendName = backendName, allowNegative = false)
        for (item in displayItems) {
            item.validate(backendName = backendName, allowNegative = true)
        }
        val seenShippingIds = HashSet<String>(shippingOptions.size)
        for (opt in shippingOptions) {
            opt.validate(backendName = backendName)
            if (!seenShippingIds.add(opt.id)) {
                throw PaymentsUnsupportedException(
                    errorName = PaymentsUnsupportedException.TYPE_ERROR,
                    backendName = backendName,
                    message = "Duplicate shipping option id '${opt.id}'."
                )
            }
        }
        for (mod in modifiers) {
            mod.validate(backendName = backendName)
        }
    }
}
