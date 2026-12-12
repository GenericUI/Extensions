package com.nexustools.genericui.ext.payments.webview

import com.nexustools.genericui.ext.payments.PaymentCompleteStatus
import com.nexustools.genericui.ext.payments.PaymentDetailsInit
import com.nexustools.genericui.ext.payments.PaymentHandler
import com.nexustools.genericui.ext.payments.PaymentMethodData
import com.nexustools.genericui.ext.payments.PaymentOptions
import com.nexustools.genericui.ext.payments.PaymentRequestManager
import com.nexustools.genericui.ext.payments.PaymentResponse
import com.nexustools.genericui.ext.payments.PaymentsExtension
import com.nexustools.genericui.ext.payments.PaymentsUnsupportedException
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private class Wave6PaymentHandler : PaymentHandler {
    var enrolled: Boolean = true
    var showError: Throwable? = null
    val abortedIds = ArrayList<String>()
    val completedStatuses = ArrayList<Pair<String, PaymentCompleteStatus>>()
    var lastMethodData: List<PaymentMethodData> = emptyList()
    var lastDetails: PaymentDetailsInit? = null
    var lastOptions: PaymentOptions? = null
    var onShowEntered: CompletableDeferred<Unit>? = null
    var showGate: CompletableDeferred<Unit>? = null

    override fun canMakePayment(methodData: List<PaymentMethodData>): Boolean =
        methodData.any { it.supportedMethods == "https://pay.wave6.dev" }

    override suspend fun handlePaymentRequest(
        requestId: String,
        methodData: List<PaymentMethodData>,
        details: PaymentDetailsInit,
        options: PaymentOptions
    ): PaymentResponse {
        lastMethodData = methodData
        lastDetails = details
        lastOptions = options
        onShowEntered?.complete(Unit)
        showGate?.await()
        showError?.let { throw it }
        return PaymentResponse(
            requestId = requestId,
            methodName = methodData.first().supportedMethods,
            details = mapOf("ok" to true, "amount" to details.total.amount.value),
            payerName = "Ada",
            payerPhone = "+1-555-0100"
        )
    }

    override suspend fun completePayment(requestId: String, status: PaymentCompleteStatus) {
        completedStatuses.add(requestId to status)
    }

    override suspend fun abortPayment(requestId: String) {
        abortedIds.add(requestId)
    }
}

private fun createWave6PaymentsRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities.withOverrides(
        WebViewCapabilities.FEATURE_PAYMENTS to true
    ),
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
val wave6PaymentsBridgeSuite: JestSuiteNode = jestSuite("Wave6PaymentsBridgeTest") {

    beforeEach {
        PaymentsExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(PaymentsWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(PaymentsWebViewFeaturePlugin.PLUGIN_ID)
        PaymentsExtension.resetForTesting()
    }

    it("covers plugin commands, modifiers decoding, error handling, and session-detach abort/cancellation", timeoutMs = 15_000L) {
        val handler = Wave6PaymentHandler()
        val manager = PaymentRequestManager()
        manager.registerPaymentHandler(handler)

        val plugin = PaymentsWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-pay-host-1",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> false }
        )
        plugin.onHostSessionAttached(hostCtx)

        try {
            // Unknown command
            expect(plugin.handleHostPluginRequest("unknown.cmd", null, hostCtx)).toBeNull()

            // hasEnrolledInstrument
            val methodPayload = BinaryValue.ofObject(
                linkedMapOf(
                    "methodData" to BinaryValue.ofArray(
                        listOf(
                            BinaryValue.ofObject(
                                linkedMapOf("supportedMethods" to BinaryValue.ofString("https://pay.wave6.dev"))
                            )
                        )
                    )
                )
            )
            val enrolledTrue = plugin.handleHostPluginRequest(
                PaymentsWebViewFeaturePlugin.CMD_HAS_ENROLLED_INSTRUMENT,
                methodPayload,
                hostCtx
            )!!
            expect(enrolledTrue["ok"]?.asBoolean(false)).toBe(true)
            expect(enrolledTrue["data"]?.asBoolean(false)).toBe(true)

            // Missing requestId on abort/complete
            val badAbort = plugin.handleHostPluginRequest(PaymentsWebViewFeaturePlugin.CMD_ABORT, null, hostCtx)!!
            expect(badAbort["ok"]?.asBoolean(true)).toBe(false)
            expect(badAbort["errorName"]?.asString()).toEqual(PaymentsUnsupportedException.INVALID_STATE_ERROR)

            val badComplete = plugin.handleHostPluginRequest(PaymentsWebViewFeaturePlugin.CMD_COMPLETE, null, hostCtx)!!
            expect(badComplete["ok"]?.asBoolean(true)).toBe(false)
            expect(badComplete["errorName"]?.asString()).toEqual(PaymentsUnsupportedException.INVALID_STATE_ERROR)

            // Missing details on show
            val badShow = plugin.handleHostPluginRequest(
                PaymentsWebViewFeaturePlugin.CMD_SHOW,
                BinaryValue.ofObject(linkedMapOf("methodData" to methodPayload["methodData"]!!)),
                hostCtx
            )!!
            expect(badShow["ok"]?.asBoolean(true)).toBe(false)
            expect(badShow["errorName"]?.asString()).toEqual(PaymentsUnsupportedException.TYPE_ERROR)

            // Valid show with modifiers, without explicit details.id (allocates one), then detach aborts it
            val showWithModifiersPayload = BinaryValue.ofObject(
                linkedMapOf(
                    "methodData" to methodPayload["methodData"]!!,
                    "details" to BinaryValue.ofObject(
                        linkedMapOf(
                            "total" to BinaryValue.ofObject(
                                linkedMapOf(
                                    "label" to BinaryValue.ofString("Total"),
                                    "amount" to BinaryValue.ofObject(
                                        linkedMapOf(
                                            "currency" to BinaryValue.ofString("USD"),
                                            "value" to BinaryValue.ofString("15.00")
                                        )
                                    )
                                )
                            ),
                            "modifiers" to BinaryValue.ofArray(
                                listOf(
                                    BinaryValue.ofObject(
                                        linkedMapOf(
                                            "supportedMethods" to BinaryValue.ofString("https://pay.wave6.dev"),
                                            "total" to BinaryValue.ofObject(
                                                linkedMapOf(
                                                    "label" to BinaryValue.ofString("Discount"),
                                                    "amount" to BinaryValue.ofObject(
                                                        linkedMapOf(
                                                            "currency" to BinaryValue.ofString("USD"),
                                                            "value" to BinaryValue.ofString("10.00")
                                                        )
                                                    )
                                                )
                                            ),
                                            "additionalDisplayItems" to BinaryValue.ofArray(
                                                listOf(
                                                    BinaryValue.ofObject(
                                                        linkedMapOf(
                                                            "label" to BinaryValue.ofString("Fee"),
                                                            "amount" to BinaryValue.ofObject(
                                                                linkedMapOf(
                                                                    "currency" to BinaryValue.ofString("USD"),
                                                                    "value" to BinaryValue.ofString("1.00")
                                                                )
                                                            ),
                                                            "pending" to BinaryValue.ofBoolean(true)
                                                        )
                                                    )
                                                )
                                            ),
                                            "data" to BinaryValue.ofObject(linkedMapOf("tier" to BinaryValue.ofString("vip")))
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            )
            val showOk = plugin.handleHostPluginRequest(
                PaymentsWebViewFeaturePlugin.CMD_SHOW,
                showWithModifiersPayload,
                hostCtx
            )!!
            expect(showOk["ok"]?.asBoolean(false)).toBe(true)
            val allocatedId = showOk["data"]?.get("requestId")?.asString()!!
            expect(handler.lastDetails?.modifiers?.size).toBe(1)

            // Detaching while an awaiting-complete request is active cleans up session state safely
            plugin.onHostSessionDetached(hostCtx)

            // Re-attach and test show errors (PaymentsUnsupportedException and generic Throwable)
            plugin.onHostSessionAttached(hostCtx)
            handler.showError = PaymentsUnsupportedException(
                PaymentsUnsupportedException.NOT_SUPPORTED_ERROR,
                "wave6",
                "Unsupported currency"
            )
            val errShow1 = plugin.handleHostPluginRequest(
                PaymentsWebViewFeaturePlugin.CMD_SHOW,
                showWithModifiersPayload,
                hostCtx
            )!!
            expect(errShow1["ok"]?.asBoolean(true)).toBe(false)
            expect(errShow1["errorName"]?.asString()).toEqual(PaymentsUnsupportedException.NOT_SUPPORTED_ERROR)

            handler.showError = RuntimeException("Unexpected abort")
            val errShow2 = plugin.handleHostPluginRequest(
                PaymentsWebViewFeaturePlugin.CMD_SHOW,
                showWithModifiersPayload,
                hostCtx
            )!!
            expect(errShow2["ok"]?.asBoolean(true)).toBe(false)
            expect(errShow2["errorName"]?.asString()).toEqual(PaymentsUnsupportedException.ABORT_ERROR)

            // Active job cancellation + manager.abort on detach while show() is suspended in INTERACTIVE state
            handler.showError = null
            val entered = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            handler.onShowEntered = entered
            handler.showGate = gate
            var cancelled = false
            val interactivePayload = BinaryValue.ofObject(
                linkedMapOf(
                    "methodData" to methodPayload["methodData"]!!,
                    "details" to BinaryValue.ofObject(
                        linkedMapOf(
                            "id" to BinaryValue.ofString("wv-detach-interactive"),
                            "total" to BinaryValue.ofObject(
                                linkedMapOf(
                                    "label" to BinaryValue.ofString("Total"),
                                    "amount" to BinaryValue.ofObject(
                                        linkedMapOf(
                                            "currency" to BinaryValue.ofString("USD"),
                                            "value" to BinaryValue.ofString("15.00")
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            )
            runBlocking {
                val job = CoroutineScope(Dispatchers.Default).launch {
                    val r = plugin.handleHostPluginRequest(
                        PaymentsWebViewFeaturePlugin.CMD_SHOW,
                        interactivePayload,
                        hostCtx
                    )
                    if (r?.get("ok")?.asBoolean(true) == false) {
                        cancelled = true
                    }
                }
                entered.await()
                plugin.onHostSessionDetached(hostCtx)
                job.join()
            }
            expect(cancelled).toBe(true)
            expect("wv-detach-interactive" in handler.abortedIds).toBe(true)
        } finally {
            plugin.onHostSessionDetached(hostCtx)
        }
    }

    it("exercises PaymentRequest validation, events, abort, retry, complete errors, and interactive document reset", timeoutMs = 15_000L) {
        val handler = Wave6PaymentHandler()
        val manager = PaymentRequestManager()
        manager.registerPaymentHandler(handler)

        val plugin = PaymentsWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-pay-js-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        var checkPendingHook = false
        var sawPendingInsideHook = false
        runtime = createWave6PaymentsRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            if (checkPendingHook && command == PaymentsWebViewFeaturePlugin.CMD_CAN_MAKE_PAYMENT && plugin.hasPendingAsyncWork(runtime)) {
                sawPendingInsideHook = true
            }
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }
        try {
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__p6 = {};
                  function syncErr(fn) {
                    try { fn(); return ''; } catch (e) { return (e && e.name) ? e.name : String(e); }
                  }

                  window.__p6.illegal = [
                    syncErr(function() { PaymentAddress(); }),
                    syncErr(function() { new PaymentAddress(); }),
                    syncErr(function() { PaymentResponse(); }),
                    syncErr(function() { new PaymentResponse(); })
                  ].join('|');

                  var updEvt = PaymentRequestUpdateEvent('shippingaddresschange');
                  updEvt.updateWith({});
                  var mce = new PaymentMethodChangeEvent('paymentmethodchange', {
                    methodName: 'https://pay.wave6.dev',
                    methodDetails: { last4: '4242' }
                  });
                  mce.updateWith({});
                  window.__p6.eventsOk = (updEvt instanceof PaymentRequestUpdateEvent) &&
                    (mce instanceof PaymentMethodChangeEvent) &&
                    (mce instanceof PaymentRequestUpdateEvent) &&
                    mce.methodName === 'https://pay.wave6.dev' &&
                    mce.methodDetails.last4 === '4242';

                  var validMethods = [{ supportedMethods: 'https://pay.wave6.dev' }];
                  var validDetails = { total: { label: 'T', amount: { currency: 'USD', value: '5.00' } } };
                  window.__p6.ctorErrs = [
                    syncErr(function() { new PaymentRequest(); }),
                    syncErr(function() { new PaymentRequest([], validDetails); }),
                    syncErr(function() { new PaymentRequest([null], validDetails); }),
                    syncErr(function() { new PaymentRequest([{ supportedMethods: '' }], validDetails); }),
                    syncErr(function() { new PaymentRequest(validMethods); }),
                    syncErr(function() { new PaymentRequest(validMethods, {}); }),
                    syncErr(function() { new PaymentRequest(validMethods, { total: { label: 'X' } }); }),
                    syncErr(function() { new PaymentRequest(validMethods, { total: validDetails.total, displayItems: ['bad'] }); }),
                    syncErr(function() { new PaymentRequest(validMethods, { total: validDetails.total, shippingOptions: ['bad'] }); }),
                    syncErr(function() { new PaymentRequest(validMethods, { total: validDetails.total, shippingOptions: [{ id: 's1', label: 'S' }] }); }),
                    syncErr(function() { new PaymentRequest(validMethods, validDetails, { shippingType: 'teleport' }); })
                  ].join('|');

                  var req = new PaymentRequest(
                    [{
                      supportedMethods: 'https://pay.wave6.dev',
                      data: { flag: true, count: 2, tags: ['a', 'b'], meta: { k: 'v' } }
                    }],
                    {
                      total: { label: 'Order', amount: { currency: 'USD', value: '19.50' } },
                      displayItems: [{ label: 'Sub', amount: { currency: 'USD', value: '19.50' }, pending: false }],
                      modifiers: [{ supportedMethods: 'https://pay.wave6.dev', total: { label: 'Mod', amount: { currency: 'USD', value: '18.00' } } }],
                      shippingOptions: [{ id: 'std', label: 'Standard', amount: { currency: 'USD', value: '0.00' }, selected: true }]
                    }
                  );

                  req.hasEnrolledInstrument().then(function(enrolled) {
                    window.__p6.enrolled = enrolled;
                    return req.abort().catch(function(e) { return e.name; });
                  }).then(function(earlyAbortErr) {
                    window.__p6.earlyAbortErr = earlyAbortErr;
                    var p1 = req.show();
                    var p2 = req.show().catch(function(e) { return e.name; });
                    return Promise.all([p1, p2]);
                  }).then(function(results) {
                    var resp = results[0];
                    window.__p6.doubleShowErr = results[1];
                    return resp.retry().then(function() {
                      return resp.complete('bogus').catch(function(e) {
                        window.__p6.badStatusErr = e.name;
                        return resp.complete('fail');
                      });
                    }).then(function() {
                      return Promise.all([
                        resp.complete('success').catch(function(e) { return e.name; }),
                        resp.retry().catch(function(e) { return e.name; })
                      ]);
                    });
                  }).then(function(afterCompleteErrs) {
                    window.__p6.afterCompleteErrs = afterCompleteErrs.join('|');
                  }).catch(function(e) {
                    window.__p6.unexpectedErr = e.name + ':' + e.message;
                  });
                </script></body></html>
                """.trimIndent(),
                "https://shop.test/wave6"
            )
            repeat(10) { runtime.stepPeriodicTick(5f) }
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)

            // Queue two async PaymentRequest calls back-to-back so pendingAsyncOps is > 0 during the first host request
            checkPendingHook = true
            runtime.evaluateJavaScript(
                """
                var rPend = new PaymentRequest(
                  [{ supportedMethods: 'https://pay.wave6.dev' }],
                  { total: { label: 'P', amount: { currency: 'USD', value: '1.00' } } }
                );
                rPend.canMakePayment();
                rPend.hasEnrolledInstrument();
                """.trimIndent()
            )
            checkPendingHook = false
            expect(sawPendingInsideHook).toBe(true)
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)

            expect(runtime.evaluateJavaScript("window.__p6.unexpectedErr || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("window.__p6.illegal").second).toEqual("TypeError|TypeError|TypeError|TypeError")
            expect(runtime.evaluateJavaScript("String(window.__p6.eventsOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__p6.ctorErrs").second).toEqual(
                "TypeError|TypeError|TypeError|RangeError|TypeError|TypeError|TypeError|TypeError|TypeError|TypeError|TypeError"
            )
            expect(runtime.evaluateJavaScript("String(window.__p6.enrolled)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__p6.earlyAbortErr").second).toEqual("InvalidStateError")
            expect(runtime.evaluateJavaScript("window.__p6.doubleShowErr").second).toEqual("InvalidStateError")
            expect(runtime.evaluateJavaScript("window.__p6.badStatusErr").second).toEqual("TypeError")
            expect(runtime.evaluateJavaScript("window.__p6.afterCompleteErrs").second).toEqual("InvalidStateError|InvalidStateError")
            expect(handler.completedStatuses.last().second).toEqual(PaymentCompleteStatus.FAIL)

            // Interactive abort before show() microtask resolves: show() completes synchronously in microtask 1,
            // so microtask 2 abort() reaches PaymentRequestManager in AWAITING_COMPLETE and returns InvalidStateError
            runtime.evaluateJavaScript(
                """
                window.__p6Abort = {};
                var reqA = new PaymentRequest(
                  [{ supportedMethods: 'https://pay.wave6.dev' }],
                  { id: 'wv-abort-1', total: { label: 'A', amount: { currency: 'USD', value: '1.00' } } }
                );
                reqA.show().then(function() { window.__p6Abort.showOk = true; });
                reqA.abort().catch(function(e) { window.__p6Abort.abortErr = e.name; });
                """.trimIndent()
            )
            repeat(4) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("String(window.__p6Abort.showOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__p6Abort.abortErr").second).toEqual("InvalidStateError")

            // Start an interactive show() and immediately navigate (resetForNewDocument sends CMD_ABORT safely)
            runtime.evaluateJavaScript(
                """
                var reqNav = new PaymentRequest(
                  [{ supportedMethods: 'https://pay.wave6.dev' }],
                  { id: 'wv-nav-abort', total: { label: 'N', amount: { currency: 'USD', value: '2.00' } } }
                );
                reqNav.show();
                """.trimIndent()
            )
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://shop.test/next")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("covers PaymentAddress.toJSON, interactive abort, and host null/error rejection handling", timeoutMs = 15_000L) {
        PaymentsWebViewExtension.register()
        var mode = "ok"
        val abortedHostIds = ArrayList<String>()
        val runtime = createWave6PaymentsRuntime { _, command, payload ->
            when {
                mode == "nullHost" -> null
                mode == "errHost" -> BinaryValue.ofObject(
                    linkedMapOf(
                        "ok" to BinaryValue.ofBoolean(false),
                        "errorName" to BinaryValue.ofString("SecurityError"),
                        "message" to BinaryValue.ofString("Blocked")
                    )
                )
                command == PaymentsWebViewFeaturePlugin.CMD_ABORT -> {
                    payload?.get("requestId")?.asString()?.let { abortedHostIds.add(it) }
                    BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true), "data" to BinaryValue.ofBoolean(true)))
                }
                command == PaymentsWebViewFeaturePlugin.CMD_SHOW -> BinaryValue.ofObject(
                    linkedMapOf(
                        "ok" to BinaryValue.ofBoolean(true),
                        "data" to BinaryValue.ofObject(
                            linkedMapOf(
                                "requestId" to BinaryValue.ofString("req-addr"),
                                "methodName" to BinaryValue.ofString("https://pay.wave6.dev"),
                                "details" to BinaryValue.ofObject(linkedMapOf("k" to BinaryValue.ofString("v"))),
                                "shippingAddress" to BinaryValue.ofObject(
                                    linkedMapOf(
                                        "country" to BinaryValue.ofString("US"),
                                        "addressLine" to BinaryValue.ofArray(listOf(BinaryValue.ofString("123 Main"))),
                                        "region" to BinaryValue.ofString("NY"),
                                        "city" to BinaryValue.ofString("NYC"),
                                        "postalCode" to BinaryValue.ofString("10001"),
                                        "recipient" to BinaryValue.ofString("Bob")
                                    )
                                )
                            )
                        )
                    )
                )
                else -> BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true), "data" to BinaryValue.ofBoolean(true)))
            }
        }
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__pa = {};
                  var req = new PaymentRequest(
                    [{ supportedMethods: 'https://pay.wave6.dev' }],
                    { total: { label: 'Item', amount: { currency: 'USD', value: '3.00' } } }
                  );
                  req.show().then(function(r) {
                    var aj = r.shippingAddress.toJSON();
                    window.__pa.addrOk = aj.country + '|' + aj.city + '|' + aj.postalCode + '|' + aj.addressLine[0];
                  });
                </script></body></html>
                """.trimIndent(),
                "https://shop.test/addr"
            )
            repeat(4) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__pa.addrOk").second).toEqual("US|NYC|10001|123 Main")

            // Interactive abort with host CMD_ABORT returning ok
            runtime.evaluateJavaScript(
                """
                var reqAb = new PaymentRequest(
                  [{ supportedMethods: 'https://pay.wave6.dev' }],
                  { id: 'host-abort-1', total: { label: 'Item', amount: { currency: 'USD', value: '3.00' } } }
                );
                reqAb.show();
                reqAb.abort().then(function() { window.__pa.abortResolved = true; });
                """.trimIndent()
            )
            repeat(4) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("String(window.__pa.abortResolved)").second).toEqual("true")
            expect("host-abort-1" in abortedHostIds).toBe(true)

            mode = "nullHost"
            runtime.evaluateJavaScript(
                """
                new PaymentRequest(
                  [{ supportedMethods: 'https://pay.wave6.dev' }],
                  { total: { label: 'Item', amount: { currency: 'USD', value: '3.00' } } }
                ).canMakePayment().catch(function(e) { window.__pa.nullErr = e.name; });
                """.trimIndent()
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__pa.nullErr").second).toEqual("NotSupportedError")

            mode = "errHost"
            runtime.evaluateJavaScript(
                """
                new PaymentRequest(
                  [{ supportedMethods: 'https://pay.wave6.dev' }],
                  { total: { label: 'Item', amount: { currency: 'USD', value: '3.00' } } }
                ).canMakePayment().catch(function(e) { window.__pa.hostErr = e.name + ':' + e.message; });
                """.trimIndent()
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__pa.hostErr").second).toEqual("SecurityError:Blocked")
        } finally {
            runtime.dispose()
        }
    }
}
