@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.nexustools.genericui.ext.payments.web

@JsFun("() => typeof window !== 'undefined' && typeof window.PaymentRequest === 'function'")
private external fun wasmPayIsSupported(): Boolean

@JsFun("""(mJson, dJson, oJson, onOk, onErr) => {
    if (typeof window === 'undefined' || typeof window.PaymentRequest !== 'function') { onOk(false); return; }
    try {
        const req = new window.PaymentRequest(JSON.parse(mJson), JSON.parse(dJson), JSON.parse(oJson));
        req.canMakePayment().then(
            (v) => onOk(Boolean(v)),
            (e) => onErr(String((e && e.name) || 'UnknownError'), String((e && e.message) || e || 'canMakePayment failed'))
        );
    } catch (e) { onErr(String((e && e.name) || 'TypeError'), String((e && e.message) || e)); }
}""")
private external fun wasmPayCanMakePayment(
    mJson: String,
    dJson: String,
    oJson: String,
    onOk: (Boolean) -> Unit,
    onErr: (String, String) -> Unit
)

@JsFun("""(mJson, dJson, oJson, onOk, onErr) => {
    if (typeof window === 'undefined' || typeof window.PaymentRequest !== 'function') { onOk(false); return; }
    try {
        const req = new window.PaymentRequest(JSON.parse(mJson), JSON.parse(dJson), JSON.parse(oJson));
        const p = (typeof req.hasEnrolledInstrument === 'function') ? req.hasEnrolledInstrument() : req.canMakePayment();
        p.then(
            (v) => onOk(Boolean(v)),
            (e) => onErr(String((e && e.name) || 'UnknownError'), String((e && e.message) || e || 'hasEnrolledInstrument failed'))
        );
    } catch (e) { onErr(String((e && e.name) || 'TypeError'), String((e && e.message) || e)); }
}""")
private external fun wasmPayHasEnrolled(
    mJson: String,
    dJson: String,
    oJson: String,
    onOk: (Boolean) -> Unit,
    onErr: (String, String) -> Unit
)

@JsFun("""(reqId, mJson, dJson, oJson, onOk, onErr) => {
    if (typeof window === 'undefined' || typeof window.PaymentRequest !== 'function') {
        onErr('NotSupportedError', 'window.PaymentRequest is unavailable.'); return;
    }
    try {
        window.__genericUiPayReqs = window.__genericUiPayReqs || {};
        window.__genericUiPayResps = window.__genericUiPayResps || {};
        const req = new window.PaymentRequest(JSON.parse(mJson), JSON.parse(dJson), JSON.parse(oJson));
        window.__genericUiPayReqs[reqId] = req;
        req.show().then(
            (resp) => {
                delete window.__genericUiPayReqs[reqId];
                window.__genericUiPayResps[reqId] = resp;
                const addr = resp.shippingAddress;
                const addrObj = addr ? {
                    country: String(addr.country || ''),
                    addressLine: Array.isArray(addr.addressLine) ? addr.addressLine.map((s) => String(s || '')) : [],
                    region: String(addr.region || ''),
                    city: String(addr.city || ''),
                    postalCode: String(addr.postalCode || ''),
                    recipient: String(addr.recipient || ''),
                    phone: String(addr.phone || '')
                } : null;
                let detJson = '{}';
                try { detJson = JSON.stringify(resp.details || {}); } catch (_) {}
                onOk(JSON.stringify({
                    requestId: String(resp.requestId || ''),
                    methodName: String(resp.methodName || ''),
                    shippingOption: String(resp.shippingOption || ''),
                    payerName: String(resp.payerName || ''),
                    payerEmail: String(resp.payerEmail || ''),
                    payerPhone: String(resp.payerPhone || ''),
                    shippingAddress: addrObj,
                    detailsJson: detJson
                }));
            },
            (e) => {
                delete window.__genericUiPayReqs[reqId];
                onErr(String((e && e.name) || 'AbortError'), String((e && e.message) || e || 'PaymentRequest.show failed'));
            }
        );
    } catch (e) {
        onErr(String((e && e.name) || 'TypeError'), String((e && e.message) || e));
    }
}""")
private external fun wasmPayShow(
    reqId: String,
    mJson: String,
    dJson: String,
    oJson: String,
    onOk: (String) -> Unit,
    onErr: (String, String) -> Unit
)

@JsFun("""(reqId, status, onOk, onErr) => {
    const map = typeof window !== 'undefined' && window.__genericUiPayResps;
    const resp = map && map[reqId];
    if (!resp) { onOk(); return; }
    delete map[reqId];
    resp.complete(status).then(
        () => onOk(),
        (e) => onErr(String((e && e.name) || 'UnknownError'), String((e && e.message) || e || 'complete failed'))
    );
}""")
private external fun wasmPayComplete(reqId: String, status: String, onOk: () -> Unit, onErr: (String, String) -> Unit)

@JsFun("""(reqId, onOk, onErr) => {
    const map = typeof window !== 'undefined' && window.__genericUiPayReqs;
    const req = map && map[reqId];
    if (!req) { onOk(); return; }
    delete map[reqId];
    req.abort().then(
        () => onOk(),
        (e) => onErr(String((e && e.name) || 'InvalidStateError'), String((e && e.message) || e || 'abort failed'))
    );
}""")
private external fun wasmPayAbort(reqId: String, onOk: () -> Unit, onErr: (String, String) -> Unit)

internal actual object WebPaymentsInterop {
    actual fun isSupported(): Boolean = wasmPayIsSupported()

    actual fun canMakePayment(
        methodDataJson: String,
        detailsJson: String,
        optionsJson: String,
        onResult: (Boolean) -> Unit,
        onError: (String, String) -> Unit
    ) = wasmPayCanMakePayment(methodDataJson, detailsJson, optionsJson, onResult, onError)

    actual fun hasEnrolledInstrument(
        methodDataJson: String,
        detailsJson: String,
        optionsJson: String,
        onResult: (Boolean) -> Unit,
        onError: (String, String) -> Unit
    ) = wasmPayHasEnrolled(methodDataJson, detailsJson, optionsJson, onResult, onError)

    actual fun show(
        requestId: String,
        methodDataJson: String,
        detailsJson: String,
        optionsJson: String,
        onResult: (String) -> Unit,
        onError: (String, String) -> Unit
    ) = wasmPayShow(requestId, methodDataJson, detailsJson, optionsJson, onResult, onError)

    actual fun complete(
        requestId: String,
        status: String,
        onResult: () -> Unit,
        onError: (String, String) -> Unit
    ) = wasmPayComplete(requestId, status, onResult, onError)

    actual fun abort(
        requestId: String,
        onResult: () -> Unit,
        onError: (String, String) -> Unit
    ) = wasmPayAbort(requestId, onResult, onError)
}
