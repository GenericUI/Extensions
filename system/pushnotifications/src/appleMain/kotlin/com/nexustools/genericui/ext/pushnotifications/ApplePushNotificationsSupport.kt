@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package com.nexustools.genericui.ext.pushnotifications

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.get
import kotlinx.cinterop.reinterpret
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSPropertyListImmutable
import platform.Foundation.NSPropertyListSerialization
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSString
import platform.Foundation.NSThread
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDefaults
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Foundation.dataWithContentsOfFile
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusDenied
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationAction
import platform.UserNotifications.UNNotificationActionOptionDestructive
import platform.UserNotifications.UNNotificationActionOptionForeground
import platform.UserNotifications.UNNotificationActionOptions
import platform.UserNotifications.UNNotificationCategory
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionList
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationResponse
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSObject
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Shared Apple (`iosMain` + `macosMain`) APNs and `UNUserNotificationCenter` coordination helper.
 */
internal object ApplePushNotificationsSupport {

    private const val PREF_TOKEN_KEY: String = "genericui.push.apns.token"
    private const val PREF_ENV_KEY: String = "genericui.push.apns.environment"
    private const val KEY_LOCAL_MARKER: String = "__genericuiLocal"
    private val SEL_WILL_PRESENT = NSSelectorFromString("userNotificationCenter:willPresentNotification:withCompletionHandler:")
    private val SEL_DID_RECEIVE = NSSelectorFromString("userNotificationCenter:didReceiveNotificationResponse:withCompletionHandler:")

    private val lock = KNodePlatformLock()
    private val delegate = CenterDelegate()
    private var delegateInstalled: Boolean = false
    private var previousDelegate: UNUserNotificationCenterDelegateProtocol? = null
    private var cachedPermissionStatus: PermissionStatus = PermissionStatus.PROMPT_REQUIRED
    private var pendingRegistration: CompletableDeferred<PushRegistration>? = null
    private val registeredCategories = LinkedHashMap<String, UNNotificationCategory>()

    fun isBundleNotificationCenterAvailable(): Boolean =
        !NSBundle.mainBundle.bundleIdentifier.isNullOrBlank()

    fun permissionStatus(): PermissionStatus {
        if (!isBundleNotificationCenterAvailable()) {
            return PermissionStatus.DENIED
        }
        val center = UNUserNotificationCenter.currentNotificationCenter()
        if (!NSThread.isMainThread) {
            val semaphore = dispatch_semaphore_create(0)
            var resolved = cachedPermissionStatus
            center.getNotificationSettingsWithCompletionHandler { settings ->
                if (settings != null) {
                    resolved = mapAuthStatus(settings.authorizationStatus)
                    lock.withLock { cachedPermissionStatus = resolved }
                }
                dispatch_semaphore_signal(semaphore)
            }
            dispatch_semaphore_wait(semaphore, dispatch_time(DISPATCH_TIME_NOW, 500_000_000L))
            return resolved
        }
        center.getNotificationSettingsWithCompletionHandler { settings ->
            if (settings != null) {
                val mapped = mapAuthStatus(settings.authorizationStatus)
                lock.withLock { cachedPermissionStatus = mapped }
            }
        }
        return lock.withLock { cachedPermissionStatus }
    }

    suspend fun requestAuthorization(): Boolean {
        if (!isBundleNotificationCenterAvailable()) {
            throw IllegalStateException(
                "UNUserNotificationCenter requires a bundled Apple application with CFBundleIdentifier."
            )
        }
        ensureDelegateInstalled()
        val options = UNAuthorizationOptionAlert or UNAuthorizationOptionBadge or UNAuthorizationOptionSound
        return suspendCancellableCoroutine { cont ->
            UNUserNotificationCenter.currentNotificationCenter().requestAuthorizationWithOptions(options) { granted, error ->
                val status = if (granted) PermissionStatus.GRANTED else PermissionStatus.DENIED
                lock.withLock { cachedPermissionStatus = status }
                if (!cont.isActive) return@requestAuthorizationWithOptions
                if (error != null) {
                    cont.resumeWithException(
                        IllegalStateException("Apple notification authorization failed: ${error.localizedDescription}")
                    )
                } else if (!granted) {
                    cont.resumeWithException(
                        IllegalStateException("Apple notification authorization was denied by user.")
                    )
                } else {
                    cont.resume(true)
                }
            }
        }
    }

    fun ensureDelegateInstalled() {
        if (!isBundleNotificationCenterAvailable()) return
        val center = UNUserNotificationCenter.currentNotificationCenter()
        val shouldInstall = lock.withLock {
            if (delegateInstalled) {
                false
            } else {
                val existing = center.delegate
                if (existing !== delegate) {
                    previousDelegate = existing
                }
                delegateInstalled = true
                true
            }
        }
        if (shouldInstall) {
            center.setDelegate(delegate)
        }
    }

    fun beginPendingRegistration(): CompletableDeferred<PushRegistration> {
        val fresh = CompletableDeferred<PushRegistration>()
        lock.withLock {
            pendingRegistration?.cancel()
            pendingRegistration = fresh
        }
        return fresh
    }

    fun handleDeviceToken(tokenBytes: ByteArray) {
        val hex = formatDeviceTokenHex(tokenBytes)
        val env = detectEnvironment()
        val registration = PushRegistration(
            provider = PushProvider.APNS,
            token = hex,
            environment = env
        )
        persistRegistration(registration)
        val deferred = lock.withLock {
            val pending = pendingRegistration
            pendingRegistration = null
            pending
        }
        deferred?.complete(registration)
        PushNotificationsExtension.dispatchTokenRefresh(registration)
    }

    fun handleDeviceToken(deviceToken: NSData) {
        handleDeviceToken(nsDataToByteArray(deviceToken))
    }

    fun handleRegistrationError(message: String) {
        val deferred = lock.withLock {
            val pending = pendingRegistration
            pendingRegistration = null
            pending
        }
        deferred?.completeExceptionally(
            IllegalStateException("APNs remote notification registration failed: $message")
        )
    }

    fun handleRemoteNotificationUserInfo(
        userInfo: Map<*, *>,
        receivedInForeground: Boolean
    ) {
        PushNotificationsExtension.dispatchMessage(
            toPushMessage(userInfo = userInfo, receivedInForeground = receivedInForeground)
        )
    }

    fun currentRegistration(): PushRegistration? {
        val defaults = NSUserDefaults.standardUserDefaults
        val token = defaults.stringForKey(PREF_TOKEN_KEY)?.takeIf { it.isNotBlank() } ?: return null
        val envRaw = defaults.stringForKey(PREF_ENV_KEY)
        val env = PushEnvironment.entries.firstOrNull { it.name == envRaw } ?: detectEnvironment()
        return PushRegistration(
            provider = PushProvider.APNS,
            token = token,
            environment = env
        )
    }

    fun clearRegistration() {
        val defaults = NSUserDefaults.standardUserDefaults
        defaults.removeObjectForKey(PREF_TOKEN_KEY)
        defaults.removeObjectForKey(PREF_ENV_KEY)
    }

    fun registerCategories(categories: List<PushNotificationCategory>) {
        val unCategories = categories.map { category ->
            val unActions = category.actions.map { action ->
                var opts: UNNotificationActionOptions = 0uL
                if (action.destructive) {
                    opts = opts or UNNotificationActionOptionDestructive
                }
                if (action.foreground) {
                    opts = opts or UNNotificationActionOptionForeground
                }
                UNNotificationAction.actionWithIdentifier(
                    identifier = action.id,
                    title = action.title,
                    options = opts
                )
            }
            UNNotificationCategory.categoryWithIdentifier(
                identifier = category.id,
                actions = unActions,
                intentIdentifiers = emptyList<Any>(),
                options = 0uL
            )
        }
        val allCategories = lock.withLock {
            for (cat in unCategories) {
                registeredCategories[cat.identifier] = cat
            }
            registeredCategories.values.toSet()
        }
        if (isBundleNotificationCenterAvailable()) {
            ensureDelegateInstalled()
            UNUserNotificationCenter.currentNotificationCenter().setNotificationCategories(allCategories)
        }
    }

    fun formatDeviceTokenHex(bytes: ByteArray): String {
        val hexDigits = "0123456789abcdef"
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(hexDigits[(v ushr 4) and 0x0F])
            sb.append(hexDigits[v and 0x0F])
        }
        return sb.toString()
    }

    fun detectEnvironment(): PushEnvironment {
        val provisionPath = NSBundle.mainBundle.pathForResource("embedded", ofType = "mobileprovision")
        if (!provisionPath.isNullOrBlank()) {
            val data = NSData.dataWithContentsOfFile(provisionPath)
            if (data != null) {
                val rawText = NSString.create(data = data, encoding = NSUTF8StringEncoding)?.toString()
                    ?: nsDataToByteArray(data).decodeToString()
                val plistStart = rawText.indexOf("<?xml").takeIf { it >= 0 } ?: rawText.indexOf("<plist")
                val plistEnd = rawText.indexOf("</plist>").let { if (it >= 0) it + "</plist>".length else -1 }
                if (plistStart >= 0 && plistEnd > plistStart) {
                    val plistXml = rawText.substring(plistStart, plistEnd)
                    val plistData = (plistXml as NSString).dataUsingEncoding(NSUTF8StringEncoding)
                    if (plistData != null) {
                        val parsed = NSPropertyListSerialization.propertyListWithData(
                            plistData,
                            options = NSPropertyListImmutable,
                            format = null,
                            error = null
                        ) as? Map<*, *>
                        val entitlements = parsed?.get("Entitlements") as? Map<*, *>
                        val apsEnv = entitlements?.get("aps-environment")?.toString()?.trim()?.lowercase()
                        if (apsEnv == "development") return PushEnvironment.SANDBOX
                        if (apsEnv == "production") return PushEnvironment.PRODUCTION
                    }
                }
            }
        }
        return if (Platform.isDebugBinary) PushEnvironment.SANDBOX else PushEnvironment.PRODUCTION
    }

    private fun persistRegistration(registration: PushRegistration) {
        val defaults = NSUserDefaults.standardUserDefaults
        defaults.setObject(registration.token, forKey = PREF_TOKEN_KEY)
        defaults.setObject(registration.environment.name, forKey = PREF_ENV_KEY)
    }

    private fun mapAuthStatus(status: Long): PermissionStatus = when (status) {
        UNAuthorizationStatusAuthorized, UNAuthorizationStatusProvisional -> PermissionStatus.GRANTED
        UNAuthorizationStatusDenied -> PermissionStatus.PERMANENTLY_DENIED
        else -> PermissionStatus.PROMPT_REQUIRED
    }

    private fun nsDataToByteArray(data: NSData): ByteArray {
        val len = data.length.toInt()
        if (len <= 0) return ByteArray(0)
        val ptr: CPointer<ByteVar> = data.bytes?.reinterpret() ?: return ByteArray(0)
        return ByteArray(len) { idx -> ptr[idx] }
    }

    private fun extractDataMap(userInfo: Map<*, *>?): Map<String, String> {
        if (userInfo == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for ((k, v) in userInfo) {
            val key = k?.toString() ?: continue
            if (key == "aps") continue
            if (v != null) {
                out[key] = v.toString()
            }
        }
        return out
    }

    private fun toPushMessage(
        userInfo: Map<*, *>?,
        receivedInForeground: Boolean,
        fallbackId: String? = null,
        fallbackTitle: String? = null,
        fallbackBody: String? = null,
        fallbackCategoryId: String? = null
    ): PushMessage {
        val aps = userInfo?.get("aps") as? Map<*, *>
        val alertAny = aps?.get("alert")
        val alertMap = alertAny as? Map<*, *>
        val title = fallbackTitle?.takeIf { it.isNotBlank() }
            ?: alertMap?.get("title")?.toString()
        val body = fallbackBody?.takeIf { it.isNotBlank() }
            ?: alertMap?.get("body")?.toString()
            ?: (alertAny as? String)
        val categoryId = fallbackCategoryId?.takeIf { it.isNotBlank() }
            ?: aps?.get("category")?.toString()?.takeIf { it.isNotBlank() }
        val data = extractDataMap(userInfo)
        val messageId = fallbackId?.takeIf { it.isNotBlank() }
            ?: data["gcm.message_id"]
            ?: data["messageId"]
            ?: data["id"]
        return PushMessage(
            messageId = messageId,
            title = title,
            body = body,
            data = data,
            receivedInForeground = receivedInForeground,
            categoryId = categoryId
        )
    }

    private class CenterDelegate : NSObject(), UNUserNotificationCenterDelegateProtocol {
        override fun userNotificationCenter(
            center: UNUserNotificationCenter,
            willPresentNotification: UNNotification,
            withCompletionHandler: (UNNotificationPresentationOptions) -> Unit
        ) {
            val request = willPresentNotification.request
            val content = request.content
            if (content.userInfo[KEY_LOCAL_MARKER]?.toString() == "1") {
                val prev = lock.withLock { previousDelegate }
                val prevNs = prev as? NSObject
                if (prev != null && prevNs?.respondsToSelector(SEL_WILL_PRESENT) == true) {
                    prev.userNotificationCenter(
                        center,
                        willPresentNotification = willPresentNotification,
                        withCompletionHandler = withCompletionHandler
                    )
                    return
                }
            }
            val message = toPushMessage(
                userInfo = content.userInfo,
                receivedInForeground = true,
                fallbackId = request.identifier,
                fallbackTitle = content.title,
                fallbackBody = content.body,
                fallbackCategoryId = content.categoryIdentifier
            )
            PushNotificationsExtension.dispatchMessage(message)
            val opts = UNNotificationPresentationOptionBanner or
                UNNotificationPresentationOptionList or
                UNNotificationPresentationOptionSound
            withCompletionHandler(opts)
        }

        override fun userNotificationCenter(
            center: UNUserNotificationCenter,
            didReceiveNotificationResponse: UNNotificationResponse,
            withCompletionHandler: () -> Unit
        ) {
            val request = didReceiveNotificationResponse.notification.request
            val content = request.content
            if (content.userInfo[KEY_LOCAL_MARKER]?.toString() == "1") {
                val prev = lock.withLock { previousDelegate }
                val prevNs = prev as? NSObject
                if (prev != null && prevNs?.respondsToSelector(SEL_DID_RECEIVE) == true) {
                    prev.userNotificationCenter(
                        center,
                        didReceiveNotificationResponse = didReceiveNotificationResponse,
                        withCompletionHandler = withCompletionHandler
                    )
                    return
                }
            }
            val event = PushActionEvent(
                actionId = didReceiveNotificationResponse.actionIdentifier,
                categoryId = content.categoryIdentifier.takeIf { it.isNotBlank() },
                notificationId = request.identifier.takeIf { it.isNotBlank() },
                data = extractDataMap(content.userInfo)
            )
            PushNotificationsExtension.dispatchAction(event)
            withCompletionHandler()
        }
    }
}
