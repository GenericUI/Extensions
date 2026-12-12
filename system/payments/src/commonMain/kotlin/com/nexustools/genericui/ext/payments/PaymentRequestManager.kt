package com.nexustools.genericui.ext.payments

import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Thread-safe coordinator for Payment Request validation, native/registered handler invocation,
 * request lifecycle (`created` -> `interactive` -> `completed` / `aborted`), and provider overrides.
 */
class PaymentRequestManager(
    initialProvider: PaymentProvider? = null
) {
    private enum class RequestLifecycle {
        INTERACTIVE,
        AWAITING_COMPLETE,
        CLOSED
    }

    private class ActiveRequestEntry(
        var state: RequestLifecycle,
        val usesRegisteredHandler: Boolean
    )

    private val lock = KNodePlatformLock()
    private var defaultProvider: PaymentProvider? = initialProvider
    private var providerOverride: PaymentProvider? = null
    private var paymentHandler: PaymentHandler? = null
    private var nextRequestSeq: Long = 1L
    private val activeRequests = LinkedHashMap<String, ActiveRequestEntry>()

    val isSupported: Boolean
        get() = lock.withLock { paymentHandler != null } || currentProvider().isSupported

    fun currentProvider(): PaymentProvider = lock.withLock {
        providerOverride ?: defaultProvider ?: PaymentProviderFactory.createDefaultProvider().also {
            defaultProvider = it
        }
    }

    fun setProviderOverride(provider: PaymentProvider?) {
        lock.withLock {
            providerOverride = provider
            Unit
        }
    }

    fun registerPaymentHandler(handler: PaymentHandler?) {
        lock.withLock {
            paymentHandler = handler
            Unit
        }
    }

    fun allocateRequestId(explicitId: String? = null): String {
        val clean = explicitId?.takeIf { it.isNotBlank() }
        if (clean != null) return clean
        return lock.withLock {
            "pay-req-${nextRequestSeq++}"
        }
    }

    suspend fun canMakePayment(methodData: List<PaymentMethodData>): Boolean {
        val prov = currentProvider()
        validateMethodData(methodData, prov.backendId)
        val handler = lock.withLock { paymentHandler }
        if (handler != null) {
            return handler.canMakePayment(methodData)
        }
        if (!prov.isSupported) return false
        return prov.canMakePayment(methodData)
    }

    suspend fun hasEnrolledInstrument(methodData: List<PaymentMethodData>): Boolean {
        val prov = currentProvider()
        validateMethodData(methodData, prov.backendId)
        val handler = lock.withLock { paymentHandler }
        if (handler != null) {
            return handler.canMakePayment(methodData)
        }
        if (!prov.isSupported) return false
        return prov.hasEnrolledInstrument(methodData)
    }

    suspend fun show(
        methodData: List<PaymentMethodData>,
        details: PaymentDetailsInit,
        options: PaymentOptions = PaymentOptions()
    ): PaymentResponse {
        val prov = currentProvider()
        validateMethodData(methodData, prov.backendId)
        details.validate(prov.backendId)
        options.validate(prov.backendId)

        val requestId = allocateRequestId(details.id)
        val handler = lock.withLock {
            val existing = activeRequests[requestId]
            if (existing != null && existing.state != RequestLifecycle.CLOSED) {
                throw PaymentsUnsupportedException(
                    errorName = PaymentsUnsupportedException.INVALID_STATE_ERROR,
                    backendName = prov.backendId,
                    message = "PaymentRequest '$requestId' is already active."
                )
            }
            val h = paymentHandler
            activeRequests[requestId] = ActiveRequestEntry(
                state = RequestLifecycle.INTERACTIVE,
                usesRegisteredHandler = h != null
            )
            h
        }

        if (handler == null && !prov.isSupported) {
            lock.withLock { activeRequests.remove(requestId) }
            throw PaymentsUnsupportedException(
                errorName = PaymentsUnsupportedException.NOT_SUPPORTED_ERROR,
                backendName = prov.backendId,
                message = "No native payment provider or registered PaymentHandler is available on '${prov.backendId}'."
            )
        }

        val response = try {
            if (handler != null) {
                handler.handlePaymentRequest(requestId, methodData, details, options)
            } else {
                prov.show(requestId, methodData, details, options)
            }
        } catch (t: Throwable) {
            lock.withLock {
                activeRequests.remove(requestId)
            }
            throw t
        }

        val wasAborted = lock.withLock {
            val entry = activeRequests[requestId]
            if (entry == null || entry.state == RequestLifecycle.CLOSED) {
                true
            } else {
                entry.state = RequestLifecycle.AWAITING_COMPLETE
                false
            }
        }
        if (wasAborted) {
            throw PaymentsUnsupportedException(
                errorName = PaymentsUnsupportedException.ABORT_ERROR,
                backendName = prov.backendId,
                message = "PaymentRequest '$requestId' was aborted."
            )
        }
        return if (response.requestId == requestId) response else response.copy(requestId = requestId)
    }

    suspend fun complete(requestId: String, status: PaymentCompleteStatus) {
        val prov = currentProvider()
        val (entry, handler) = lock.withLock {
            val e = activeRequests[requestId]
            if (e == null || e.state != RequestLifecycle.AWAITING_COMPLETE) {
                throw PaymentsUnsupportedException(
                    errorName = PaymentsUnsupportedException.INVALID_STATE_ERROR,
                    backendName = prov.backendId,
                    message = "Cannot complete PaymentRequest '$requestId': no pending authorized response."
                )
            }
            e.state = RequestLifecycle.CLOSED
            activeRequests.remove(requestId)
            e to paymentHandler
        }
        if (entry.usesRegisteredHandler && handler != null) {
            handler.completePayment(requestId, status)
        } else {
            prov.complete(requestId, status)
        }
    }

    suspend fun abort(requestId: String) {
        val prov = currentProvider()
        val (entry, handler) = lock.withLock {
            val e = activeRequests[requestId]
            if (e == null || e.state != RequestLifecycle.INTERACTIVE) {
                throw PaymentsUnsupportedException(
                    errorName = PaymentsUnsupportedException.INVALID_STATE_ERROR,
                    backendName = prov.backendId,
                    message = "Cannot abort PaymentRequest '$requestId': request is not interactive."
                )
            }
            e.state = RequestLifecycle.CLOSED
            activeRequests.remove(requestId)
            e to paymentHandler
        }
        if (entry.usesRegisteredHandler && handler != null) {
            handler.abortPayment(requestId)
        } else {
            prov.abort(requestId)
        }
    }

    fun resetForTesting() {
        val toDispose = lock.withLock {
            val prev = providerOverride
            providerOverride = null
            paymentHandler = null
            activeRequests.clear()
            nextRequestSeq = 1L
            prev
        }
        toDispose?.dispose()
    }

    private fun validateMethodData(methodData: List<PaymentMethodData>, backendName: String) {
        if (methodData.isEmpty()) {
            throw PaymentsUnsupportedException(
                errorName = PaymentsUnsupportedException.TYPE_ERROR,
                backendName = backendName,
                message = "At least one PaymentMethodData entry is required."
            )
        }
        for (m in methodData) {
            m.validate(backendName)
        }
    }

    companion object {
        val shared: PaymentRequestManager by lazy { PaymentRequestManager() }
    }
}
