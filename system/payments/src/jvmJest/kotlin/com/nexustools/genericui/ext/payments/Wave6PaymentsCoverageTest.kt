package com.nexustools.genericui.ext.payments

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope

private class RecordingFakePaymentProvider(
    override val backendId: String = "fake-native-pay",
    override val isSupported: Boolean = true,
    var canPayResult: Boolean = true,
    var showAction: suspend (String, List<PaymentMethodData>, PaymentDetailsInit, PaymentOptions) -> PaymentResponse =
        { reqId, methods, _, _ ->
            PaymentResponse(
                requestId = reqId,
                methodName = methods.first().supportedMethods,
                details = mapOf("ok" to true)
            )
        }
) : PaymentProvider {
    val completedCalls = mutableListOf<Pair<String, PaymentCompleteStatus>>()
    val abortedCalls = mutableListOf<String>()
    var disposedCount: Int = 0

    override suspend fun canMakePayment(methodData: List<PaymentMethodData>): Boolean = canPayResult

    override suspend fun show(
        requestId: String,
        methodData: List<PaymentMethodData>,
        details: PaymentDetailsInit,
        options: PaymentOptions
    ): PaymentResponse = showAction(requestId, methodData, details, options)

    override suspend fun complete(requestId: String, status: PaymentCompleteStatus) {
        completedCalls.add(requestId to status)
    }

    override suspend fun abort(requestId: String) {
        abortedCalls.add(requestId)
    }

    override fun dispose() {
        disposedCount++
    }
}

private class MinimalDefaultPaymentProvider : PaymentProvider {
    override val backendId: String = "minimal-default"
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
val wave6PaymentsCoverageSuite: JestSuiteNode = jestSuite("Wave6PaymentsCoverageTest") {

    beforeEach {
        PaymentsExtension.resetForTesting()
    }

    afterEach {
        PaymentsExtension.resetForTesting()
    }

    it("covers PaymentCompleteStatus.fromWireValue and all payment model validations") {
        expect(PaymentCompleteStatus.fromWireValue("success")).toEqual(PaymentCompleteStatus.SUCCESS)
        expect(PaymentCompleteStatus.fromWireValue("  FAIL ")).toEqual(PaymentCompleteStatus.FAIL)
        expect(PaymentCompleteStatus.fromWireValue("unknown")).toEqual(PaymentCompleteStatus.UNKNOWN)
        expect(PaymentCompleteStatus.fromWireValue("")).toEqual(PaymentCompleteStatus.UNKNOWN)
        expect(PaymentCompleteStatus.fromWireValue(null)).toEqual(PaymentCompleteStatus.UNKNOWN)

        var badWireErr: PaymentsUnsupportedException? = null
        try {
            PaymentCompleteStatus.fromWireValue("bogus", backendName = "pay-wire")
        } catch (e: PaymentsUnsupportedException) {
            badWireErr = e
        }
        expect(badWireErr?.errorName).toEqual(PaymentsUnsupportedException.TYPE_ERROR)
        expect(badWireErr?.backendName).toEqual("pay-wire")

        // Default PaymentsUnsupportedException constructor
        val defaultEx = PaymentsUnsupportedException()
        expect(defaultEx.errorName).toEqual(PaymentsUnsupportedException.NOT_SUPPORTED_ERROR)
        expect(defaultEx.backendName).toEqual("payments")

        // PaymentMethodData blank check
        var blankMethodErr: PaymentsUnsupportedException? = null
        try {
            PaymentMethodData("   ").validate("m-backend")
        } catch (e: PaymentsUnsupportedException) {
            blankMethodErr = e
        }
        expect(blankMethodErr?.errorName).toEqual(PaymentsUnsupportedException.RANGE_ERROR)

        // PaymentCurrencyAmount non-alpha currency
        var nonAlphaCurrencyErr: PaymentsUnsupportedException? = null
        try {
            PaymentCurrencyAmount("U1D", "10.00").validate()
        } catch (e: PaymentsUnsupportedException) {
            nonAlphaCurrencyErr = e
        }
        expect(nonAlphaCurrencyErr?.errorName).toEqual(PaymentsUnsupportedException.RANGE_ERROR)

        // PaymentShippingOption empty id & negative amount
        var emptyShipIdErr: PaymentsUnsupportedException? = null
        try {
            PaymentShippingOption("", "Free", PaymentCurrencyAmount("USD", "0.00")).validate()
        } catch (e: PaymentsUnsupportedException) {
            emptyShipIdErr = e
        }
        expect(emptyShipIdErr?.errorName).toEqual(PaymentsUnsupportedException.TYPE_ERROR)

        var negShipErr: PaymentsUnsupportedException? = null
        try {
            PaymentShippingOption("ship-1", "Bad", PaymentCurrencyAmount("USD", "-1.00")).validate()
        } catch (e: PaymentsUnsupportedException) {
            negShipErr = e
        }
        expect(negShipErr?.errorName).toEqual(PaymentsUnsupportedException.TYPE_ERROR)

        // PaymentOptions valid & invalid shippingType
        PaymentOptions(shippingType = "delivery").validate()
        PaymentOptions(shippingType = "pickup").validate()
        var badShipTypeErr: PaymentsUnsupportedException? = null
        try {
            PaymentOptions(shippingType = "drone").validate()
        } catch (e: PaymentsUnsupportedException) {
            badShipTypeErr = e
        }
        expect(badShipTypeErr?.errorName).toEqual(PaymentsUnsupportedException.TYPE_ERROR)

        // PaymentDetailsModifier valid & invalid
        val validModifier = PaymentDetailsModifier(
            supportedMethods = "https://pay.example.test",
            total = PaymentItem("Total", PaymentCurrencyAmount("USD", "20.00")),
            additionalDisplayItems = listOf(PaymentItem("Promo", PaymentCurrencyAmount("USD", "-2.00"), pending = true)),
            data = mapOf("tier" to "gold")
        )
        validModifier.validate()
        PaymentDetailsModifier(supportedMethods = "basic-card").validate()

        var modBlankMethodErr: PaymentsUnsupportedException? = null
        try {
            PaymentDetailsModifier(supportedMethods = "").validate()
        } catch (e: PaymentsUnsupportedException) {
            modBlankMethodErr = e
        }
        expect(modBlankMethodErr?.errorName).toEqual(PaymentsUnsupportedException.RANGE_ERROR)

        // PaymentDetailsInit duplicate shippingOptions id & modifiers
        var dupShipErr: PaymentsUnsupportedException? = null
        try {
            PaymentDetailsInit(
                total = PaymentItem("Total", PaymentCurrencyAmount("USD", "10.00")),
                shippingOptions = listOf(
                    PaymentShippingOption("dup", "A", PaymentCurrencyAmount("USD", "1.00")),
                    PaymentShippingOption("dup", "B", PaymentCurrencyAmount("USD", "2.00"))
                ),
                modifiers = listOf(validModifier)
            ).validate()
        } catch (e: PaymentsUnsupportedException) {
            dupShipErr = e
        }
        expect(dupShipErr?.errorName).toEqual(PaymentsUnsupportedException.TYPE_ERROR)

        // Valid PaymentDetailsInit with modifiers
        PaymentDetailsInit(
            total = PaymentItem("Total", PaymentCurrencyAmount("USD", "10.00")),
            modifiers = listOf(validModifier)
        ).validate()
    }

    it("exercises DesktopPaymentsProvider, PaymentProvider defaults, PaymentHandler defaults, and manager overrides") {
        val desktop = DesktopPaymentsProvider()
        expect(desktop.backendId).toEqual("desktop-payments")
        expect(desktop.isSupported).toBe(false)
        val methods = listOf(PaymentMethodData("https://example.com/pay"))
        expect(desktop.canMakePayment(methods)).toBe(false)
        expect(desktop.hasEnrolledInstrument(methods)).toBe(false)
        desktop.complete("r1", PaymentCompleteStatus.UNKNOWN)
        desktop.abort("r1")
        desktop.dispose()

        var desktopShowErr: PaymentsUnsupportedException? = null
        try {
            desktop.show("r1", methods, PaymentDetailsInit(total = PaymentItem("T", PaymentCurrencyAmount("USD", "1.00"))), PaymentOptions())
        } catch (e: PaymentsUnsupportedException) {
            desktopShowErr = e
        }
        expect(desktopShowErr?.errorName).toEqual(PaymentsUnsupportedException.NOT_SUPPORTED_ERROR)

        // PaymentProvider default methods
        val minimalProvider = MinimalDefaultPaymentProvider()
        expect(minimalProvider.hasEnrolledInstrument(methods)).toBe(true)
        minimalProvider.complete("m1", PaymentCompleteStatus.SUCCESS)
        minimalProvider.abort("m1")
        minimalProvider.dispose()

        // PaymentHandler default methods (SAM fun interface)
        val minimalHandler = PaymentHandler { reqId, m, _, _ ->
            PaymentResponse(requestId = reqId, methodName = m.first().supportedMethods)
        }
        expect(minimalHandler.canMakePayment(methods)).toBe(true)
        minimalHandler.completePayment("h1", PaymentCompleteStatus.SUCCESS)
        minimalHandler.abortPayment("h1")

        // Manager with empty methodData -> TYPE_ERROR
        var emptyMethodsErr: PaymentsUnsupportedException? = null
        try {
            PaymentsExtension.canMakePayment(emptyList())
        } catch (e: PaymentsUnsupportedException) {
            emptyMethodsErr = e
        }
        expect(emptyMethodsErr?.errorName).toEqual(PaymentsUnsupportedException.TYPE_ERROR)

        // hasEnrolledInstrument when unsupported provider vs supported provider vs handler
        expect(PaymentsExtension.hasEnrolledInstrument(methods)).toBe(false)
        expect(PaymentsExtension.manager.isSupported).toBe(false)

        val fakeProv = RecordingFakePaymentProvider(isSupported = true, canPayResult = true)
        PaymentsExtension.setProviderOverride(fakeProv)
        expect(PaymentsExtension.manager.isSupported).toBe(true)
        expect(PaymentsExtension.hasEnrolledInstrument(methods)).toBe(true)
        expect(PaymentsExtension.canMakePayment(methods)).toBe(true)

        // allocateRequestId auto-increment & explicit
        expect(PaymentsExtension.manager.allocateRequestId(null)).toEqual("pay-req-1")
        expect(PaymentsExtension.manager.allocateRequestId("   ")).toEqual("pay-req-2")
        expect(PaymentsExtension.manager.allocateRequestId("explicit-id")).toEqual("explicit-id")

        // Registered handler overrides provider for hasEnrolledInstrument and isSupported
        PaymentsExtension.registerPaymentHandler(minimalHandler)
        expect(PaymentsExtension.hasEnrolledInstrument(methods)).toBe(true)
        expect(PaymentsExtension.manager.isSupported).toBe(true)

        PaymentsExtension.resetForTesting()
        expect(fakeProv.disposedCount).toEqual(1)
    }

    it("exercises PaymentRequestManager active request lifecycle errors, provider complete/abort, and abort-before-resolve") {
        val methods = listOf(PaymentMethodData("https://pay.example.test"))
        val details = PaymentDetailsInit(
            id = "req-lifecycle",
            total = PaymentItem("Total", PaymentCurrencyAmount("USD", "15.00"))
        )

        // Unsupported show with no handler throws NOT_SUPPORTED_ERROR and cleans up activeRequests
        var notSupErr: PaymentsUnsupportedException? = null
        try {
            PaymentsExtension.show(methods, details)
        } catch (e: PaymentsUnsupportedException) {
            notSupErr = e
        }
        expect(notSupErr?.errorName).toEqual(PaymentsUnsupportedException.NOT_SUPPORTED_ERROR)

        // Provider returning mismatched requestId gets normalized; complete goes through provider
        val prov = RecordingFakePaymentProvider(
            showAction = { _, m, _, _ ->
                PaymentResponse(requestId = "wrong-id", methodName = m.first().supportedMethods)
            }
        )
        PaymentsExtension.setProviderOverride(prov)
        val resp = PaymentsExtension.show(methods, details)
        expect(resp.requestId).toEqual("req-lifecycle")
        PaymentsExtension.complete("req-lifecycle", PaymentCompleteStatus.FAIL)
        expect(prov.completedCalls).toEqual(listOf("req-lifecycle" to PaymentCompleteStatus.FAIL))

        // Abort when non-interactive throws INVALID_STATE_ERROR
        var badAbortErr: PaymentsUnsupportedException? = null
        try {
            PaymentsExtension.abort("missing-req")
        } catch (e: PaymentsUnsupportedException) {
            badAbortErr = e
        }
        expect(badAbortErr?.errorName).toEqual(PaymentsUnsupportedException.INVALID_STATE_ERROR)

        // Duplicate active show() throws INVALID_STATE_ERROR; abort() via provider + response after abort throws ABORT_ERROR
        val enteredShow = CompletableDeferred<Unit>()
        val releaseShow = CompletableDeferred<PaymentResponse>()
        prov.showAction = { reqId, m, _, _ ->
            enteredShow.complete(Unit)
            releaseShow.await()
            PaymentResponse(requestId = reqId, methodName = m.first().supportedMethods)
        }

        supervisorScope {
            val pending = async {
                PaymentsExtension.show(methods, details)
            }
            enteredShow.await()

            var dupShowErr: PaymentsUnsupportedException? = null
            try {
                PaymentsExtension.show(methods, details)
            } catch (e: PaymentsUnsupportedException) {
                dupShowErr = e
            }
            expect(dupShowErr?.errorName).toEqual(PaymentsUnsupportedException.INVALID_STATE_ERROR)

            PaymentsExtension.abort("req-lifecycle")
            expect(prov.abortedCalls).toEqual(listOf("req-lifecycle"))

            releaseShow.complete(PaymentResponse("req-lifecycle", "https://pay.example.test"))
            var abortAfterResolveErr: PaymentsUnsupportedException? = null
            try {
                pending.await()
            } catch (e: PaymentsUnsupportedException) {
                abortAfterResolveErr = e
            }
            expect(abortAfterResolveErr?.errorName).toEqual(PaymentsUnsupportedException.ABORT_ERROR)
        }

        // Provider throw cleans up activeRequests
        prov.showAction = { _, _, _, _ -> throw IllegalStateException("provider crash") }
        var crashErr: IllegalStateException? = null
        try {
            PaymentsExtension.show(methods, details)
        } catch (e: IllegalStateException) {
            crashErr = e
        }
        expect(crashErr?.message).toEqual("provider crash")
    }
}
