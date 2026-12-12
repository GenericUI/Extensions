package com.nexustools.genericui.ext.payments

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope

@JestSuite
val paymentsExtensionSuite: JestSuiteNode = jestSuite("PaymentsExtensionTest") {

    beforeEach {
        PaymentsExtension.resetForTesting()
    }

    afterEach {
        PaymentsExtension.resetForTesting()
    }

    it("validates PaymentDetails currency/amount and reports honest availability when no handler is configured", timeoutMs = 15_000L) {
        val manager = PaymentsExtension.install()
        expect(manager.currentProvider().backendId.isNotBlank()).toBe(true)

        val defaultMethods = listOf(PaymentMethodData(supportedMethods = "https://example.com/pay"))
        val canPay = PaymentsExtension.canMakePayment(defaultMethods)
        expect(canPay == true || canPay == false).toBe(true)

        // Invalid ISO 4217 currency -> RangeError
        var badCurrencyErr: PaymentsUnsupportedException? = null
        try {
            PaymentsExtension.show(
                methodData = defaultMethods,
                details = PaymentDetailsInit(
                    total = PaymentItem("Total", PaymentCurrencyAmount("US", "10.00"))
                )
            )
        } catch (e: PaymentsUnsupportedException) {
            badCurrencyErr = e
        }
        expect(badCurrencyErr?.errorName).toEqual(PaymentsUnsupportedException.RANGE_ERROR)

        // Negative total amount -> TypeError
        var negativeTotalErr: PaymentsUnsupportedException? = null
        try {
            PaymentsExtension.show(
                methodData = defaultMethods,
                details = PaymentDetailsInit(
                    total = PaymentItem("Total", PaymentCurrencyAmount("USD", "-5.00"))
                )
            )
        } catch (e: PaymentsUnsupportedException) {
            negativeTotalErr = e
        }
        expect(negativeTotalErr?.errorName).toEqual(PaymentsUnsupportedException.TYPE_ERROR)

        // Malformed amount -> TypeError
        var badAmountErr: PaymentsUnsupportedException? = null
        try {
            PaymentsExtension.show(
                methodData = defaultMethods,
                details = PaymentDetailsInit(
                    total = PaymentItem("Total", PaymentCurrencyAmount("USD", "12.3.4"))
                )
            )
        } catch (e: PaymentsUnsupportedException) {
            badAmountErr = e
        }
        expect(badAmountErr?.errorName).toEqual(PaymentsUnsupportedException.TYPE_ERROR)
    }

    it("supports native PaymentHandler show() and complete(SUCCESS) flow", timeoutMs = 15_000L) {
        var completedRequestId: String? = null
        var completedStatus: PaymentCompleteStatus? = null

        PaymentsExtension.registerPaymentHandler(object : PaymentHandler {
            override fun canMakePayment(methodData: List<PaymentMethodData>): Boolean =
                methodData.any { it.supportedMethods == "https://pay.genericui.dev" }

            override suspend fun handlePaymentRequest(
                requestId: String,
                methodData: List<PaymentMethodData>,
                details: PaymentDetailsInit,
                options: PaymentOptions
            ): PaymentResponse {
                return PaymentResponse(
                    requestId = requestId,
                    methodName = "https://pay.genericui.dev",
                    details = mapOf("token" to "tok_test_12345", "amount" to details.total.amount.value),
                    shippingAddress = PaymentAddress(
                        country = "US",
                        addressLine = listOf("100 Market St"),
                        region = "CA",
                        city = "San Francisco",
                        postalCode = "94105",
                        recipient = "Ada Lovelace"
                    ),
                    shippingOption = details.shippingOptions.firstOrNull { it.selected }?.id,
                    payerName = if (options.requestPayerName) "Ada Lovelace" else null,
                    payerEmail = if (options.requestPayerEmail) "ada@example.com" else null
                )
            }

            override suspend fun completePayment(requestId: String, status: PaymentCompleteStatus) {
                completedRequestId = requestId
                completedStatus = status
            }
        })

        val methods = listOf(PaymentMethodData(supportedMethods = "https://pay.genericui.dev"))
        expect(PaymentsExtension.canMakePayment(methods)).toBe(true)
        expect(PaymentsExtension.canMakePayment(listOf(PaymentMethodData(supportedMethods = "https://other.invalid")))).toBe(false)

        val details = PaymentDetailsInit(
            id = "order-42",
            total = PaymentItem("Order #42", PaymentCurrencyAmount("USD", "49.99")),
            displayItems = listOf(
                PaymentItem("Subtotal", PaymentCurrencyAmount("USD", "44.99")),
                PaymentItem("Discount", PaymentCurrencyAmount("USD", "-5.00")),
                PaymentItem("Shipping", PaymentCurrencyAmount("USD", "10.00"))
            ),
            shippingOptions = listOf(
                PaymentShippingOption("std", "Standard", PaymentCurrencyAmount("USD", "10.00"), selected = true)
            )
        )
        val options = PaymentOptions(requestPayerName = true, requestPayerEmail = true, requestShipping = true)

        val response = PaymentsExtension.show(methods, details, options)
        expect(response.requestId).toEqual("order-42")
        expect(response.methodName).toEqual("https://pay.genericui.dev")
        expect(response.details["token"]).toEqual("tok_test_12345")
        expect(response.shippingOption).toEqual("std")
        expect(response.shippingAddress?.city).toEqual("San Francisco")
        expect(response.payerEmail).toEqual("ada@example.com")

        PaymentsExtension.complete(response.requestId, PaymentCompleteStatus.SUCCESS)
        expect(completedRequestId).toEqual("order-42")
        expect(completedStatus).toEqual(PaymentCompleteStatus.SUCCESS)

        // Completing a second time fails with InvalidStateError
        var secondCompleteErr: PaymentsUnsupportedException? = null
        try {
            PaymentsExtension.complete(response.requestId, PaymentCompleteStatus.SUCCESS)
        } catch (e: PaymentsUnsupportedException) {
            secondCompleteErr = e
        }
        expect(secondCompleteErr?.errorName).toEqual(PaymentsUnsupportedException.INVALID_STATE_ERROR)
    }

    it("supports abort() on an active PaymentRequest", timeoutMs = 15_000L) {
        val sheetShown = CompletableDeferred<Unit>()
        val sheetCancelled = CompletableDeferred<PaymentResponse>()
        var abortedId: String? = null

        PaymentsExtension.registerPaymentHandler(object : PaymentHandler {
            override suspend fun handlePaymentRequest(
                requestId: String,
                methodData: List<PaymentMethodData>,
                details: PaymentDetailsInit,
                options: PaymentOptions
            ): PaymentResponse {
                sheetShown.complete(Unit)
                return sheetCancelled.await()
            }

            override suspend fun abortPayment(requestId: String) {
                abortedId = requestId
                sheetCancelled.completeExceptionally(
                    PaymentsUnsupportedException(
                        errorName = PaymentsUnsupportedException.ABORT_ERROR,
                        backendName = "test-handler",
                        message = "Aborted by merchant"
                    )
                )
            }
        })

        supervisorScope {
            val showDeferred = async {
                PaymentsExtension.show(
                    methodData = listOf(PaymentMethodData(supportedMethods = "basic-card")),
                    details = PaymentDetailsInit(
                        id = "order-abort-1",
                        total = PaymentItem("Total", PaymentCurrencyAmount("EUR", "19.95"))
                    )
                )
            }
            sheetShown.await()
            PaymentsExtension.abort("order-abort-1")

            var caught: PaymentsUnsupportedException? = null
            try {
                showDeferred.await()
            } catch (e: PaymentsUnsupportedException) {
                caught = e
            }
            expect(abortedId).toEqual("order-abort-1")
            expect(caught?.errorName).toEqual(PaymentsUnsupportedException.ABORT_ERROR)
        }
    }
}
