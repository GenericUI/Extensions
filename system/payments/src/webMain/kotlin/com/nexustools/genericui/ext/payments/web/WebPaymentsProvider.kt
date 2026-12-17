package com.nexustools.genericui.ext.payments.web

import com.nexustools.genericui.ext.payments.PaymentAddress
import com.nexustools.genericui.ext.payments.PaymentCompleteStatus
import com.nexustools.genericui.ext.payments.PaymentDetailsInit
import com.nexustools.genericui.ext.payments.PaymentItem
import com.nexustools.genericui.ext.payments.PaymentMethodData
import com.nexustools.genericui.ext.payments.PaymentOptions
import com.nexustools.genericui.ext.payments.PaymentProvider
import com.nexustools.genericui.ext.payments.PaymentResponse
import com.nexustools.genericui.ext.payments.PaymentsUnsupportedException
import com.nexustools.knode.codecs.BinaryObjectCodec
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Browser (`jsMain` & `wasmJsMain`) [PaymentProvider] wrapping `window.PaymentRequest`.
 */
internal class WebPaymentsProvider : PaymentProvider {
    override val backendId: String = "web-payment-request"

    override val isSupported: Boolean
        get() = WebPaymentsInterop.isSupported()

    override suspend fun canMakePayment(methodData: List<PaymentMethodData>): Boolean {
        if (!isSupported) return false
        val mJson = encodeMethodDataJson(methodData)
        val dJson = """{"total":{"label":"Check","amount":{"currency":"USD","value":"0.00"}}}"""
        val oJson = "{}"
        return suspendCancellableCoroutine { cont ->
            WebPaymentsInterop.canMakePayment(
                methodDataJson = mJson,
                detailsJson = dJson,
                optionsJson = oJson,
                onResult = { if (cont.isActive) cont.resume(it) },
                onError = { errName, msg ->
                    if (cont.isActive) {
                        cont.resumeWithException(PaymentsUnsupportedException(errName, backendId, msg))
                    }
                }
            )
        }
    }

    override suspend fun hasEnrolledInstrument(methodData: List<PaymentMethodData>): Boolean {
        if (!isSupported) return false
        val mJson = encodeMethodDataJson(methodData)
        val dJson = """{"total":{"label":"Check","amount":{"currency":"USD","value":"0.00"}}}"""
        val oJson = "{}"
        return suspendCancellableCoroutine { cont ->
            WebPaymentsInterop.hasEnrolledInstrument(
                methodDataJson = mJson,
                detailsJson = dJson,
                optionsJson = oJson,
                onResult = { if (cont.isActive) cont.resume(it) },
                onError = { errName, msg ->
                    if (cont.isActive) {
                        cont.resumeWithException(PaymentsUnsupportedException(errName, backendId, msg))
                    }
                }
            )
        }
    }

    override suspend fun show(
        requestId: String,
        methodData: List<PaymentMethodData>,
        details: PaymentDetailsInit,
        options: PaymentOptions
    ): PaymentResponse {
        if (!isSupported) {
            throw PaymentsUnsupportedException(
                errorName = PaymentsUnsupportedException.NOT_SUPPORTED_ERROR,
                backendName = backendId,
                message = "Browser window.PaymentRequest is unavailable."
            )
        }
        val mJson = encodeMethodDataJson(methodData)
        val dJson = encodeDetailsJson(requestId, details)
        val oJson = encodeOptionsJson(options)
        val encoded = suspendCancellableCoroutine<String> { cont ->
            WebPaymentsInterop.show(
                requestId = requestId,
                methodDataJson = mJson,
                detailsJson = dJson,
                optionsJson = oJson,
                onResult = { if (cont.isActive) cont.resume(it) },
                onError = { errName, msg ->
                    if (cont.isActive) {
                        cont.resumeWithException(PaymentsUnsupportedException(errName, backendId, msg))
                    }
                }
            )
        }
        return decodePaymentResponse(requestId, encoded)
    }

    override suspend fun complete(requestId: String, status: PaymentCompleteStatus) {
        if (!isSupported) return
        suspendCancellableCoroutine<Unit> { cont ->
            WebPaymentsInterop.complete(
                requestId = requestId,
                status = status.wireValue,
                onResult = { if (cont.isActive) cont.resume(Unit) },
                onError = { errName, msg ->
                    if (cont.isActive) {
                        cont.resumeWithException(PaymentsUnsupportedException(errName, backendId, msg))
                    }
                }
            )
        }
    }

    override suspend fun abort(requestId: String) {
        if (!isSupported) return
        suspendCancellableCoroutine<Unit> { cont ->
            WebPaymentsInterop.abort(
                requestId = requestId,
                onResult = { if (cont.isActive) cont.resume(Unit) },
                onError = { errName, msg ->
                    if (cont.isActive) {
                        cont.resumeWithException(PaymentsUnsupportedException(errName, backendId, msg))
                    }
                }
            )
        }
    }

    private fun encodeMethodDataJson(methodData: List<PaymentMethodData>): String = buildString {
        append('[')
        methodData.forEachIndexed { idx, m ->
            if (idx > 0) append(',')
            append("{\"supportedMethods\":\"").append(escapeJson(m.supportedMethods)).append('"')
            if (m.data.isNotEmpty()) {
                append(",\"data\":").append(encodeAnyToJson(m.data))
            }
            append('}')
        }
        append(']')
    }

    private fun encodeDetailsJson(requestId: String, details: PaymentDetailsInit): String = buildString {
        append("{\"id\":\"").append(escapeJson(details.id ?: requestId)).append("\",")
        append("\"total\":").append(encodeItemJson(details.total))
        if (details.displayItems.isNotEmpty()) {
            append(",\"displayItems\":[")
            details.displayItems.forEachIndexed { idx, it ->
                if (idx > 0) append(',')
                append(encodeItemJson(it))
            }
            append(']')
        }
        if (details.shippingOptions.isNotEmpty()) {
            append(",\"shippingOptions\":[")
            details.shippingOptions.forEachIndexed { idx, opt ->
                if (idx > 0) append(',')
                append("{\"id\":\"").append(escapeJson(opt.id))
                    .append("\",\"label\":\"").append(escapeJson(opt.label))
                    .append("\",\"amount\":{\"currency\":\"").append(escapeJson(opt.amount.currency))
                    .append("\",\"value\":\"").append(escapeJson(opt.amount.value))
                    .append("\"},\"selected\":").append(opt.selected).append('}')
            }
            append(']')
        }
        append('}')
    }

    private fun encodeItemJson(item: PaymentItem): String =
        "{\"label\":\"${escapeJson(item.label)}\",\"amount\":{\"currency\":\"${escapeJson(item.amount.currency)}\",\"value\":\"${escapeJson(item.amount.value)}\"},\"pending\":${item.pending}}"

    private fun encodeOptionsJson(options: PaymentOptions): String =
        "{\"requestPayerName\":${options.requestPayerName},\"requestPayerEmail\":${options.requestPayerEmail},\"requestPayerPhone\":${options.requestPayerPhone},\"requestShipping\":${options.requestShipping},\"shippingType\":\"${escapeJson(options.shippingType)}\"}"

    private fun decodePaymentResponse(defaultRequestId: String, encoded: String): PaymentResponse {
        val root = BinaryObjectCodec.jsonToValue(encoded)
        val reqId = root["requestId"]?.asString()?.takeIf { it.isNotEmpty() } ?: defaultRequestId
        val methodName = root["methodName"]?.asString().orEmpty()
        val shippingOption = root["shippingOption"]?.asString()?.takeIf { it.isNotEmpty() }
        val payerName = root["payerName"]?.asString()?.takeIf { it.isNotEmpty() }
        val payerEmail = root["payerEmail"]?.asString()?.takeIf { it.isNotEmpty() }
        val payerPhone = root["payerPhone"]?.asString()?.takeIf { it.isNotEmpty() }
        val addrNode = root["shippingAddress"]?.takeIf { !it.isNull }
        val address = addrNode?.let { a ->
            val lines = a["addressLine"]?.arrayElements
                ?.mapNotNull { it.asString()?.takeIf { line -> line.isNotEmpty() } }
                .orEmpty()
            PaymentAddress(
                country = a["country"]?.asString().orEmpty(),
                addressLine = lines,
                region = a["region"]?.asString().orEmpty(),
                city = a["city"]?.asString().orEmpty(),
                postalCode = a["postalCode"]?.asString().orEmpty(),
                recipient = a["recipient"]?.asString().orEmpty(),
                phone = a["phone"]?.asString().orEmpty()
            )
        }
        val rawDetailsStr = root["detailsJson"]?.asString()?.takeIf { it.isNotEmpty() }
        val detailsMap = if (rawDetailsStr != null) mapOf("rawJson" to rawDetailsStr) else emptyMap()
        return PaymentResponse(
            requestId = reqId,
            methodName = methodName,
            details = detailsMap,
            shippingAddress = address,
            shippingOption = shippingOption,
            payerName = payerName,
            payerEmail = payerEmail,
            payerPhone = payerPhone
        )
    }

    private fun encodeAnyToJson(value: Any?): String = when (value) {
        null -> "null"
        is Boolean -> value.toString()
        is Number -> value.toString()
        is String -> "\"${escapeJson(value)}\""
        is Map<*, *> -> buildString {
            append('{')
            var first = true
            for ((k, v) in value) {
                if (k == null) continue
                if (!first) append(',')
                first = false
                append('"').append(escapeJson(k.toString())).append("\":").append(encodeAnyToJson(v))
            }
            append('}')
        }
        is Iterable<*> -> value.joinToString(",", "[", "]") { encodeAnyToJson(it) }
        else -> "\"${escapeJson(value.toString())}\""
    }

    private fun escapeJson(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }
}
