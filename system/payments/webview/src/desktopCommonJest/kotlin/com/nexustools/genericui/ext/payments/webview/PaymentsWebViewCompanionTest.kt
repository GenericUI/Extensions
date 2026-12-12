package com.nexustools.genericui.ext.payments.webview

import com.nexustools.genericui.ext.payments.PaymentAddress
import com.nexustools.genericui.ext.payments.PaymentCompleteStatus
import com.nexustools.genericui.ext.payments.PaymentDetailsInit
import com.nexustools.genericui.ext.payments.PaymentHandler
import com.nexustools.genericui.ext.payments.PaymentMethodData
import com.nexustools.genericui.ext.payments.PaymentOptions
import com.nexustools.genericui.ext.payments.PaymentRequestManager
import com.nexustools.genericui.ext.payments.PaymentResponse
import com.nexustools.genericui.ext.payments.PaymentsExtension
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createPaymentsTestRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities(),
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = capabilities,
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        onHostPluginRequest = onHostPluginRequest
    )
}

@JestSuite
val paymentsWebViewCompanionSuite: JestSuiteNode = jestSuite("PaymentsWebViewCompanionTest") {

    beforeEach {
        PaymentsExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(PaymentsWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(PaymentsWebViewFeaturePlugin.PLUGIN_ID)
        PaymentsExtension.resetForTesting()
    }

    it("gates PaymentRequest and PaymentResponse APIs when capabilities.payments is false", timeoutMs = 15_000L) {
        PaymentsWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find(PaymentsWebViewFeaturePlugin.PLUGIN_ID)).toBeNotNull()

        val jsErrors = ArrayList<String>()
        val runtime = createPaymentsTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_PAYMENTS to false),
            jsErrors = jsErrors,
            onHostPluginRequest = { _, _, _ -> null }
        )
        try {
            val res = runtime.evaluateJavaScript(
                listOf(
                    "typeof PaymentRequest",
                    "typeof PaymentResponse",
                    "typeof PaymentAddress",
                    "typeof PaymentRequestUpdateEvent",
                    "typeof PaymentMethodChangeEvent"
                ).joinToString(" + '|' + ")
            ).second
            expect(res).toEqual("undefined|undefined|undefined|undefined|undefined")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("bridges PaymentRequest, canMakePayment, show, PaymentResponse.complete('success'), and multi-navigation resilience", timeoutMs = 15_000L) {
        val manager = PaymentRequestManager()
        var completedId: String? = null
        var completedStatus: PaymentCompleteStatus? = null
        manager.registerPaymentHandler(object : PaymentHandler {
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
                    details = mapOf("token" to "tok_wv_999", "total" to details.total.amount.value),
                    shippingAddress = PaymentAddress(
                        country = "US",
                        addressLine = listOf("1 Infinite Loop"),
                        region = "CA",
                        city = "Cupertino",
                        postalCode = "95014",
                        recipient = "Grace Hopper"
                    ),
                    shippingOption = details.shippingOptions.firstOrNull { it.selected }?.id ?: "express",
                    payerName = "Grace Hopper",
                    payerEmail = "grace@example.org"
                )
            }

            override suspend fun completePayment(requestId: String, status: PaymentCompleteStatus) {
                completedId = requestId
                completedStatus = status
            }
        })

        val plugin = PaymentsWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-payments-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createPaymentsTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_PAYMENTS to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__pay = {};
                  var req = new PaymentRequest(
                    [{ supportedMethods: 'https://pay.genericui.dev', data: { merchantId: 'm_1' } }],
                    {
                      id: 'wv-order-1',
                      total: { label: 'Pro Plan', amount: { currency: 'USD', value: '29.00' } },
                      shippingOptions: [{ id: 'express', label: 'Express', amount: { currency: 'USD', value: '0.00' }, selected: true }]
                    },
                    { requestPayerName: true, requestPayerEmail: true, requestShipping: true, shippingType: 'delivery' }
                  );
                  window.__pay.reqMeta = [
                    req instanceof PaymentRequest,
                    req instanceof EventTarget,
                    req.id,
                    req.shippingOption,
                    req.shippingType
                  ].join('|');

                  req.canMakePayment().then(function(canPay) {
                    window.__pay.canPay = canPay;
                    return req.show();
                  }).then(function(resp) {
                    window.__pay.respMeta = [
                      resp instanceof PaymentResponse,
                      resp.requestId,
                      resp.methodName,
                      resp.details.token,
                      resp.shippingAddress instanceof PaymentAddress,
                      resp.shippingAddress.city,
                      resp.shippingOption,
                      resp.payerEmail,
                      resp.toJSON().methodName === resp.methodName
                    ].join('|');
                    return resp.complete('success');
                  }).then(function() {
                    window.__pay.done = true;
                  }).catch(function(e) {
                    window.__pay.err = e.name + ':' + e.message;
                  });
                </script></body></html>
                """.trimIndent(),
                "https://shop.test/checkout"
            )
            repeat(6) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("window.__pay.err || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("window.__pay.reqMeta").second).toEqual("true|true|wv-order-1|express|delivery")
            expect(runtime.evaluateJavaScript("String(window.__pay.canPay)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__pay.respMeta").second).toEqual(
                "true|wv-order-1|https://pay.genericui.dev|tok_wv_999|true|Cupertino|express|grace@example.org|true"
            )
            expect(runtime.evaluateJavaScript("String(window.__pay.done)").second).toEqual("true")
            expect(completedId).toEqual("wv-order-1")
            expect(completedStatus).toEqual(PaymentCompleteStatus.SUCCESS)

            // Multi-navigation resilience: loadHtml resets per-document state without disabling bridge
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__pay2 = {};
                  var req2 = new PaymentRequest(
                    [{ supportedMethods: 'https://pay.genericui.dev' }],
                    { id: 'wv-order-2', total: { label: 'Renewal', amount: { currency: 'USD', value: '12.00' } } }
                  );
                  req2.canMakePayment().then(function(c) {
                    window.__pay2.canPay = c;
                    return req2.show();
                  }).then(function(r) {
                    window.__pay2.reqId = r.requestId;
                    return r.complete('success');
                  }).then(function() {
                    window.__pay2.done = true;
                  });
                </script></body></html>
                """.trimIndent(),
                "https://shop.test/checkout2"
            )
            repeat(6) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("String(window.__pay2.canPay) + '|' + window.__pay2.reqId + '|' + window.__pay2.done").second)
                .toEqual("true|wv-order-2|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
