package com.nexustools.genericui.ext.payments.android

import android.content.Context
import com.nexustools.genericui.android.AndroidActivityRegistry
import com.nexustools.genericui.android.AndroidExtensionRuntimeBridge
import com.nexustools.genericui.ext.payments.PaymentDetailsInit
import com.nexustools.genericui.ext.payments.PaymentMethodData
import com.nexustools.genericui.ext.payments.PaymentOptions
import com.nexustools.genericui.ext.payments.PaymentProvider
import com.nexustools.genericui.ext.payments.PaymentResponse
import com.nexustools.genericui.ext.payments.PaymentsUnsupportedException

/**
 * Android (`androidMain`) [PaymentProvider] probing Google Pay (`Wallet` / `PaymentsClient`) and
 * Google Play Billing (`BillingClient`) availability via [AndroidExtensionRuntimeBridge].
 */
internal class AndroidPaymentsProvider : PaymentProvider {
    override val backendId: String = "android-googlepay-billing"

    private fun resolveContext(): Context? =
        AndroidExtensionRuntimeBridge.resolveApplicationContext()
            ?: AndroidActivityRegistry.resolveActiveActivity()

    private fun hasGooglePaySdk(): Boolean = try {
        Class.forName("com.google.android.gms.wallet.PaymentsClient")
        true
    } catch (_: Throwable) {
        false
    }

    private fun hasPlayBillingSdk(): Boolean = try {
        Class.forName("com.android.billingclient.api.BillingClient")
        true
    } catch (_: Throwable) {
        false
    }

    override val isSupported: Boolean
        get() = resolveContext() != null && (hasGooglePaySdk() || hasPlayBillingSdk())

    override suspend fun canMakePayment(methodData: List<PaymentMethodData>): Boolean {
        if (!isSupported) return false
        return methodData.any {
            it.supportedMethods.equals("https://google.com/pay", ignoreCase = true) ||
                it.supportedMethods.equals("https://play.google.com/billing", ignoreCase = true) ||
                it.supportedMethods.equals("google-pay", ignoreCase = true)
        }
    }

    override suspend fun show(
        requestId: String,
        methodData: List<PaymentMethodData>,
        details: PaymentDetailsInit,
        options: PaymentOptions
    ): PaymentResponse {
        if (!isSupported) {
            throw PaymentsUnsupportedException(
                errorName = PaymentsUnsupportedException.NOT_SUPPORTED_ERROR,
                backendName = backendId,
                message = "Android Google Pay / Play Billing SDK is unavailable; register a PaymentHandler to present a custom sheet."
            )
        }
        val activity = AndroidActivityRegistry.resolveActiveActivity()
            ?: throw PaymentsUnsupportedException(
                errorName = PaymentsUnsupportedException.NOT_ALLOWED_ERROR,
                backendName = backendId,
                message = "An active Android Activity is required to present a native payment sheet."
            )
        throw PaymentsUnsupportedException(
            errorName = PaymentsUnsupportedException.NOT_SUPPORTED_ERROR,
            backendName = backendId,
            message = "Register a PaymentHandler to bridge Google Pay / BillingClient UI on ${activity::class.simpleName}."
        )
    }
}
