@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.nexustools.genericui.ext.notifications

@JsFun("""() => (typeof self !== 'undefined' && self.registration != null && typeof self.registration.showNotification === 'function') || (typeof window !== 'undefined' && typeof Notification !== 'undefined')""")
private external fun wasmIsNotificationApiAvailable(): Boolean

@JsFun("""() => {
    if (typeof Notification !== 'undefined') return String(Notification.permission || 'default');
    if (typeof self !== 'undefined' && self.registration != null && typeof self.registration.showNotification === 'function') return 'granted';
    return 'unsupported';
}""")
private external fun wasmGetPermissionState(): String

@JsFun("""(onResult) => {
    if (typeof Notification === 'undefined' || typeof Notification.requestPermission !== 'function') {
        if (typeof self !== 'undefined' && self.registration != null && typeof self.registration.showNotification === 'function') {
            onResult('granted');
        } else {
            onResult('unsupported');
        }
        return;
    }
    Notification.requestPermission().then(
        (res) => onResult(String(res || 'default')),
        () => onResult('denied')
    );
}""")
private external fun wasmRequestPermission(onResult: (String) -> Unit)

@JsFun("""(id, title, body, tag, iconUrl, badgeUrl, silent, requireInteraction, renotify, dir, lang, channelId, actionsJson, onClicked, onActionClicked, onDismissed, onError) => {
    const inSw = typeof self !== 'undefined' && self.registration != null && typeof self.registration.showNotification === 'function';
    if (inSw) {
        self.__genericuiLocalNotifHandlers = self.__genericuiLocalNotifHandlers || {};
        if (!self.__genericuiLocalNotifListenersInstalled && typeof self.addEventListener === 'function') {
            self.__genericuiLocalNotifListenersInstalled = true;
            self.addEventListener('notificationclick', (event) => {
                const n = event && event.notification;
                const nid = (n && n.data && n.data.notificationId) || (n && n.tag);
                const entry = nid && self.__genericuiLocalNotifHandlers ? self.__genericuiLocalNotifHandlers[nid] : null;
                if (!entry) return;
                if (event.action) entry.onActionClicked(String(event.action));
                else entry.onClicked();
            });
            self.addEventListener('notificationclose', (event) => {
                const n = event && event.notification;
                const nid = (n && n.data && n.data.notificationId) || (n && n.tag);
                const handlers = self.__genericuiLocalNotifHandlers;
                const entry = nid && handlers ? handlers[nid] : null;
                if (!entry) return;
                delete handlers[nid];
                entry.onDismissed();
            });
        }
        self.__genericuiLocalNotifHandlers[id] = { onClicked, onActionClicked, onDismissed };
        const opts = { body, tag, silent, requireInteraction, renotify, data: { notificationId: id, channelId } };
        if (iconUrl) opts.icon = iconUrl;
        if (badgeUrl) opts.badge = badgeUrl;
        if (dir) opts.dir = dir;
        if (lang) opts.lang = lang;
        const parsedActions = JSON.parse(actionsJson);
        if (Array.isArray(parsedActions) && parsedActions.length > 0) opts.actions = parsedActions;
        self.registration.showNotification(title, opts).then(
            () => {},
            (err) => {
                if (self.__genericuiLocalNotifHandlers) delete self.__genericuiLocalNotifHandlers[id];
                onError(String((err && err.message) || err || 'showNotification failed'));
            }
        );
        return true;
    }
    if (typeof window === 'undefined' || typeof Notification === 'undefined') return false;
    const spawnDom = () => {
        const map = (window.__genericuiLocalDomNotifs = window.__genericuiLocalDomNotifs || {});
        const prev = map[id];
        if (prev && typeof prev.close === 'function') prev.close();
        const opts = { body, tag, silent, requireInteraction, renotify };
        if (iconUrl) opts.icon = iconUrl;
        if (badgeUrl) opts.badge = badgeUrl;
        if (dir) opts.dir = dir;
        if (lang) opts.lang = lang;
        const notif = new Notification(title, opts);
        notif.onclick = () => onClicked();
        notif.onclose = () => {
            if (window.__genericuiLocalDomNotifs) delete window.__genericuiLocalDomNotifs[id];
            onDismissed();
        };
        notif.onerror = (err) => onError(String((err && err.message) || 'Web Notification error'));
        map[id] = notif;
    };
    const perm = String(Notification.permission || 'default');
    if (perm === 'granted') {
        spawnDom();
        return true;
    }
    if (perm === 'default' && typeof Notification.requestPermission === 'function') {
        Notification.requestPermission().then(
            (res) => {
                if (res === 'granted') spawnDom();
                else onError('Browser notification permission was ' + res);
            },
            (err) => onError(String((err && err.message) || err || 'requestPermission failed'))
        );
        return true;
    }
    return false;
}""")
private external fun wasmShowNotification(
    id: String,
    title: String,
    body: String,
    tag: String,
    iconUrl: String,
    badgeUrl: String,
    silent: Boolean,
    requireInteraction: Boolean,
    renotify: Boolean,
    dir: String,
    lang: String,
    channelId: String,
    actionsJson: String,
    onClicked: () -> Unit,
    onActionClicked: (String) -> Unit,
    onDismissed: () -> Unit,
    onError: (String) -> Unit
): Boolean

@JsFun("""(notificationId) => {
    const inSw = typeof self !== 'undefined' && self.registration != null && typeof self.registration.getNotifications === 'function';
    if (inSw) {
        if (self.__genericuiLocalNotifHandlers) delete self.__genericuiLocalNotifHandlers[notificationId];
        self.registration.getNotifications().then((list) => {
            if (list) {
                for (let i = 0; i < list.length; i++) {
                    const n = list[i];
                    const nid = (n && n.data && n.data.notificationId) || (n && n.tag);
                    if (nid === notificationId || (n && n.tag === notificationId)) n.close();
                }
            }
        });
        return;
    }
    if (typeof window !== 'undefined' && window.__genericuiLocalDomNotifs) {
        const n = window.__genericuiLocalDomNotifs[notificationId];
        if (n && typeof n.close === 'function') n.close();
        delete window.__genericuiLocalDomNotifs[notificationId];
    }
}""")
private external fun wasmDismissNotification(notificationId: String)

@JsFun("""() => {
    const inSw = typeof self !== 'undefined' && self.registration != null && typeof self.registration.getNotifications === 'function';
    if (inSw) {
        const handlers = self.__genericuiLocalNotifHandlers || {};
        self.registration.getNotifications().then((list) => {
            if (list) {
                for (let i = 0; i < list.length; i++) {
                    const n = list[i];
                    const nid = (n && n.data && n.data.notificationId) || (n && n.tag);
                    if (nid && handlers[nid]) n.close();
                }
            }
            self.__genericuiLocalNotifHandlers = {};
        });
        return;
    }
    if (typeof window !== 'undefined' && window.__genericuiLocalDomNotifs) {
        const map = window.__genericuiLocalDomNotifs;
        for (const k of Object.keys(map)) {
            if (map[k] && typeof map[k].close === 'function') map[k].close();
        }
        window.__genericuiLocalDomNotifs = {};
    }
}""")
private external fun wasmDismissAllNotifications()

internal actual object WebNotificationInterop {
    actual fun isNotificationApiAvailable(): Boolean = wasmIsNotificationApiAvailable()

    actual fun getPermissionState(): String = wasmGetPermissionState()

    actual fun requestPermission(onResult: (String) -> Unit) {
        wasmRequestPermission(onResult)
    }

    actual fun showNotification(
        id: String,
        title: String,
        body: String,
        tag: String,
        iconUrl: String,
        badgeUrl: String,
        silent: Boolean,
        requireInteraction: Boolean,
        renotify: Boolean,
        dir: String,
        lang: String,
        channelId: String,
        actionsJson: String,
        onClicked: () -> Unit,
        onActionClicked: (String) -> Unit,
        onDismissed: () -> Unit,
        onError: (String) -> Unit
    ): Boolean = wasmShowNotification(
        id = id,
        title = title,
        body = body,
        tag = tag,
        iconUrl = iconUrl,
        badgeUrl = badgeUrl,
        silent = silent,
        requireInteraction = requireInteraction,
        renotify = renotify,
        dir = dir,
        lang = lang,
        channelId = channelId,
        actionsJson = actionsJson,
        onClicked = onClicked,
        onActionClicked = onActionClicked,
        onDismissed = onDismissed,
        onError = onError
    )

    actual fun dismissNotification(notificationId: String) {
        wasmDismissNotification(notificationId)
    }

    actual fun dismissAllNotifications() {
        wasmDismissAllNotifications()
    }
}
