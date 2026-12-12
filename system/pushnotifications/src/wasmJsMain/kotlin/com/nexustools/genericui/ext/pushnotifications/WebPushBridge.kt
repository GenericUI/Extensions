@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.nexustools.genericui.ext.pushnotifications

@JsFun("() => typeof window !== 'undefined' && typeof Notification !== 'undefined' && typeof navigator !== 'undefined' && 'serviceWorker' in navigator && 'PushManager' in window")
private external fun wasmIsPushSupported(): Boolean

@JsFun("() => typeof Notification !== 'undefined' ? String(Notification.permission || 'default') : 'unsupported'")
private external fun wasmGetNotificationPermission(): String

@JsFun("""(onResult) => {
    if (typeof Notification === 'undefined' || typeof Notification.requestPermission !== 'function') {
        onResult('unsupported');
        return;
    }
    Notification.requestPermission().then(
        (res) => onResult(String(res || 'denied')),
        () => onResult('denied')
    );
}""")
private external fun wasmRequestNotificationPermission(onResult: (String) -> Unit)

@JsFun("""(vapidKey, onSuccess, onError) => {
    if (typeof window === 'undefined' || typeof navigator === 'undefined' || !('serviceWorker' in navigator) || !('PushManager' in window)) {
        onError('Web Push is not supported in this browser environment.');
        return;
    }
    const urlBase64ToUint8Array = (b64) => {
        const padding = '='.repeat((4 - b64.length % 4) % 4);
        const base64 = (b64 + padding).replace(/-/g, '+').replace(/_/g, '/');
        const rawData = atob(base64);
        const outputArray = new Uint8Array(rawData.length);
        for (let i = 0; i < rawData.length; ++i) outputArray[i] = rawData.charCodeAt(i);
        return outputArray;
    };
    const bufToB64Url = (buf) => {
        if (!buf) return '';
        const bytes = new Uint8Array(buf);
        let binary = '';
        for (let i = 0; i < bytes.byteLength; i++) binary += String.fromCharCode(bytes[i]);
        return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
    };
    navigator.serviceWorker.getRegistration().then((existing) => {
        const readyPromise = existing ? Promise.resolve(existing) : navigator.serviceWorker.register('./serviceworker.js').then(() => navigator.serviceWorker.ready);
        return readyPromise.then((reg) => {
            const keyBytes = urlBase64ToUint8Array(vapidKey);
            return reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: keyBytes });
        });
    }).then(
        (sub) => onSuccess(String(sub.endpoint || ''), bufToB64Url(sub.getKey('p256dh')), bufToB64Url(sub.getKey('auth'))),
        (err) => onError(String((err && err.message) || err || 'Web Push subscribe failed'))
    );
}""")
private external fun wasmSubscribeWebPush(
    vapidKey: String,
    onSuccess: (String, String, String) -> Unit,
    onError: (String) -> Unit
)

@JsFun("""(onResult, onError) => {
    if (typeof window === 'undefined' || typeof navigator === 'undefined' || !('serviceWorker' in navigator) || !('PushManager' in window)) {
        onResult(false, '', '', '');
        return;
    }
    const bufToB64Url = (buf) => {
        if (!buf) return '';
        const bytes = new Uint8Array(buf);
        let binary = '';
        for (let i = 0; i < bytes.byteLength; i++) binary += String.fromCharCode(bytes[i]);
        return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
    };
    navigator.serviceWorker.getRegistration().then((reg) => {
        if (!reg || !reg.pushManager) return null;
        return reg.pushManager.getSubscription();
    }).then(
        (sub) => {
            if (!sub) onResult(false, '', '', '');
            else onResult(true, String(sub.endpoint || ''), bufToB64Url(sub.getKey('p256dh')), bufToB64Url(sub.getKey('auth')));
        },
        (err) => onError(String((err && err.message) || err || 'getSubscription failed'))
    );
}""")
private external fun wasmGetCurrentSubscription(
    onResult: (Boolean, String, String, String) -> Unit,
    onError: (String) -> Unit
)

@JsFun("""(onResult, onError) => {
    if (typeof window === 'undefined' || typeof navigator === 'undefined' || !('serviceWorker' in navigator) || !('PushManager' in window)) {
        onError('Web Push is not supported in this browser environment.');
        return;
    }
    navigator.serviceWorker.getRegistration().then((reg) => {
        if (!reg || !reg.pushManager) return null;
        return reg.pushManager.getSubscription();
    }).then((sub) => {
        if (!sub) return false;
        return sub.unsubscribe();
    }).then(
        (ok) => onResult(Boolean(ok)),
        (err) => onError(String((err && err.message) || err || 'unsubscribe failed'))
    );
}""")
private external fun wasmUnsubscribeWebPush(
    onResult: (Boolean) -> Unit,
    onError: (String) -> Unit
)

internal actual object WebPushBridge {
    actual fun isPushSupported(): Boolean = wasmIsPushSupported()

    actual fun getNotificationPermission(): String = wasmGetNotificationPermission()

    actual fun requestNotificationPermission(onResult: (String) -> Unit) {
        wasmRequestNotificationPermission(onResult)
    }

    actual fun subscribeWebPush(
        vapidPublicKey: String,
        onSuccess: (endpoint: String, p256dh: String, auth: String) -> Unit,
        onError: (String) -> Unit
    ) {
        wasmSubscribeWebPush(vapidPublicKey, onSuccess, onError)
    }

    actual fun getCurrentSubscription(
        onResult: (endpoint: String?, p256dh: String?, auth: String?) -> Unit,
        onError: (String) -> Unit
    ) {
        wasmGetCurrentSubscription(
            onResult = { hasSub, endpoint, p256dh, auth ->
                if (hasSub) {
                    onResult(endpoint, p256dh, auth)
                } else {
                    onResult(null, null, null)
                }
            },
            onError = onError
        )
    }

    actual fun unsubscribeWebPush(
        onResult: (Boolean) -> Unit,
        onError: (String) -> Unit
    ) {
        wasmUnsubscribeWebPush(onResult, onError)
    }
}
