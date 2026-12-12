package com.nexustools.genericui.ext.payments

import com.nexustools.genericui.core.GenericUiExtensionRegistry

/**
 * Top-level facade for `:extensions:system:payments`, delegating to [PaymentRequestManager.shared].
 */
object PaymentsExtension {
    const val PROPERTY_MANAGER: String = "genericui.payments.manager"

    val manager: PaymentRequestManager
        get() = (GenericUiExtensionRegistry.getExtensionProperty(PROPERTY_MANAGER) as? PaymentRequestManager)
            ?: PaymentRequestManager.shared

    fun install(manager: PaymentRequestManager = PaymentRequestManager.shared): PaymentRequestManager {
        GenericUiExtensionRegistry.setExtensionProperty(PROPERTY_MANAGER, manager)
        return manager
    }

    fun registerPaymentHandler(handler: PaymentHandler?) {
        manager.registerPaymentHandler(handler)
    }

    fun setProviderOverride(provider: PaymentProvider?) {
        manager.setProviderOverride(provider)
    }

    suspend fun canMakePayment(methodData: List<PaymentMethodData>): Boolean =
        manager.canMakePayment(methodData)

    suspend fun hasEnrolledInstrument(methodData: List<PaymentMethodData>): Boolean =
        manager.hasEnrolledInstrument(methodData)

    suspend fun show(
        methodData: List<PaymentMethodData>,
        details: PaymentDetailsInit,
        options: PaymentOptions = PaymentOptions()
    ): PaymentResponse = manager.show(methodData, details, options)

    suspend fun complete(requestId: String, status: PaymentCompleteStatus) =
        manager.complete(requestId, status)

    suspend fun abort(requestId: String) =
        manager.abort(requestId)

    fun resetForTesting() {
        PaymentRequestManager.shared.resetForTesting()
        GenericUiExtensionRegistry.setExtensionProperty(PROPERTY_MANAGER, null)
    }
}
