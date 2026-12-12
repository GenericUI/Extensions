package com.nexustools.genericui.ext.payments

import com.nexustools.genericui.ext.payments.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.payments.res.R
import com.nexustools.genericui.ext.payments.res.RC
import com.nexustools.genericui.ext.payments.res.Resource
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope

private class Wave10DefaultPaymentProvider : PaymentProvider {
    override val backendId: String = "w10-payments"
    override val isSupported: Boolean = true
    override suspend fun canMakePayment(methodData: List<PaymentMethodData>): Boolean = true
    override suspend fun show(
        requestId: String,
        methodData: List<PaymentMethodData>,
        details: PaymentDetailsInit,
        options: PaymentOptions
    ): PaymentResponse = PaymentResponse(
        requestId = requestId,
        methodName = methodData.first().supportedMethods
    )
}

@JestSuite
val wave10PaymentsSuite: JestSuiteNode = jestSuite("Wave10PaymentsTest") {

    beforeEach {
        PaymentsExtension.resetForTesting()
    }

    afterEach {
        PaymentsExtension.resetForTesting()
    }

    it("covers PaymentProvider default interface method, PaymentRequestManager abort race, and generated resources", timeoutMs = 15_000L) {
        val provider: PaymentProvider = Wave10DefaultPaymentProvider()
        val method = PaymentMethodData("basic-card")
        expect(provider.hasEnrolledInstrument(listOf(method))).toBe(true)

        val manager = PaymentRequestManager()
        manager.setProviderOverride(provider)
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        manager.registerPaymentHandler(PaymentHandler { reqId, methods, _, _ ->
            started.complete(Unit)
            gate.await()
            PaymentResponse(requestId = reqId, methodName = methods.first().supportedMethods)
        })

        supervisorScope {
            val showDeferred = async {
                manager.show(
                    listOf(method),
                    PaymentDetailsInit(
                        id = "req-w10-abort",
                        total = PaymentItem("Total", PaymentCurrencyAmount("USD", "9.99"))
                    )
                )
            }
            started.await()
            manager.abort("req-w10-abort")
            gate.complete(Unit)

            var abortErr: PaymentsUnsupportedException? = null
            try {
                showDeferred.await()
            } catch (e: PaymentsUnsupportedException) {
                abortErr = e
            }
            expect(abortErr?.errorName).toEqual(PaymentsUnsupportedException.ABORT_ERROR)
        }

        GeneratedResourceRegistry.ensureInitialized()
        expect(R === Resource).toBe(true)
        expect(RC.drawable === Resource.drawable).toBe(true)
        expect(RC.string === Resource.string).toBe(true)
        expect(RC.color === Resource.color).toBe(true)
        expect(RC.dimen === Resource.dimen).toBe(true)
        expect(RC.integer === Resource.integer).toBe(true)
        expect(RC.bool === Resource.bool).toBe(true)
        expect(RC.raw === Resource.raw).toBe(true)
        expect(RC.font === Resource.font).toBe(true)
        expect(RC.xml === Resource.xml).toBe(true)
        expect(RC.style === Resource.style).toBe(true)

        val strId = ResourceID(0x709F0201, ResourceType.STRING, "w10_pay_str")
        val rawId = ResourceID(0x709F0202, ResourceType.RAW, "w10_pay_raw")
        expect(Resource.getString(strId)).toEqual("w10_pay_str")
        expect(RC.getString(strId)).toEqual("w10_pay_str")
        expect(RC.getString(strId, "arg1")).toEqual("w10_pay_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toEqual(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toEqual(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(rawId.getUrl()).toEqual(Resource.getUrl(rawId))
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}
