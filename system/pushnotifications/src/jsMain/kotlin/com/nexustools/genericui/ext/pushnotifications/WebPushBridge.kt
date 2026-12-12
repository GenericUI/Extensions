package com.nexustools.genericui.ext.pushnotifications

internal actual object WebPushBridge {

    actual fun isPushSupported(): Boolean = js(
        "typeof window !== 'undefined' && typeof Notification !== 'undefined' && typeof navigator !== 'undefined' && 'serviceWorker' in navigator && 'PushManager' in window"
    ) as Boolean

    actual fun getNotificationPermission(): String {
        if (js("typeof Notification === 'undefined'") as Boolean) return "unsupported"
        return js("String(Notification.permission || 'default')") as String
    }

    actual fun requestNotificationPermission(onResult: (String) -> Unit) {
        if (js("typeof Notification === 'undefined' || typeof Notification.requestPermission !== 'function'") as Boolean) {
            onResult("unsupported")
            return
        }
        val promise: dynamic = js("Notification.requestPermission()")
        promise.then(
            { res: dynamic ->
                onResult((res ?: "denied").toString())
                null
            },
            { _: dynamic ->
                onResult("denied")
                null
            }
        )
    }

    actual fun subscribeWebPush(
        vapidPublicKey: String,
        onSuccess: (endpoint: String, p256dh: String, auth: String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!isPushSupported()) {
            onError("Web Push is not supported in this browser environment.")
            return
        }
        val keyBytes: dynamic = urlBase64ToUint8Array(vapidPublicKey)
        val sw: dynamic = js("navigator.serviceWorker")
        sw.getRegistration().then(
            { existingReg: dynamic ->
                val readyPromise: dynamic = if (existingReg != null) {
                    js("Promise.resolve(existingReg)")
                } else {
                    sw.register("./serviceworker.js").then { sw.ready }
                }
                readyPromise.then(
                    { reg: dynamic ->
                        val opts: dynamic = js("({ userVisibleOnly: true })")
                        opts.applicationServerKey = keyBytes
                        reg.pushManager.subscribe(opts).then(
                            { sub: dynamic ->
                                val endpoint = (sub.endpoint ?: "").toString()
                                val p256dh = arrayBufferToBase64Url(sub.getKey("p256dh"))
                                val auth = arrayBufferToBase64Url(sub.getKey("auth"))
                                onSuccess(endpoint, p256dh, auth)
                                null
                            },
                            { err: dynamic ->
                                onError((err?.message ?: err ?: "PushManager.subscribe failed").toString())
                                null
                            }
                        )
                        null
                    },
                    { err: dynamic ->
                        onError((err?.message ?: err ?: "ServiceWorker registration failed").toString())
                        null
                    }
                )
                null
            },
            { err: dynamic ->
                onError((err?.message ?: err ?: "Failed to query ServiceWorker registration").toString())
                null
            }
        )
    }

    actual fun getCurrentSubscription(
        onResult: (endpoint: String?, p256dh: String?, auth: String?) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!isPushSupported()) {
            onResult(null, null, null)
            return
        }
        val sw: dynamic = js("navigator.serviceWorker")
        sw.getRegistration().then(
            { reg: dynamic ->
                if (reg == null || reg.pushManager == null) {
                    onResult(null, null, null)
                    null
                } else {
                    reg.pushManager.getSubscription().then(
                        { sub: dynamic ->
                            if (sub == null) {
                                onResult(null, null, null)
                            } else {
                                val endpoint = (sub.endpoint ?: "").toString()
                                val p256dh = arrayBufferToBase64Url(sub.getKey("p256dh"))
                                val auth = arrayBufferToBase64Url(sub.getKey("auth"))
                                onResult(endpoint, p256dh, auth)
                            }
                            null
                        },
                        { err: dynamic ->
                            onError((err?.message ?: err ?: "getSubscription failed").toString())
                            null
                        }
                    )
                    null
                }
            },
            { err: dynamic ->
                onError((err?.message ?: err ?: "getRegistration failed").toString())
                null
            }
        )
    }

    actual fun unsubscribeWebPush(
        onResult: (Boolean) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!isPushSupported()) {
            onError("Web Push is not supported in this browser environment.")
            return
        }
        val sw: dynamic = js("navigator.serviceWorker")
        sw.getRegistration().then(
            { reg: dynamic ->
                if (reg == null || reg.pushManager == null) {
                    onResult(false)
                    null
                } else {
                    reg.pushManager.getSubscription().then(
                        { sub: dynamic ->
                            if (sub == null) {
                                onResult(false)
                                null
                            } else {
                                sub.unsubscribe().then(
                                    { ok: dynamic ->
                                        onResult(ok == true)
                                        null
                                    },
                                    { err: dynamic ->
                                        onError((err?.message ?: err ?: "unsubscribe failed").toString())
                                        null
                                    }
                                )
                                null
                            }
                        },
                        { err: dynamic ->
                            onError((err?.message ?: err ?: "getSubscription failed").toString())
                            null
                        }
                    )
                    null
                }
            },
            { err: dynamic ->
                onError((err?.message ?: err ?: "getRegistration failed").toString())
                null
            }
        )
    }

    private fun urlBase64ToUint8Array(base64String: String): dynamic = js(
        """
        (function(b64) {
            var padding = '='.repeat((4 - b64.length % 4) % 4);
            var base64 = (b64 + padding).replace(/-/g, '+').replace(/_/g, '/');
            var rawData = atob(base64);
            var outputArray = new Uint8Array(rawData.length);
            for (var i = 0; i < rawData.length; ++i) {
                outputArray[i] = rawData.charCodeAt(i);
            }
            return outputArray;
        })(base64String)
        """
    )

    private fun arrayBufferToBase64Url(buffer: dynamic): String {
        if (buffer == null) return ""
        return js(
            """
            (function(buf) {
                var bytes = new Uint8Array(buf);
                var binary = '';
                for (var i = 0; i < bytes.byteLength; i++) {
                    binary += String.fromCharCode(bytes[i]);
                }
                return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
            })(buffer)
            """
        ) as String
    }
}
