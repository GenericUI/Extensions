@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.pushnotifications.webview

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.pushnotifications.PushMessage
import com.nexustools.genericui.ext.pushnotifications.PushNotifications
import com.nexustools.genericui.ext.pushnotifications.PushRegistration
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

/**
 * [WebViewFeaturePlugin] (`genericui.pushNotifications`) bridging the W3C Push API (`PushManager`,
 * `ServiceWorkerRegistration.prototype.pushManager`, `PushSubscription`, `PushSubscriptionOptions`,
 * `PushMessageData`, `PushEvent`) to host [PushNotifications] over IPC.
 */
class PushNotificationsWebViewFeaturePlugin : WebViewFeaturePlugin {

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = WebViewCapabilities.FEATURE_PUSH_NOTIFICATIONS
    override val defaultEnabled: Boolean = false

    private val lock = KNodePlatformLock()
    private val activeContextsByWebView = LinkedHashMap<String, WebViewHostPluginContext>()
    private var messageListenerDisposable: Disposable? = null

    private inline fun <T> withLock(block: () -> T): T =
        lock.withLock(block)

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return
        NjsPushBridge(context).install()
    }

    override fun onHostSessionAttached(context: WebViewHostPluginContext) {
        val prevDisp = withLock {
            activeContextsByWebView[context.webViewId] = context
            val old = messageListenerDisposable
            messageListenerDisposable = null
            old
        }
        try {
            prevDisp?.dispose()
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Error) {
            throw err
        } catch (_: Exception) {
            // Best-effort disposal of previous message listener handle.
        }
        val newDisp = PushNotifications.addMessageListener { message ->
            dispatchHostPushMessage(message)
        }
        withLock {
            if (activeContextsByWebView.isNotEmpty()) {
                messageListenerDisposable = newDisp
            } else {
                newDisp.dispose()
            }
        }
    }

    override fun onHostSessionDetached(context: WebViewHostPluginContext) {
        val toDispose = withLock {
            if (activeContextsByWebView[context.webViewId] === context) {
                activeContextsByWebView.remove(context.webViewId)
            }
            if (activeContextsByWebView.isEmpty()) {
                val old = messageListenerDisposable
                messageListenerDisposable = null
                old
            } else {
                null
            }
        }
        try {
            toDispose?.dispose()
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Error) {
            throw err
        } catch (_: Exception) {
            // Best-effort disposal on session detach.
        }
    }

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        CMD_PERMISSION_STATE -> BinaryValue.ofString(currentW3cPermission())
        CMD_GET_SUBSCRIPTION -> handleGetSubscription()
        CMD_SUBSCRIBE -> handleSubscribe()
        CMD_UNSUBSCRIBE -> handleUnsubscribe()
        else -> null
    }

    private fun dispatchHostPushMessage(message: PushMessage) {
        val contexts = withLock { activeContextsByWebView.values.toList() }
        if (contexts.isEmpty()) return
        val jsonMap = linkedMapOf<String, BinaryValue>()
        message.messageId?.let { jsonMap["messageId"] = BinaryValue.ofString(it) }
        message.title?.let { jsonMap["title"] = BinaryValue.ofString(it) }
        message.body?.let { jsonMap["body"] = BinaryValue.ofString(it) }
        message.categoryId?.let { jsonMap["categoryId"] = BinaryValue.ofString(it) }
        if (message.data.isNotEmpty()) {
            jsonMap["data"] = BinaryValue.ofObject(message.data.mapValues { BinaryValue.ofString(it.value) })
        }
        val serializedJson = BinaryObjectCodec.valueToJson(BinaryValue.ofObject(jsonMap))
        val payload = BinaryValue.ofObject(
            linkedMapOf(
                "json" to BinaryValue.ofString(serializedJson),
                "bytes" to BinaryValue.ofBytes(serializedJson.encodeToByteArray())
            )
        )
        for (ctx in contexts) {
            ctx.emitWorkerPluginEvent(PLUGIN_ID, EVT_PUSH_MESSAGE, payload)
        }
    }

    private fun currentW3cPermission(): String {
        if (!PushNotifications.isSupported()) return W3C_DENIED
        return when (PushNotifications.permissionStatus()) {
            PermissionStatus.GRANTED -> W3C_GRANTED
            PermissionStatus.PROMPT_REQUIRED -> W3C_PROMPT
            PermissionStatus.DENIED,
            PermissionStatus.PERMANENTLY_DENIED,
            PermissionStatus.NOT_APPLICABLE -> W3C_DENIED
        }
    }

    private fun handleGetSubscription(): BinaryValue {
        if (!PushNotifications.isSupported()) {
            return BinaryValue.Null
        }
        val reg = try {
            runBlocking { PushNotifications.getCurrentRegistration() }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Error) {
            throw err
        } catch (_: Exception) {
            null
        } ?: return BinaryValue.Null
        return encodeRegistration(reg)
    }

    private fun handleSubscribe(): BinaryValue {
        if (!PushNotifications.isSupported()) {
            return subscribeError(
                name = "NotSupportedError",
                message = "Remote push notifications are not supported on this backend."
            )
        }
        return try {
            val reg = runBlocking { PushNotifications.requestPermissionAndRegister() }
            BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(true),
                    "subscription" to encodeRegistration(reg)
                )
            )
        } catch (u: UnsupportedBackendCapabilityException) {
            subscribeError("NotSupportedError", u.message ?: "Push notifications unsupported")
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            subscribeError("NotAllowedError", t.message ?: "Push subscription failed")
        }
    }

    private fun handleUnsubscribe(): BinaryValue {
        if (!PushNotifications.isSupported()) {
            return BinaryValue.ofBoolean(false)
        }
        return try {
            runBlocking { PushNotifications.unregister() }
            BinaryValue.ofBoolean(true)
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Error) {
            throw err
        } catch (_: Exception) {
            BinaryValue.ofBoolean(false)
        }
    }

    private fun encodeRegistration(reg: PushRegistration): BinaryValue {
        val fields = linkedMapOf<String, BinaryValue>(
            "provider" to BinaryValue.ofString(reg.provider.name),
            "endpoint" to BinaryValue.ofString(reg.token),
            "environment" to BinaryValue.ofString(reg.environment.name)
        )
        reg.webPushKeys?.let { keys ->
            fields["p256dh"] = BinaryValue.ofString(keys.p256dh)
            fields["auth"] = BinaryValue.ofString(keys.auth)
        }
        return BinaryValue.ofObject(fields)
    }

    private fun subscribeError(name: String, message: String): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "ok" to BinaryValue.ofBoolean(false),
            "errorName" to BinaryValue.ofString(name),
            "message" to BinaryValue.ofString(message)
        )
    )

    companion object {
        const val PLUGIN_ID: String = "genericui.pushNotifications"
        const val CMD_PERMISSION_STATE: String = "permissionState"
        const val CMD_GET_SUBSCRIPTION: String = "getSubscription"
        const val CMD_SUBSCRIBE: String = "subscribe"
        const val CMD_UNSUBSCRIBE: String = "unsubscribe"
        const val EVT_PUSH_MESSAGE: String = "pushMessage"

        private const val W3C_GRANTED: String = "granted"
        private const val W3C_DENIED: String = "denied"
        private const val W3C_PROMPT: String = "prompt"
    }
}
