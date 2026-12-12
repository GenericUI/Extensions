@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.payments.apple

import com.nexustools.genericui.ext.payments.PaymentDetailsInit
import com.nexustools.genericui.ext.payments.PaymentMethodData
import com.nexustools.genericui.ext.payments.PaymentOptions
import com.nexustools.genericui.ext.payments.PaymentProvider
import com.nexustools.genericui.ext.payments.PaymentResponse
import com.nexustools.genericui.ext.payments.PaymentsUnsupportedException
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.cstr
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import platform.posix.RTLD_LAZY
import platform.posix.dlopen
import platform.posix.dlsym

/**
 * Apple (`macosArm64`, `iosArm64`, `iosSimulatorArm64`) [PaymentProvider] probing
 * `PassKit.framework` (`PKPaymentAuthorizationController.canMakePayments`) via Objective-C FFI.
 */
internal class ApplePaymentsProvider : PaymentProvider {
    override val backendId: String = "apple-passkit"

    private var frameworkLoaded: Boolean = false

    private fun ensurePassKitLoaded() {
        if (frameworkLoaded) return
        frameworkLoaded = true
        dlopen("/System/Library/Frameworks/PassKit.framework/PassKit", RTLD_LAZY)
    }

    private fun lookupObjcClass(name: String): COpaquePointer? {
        val main = dlopen(null, RTLD_LAZY) ?: return null
        val fnPtr = dlsym(main, "objc_getClass") ?: return null
        val fn = interpretCPointer<CFunction<(CPointer<ByteVar>) -> COpaquePointer?>>(fnPtr.rawValue)
            ?: return null
        return memScoped { fn.invoke(name.cstr.ptr) }
    }

    private fun lookupSel(name: String): COpaquePointer? {
        val main = dlopen(null, RTLD_LAZY) ?: return null
        val fnPtr = dlsym(main, "sel_registerName") ?: return null
        val fn = interpretCPointer<CFunction<(CPointer<ByteVar>) -> COpaquePointer?>>(fnPtr.rawValue)
            ?: return null
        return memScoped { fn.invoke(name.cstr.ptr) }
    }

    override val isSupported: Boolean
        get() {
            ensurePassKitLoaded()
            return lookupObjcClass("PKPaymentAuthorizationController") != null
        }

    override suspend fun canMakePayment(methodData: List<PaymentMethodData>): Boolean {
        ensurePassKitLoaded()
        val ctrlCls = lookupObjcClass("PKPaymentAuthorizationController") ?: return false
        val main = dlopen(null, RTLD_LAZY) ?: return false
        val msgSendPtr = dlsym(main, "objc_msgSend") ?: return false
        val msgSendBool = interpretCPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> Byte>>(msgSendPtr.rawValue)
            ?: return false
        val sel = lookupSel("canMakePayments") ?: return false
        val supportsApplePayMethod = methodData.any {
            it.supportedMethods.equals("https://apple.com/apple-pay", ignoreCase = true) ||
                it.supportedMethods.equals("apple-pay", ignoreCase = true)
        }
        if (!supportsApplePayMethod) return false
        return msgSendBool.invoke(ctrlCls, sel) != 0.toByte()
    }

    override suspend fun show(
        requestId: String,
        methodData: List<PaymentMethodData>,
        details: PaymentDetailsInit,
        options: PaymentOptions
    ): PaymentResponse {
        ensurePassKitLoaded()
        val ctrlCls = lookupObjcClass("PKPaymentAuthorizationController")
            ?: throw PaymentsUnsupportedException(
                errorName = PaymentsUnsupportedException.NOT_SUPPORTED_ERROR,
                backendName = backendId,
                message = "PassKit PKPaymentAuthorizationController is unavailable on this Apple device."
            )
        if (!canMakePayment(methodData)) {
            throw PaymentsUnsupportedException(
                errorName = PaymentsUnsupportedException.NOT_SUPPORTED_ERROR,
                backendName = backendId,
                message = "Apple Pay is not supported or configured for the requested payment methods ($ctrlCls)."
            )
        }
        throw PaymentsUnsupportedException(
            errorName = PaymentsUnsupportedException.NOT_ALLOWED_ERROR,
            backendName = backendId,
            message = "Presenting PKPaymentAuthorizationController requires merchant identifier entitlements or a registered PaymentHandler."
        )
    }
}
