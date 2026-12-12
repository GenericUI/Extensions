package com.nexustools.genericui.ext.notifications

internal actual object WebNotificationInterop {

    actual fun isNotificationApiAvailable(): Boolean = js(
        "(typeof self !== 'undefined' && self.registration != null && typeof self.registration.showNotification === 'function') || " +
            "(typeof window !== 'undefined' && typeof Notification !== 'undefined')"
    ) as Boolean

    actual fun getPermissionState(): String {
        if (js("typeof Notification === 'undefined'") as Boolean) {
            return if (js("typeof self !== 'undefined' && self.registration != null && typeof self.registration.showNotification === 'function'") as Boolean) {
                "granted"
            } else {
                "unsupported"
            }
        }
        return js("String(Notification.permission || 'default')") as String
    }

    actual fun requestPermission(onResult: (String) -> Unit) {
        if (js("typeof Notification === 'undefined' || typeof Notification.requestPermission !== 'function'") as Boolean) {
            onResult(getPermissionState())
            return
        }
        val promise: dynamic = js("Notification.requestPermission()")
        if (promise != null && jsTypeOf(promise.then) == "function") {
            promise.then(
                { resolved: dynamic ->
                    onResult((resolved ?: getPermissionState()).toString())
                    null
                },
                { _: dynamic ->
                    onResult("denied")
                    null
                }
            )
        } else {
            onResult(getPermissionState())
        }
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
    ): Boolean {
        val inServiceWorker = js(
            "typeof self !== 'undefined' && self.registration != null && typeof self.registration.showNotification === 'function'"
        ) as Boolean
        if (inServiceWorker) {
            ensureSwListenersInstalled()
            val swHandlers: dynamic = js("self.__genericuiLocalNotifHandlers")
            val entry: dynamic = js("({})")
            entry.onClicked = onClicked
            entry.onActionClicked = onActionClicked
            entry.onDismissed = onDismissed
            swHandlers[id] = entry

            val opts: dynamic = js("({})")
            opts.body = body
            opts.tag = tag
            if (iconUrl.isNotEmpty()) opts.icon = iconUrl
            if (badgeUrl.isNotEmpty()) opts.badge = badgeUrl
            opts.silent = silent
            opts.requireInteraction = requireInteraction
            opts.renotify = renotify
            if (dir.isNotEmpty()) opts.dir = dir
            if (lang.isNotEmpty()) opts.lang = lang
            val data: dynamic = js("({})")
            data.notificationId = id
            data.channelId = channelId
            opts.data = data
            val parsedActions: dynamic = js("JSON.parse(actionsJson)")
            if ((parsedActions?.length as? Int ?: 0) > 0) {
                opts.actions = parsedActions
            }
            val promise: dynamic = js("self.registration.showNotification(title, opts)")
            promise.then(
                { _: dynamic -> null },
                { err: dynamic ->
                    js("delete self.__genericuiLocalNotifHandlers[id]")
                    onError((err?.message ?: err ?: "showNotification failed").toString())
                    null
                }
            )
            return true
        }

        if (js("typeof window === 'undefined' || typeof Notification === 'undefined'") as Boolean) {
            return false
        }
        val spawnDomNotification = {
            val map: dynamic = js("window.__genericuiLocalDomNotifs = window.__genericuiLocalDomNotifs || {}")
            val prev: dynamic = map[id]
            if (prev != null && jsTypeOf(prev.close) == "function") {
                prev.close()
            }
            val opts: dynamic = js("({})")
            opts.body = body
            opts.tag = tag
            if (iconUrl.isNotEmpty()) opts.icon = iconUrl
            if (badgeUrl.isNotEmpty()) opts.badge = badgeUrl
            opts.silent = silent
            opts.requireInteraction = requireInteraction
            opts.renotify = renotify
            if (dir.isNotEmpty()) opts.dir = dir
            if (lang.isNotEmpty()) opts.lang = lang
            val notif: dynamic = js("new Notification(title, opts)")
            notif.onclick = { _: dynamic ->
                onClicked()
                null
            }
            notif.onclose = { _: dynamic ->
                js("if (window.__genericuiLocalDomNotifs) delete window.__genericuiLocalDomNotifs[id]")
                onDismissed()
                null
            }
            notif.onerror = { err: dynamic ->
                onError((err?.message ?: "Web Notification error").toString())
                null
            }
            map[id] = notif
        }

        val permission = getPermissionState()
        when (permission) {
            "granted" -> {
                spawnDomNotification()
                return true
            }
            "default" -> {
                val promise: dynamic = js("Notification.requestPermission()")
                promise.then(
                    { resolved: dynamic ->
                        if (resolved == "granted") {
                            spawnDomNotification()
                        } else {
                            onError("Browser notification permission was $resolved.")
                        }
                        null
                    },
                    { err: dynamic ->
                        onError((err?.message ?: err ?: "requestPermission failed").toString())
                        null
                    }
                )
                return true
            }
            else -> return false
        }
    }

    actual fun dismissNotification(notificationId: String) {
        val inServiceWorker = js(
            "typeof self !== 'undefined' && self.registration != null && typeof self.registration.getNotifications === 'function'"
        ) as Boolean
        if (inServiceWorker) {
            js(
                """
                if (self.__genericuiLocalNotifHandlers) {
                    delete self.__genericuiLocalNotifHandlers[notificationId];
                }
                self.registration.getNotifications().then(function(list) {
                    if (list) {
                        for (var i = 0; i < list.length; i++) {
                            var n = list[i];
                            var nid = (n && n.data && n.data.notificationId) || (n && n.tag);
                            if (nid === notificationId || (n && n.tag === notificationId)) n.close();
                        }
                    }
                });
                """
            )
            return
        }
        js(
            """
            if (typeof window !== 'undefined' && window.__genericuiLocalDomNotifs) {
                var n = window.__genericuiLocalDomNotifs[notificationId];
                if (n && typeof n.close === 'function') n.close();
                delete window.__genericuiLocalDomNotifs[notificationId];
            }
            """
        )
    }

    actual fun dismissAllNotifications() {
        val inServiceWorker = js(
            "typeof self !== 'undefined' && self.registration != null && typeof self.registration.getNotifications === 'function'"
        ) as Boolean
        if (inServiceWorker) {
            js(
                """
                var handlers = self.__genericuiLocalNotifHandlers || {};
                self.registration.getNotifications().then(function(list) {
                    if (list) {
                        for (var i = 0; i < list.length; i++) {
                            var n = list[i];
                            var nid = (n && n.data && n.data.notificationId) || (n && n.tag);
                            if (nid && handlers[nid]) n.close();
                        }
                    }
                    self.__genericuiLocalNotifHandlers = {};
                });
                """
            )
            return
        }
        js(
            """
            if (typeof window !== 'undefined' && window.__genericuiLocalDomNotifs) {
                var map = window.__genericuiLocalDomNotifs;
                for (var k in map) {
                    if (Object.prototype.hasOwnProperty.call(map, k) && map[k] && typeof map[k].close === 'function') {
                        map[k].close();
                    }
                }
                window.__genericuiLocalDomNotifs = {};
            }
            """
        )
    }

    private fun ensureSwListenersInstalled() {
        js(
            """
            self.__genericuiLocalNotifHandlers = self.__genericuiLocalNotifHandlers || {};
            if (!self.__genericuiLocalNotifListenersInstalled && typeof self.addEventListener === 'function') {
                self.__genericuiLocalNotifListenersInstalled = true;
                self.addEventListener('notificationclick', function(event) {
                    var n = event && event.notification;
                    var nid = (n && n.data && n.data.notificationId) || (n && n.tag);
                    var entry = nid && self.__genericuiLocalNotifHandlers ? self.__genericuiLocalNotifHandlers[nid] : null;
                    if (!entry) return;
                    if (event.action) {
                        entry.onActionClicked(String(event.action));
                    } else {
                        entry.onClicked();
                    }
                });
                self.addEventListener('notificationclose', function(event) {
                    var n = event && event.notification;
                    var nid = (n && n.data && n.data.notificationId) || (n && n.tag);
                    var handlers = self.__genericuiLocalNotifHandlers;
                    var entry = nid && handlers ? handlers[nid] : null;
                    if (!entry) return;
                    delete handlers[nid];
                    entry.onDismissed();
                });
            }
            """
        )
    }
}
