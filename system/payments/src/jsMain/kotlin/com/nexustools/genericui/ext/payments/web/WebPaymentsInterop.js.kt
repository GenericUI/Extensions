package com.nexustools.genericui.ext.payments.web

internal actual object WebPaymentsInterop {
    private val activeRequests = LinkedHashMap<String, dynamic>()
    private val pendingResponses = LinkedHashMap<String, dynamic>()

    actual fun isSupported(): Boolean =
        js("typeof window !== 'undefined' && typeof window.PaymentRequest === 'function'") as Boolean

    actual fun canMakePayment(
        methodDataJson: String,
        detailsJson: String,
        optionsJson: String,
        onResult: (Boolean) -> Unit,
        onError: (String, String) -> Unit
    ) {
        if (!isSupported()) {
            onResult(false)
            return
        }
        try {
            val req = constructRequest(methodDataJson, detailsJson, optionsJson)
            req.canMakePayment().then(
                { v: dynamic -> onResult(v == true); null },
                { err: dynamic -> onError(errName(err), errMsg(err)); null }
            )
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            onError("TypeError", t.message ?: "PaymentRequest construction failed")
        }
    }

    actual fun hasEnrolledInstrument(
        methodDataJson: String,
        detailsJson: String,
        optionsJson: String,
        onResult: (Boolean) -> Unit,
        onError: (String, String) -> Unit
    ) {
        if (!isSupported()) {
            onResult(false)
            return
        }
        try {
            val req = constructRequest(methodDataJson, detailsJson, optionsJson)
            if (jsTypeOf(req.hasEnrolledInstrument) != "function") {
                req.canMakePayment().then(
                    { v: dynamic -> onResult(v == true); null },
                    { err: dynamic -> onError(errName(err), errMsg(err)); null }
                )
                return
            }
            req.hasEnrolledInstrument().then(
                { v: dynamic -> onResult(v == true); null },
                { err: dynamic -> onError(errName(err), errMsg(err)); null }
            )
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            onError("TypeError", t.message ?: "PaymentRequest construction failed")
        }
    }

    actual fun show(
        requestId: String,
        methodDataJson: String,
        detailsJson: String,
        optionsJson: String,
        onResult: (String) -> Unit,
        onError: (String, String) -> Unit
    ) {
        if (!isSupported()) {
            onError("NotSupportedError", "window.PaymentRequest is unavailable.")
            return
        }
        try {
            val req = constructRequest(methodDataJson, detailsJson, optionsJson)
            activeRequests[requestId] = req
            req.show().then(
                { resp: dynamic ->
                    activeRequests.remove(requestId)
                    pendingResponses[requestId] = resp
                    onResult(encodeResponse(resp))
                    null
                },
                { err: dynamic ->
                    activeRequests.remove(requestId)
                    onError(errName(err), errMsg(err))
                    null
                }
            )
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            activeRequests.remove(requestId)
            onError("TypeError", t.message ?: "PaymentRequest.show failed")
        }
    }

    actual fun complete(
        requestId: String,
        status: String,
        onResult: () -> Unit,
        onError: (String, String) -> Unit
    ) {
        val resp = pendingResponses.remove(requestId)
        if (resp == null) {
            onResult()
            return
        }
        resp.complete(status).then(
            { _: dynamic -> onResult(); null },
            { err: dynamic -> onError(errName(err), errMsg(err)); null }
        )
    }

    actual fun abort(
        requestId: String,
        onResult: () -> Unit,
        onError: (String, String) -> Unit
    ) {
        val req = activeRequests.remove(requestId)
        if (req == null) {
            onResult()
            return
        }
        req.abort().then(
            { _: dynamic -> onResult(); null },
            { err: dynamic -> onError(errName(err), errMsg(err)); null }
        )
    }

    private fun constructRequest(methodDataJson: String, detailsJson: String, optionsJson: String): dynamic {
        val m: dynamic = js("JSON.parse(methodDataJson)")
        val d: dynamic = js("JSON.parse(detailsJson)")
        val o: dynamic = js("JSON.parse(optionsJson)")
        return js("new window.PaymentRequest(m, d, o)")
    }

    private fun encodeResponse(resp: dynamic): String {
        val addr: dynamic = resp.shippingAddress
        val addrJson: dynamic = if (addr != null) {
            val lines = addr.addressLine
            val lineCount = (lines?.length as? Number)?.toInt() ?: 0
            val lineArray = js("[]")
            for (i in 0 until lineCount) {
                val item = lines[i] as? String
                if (item != null) {
                    lineArray.push(item)
                }
            }
            kotlin.js.json(
                "country" to ((addr.country as? String).orEmpty()),
                "addressLine" to lineArray,
                "region" to ((addr.region as? String).orEmpty()),
                "city" to ((addr.city as? String).orEmpty()),
                "postalCode" to ((addr.postalCode as? String).orEmpty()),
                "recipient" to ((addr.recipient as? String).orEmpty()),
                "phone" to ((addr.phone as? String).orEmpty())
            )
        } else {
            null
        }
        val detailsJson = try {
            js("JSON.stringify(resp.details || {})") as? String ?: "{}"
        } catch (_: Exception) {
            "{}"
        }
        val payload = kotlin.js.json(
            "requestId" to ((resp.requestId as? String).orEmpty()),
            "methodName" to ((resp.methodName as? String).orEmpty()),
            "shippingOption" to ((resp.shippingOption as? String).orEmpty()),
            "payerName" to ((resp.payerName as? String).orEmpty()),
            "payerEmail" to ((resp.payerEmail as? String).orEmpty()),
            "payerPhone" to ((resp.payerPhone as? String).orEmpty()),
            "shippingAddress" to addrJson,
            "detailsJson" to detailsJson
        )
        return JSON.stringify(payload)
    }

    private fun errName(err: dynamic): String = (err?.name as? String) ?: "UnknownError"
    private fun errMsg(err: dynamic): String = (err?.message as? String) ?: err?.toString() ?: "Payment error"
}
