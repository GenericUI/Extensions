@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.notifications.webview

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.ext.notifications.LocalNotification
import com.nexustools.genericui.ext.notifications.NotificationAction
import com.nexustools.genericui.ext.notifications.NotificationInteractionKind
import com.nexustools.genericui.ext.notifications.Notifications
import com.nexustools.genericui.ext.notifications.NotificationsExtension
import com.nexustools.genericui.ext.notifications.NotificationsUnsupportedException
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

/**
 * [WebViewFeaturePlugin] (`genericui.notifications`) bridging W3C `window.Notification` inside
 * isolated desktop WebView workers to host [Notifications] over IPC.
 */
class NotificationsWebViewFeaturePlugin : WebViewFeaturePlugin {

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = WebViewCapabilities.FEATURE_NOTIFICATIONS
    override val defaultEnabled: Boolean = false

    private val lock = KNodePlatformLock()
    private val activeContextsByWebView = LinkedHashMap<String, WebViewHostPluginContext>()
    private val activeIdsByWebView = LinkedHashMap<String, LinkedHashSet<String>>()
    private val tagToIdByWebView = LinkedHashMap<String, LinkedHashMap<String, String>>()

    private inline fun <T> withLock(block: () -> T): T =
        lock.withLock(block)

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return
        NjsNotificationBridge(context).install()
    }

    override fun onHostSessionAttached(context: WebViewHostPluginContext) {
        withLock {
            activeContextsByWebView[context.webViewId] = context
            activeIdsByWebView.getOrPut(context.webViewId) { LinkedHashSet() }
            tagToIdByWebView.getOrPut(context.webViewId) { LinkedHashMap() }
        }
    }

    override fun onHostSessionDetached(context: WebViewHostPluginContext) {
        withLock {
            if (activeContextsByWebView[context.webViewId] === context) {
                activeContextsByWebView.remove(context.webViewId)
            }
            activeIdsByWebView.remove(context.webViewId)
            tagToIdByWebView.remove(context.webViewId)
        }
    }

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        CMD_PERMISSION -> BinaryValue.ofString(currentW3cPermission())
        CMD_REQUEST_PERMISSION -> handleRequestPermission()
        CMD_SHOW -> handleShow(payload, context)
        CMD_CLOSE -> handleClose(payload, context)
        else -> null
    }

    private fun currentW3cPermission(): String {
        if (!Notifications.isSupported) return W3C_DENIED
        return mapPermissionToW3c(Notifications.permissionStatus())
    }

    private fun handleRequestPermission(): BinaryValue {
        val status = if (!Notifications.isSupported) {
            PermissionStatus.DENIED
        } else {
            try {
                runBlocking { Notifications.requestPermission() }
            } catch (_: NotificationsUnsupportedException) {
                PermissionStatus.DENIED
            }
        }
        return BinaryValue.ofString(mapPermissionToW3c(status))
    }

    private fun handleShow(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue {
        val id = payload?.get("id")?.asString()?.takeIf { it.isNotBlank() }
            ?: return showError("Notification id is required")
        if (!Notifications.isSupported) {
            return showError("Notifications are not supported on this backend")
        }
        val perm = Notifications.permissionStatus()
        if (perm != PermissionStatus.GRANTED) {
            return showError("Notification permission is '${mapPermissionToW3c(perm)}'")
        }

        val title = payload["title"]?.asString().orEmpty()
        val body = payload["body"]?.asString().orEmpty()
        val tag = payload["tag"]?.asString()?.takeIf { it.isNotEmpty() }
        val iconUrl = payload["icon"]?.asString()?.takeIf { it.isNotEmpty() }
        val badgeUrl = payload["badge"]?.asString()?.takeIf { it.isNotEmpty() }
        val silent = payload["silent"]?.asBoolean(false) ?: false
        val requireInteraction = payload["requireInteraction"]?.asBoolean(false) ?: false
        val renotify = payload["renotify"]?.asBoolean(false) ?: false
        val dir = payload["dir"]?.asString()?.takeIf { it.isNotEmpty() } ?: "auto"
        val lang = payload["lang"]?.asString().orEmpty()
        val timestampEpochMs = payload["timestamp"]?.takeIf { !it.isNull }?.asLong()

        val actionsList = ArrayList<NotificationAction>()
        val rawActions = payload["actions"]
        if (rawActions != null && rawActions.isArray) {
            for (item in rawActions.arrayElements) {
                val actionId = item["action"]?.asString()?.takeIf { it.isNotBlank() } ?: continue
                val actionTitle = item["title"]?.asString().orEmpty()
                val actionIcon = item["icon"]?.asString()?.takeIf { it.isNotEmpty() }
                actionsList.add(
                    NotificationAction(
                        id = actionId,
                        title = actionTitle,
                        iconUrl = actionIcon,
                        opensApp = true
                    )
                )
            }
        }

        val dataPayload = LinkedHashMap<String, String>()
        val rawData = payload["data"]
        if (rawData != null && (rawData.isMap || rawData.isObject)) {
            for ((k, v) in rawData.mapEntries) {
                if (!v.isNull) {
                    v.asString()?.let { dataPayload[k] = it }
                }
            }
        }

        val webViewId = context.webViewId
        var replacedOldId: String? = null
        withLock {
            activeContextsByWebView[webViewId] = context
            val ids = activeIdsByWebView.getOrPut(webViewId) { LinkedHashSet() }
            val tags = tagToIdByWebView.getOrPut(webViewId) { LinkedHashMap() }
            if (tag != null) {
                val prevId = tags.put(tag, id)
                if (prevId != null && prevId != id) {
                    ids.remove(prevId)
                    replacedOldId = prevId
                }
            }
            ids.add(id)
        }
        if (replacedOldId != null) {
            try {
                Notifications.dismiss(replacedOldId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Error) {
                throw err
            } catch (_: Exception) {
                // Best-effort cleanup of replaced tag notification.
            }
        }

        val localNotification = LocalNotification(
            id = id,
            title = title,
            body = body,
            channelId = NotificationsExtension.options.defaultChannelId,
            tag = tag,
            timestampEpochMs = timestampEpochMs,
            iconUrl = iconUrl,
            badgeUrl = badgeUrl,
            silent = silent,
            requireInteraction = requireInteraction,
            renotify = renotify,
            dir = dir,
            lang = lang,
            actions = actionsList,
            payload = dataPayload
        )

        return try {
            Notifications.show(localNotification) { kind, event ->
                val targetContext = withLock {
                    val liveCtx = activeContextsByWebView[webViewId]
                    val ids = activeIdsByWebView[webViewId]
                    if (liveCtx === context && ids != null && id in ids) {
                        if (kind == NotificationInteractionKind.DISMISSED) {
                            ids.remove(id)
                            if (tag != null && tagToIdByWebView[webViewId]?.get(tag) == id) {
                                tagToIdByWebView[webViewId]?.remove(tag)
                            }
                        }
                        liveCtx
                    } else {
                        null
                    }
                } ?: return@show

                when (kind) {
                    NotificationInteractionKind.CLICKED,
                    NotificationInteractionKind.ACTION -> {
                        val evtPayload = BinaryValue.ofObject(
                            linkedMapOf(
                                "id" to BinaryValue.ofString(event.notificationId),
                                "action" to (event.actionId?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null)
                            )
                        )
                        targetContext.emitWorkerPluginEvent(PLUGIN_ID, EVT_CLICK, evtPayload)
                    }
                    NotificationInteractionKind.DISMISSED -> {
                        val evtPayload = BinaryValue.ofObject(
                            linkedMapOf("id" to BinaryValue.ofString(event.notificationId))
                        )
                        targetContext.emitWorkerPluginEvent(PLUGIN_ID, EVT_CLOSE, evtPayload)
                    }
                }
            }
            BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true)))
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            withLock {
                activeIdsByWebView[webViewId]?.remove(id)
                if (tag != null && tagToIdByWebView[webViewId]?.get(tag) == id) {
                    tagToIdByWebView[webViewId]?.remove(tag)
                }
            }
            showError(t.message ?: t::class.simpleName ?: "Notification show failed")
        }
    }

    private fun handleClose(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue {
        val id = payload?.get("id")?.asString()?.takeIf { it.isNotBlank() }
            ?: return BinaryValue.ofBoolean(false)
        withLock {
            activeIdsByWebView[context.webViewId]?.remove(id)
            tagToIdByWebView[context.webViewId]?.entries?.removeAll { it.value == id }
        }
        if (Notifications.isSupported) {
            try {
                Notifications.dismiss(id)
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Error) {
                throw err
            } catch (_: Exception) {
                // Best-effort dismiss on WebView close.
            }
        }
        return BinaryValue.ofBoolean(true)
    }

    private fun showError(message: String): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "ok" to BinaryValue.ofBoolean(false),
            "error" to BinaryValue.ofString(message)
        )
    )

    private fun mapPermissionToW3c(status: PermissionStatus): String = when (status) {
        PermissionStatus.GRANTED -> W3C_GRANTED
        PermissionStatus.PROMPT_REQUIRED -> W3C_DEFAULT
        PermissionStatus.DENIED,
        PermissionStatus.PERMANENTLY_DENIED,
        PermissionStatus.NOT_APPLICABLE -> W3C_DENIED
    }

    companion object {
        const val PLUGIN_ID: String = "genericui.notifications"
        const val CMD_PERMISSION: String = "permission"
        const val CMD_REQUEST_PERMISSION: String = "requestPermission"
        const val CMD_SHOW: String = "show"
        const val CMD_CLOSE: String = "close"
        const val EVT_CLICK: String = "click"
        const val EVT_CLOSE: String = "close"

        private const val W3C_GRANTED: String = "granted"
        private const val W3C_DENIED: String = "denied"
        private const val W3C_DEFAULT: String = "default"
    }
}
