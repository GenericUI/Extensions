package com.nexustools.genericui.ext.payments

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope

private class MinimalDefaultPaymentProviderW8 : PaymentProvider {
    override val backendId: String = "minimal-w8"
    override val isSupported: Boolean = true
    override suspend fun canMakePayment(methodData: List<PaymentMethodData>): Boolean = true
    override suspend fun show(
        requestId: String,
        methodData: List<PaymentMethodData>,
        details: PaymentDetailsInit,
        options: PaymentOptions
    ): PaymentResponse = PaymentResponse(requestId = requestId, methodName = methodData.first().supportedMethods)
}

@JestSuite
val wave8PaymentsSuite: JestSuiteNode = jestSuite("Wave8PaymentsTest") {

    beforeEach {
        PaymentsExtension.resetForTesting()
    }

    afterEach {
        PaymentsExtension.resetForTesting()
    }

    it("covers PaymentRequestManager state guards, default args, handler-cleared fallback, and model defaults", timeoutMs = 15_000L) {
        val manager = PaymentRequestManager()
        val allocatedDefault = manager.allocateRequestId()
        expect(allocatedDefault.startsWith("pay-req-")).toBe(true)

        // Default validate() args on PaymentMethodData, PaymentItem, and PaymentCurrencyAmount char-range branches
        val md = PaymentMethodData("basic-card")
        md.validate()
        val item = PaymentItem("Item", PaymentCurrencyAmount("usd", "1.50"))
        item.validate()

        for (badCur in listOf("U@D", "U[D", "U{D", "U1D")) {
            var caught: PaymentsUnsupportedException? = null
            try {
                PaymentCurrencyAmount(badCur, "1.00").validate()
            } catch (e: PaymentsUnsupportedException) {
                caught = e
            }
            expect(caught?.errorName).toEqual(PaymentsUnsupportedException.RANGE_ERROR)
        }

        // DefaultImpls on PaymentProvider & PaymentHandler
        val minimalProvider = MinimalDefaultPaymentProviderW8()
        expect(minimalProvider.hasEnrolledInstrument(listOf(md))).toBe(true)
        minimalProvider.complete("r-def", PaymentCompleteStatus.SUCCESS)
        minimalProvider.abort("r-def")
        minimalProvider.dispose()

        val samHandler = PaymentHandler { reqId, methods, _, _ ->
            PaymentResponse(requestId = reqId, methodName = methods.first().supportedMethods)
        }
        expect(samHandler.canMakePayment(listOf(md))).toBe(true)
        samHandler.completePayment("r-sam", PaymentCompleteStatus.SUCCESS)
        samHandler.abortPayment("r-sam")

        // Manager with minimal provider: show() default options, abort() while AWAITING_COMPLETE throws INVALID_STATE_ERROR
        manager.setProviderOverride(minimalProvider)
        val details = PaymentDetailsInit(
            id = "req-w8-1",
            total = PaymentItem("Total", PaymentCurrencyAmount("USD", "10.00"))
        )
        val resp = manager.show(listOf(md), details)
        expect(resp.requestId).toEqual("req-w8-1")

        var abortAwaitingErr: PaymentsUnsupportedException? = null
        try {
            manager.abort("req-w8-1")
        } catch (e: PaymentsUnsupportedException) {
            abortAwaitingErr = e
        }
        expect(abortAwaitingErr?.errorName).toEqual(PaymentsUnsupportedException.INVALID_STATE_ERROR)
        manager.complete("req-w8-1", PaymentCompleteStatus.SUCCESS)

        // Concurrent show() duplicate ID, complete() while INTERACTIVE, and handler cleared before complete()/abort()
        val gate1 = CompletableDeferred<Unit>()
        val started1 = CompletableDeferred<Unit>()
        manager.registerPaymentHandler(PaymentHandler { reqId, methods, _, _ ->
            started1.complete(Unit)
            gate1.await()
            PaymentResponse(requestId = reqId, methodName = methods.first().supportedMethods)
        })

        supervisorScope {
            val firstJob = async {
                manager.show(
                    listOf(md),
                    PaymentDetailsInit(id = "req-dup", total = PaymentItem("Total", PaymentCurrencyAmount("USD", "5.00")))
                )
            }
            started1.await()

            // Duplicate active requestId throws INVALID_STATE_ERROR
            var dupErr: PaymentsUnsupportedException? = null
            try {
                manager.show(
                    listOf(md),
                    PaymentDetailsInit(id = "req-dup", total = PaymentItem("Total", PaymentCurrencyAmount("USD", "5.00")))
                )
            } catch (e: PaymentsUnsupportedException) {
                dupErr = e
            }
            expect(dupErr?.errorName).toEqual(PaymentsUnsupportedException.INVALID_STATE_ERROR)

            // complete() while INTERACTIVE throws INVALID_STATE_ERROR
            var earlyCompleteErr: PaymentsUnsupportedException? = null
            try {
                manager.complete("req-dup", PaymentCompleteStatus.SUCCESS)
            } catch (e: PaymentsUnsupportedException) {
                earlyCompleteErr = e
            }
            expect(earlyCompleteErr?.errorName).toEqual(PaymentsUnsupportedException.INVALID_STATE_ERROR)

            // Unregister handler before completing so complete() hits usesRegisteredHandler && handler == null fallback
            gate1.complete(Unit)
            firstJob.await()
            manager.registerPaymentHandler(null)
            manager.complete("req-dup", PaymentCompleteStatus.SUCCESS)
        }

        // Unregister handler before abort() so abort() hits usesRegisteredHandler && handler == null fallback
        val gate2 = CompletableDeferred<Unit>()
        val started2 = CompletableDeferred<Unit>()
        manager.registerPaymentHandler(PaymentHandler { reqId, methods, _, _ ->
            started2.complete(Unit)
            gate2.await()
            PaymentResponse(requestId = reqId, methodName = methods.first().supportedMethods)
        })
        supervisorScope {
            val secondJob = async {
                manager.show(
                    listOf(md),
                    PaymentDetailsInit(id = "req-abort-fallback", total = PaymentItem("Total", PaymentCurrencyAmount("USD", "2.00")))
                )
            }
            started2.await()
            manager.registerPaymentHandler(null)
            manager.abort("req-abort-fallback")
            gate2.complete(Unit)
            var abortedErr: PaymentsUnsupportedException? = null
            try {
                secondJob.await()
            } catch (e: PaymentsUnsupportedException) {
                abortedErr = e
            }
            expect(abortedErr?.errorName).toEqual(PaymentsUnsupportedException.ABORT_ERROR)
        }

        manager.resetForTesting()
    }
}
