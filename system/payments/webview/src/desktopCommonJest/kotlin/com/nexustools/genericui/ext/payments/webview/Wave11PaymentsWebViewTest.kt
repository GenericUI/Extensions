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
import com.nexustools.genericui.ext.payments.PaymentsUnsupportedException
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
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

private class Wave11PaymentHandler : PaymentHandler {
    var canPayResult: Boolean = true
    var showError: Throwable? = null
    var onShowEntered: CompletableDeferred<Unit>? = null
    var showGate: CompletableDeferred<Unit>? = null
    var responseFactory: ((String, List<PaymentMethodData>, PaymentDetailsInit, PaymentOptions) -> PaymentResponse)? = null
    val abortedIds = ArrayList<String>()
    val completedStatuses = ArrayList<Pair<String, PaymentCompleteStatus>>()

    override fun canMakePayment(methodData: List<PaymentMethodData>): Boolean = canPayResult

    override suspend fun handlePaymentRequest(
        requestId: String,
        methodData: List<PaymentMethodData>,
        details: PaymentDetailsInit,
        options: PaymentOptions
    ): PaymentResponse {
        onShowEntered?.complete(Unit)
        showGate?.await()
        showError?.let { throw it }
        return responseFactory?.invoke(requestId, methodData, details, options)
            ?: PaymentResponse(
                requestId = requestId,
                methodName = methodData.first().supportedMethods
            )
    }

    override suspend fun completePayment(requestId: String, status: PaymentCompleteStatus) {
        completedStatuses.add(requestId to status)
    }

    override suspend fun abortPayment(requestId: String) {
        abortedIds.add(requestId)
    }
}

private fun createWave11PaymentsRuntime(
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
val wave11PaymentsWebViewSuite: JestSuiteNode = jestSuite("Wave11PaymentsWebViewTest") {

    beforeEach {
        PaymentsExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(PaymentsWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(PaymentsWebViewFeaturePlugin.PLUGIN_ID)
        PaymentsExtension.resetForTesting()
    }

    it("covers PaymentsWebViewFeaturePlugin live CMD_ABORT, null/partial payload decoding, minimal response encoding, and runtime guards", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val handler = Wave11PaymentHandler()
        val manager = PaymentRequestManager()
        manager.registerPaymentHandler(handler)

        val plugin = PaymentsWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        // hasPendingAsyncWork on disabled runtime & onDocumentDisposed on unregistered engine
        val disabledRuntime = createWave11PaymentsRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_PAYMENTS to false),
            onHostPluginRequest = { _, _, _ -> null }
        )
        val extraEngine = WebAlienDocumentEngine(
            initialWidth = 320,
            initialHeight = 240,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            expect(plugin.hasPendingAsyncWork(disabledRuntime)).toBe(false)
            plugin.onDocumentDisposed(extraEngine)
        } finally {
            extraEngine.dispose()
            disabledRuntime.dispose()
        }

        val hostCtx1 = WebViewHostPluginContext(
            webViewId = "wv-pay-11a",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> false }
        )
        val hostCtx1Replacement = WebViewHostPluginContext(
            webViewId = "wv-pay-11a",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> false }
        )
        val unattachedCtx = WebViewHostPluginContext(
            webViewId = "wv-pay-11-unattached",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> false }
        )

        // Detaching stale context does not evict newer context for same webViewId
        plugin.onHostSessionAttached(hostCtx1)
        plugin.onHostSessionAttached(hostCtx1Replacement)
        plugin.onHostSessionDetached(hostCtx1)

        try {
            // Null payloads on canMakePayment / hasEnrolledInstrument -> TYPE_ERROR
            val nullCanPay = plugin.handleHostPluginRequest(
                PaymentsWebViewFeaturePlugin.CMD_CAN_MAKE_PAYMENT,
                null,
                hostCtx1Replacement
            )!!
            expect(nullCanPay["ok"]?.asBoolean(true)).toBe(false)
            expect(nullCanPay["errorName"]?.asString()).toEqual(PaymentsUnsupportedException.TYPE_ERROR)

            val nullEnrolled = plugin.handleHostPluginRequest(
                PaymentsWebViewFeaturePlugin.CMD_HAS_ENROLLED_INSTRUMENT,
                null,
                hostCtx1Replacement
            )!!
            expect(nullEnrolled["ok"]?.asBoolean(true)).toBe(false)
            expect(nullEnrolled["errorName"]?.asString()).toEqual(PaymentsUnsupportedException.TYPE_ERROR)

            // Blank requestId on abort/complete
            val blankAbort = plugin.handleHostPluginRequest(
                PaymentsWebViewFeaturePlugin.CMD_ABORT,
                BinaryValue.ofObject(linkedMapOf("requestId" to BinaryValue.ofString("  "))),
                hostCtx1Replacement
            )!!
            expect(blankAbort["ok"]?.asBoolean(true)).toBe(false)
            expect(blankAbort["errorName"]?.asString()).toEqual(PaymentsUnsupportedException.INVALID_STATE_ERROR)

            val blankComplete = plugin.handleHostPluginRequest(
                PaymentsWebViewFeaturePlugin.CMD_COMPLETE,
                BinaryValue.ofObject(linkedMapOf("requestId" to BinaryValue.ofString("  "))),
                hostCtx1Replacement
            )!!
            expect(blankComplete["ok"]?.asBoolean(true)).toBe(false)
            expect(blankComplete["errorName"]?.asString()).toEqual(PaymentsUnsupportedException.INVALID_STATE_ERROR)

            // BinaryValue.Null details -> TYPE_ERROR; missing supportedMethods -> RANGE_ERROR
            val nullDetailsShow = plugin.handleHostPluginRequest(
                PaymentsWebViewFeaturePlugin.CMD_SHOW,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "methodData" to BinaryValue.ofArray(
                            listOf(BinaryValue.ofObject(linkedMapOf("supportedMethods" to BinaryValue.ofString("https://pay.wave11.dev"))))
                        ),
                        "details" to BinaryValue.Null
                    )
                ),
                hostCtx1Replacement
            )!!
            expect(nullDetailsShow["ok"]?.asBoolean(true)).toBe(false)
            expect(nullDetailsShow["errorName"]?.asString()).toEqual(PaymentsUnsupportedException.TYPE_ERROR)

            val emptyMethodShow = plugin.handleHostPluginRequest(
                PaymentsWebViewFeaturePlugin.CMD_SHOW,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "methodData" to BinaryValue.ofArray(listOf(BinaryValue.ofObject(emptyMap()))),
                        "details" to BinaryValue.ofObject(
                            linkedMapOf(
                                "total" to BinaryValue.ofObject(
                                    linkedMapOf(
                                        "amount" to BinaryValue.ofObject(
                                            linkedMapOf(
                                                "currency" to BinaryValue.ofString("USD"),
                                                "value" to BinaryValue.ofString("1.00")
                                            )
                                        )
                                    )
                                )
                            )
                        )
                    )
                ),
                hostCtx1Replacement
            )!!
            expect(emptyMethodShow["ok"]?.asBoolean(true)).toBe(false)
            expect(emptyMethodShow["errorName"]?.asString()).toEqual(PaymentsUnsupportedException.RANGE_ERROR)

            // Minimal fields + non-map data + empty options + minimal PaymentResponse + CMD_COMPLETE without status (defaults to UNKNOWN)
            val partialPayload = BinaryValue.ofObject(
                linkedMapOf(
                    "methodData" to BinaryValue.ofArray(
                        listOf(
                            BinaryValue.ofObject(
                                linkedMapOf(
                                    "supportedMethods" to BinaryValue.ofString("https://pay.wave11.dev"),
                                    "data" to BinaryValue.ofString("non-map")
                                )
                            )
                        )
                    ),
                    "details" to BinaryValue.ofObject(
                        linkedMapOf(
                            "id" to BinaryValue.Null,
                            "total" to BinaryValue.ofObject(
                                linkedMapOf(
                                    "amount" to BinaryValue.ofObject(
                                        linkedMapOf(
                                            "currency" to BinaryValue.ofString("USD"),
                                            "value" to BinaryValue.ofString("5.00")
                                        )
                                    )
                                )
                            ),
                            "displayItems" to BinaryValue.ofArray(
                                listOf(
                                    BinaryValue.ofObject(
                                        linkedMapOf(
                                            "amount" to BinaryValue.ofObject(
                                                linkedMapOf(
                                                    "currency" to BinaryValue.ofString("USD"),
                                                    "value" to BinaryValue.ofString("5.00")
                                                )
                                            )
                                        )
                                    )
                                )
                            ),
                            "shippingOptions" to BinaryValue.ofArray(
                                listOf(
                                    BinaryValue.ofObject(
                                        linkedMapOf(
                                            "id" to BinaryValue.ofString("s1"),
                                            "amount" to BinaryValue.ofObject(
                                                linkedMapOf(
                                                    "currency" to BinaryValue.ofString("USD"),
                                                    "value" to BinaryValue.ofString("0.00")
                                                )
                                            )
                                        )
                                    )
                                )
                            ),
                            "modifiers" to BinaryValue.ofArray(
                                listOf(
                                    BinaryValue.ofObject(
                                        linkedMapOf(
                                            "supportedMethods" to BinaryValue.ofString("https://pay.wave11.dev"),
                                            "total" to BinaryValue.Null
                                        )
                                    )
                                )
                            )
                        )
                    ),
                    "options" to BinaryValue.ofObject(
                        linkedMapOf("shippingType" to BinaryValue.Null)
                    )
                )
            )
            // Use unattachedCtx so activeRequestIdsByWebView.getOrPut creates entry inside CMD_SHOW
            val showMinRes = plugin.handleHostPluginRequest(
                PaymentsWebViewFeaturePlugin.CMD_SHOW,
                partialPayload,
                unattachedCtx
            )!!
            expect(showMinRes["ok"]?.asBoolean(false)).toBe(true)
            val minReqId = showMinRes["data"]?.get("requestId")?.asString()!!

            // Complete without status -> PaymentCompleteStatus.UNKNOWN
            val completeDefaultRes = plugin.handleHostPluginRequest(
                PaymentsWebViewFeaturePlugin.CMD_COMPLETE,
                BinaryValue.ofObject(linkedMapOf("requestId" to BinaryValue.ofString(minReqId))),
                unattachedCtx
            )!!
            expect(completeDefaultRes["ok"]?.asBoolean(false)).toBe(true)
            expect(handler.completedStatuses.last().second).toBe(PaymentCompleteStatus.UNKNOWN)

            // BinaryValue.Null options branch
            val nullOptsPayload = BinaryValue.ofObject(
                linkedMapOf(
                    "methodData" to partialPayload["methodData"]!!,
                    "details" to BinaryValue.ofObject(
                        linkedMapOf(
                            "id" to BinaryValue.ofString("wv11-null-opts"),
                            "total" to BinaryValue.ofObject(
                                linkedMapOf(
                                    "label" to BinaryValue.ofString("T"),
                                    "amount" to BinaryValue.ofObject(
                                        linkedMapOf(
                                            "currency" to BinaryValue.ofString("USD"),
                                            "value" to BinaryValue.ofString("2.00")
                                        )
                                    )
                                )
                            )
                        )
                    ),
                    "options" to BinaryValue.Null
                )
            )
            val showNullOpts = plugin.handleHostPluginRequest(
                PaymentsWebViewFeaturePlugin.CMD_SHOW,
                nullOptsPayload,
                hostCtx1Replacement
            )!!
            expect(showNullOpts["ok"]?.asBoolean(false)).toBe(true)
            plugin.handleHostPluginRequest(
                PaymentsWebViewFeaturePlugin.CMD_COMPLETE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "requestId" to BinaryValue.ofString("wv11-null-opts"),
                        "status" to BinaryValue.Null
                    )
                ),
                hostCtx1Replacement
            )
            expect(handler.completedStatuses.last().second).toBe(PaymentCompleteStatus.UNKNOWN)

            // Live CMD_ABORT while CMD_SHOW is suspended in INTERACTIVE state covers okResult(true) on CMD_ABORT
            val entered = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            handler.onShowEntered = entered
            handler.showGate = gate
            val livePayload = BinaryValue.ofObject(
                linkedMapOf(
                    "methodData" to partialPayload["methodData"]!!,
                    "details" to BinaryValue.ofObject(
                        linkedMapOf(
                            "id" to BinaryValue.ofString("wv11-live-abort"),
                            "total" to BinaryValue.ofObject(
                                linkedMapOf(
                                    "label" to BinaryValue.ofString("T"),
                                    "amount" to BinaryValue.ofObject(
                                        linkedMapOf(
                                            "currency" to BinaryValue.ofString("USD"),
                                            "value" to BinaryValue.ofString("4.00")
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            )
            var abortReply: BinaryValue? = null
            runBlocking {
                val job = CoroutineScope(Dispatchers.Default).launch {
                    plugin.handleHostPluginRequest(PaymentsWebViewFeaturePlugin.CMD_SHOW, livePayload, hostCtx1Replacement)
                }
                entered.await()
                abortReply = plugin.handleHostPluginRequest(
                    PaymentsWebViewFeaturePlugin.CMD_ABORT,
                    BinaryValue.ofObject(linkedMapOf("requestId" to BinaryValue.ofString("wv11-live-abort"))),
                    hostCtx1Replacement
                )
                gate.complete(Unit)
                job.join()
            }
            expect(abortReply?.get("ok")?.asBoolean(false)).toBe(true)
            expect(abortReply?.get("data")?.asBoolean(false)).toBe(true)
            expect("wv11-live-abort" in handler.abortedIds).toBe(true)
        } finally {
            plugin.onHostSessionDetached(hostCtx1Replacement)
            plugin.onHostSessionDetached(unattachedCtx)
        }
    }

    it("covers NjsPaymentsBridge non-new calls, .name, request properties, validation failures, List/null details, array-like methodData, and complete()", timeoutMs = 15_000L) {
        val handler = Wave11PaymentHandler()
        var returnMinimalResponse = false
        handler.responseFactory = { reqId, methodData, _, _ ->
            if (returnMinimalResponse) {
                PaymentResponse(
                    requestId = reqId,
                    methodName = methodData.first().supportedMethods
                )
            } else {
                PaymentResponse(
                    requestId = reqId,
                    methodName = methodData.first().supportedMethods,
                    details = mapOf(
                        "arr" to listOf("x", 42, true, null),
                        "nil" to null,
                        "num" to 7
                    ),
                    shippingAddress = PaymentAddress(country = "US", city = "SF"),
                    shippingOption = "std",
                    payerName = "Grace",
                    payerEmail = "grace@test.dev",
                    payerPhone = "+1-800-555-0199"
                )
            }
        }
        val manager = PaymentRequestManager()
        manager.registerPaymentHandler(handler)
        val plugin = PaymentsWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-pay-11-js",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)
        val jsErrors = ArrayList<String>()
        runtime = createWave11PaymentsRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__w11 = {};
                  function syncErr(fn) {
                    try { fn(); return ''; } catch (e) { return (e && e.name) ? e.name : String(e); }
                  }

                  var validMethods = [{ supportedMethods: 'https://pay.wave11.dev' }];
                  var validDetails = { total: { label: 'T', amount: { currency: 'USD', value: '5.00' } } };

                  var reqNoNew = PaymentRequest(validMethods, validDetails);
                  window.__w11.names = [
                    PaymentRequest.name,
                    PaymentResponse.name,
                    PaymentAddress.name,
                    PaymentRequestUpdateEvent.name,
                    PaymentMethodChangeEvent.name,
                    reqNoNew.show.name
                  ].join('|');

                  var updBlank = new PaymentRequestUpdateEvent();
                  var updNull = new PaymentRequestUpdateEvent(null);
                  var mceNoNew = PaymentMethodChangeEvent('paymentmethodchange');
                  var mceBlank = new PaymentMethodChangeEvent();
                  var mceEmptyDict = new PaymentMethodChangeEvent('paymentmethodchange', {});
                  window.__w11.evts = [
                    reqNoNew instanceof PaymentRequest,
                    updBlank.type === '',
                    updNull.type === '',
                    mceNoNew instanceof PaymentMethodChangeEvent,
                    mceNoNew.methodName === '',
                    mceNoNew.methodDetails === null,
                    mceBlank.type === '',
                    mceEmptyDict.methodName === '',
                    mceEmptyDict.methodDetails === null
                  ].join('|');

                  window.__w11.valErrs = [
                    syncErr(function() { new PaymentRequest(null, validDetails); }),
                    syncErr(function() { new PaymentRequest(undefined, validDetails); }),
                    syncErr(function() { new PaymentRequest('not-array', validDetails); }),
                    syncErr(function() { new PaymentRequest([{ supportedMethods: null }], validDetails); }),
                    syncErr(function() { new PaymentRequest(validMethods, { total: { label: 'Neg', amount: { currency: 'USD', value: '-1.00' } } }); }),
                    syncErr(function() {
                      new PaymentRequest(validMethods, {
                        total: validDetails.total,
                        shippingOptions: [
                          { id: 'dup', label: 'A', amount: { currency: 'USD', value: '1.00' } },
                          { id: 'dup', label: 'B', amount: { currency: 'USD', value: '2.00' } }
                        ]
                      });
                    })
                  ].join('|');

                  // Array-like methodData, function value in data, blank id, partial item/shippingOption/modifiers, null shippingType
                  var reqFull = new PaymentRequest(
                    { length: 1, 0: { supportedMethods: 'https://pay.wave11.dev', data: { fn: function() {}, undef: undefined } } },
                    {
                      id: '   ',
                      total: { amount: { currency: 'USD', value: '8.00' } },
                      shippingOptions: [{ id: 's1', amount: { currency: 'USD', value: '0.00' }, selected: false }],
                      modifiers: [null, { supportedMethods: 'https://pay.wave11.dev' }]
                    },
                    { requestPayerPhone: true, shippingType: null }
                  );
                  window.__w11.beforeShow = [
                    reqFull.shippingAddress === null,
                    reqFull.shippingOption === null,
                    reqFull.shippingType
                  ].join('|');

                  reqFull.show().then(function(resp) {
                    var json = resp.toJSON();
                    window.__w11.afterShow = [
                      reqFull.shippingAddress instanceof PaymentAddress,
                      reqFull.shippingAddress.city,
                      reqFull.shippingOption,
                      resp.details.arr[0],
                      resp.details.arr[1],
                      resp.details.arr[2],
                      resp.details.arr[3] === undefined,
                      resp.details.nil === undefined,
                      resp.details.num,
                      resp.payerPhone,
                      json.payerPhone,
                      json.shippingOption
                    ].join('|');
                    return resp.complete();
                  }).then(function() {
                    window.__w11.completedDefault = true;
                  }).catch(function(e) {
                    window.__w11.err = e.name + ':' + e.message;
                  });
                </script></body></html>
                """.trimIndent(),
                "https://shop.test/w11"
            )
            repeat(8) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("window.__w11.err || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("window.__w11.names").second).toEqual(
                "PaymentRequest|PaymentResponse|PaymentAddress|PaymentRequestUpdateEvent|PaymentMethodChangeEvent|show"
            )
            expect(runtime.evaluateJavaScript("window.__w11.evts").second).toEqual(
                "true|true|true|true|true|true|true|true|true"
            )
            expect(runtime.evaluateJavaScript("window.__w11.valErrs").second).toEqual(
                "TypeError|TypeError|RangeError|RangeError|TypeError|TypeError"
            )
            expect(runtime.evaluateJavaScript("window.__w11.beforeShow").second).toEqual("true|true|shipping")
            expect(runtime.evaluateJavaScript("window.__w11.afterShow").second).toEqual(
                "true|SF|std|x|42|true|true|true|7|+1-800-555-0199|+1-800-555-0199|std"
            )
            expect(runtime.evaluateJavaScript("String(window.__w11.completedDefault)").second).toEqual("true")
            expect(handler.completedStatuses.last().second).toBe(PaymentCompleteStatus.UNKNOWN)

            // Minimal PaymentResponse with all optional fields null -> exercises Null branches in buildResponseObject & toJSON()
            returnMinimalResponse = true
            runtime.evaluateJavaScript(
                """
                window.__w11Min = {};
                var rMin = new PaymentRequest(
                  [{ supportedMethods: 'https://pay.wave11.dev' }],
                  { id: 'w11-min-resp', total: { label: 'M', amount: { currency: 'USD', value: '1.00' } } }
                );
                rMin.show().then(function(resp) {
                  var j = resp.toJSON();
                  window.__w11Min.res = [
                    resp.shippingOption === null,
                    resp.payerName === null,
                    resp.payerEmail === null,
                    resp.payerPhone === null,
                    resp.shippingAddress === null,
                    j.shippingOption === null,
                    j.payerName === null,
                    j.payerEmail === null,
                    j.payerPhone === null
                  ].join('|');
                  return resp.complete('success');
                });
                """.trimIndent()
            )
            repeat(6) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__w11Min.res").second).toEqual(
                "true|true|true|true|true|true|true|true|true"
            )
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("covers NjsPaymentsBridge show() host errors/exceptions, unwrapOkOrThrow defaults, interactive resetForNewDocument, stale epoch, and DOMException fallback", timeoutMs = 15_000L) {
        PaymentsWebViewExtension.register()
        val plugin = WebViewFeaturePluginRegistry.find(PaymentsWebViewFeaturePlugin.PLUGIN_ID)!!
        var mode = "okMin"
        val abortedIds = ArrayList<String>()
        val jsErrors = ArrayList<String>()

        val runtime = createWave11PaymentsRuntime(jsErrors = jsErrors) { _, command, payload ->
            if (command == PaymentsWebViewFeaturePlugin.CMD_ABORT) {
                if (mode == "throwAbort") {
                    throw IllegalStateException("Abort IPC down")
                }
                payload?.get("requestId")?.asString()?.let { abortedIds.add(it) }
                return@createWave11PaymentsRuntime BinaryValue.ofObject(
                    linkedMapOf("ok" to BinaryValue.ofBoolean(true), "data" to BinaryValue.ofBoolean(true))
                )
            }
            when (mode) {
                "nullHost" -> null
                "errBlank" -> BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(false)))
                "okNoData" -> BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true)))
                "throwHost" -> throw IllegalStateException("Host IPC crashed")
                else -> BinaryValue.ofObject(
                    linkedMapOf(
                        "ok" to BinaryValue.ofBoolean(true),
                        "data" to BinaryValue.ofObject(
                            linkedMapOf(
                                "requestId" to BinaryValue.ofString(""),
                                "methodName" to BinaryValue.ofString("https://pay.wave11.dev")
                            )
                        )
                    )
                )
            }
        }

        try {
            runtime.loadHtml("<html><body></body></html>", "https://shop.test/w11-err")

            // okMin on show(): blank response requestId keeps model.hostRequestId fallback to model.id, response.requestId is "", null shippingAddress, null details
            runtime.evaluateJavaScript(
                """
                window.__e11 = {};
                var validM = [{ supportedMethods: 'https://pay.wave11.dev' }];
                var validD = { id: 'local-fallback-id', total: { label: 'T', amount: { currency: 'USD', value: '1.00' } } };
                new PaymentRequest(validM, validD).show().then(function(r) {
                  window.__e11.minOk = r.requestId + '|' + (r.shippingAddress === null);
                });
                """.trimIndent()
            )
            repeat(4) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__e11.minOk").second).toEqual("|true")

            // okNoData on canMakePayment() -> unwrapOkOrThrow returns BinaryValue.Null
            mode = "okNoData"
            runtime.evaluateJavaScript(
                """
                new PaymentRequest(validM, validD).canMakePayment().then(function(v) {
                  window.__e11.noData = String(v);
                });
                """.trimIndent()
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__e11.noData").second).toEqual("false")

            // errBlank on canMakePayment() -> default errorName "AbortError" & default message
            mode = "errBlank"
            runtime.evaluateJavaScript(
                """
                new PaymentRequest(validM, validD).canMakePayment().catch(function(e) {
                  window.__e11.errBlank = e.name + ':' + e.message;
                });
                """.trimIndent()
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__e11.errBlank").second).toEqual("AbortError:Payment operation failed.")

            // nullHost on show() -> catch around unwrapOkOrThrow resets state to closed and rejects
            mode = "nullHost"
            runtime.evaluateJavaScript(
                """
                var rNullShow = new PaymentRequest(validM, validD);
                rNullShow.show().catch(function(e) {
                  window.__e11.nullShow = e.name;
                  return rNullShow.abort().catch(function(e2) { window.__e11.nullShowAfterAbort = e2.name; });
                });
                """.trimIndent()
            )
            repeat(4) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__e11.nullShow").second).toEqual("NotSupportedError")
            expect(runtime.evaluateJavaScript("window.__e11.nullShowAfterAbort").second).toEqual("InvalidStateError")

            // throwHost on show() -> catch around sendHostPluginRequest + toJsError fallback "AbortError"
            mode = "throwHost"
            runtime.evaluateJavaScript(
                """
                new PaymentRequest(validM, validD).show().catch(function(e) {
                  window.__e11.throwShow = e.name + ':' + e.message;
                });
                """.trimIndent()
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__e11.throwShow").second).toEqual("AbortError:Host IPC crashed")

            // Fallback createDomException when DOMException is temporarily unavailable
            runtime.evaluateJavaScript(
                """
                var origDomExc = globalThis.DOMException;
                globalThis.DOMException = undefined;
                new PaymentRequest(validM, validD).abort().catch(function(e) {
                  window.__e11.fallbackDomExc = e.name + ':' + e.message;
                });
                globalThis.DOMException = origDomExc;
                """.trimIndent()
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__e11.fallbackDomExc").second)
                .toEqual("InvalidStateError:Cannot abort a PaymentRequest that is not interactive.")

            // Trigger resetForNewDocument() while a PaymentRequest is in "interactive" state before microtask pumps
            mode = "okMin"
            try {
                runtime.evaluateJavaScript(
                    """
                    var rReset1 = new PaymentRequest(
                      [{ supportedMethods: 'https://pay.wave11.dev' }],
                      { id: 'interactive-reset-1', total: { label: 'R1', amount: { currency: 'USD', value: '1.00' } } }
                    );
                    rReset1.show();
                    throw new Error('halt_before_pump_1');
                    """.trimIndent()
                )
            } catch (_: IllegalStateException) {
            }
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(true)
            plugin.onDocumentDisposed(runtime.engine)
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)
            expect("interactive-reset-1" in abortedIds).toBe(true)
            // Pumping now executes the queued microtask with stale docEpoch -> early return
            runtime.stepPeriodicTick(5f)

            // Trigger resetForNewDocument() when CMD_ABORT throws -> catch block safely swallows error
            mode = "throwAbort"
            try {
                runtime.evaluateJavaScript(
                    """
                    var rReset2 = new PaymentRequest(
                      [{ supportedMethods: 'https://pay.wave11.dev' }],
                      { id: 'interactive-reset-2', total: { label: 'R2', amount: { currency: 'USD', value: '1.00' } } }
                    );
                    rReset2.show();
                    throw new Error('halt_before_pump_2');
                    """.trimIndent()
                )
            } catch (_: IllegalStateException) {
            }
            runtime.loadHtml("<html><body>after</body></html>", "https://shop.test/w11-after")
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
