@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.payments.webview

import com.nexustools.genericui.ext.payments.PaymentAddress
import com.nexustools.genericui.ext.payments.PaymentCompleteStatus
import com.nexustools.genericui.ext.payments.PaymentCurrencyAmount
import com.nexustools.genericui.ext.payments.PaymentDetailsInit
import com.nexustools.genericui.ext.payments.PaymentDetailsModifier
import com.nexustools.genericui.ext.payments.PaymentItem
import com.nexustools.genericui.ext.payments.PaymentMethodData
import com.nexustools.genericui.ext.payments.PaymentOptions
import com.nexustools.genericui.ext.payments.PaymentRequestManager
import com.nexustools.genericui.ext.payments.PaymentResponse
import com.nexustools.genericui.ext.payments.PaymentShippingOption
import com.nexustools.genericui.ext.payments.PaymentsUnsupportedException
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.concurrent.atomics.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking

/**
 * [WebViewFeaturePlugin] (`genericui.payments`) bridging the W3C Payment Request API
 * (`PaymentRequest`, `PaymentResponse`, `PaymentAddress`) to [PaymentRequestManager] over IPC.
 */
class PaymentsWebViewFeaturePlugin(
    private val manager: PaymentRequestManager = PaymentRequestManager.shared
) : WebViewFeaturePlugin {

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = WebViewCapabilities.FEATURE_PAYMENTS
    override val defaultEnabled: Boolean = false

    private class TrackedJob(
        val job: Job,
        val cancelledByDetach: AtomicBoolean = AtomicBoolean(false)
    )

    private val lock = KNodePlatformLock()
    private val activeContextsByWebView = LinkedHashMap<String, WebViewHostPluginContext>()
    private val activeJobsByWebView = LinkedHashMap<String, MutableSet<TrackedJob>>()
    private val activeRequestIdsByWebView = LinkedHashMap<String, MutableSet<String>>()
    private val bridgesByRuntime = LinkedHashMap<WebViewWorkerRuntime, NjsPaymentsBridge>()
    private val bridgesByEngine = LinkedHashMap<WebAlienDocumentEngine, NjsPaymentsBridge>()

    private inline fun <T> withLock(block: () -> T): T =
        lock.withLock(block)

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return
        val bridge = NjsPaymentsBridge(context)
        withLock {
            bridgesByRuntime[context.runtime] = bridge
            bridgesByEngine[context.engine] = bridge
        }
        bridge.install()
    }

    override fun hasPendingAsyncWork(runtime: WebViewWorkerRuntime): Boolean {
        val bridge = withLock {
            bridgesByRuntime[runtime] ?: bridgesByEngine[runtime.engine]
        } ?: return false
        return bridge.hasPendingAsyncWork()
    }

    override fun onDocumentDisposed(engine: WebAlienDocumentEngine) {
        // Never remove or permanently dispose the bridge here because onDocumentDisposed runs
        // on every navigation (including about:blank); reset document-scoped state cleanly.
        val bridge = withLock {
            bridgesByEngine[engine]
        } ?: return
        bridge.resetForNewDocument()
    }

    override fun onHostSessionAttached(context: WebViewHostPluginContext) {
        withLock {
            activeContextsByWebView[context.webViewId] = context
            if (context.webViewId !in activeJobsByWebView) {
                activeJobsByWebView[context.webViewId] = LinkedHashSet()
            }
            if (context.webViewId !in activeRequestIdsByWebView) {
                activeRequestIdsByWebView[context.webViewId] = LinkedHashSet()
            }
        }
    }

    override fun onHostSessionDetached(context: WebViewHostPluginContext) {
        val (jobsToCancel, reqIdsToAbort) = withLock {
            if (activeContextsByWebView[context.webViewId] === context) {
                activeContextsByWebView.remove(context.webViewId)
            }
            val jobs = activeJobsByWebView.remove(context.webViewId)?.toList().orEmpty()
            val reqs = activeRequestIdsByWebView.remove(context.webViewId)?.toList().orEmpty()
            jobs to reqs
        }
        for (reqId in reqIdsToAbort) {
            try {
                runBlocking { manager.abort(reqId) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Error) {
                throw err
            } catch (_: Exception) {
                // Best-effort abort while tearing down detached WebView session.
            }
        }
        for (tracked in jobsToCancel) {
            tracked.cancelledByDetach.store(true)
            tracked.job.cancel(CancellationException("WebView payment session detached."))
        }
    }

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        CMD_CAN_MAKE_PAYMENT -> runTracked(context) {
            val methods = decodeMethodData(payload?.get("methodData"))
            okResult(BinaryValue.ofBoolean(manager.canMakePayment(methods)))
        }
        CMD_HAS_ENROLLED_INSTRUMENT -> runTracked(context) {
            val methods = decodeMethodData(payload?.get("methodData"))
            okResult(BinaryValue.ofBoolean(manager.hasEnrolledInstrument(methods)))
        }
        CMD_SHOW -> runTracked(context) {
            val methods = decodeMethodData(payload?.get("methodData"))
            val details = decodeDetails(payload?.get("details"))
            val options = decodeOptions(payload?.get("options"))
            val allocatedId = details.id ?: manager.allocateRequestId()
            val normalizedDetails = if (details.id == allocatedId) details else details.copy(id = allocatedId)
            withLock {
                activeRequestIdsByWebView.getOrPut(context.webViewId) { LinkedHashSet() }.add(allocatedId)
            }
            var succeeded = false
            try {
                val resp = manager.show(methods, normalizedDetails, options)
                succeeded = true
                okResult(encodeResponse(resp))
            } finally {
                if (!succeeded) {
                    withLock {
                        activeRequestIdsByWebView[context.webViewId]?.remove(allocatedId)
                    }
                }
            }
        }
        CMD_ABORT -> runTracked(context) {
            val payReqId = payload?.get("requestId")?.asString()?.takeIf { it.isNotBlank() }
                ?: throw PaymentsUnsupportedException(
                    PaymentsUnsupportedException.INVALID_STATE_ERROR,
                    "payments-webview",
                    "Missing requestId for abort."
                )
            withLock {
                activeRequestIdsByWebView[context.webViewId]?.remove(payReqId)
            }
            manager.abort(payReqId)
            okResult(BinaryValue.ofBoolean(true))
        }
        CMD_COMPLETE -> runTracked(context) {
            val payReqId = payload?.get("requestId")?.asString()?.takeIf { it.isNotBlank() }
                ?: throw PaymentsUnsupportedException(
                    PaymentsUnsupportedException.INVALID_STATE_ERROR,
                    "payments-webview",
                    "Missing requestId for complete."
                )
            val status = PaymentCompleteStatus.fromWireValue(
                payload["status"]?.takeIf { !it.isNull }?.asString(),
                "payments-webview"
            )
            withLock {
                activeRequestIdsByWebView[context.webViewId]?.remove(payReqId)
            }
            manager.complete(payReqId, status)
            okResult(BinaryValue.ofBoolean(true))
        }
        else -> null
    }

    private fun runTracked(
        context: WebViewHostPluginContext,
        block: suspend () -> BinaryValue
    ): BinaryValue {
        var tracked: TrackedJob? = null
        return try {
            runBlocking {
                val job = coroutineContext[Job]
                if (job != null) {
                    val entry = TrackedJob(job)
                    tracked = entry
                    withLock {
                        activeJobsByWebView.getOrPut(context.webViewId) { LinkedHashSet() }.add(entry)
                    }
                }
                try {
                    block()
                } finally {
                    val entry = tracked
                    if (entry != null) {
                        withLock {
                            activeJobsByWebView[context.webViewId]?.remove(entry)
                        }
                    }
                }
            }
        } catch (e: PaymentsUnsupportedException) {
            errResult(e.errorName, e.message ?: "Payment operation failed.")
        } catch (ce: CancellationException) {
            if (tracked?.cancelledByDetach?.load() == true) {
                errResult(PaymentsUnsupportedException.ABORT_ERROR, "Payment session detached.")
            } else {
                throw ce
            }
        } catch (e: Exception) {
            errResult(PaymentsUnsupportedException.ABORT_ERROR, e.message ?: "Payment operation aborted.")
        }
    }

    private fun decodeMethodData(valArr: BinaryValue?): List<PaymentMethodData> =
        valArr?.arrayElements?.map { elem ->
            val supported = elem["supportedMethods"]?.asString().orEmpty()
            val dataMap = decodeAnyMap(elem["data"])
            PaymentMethodData(supportedMethods = supported, data = dataMap)
        }.orEmpty()

    private fun decodeDetails(valObj: BinaryValue?): PaymentDetailsInit {
        if (valObj == null || valObj.isNull) {
            throw PaymentsUnsupportedException(
                PaymentsUnsupportedException.TYPE_ERROR,
                "payments-webview",
                "Missing PaymentDetailsInit."
            )
        }
        val id = valObj["id"]?.takeIf { !it.isNull }?.asString()
        val total = decodeItem(valObj["total"])
        val displayItems = valObj["displayItems"]?.arrayElements?.map { decodeItem(it) }.orEmpty()
        val shippingOptions = valObj["shippingOptions"]?.arrayElements?.map { opt ->
            PaymentShippingOption(
                id = opt["id"]?.asString().orEmpty(),
                label = opt["label"]?.asString().orEmpty(),
                amount = decodeAmount(opt["amount"]),
                selected = opt["selected"]?.asBoolean(false) == true
            )
        }.orEmpty()
        val modifiers = valObj["modifiers"]?.arrayElements?.map { mod ->
            PaymentDetailsModifier(
                supportedMethods = mod["supportedMethods"]?.asString().orEmpty(),
                total = mod["total"]?.takeIf { !it.isNull }?.let { decodeItem(it) },
                additionalDisplayItems = mod["additionalDisplayItems"]?.arrayElements?.map { decodeItem(it) }.orEmpty(),
                data = decodeAnyMap(mod["data"])
            )
        }.orEmpty()
        return PaymentDetailsInit(
            id = id,
            total = total,
            displayItems = displayItems,
            shippingOptions = shippingOptions,
            modifiers = modifiers
        )
    }

    private fun decodeItem(valObj: BinaryValue?): PaymentItem {
        val label = valObj?.get("label")?.asString().orEmpty()
        val amount = decodeAmount(valObj?.get("amount"))
        val pending = valObj?.get("pending")?.asBoolean(false) == true
        return PaymentItem(label = label, amount = amount, pending = pending)
    }

    private fun decodeAmount(valObj: BinaryValue?): PaymentCurrencyAmount {
        val currency = valObj?.get("currency")?.asString().orEmpty()
        val value = valObj?.get("value")?.asString().orEmpty()
        return PaymentCurrencyAmount(currency = currency, value = value)
    }

    private fun decodeOptions(valObj: BinaryValue?): PaymentOptions {
        if (valObj == null || valObj.isNull) return PaymentOptions()
        return PaymentOptions(
            requestPayerName = valObj["requestPayerName"]?.asBoolean(false) == true,
            requestPayerEmail = valObj["requestPayerEmail"]?.asBoolean(false) == true,
            requestPayerPhone = valObj["requestPayerPhone"]?.asBoolean(false) == true,
            requestShipping = valObj["requestShipping"]?.asBoolean(false) == true,
            shippingType = valObj["shippingType"]?.takeIf { !it.isNull }?.asString() ?: "shipping"
        )
    }

    private fun decodeAnyMap(value: BinaryValue?): Map<String, Any?> {
        if (value == null || value.isNull) return emptyMap()
        val raw = value.toPlainValue() as? Map<*, *> ?: return emptyMap()
        val out = LinkedHashMap<String, Any?>(raw.size)
        for ((k, v) in raw) {
            if (k != null) out[k.toString()] = v
        }
        return out
    }

    private fun encodeResponse(resp: PaymentResponse): BinaryValue {
        val map = linkedMapOf<String, BinaryValue>(
            "requestId" to BinaryValue.ofString(resp.requestId),
            "methodName" to BinaryValue.ofString(resp.methodName),
            "details" to BinaryObjectCodec.toValue(resp.details)
        )
        resp.shippingOption?.let { map["shippingOption"] = BinaryValue.ofString(it) }
        resp.payerName?.let { map["payerName"] = BinaryValue.ofString(it) }
        resp.payerEmail?.let { map["payerEmail"] = BinaryValue.ofString(it) }
        resp.payerPhone?.let { map["payerPhone"] = BinaryValue.ofString(it) }
        resp.shippingAddress?.let { map["shippingAddress"] = encodeAddress(it) }
        return BinaryValue.ofObject(map)
    }

    private fun encodeAddress(addr: PaymentAddress): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "country" to BinaryValue.ofString(addr.country),
            "addressLine" to BinaryValue.ofArray(addr.addressLine.map { BinaryValue.ofString(it) }),
            "region" to BinaryValue.ofString(addr.region),
            "city" to BinaryValue.ofString(addr.city),
            "dependentLocality" to BinaryValue.ofString(addr.dependentLocality),
            "postalCode" to BinaryValue.ofString(addr.postalCode),
            "sortingCode" to BinaryValue.ofString(addr.sortingCode),
            "organization" to BinaryValue.ofString(addr.organization),
            "recipient" to BinaryValue.ofString(addr.recipient),
            "phone" to BinaryValue.ofString(addr.phone)
        )
    )

    private fun okResult(data: BinaryValue): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "ok" to BinaryValue.ofBoolean(true),
            "data" to data
        )
    )

    private fun errResult(errorName: String, message: String): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "ok" to BinaryValue.ofBoolean(false),
            "errorName" to BinaryValue.ofString(errorName),
            "message" to BinaryValue.ofString(message)
        )
    )

    companion object {
        const val PLUGIN_ID: String = "genericui.payments"
        const val CMD_CAN_MAKE_PAYMENT: String = "canMakePayment"
        const val CMD_HAS_ENROLLED_INSTRUMENT: String = "hasEnrolledInstrument"
        const val CMD_SHOW: String = "show"
        const val CMD_ABORT: String = "abort"
        const val CMD_COMPLETE: String = "complete"
    }
}
