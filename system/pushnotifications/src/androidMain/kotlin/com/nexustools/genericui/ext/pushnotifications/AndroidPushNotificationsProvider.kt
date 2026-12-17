package com.nexustools.genericui.ext.pushnotifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.nexustools.genericui.android.AndroidActivityRegistry
import com.nexustools.genericui.android.AndroidExtensionRuntimeBridge
import com.nexustools.genericui.android.AndroidPermissionManagerImpl
import com.nexustools.genericui.android.AndroidPreferenceStoreImpl
import com.nexustools.genericui.android.AndroidViewHandle
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Android FCM implementation of [PushNotificationsProvider] backed by Firebase Cloud Messaging,
 * [AndroidPermissionManagerImpl] (`POST_NOTIFICATIONS` on API 33+), and [AndroidPreferenceStoreImpl].
 */
object AndroidPushNotificationsProvider : PushNotificationsProvider {

    private const val PREF_STORE_NAME: String = "genericui_push_notifications"
    private const val KEY_TOKEN: String = "registration_token"
    private const val KEY_PROVIDER: String = "registration_provider"
    private const val KEY_ENV: String = "registration_environment"

    private val lock = KNodePlatformLock()
    private val categoriesById = LinkedHashMap<String, PushNotificationCategory>()
    private var cachedPermissionContext: Context? = null
    private var cachedPermissionManager: AndroidPermissionManagerImpl? = null

    override fun isSupported(): Boolean = true

    override fun permissionStatus(): PermissionStatus {
        val ctx = resolveContext() ?: return PermissionStatus.DENIED
        if (Build.VERSION.SDK_INT < 33) {
            return if (NotificationManagerCompat.from(ctx).areNotificationsEnabled()) {
                PermissionStatus.GRANTED
            } else {
                PermissionStatus.DENIED
            }
        }
        return permissionManagerFor(ctx).checkPermission(PermissionId("notifications"))
    }

    override suspend fun requestPermissionAndRegister(): PushRegistration {
        val ctx = requireContext()
        requireFirebaseConfigured(ctx)

        if (Build.VERSION.SDK_INT >= 33 && permissionStatus() != PermissionStatus.GRANTED) {
            if (AndroidActivityRegistry.resolveActiveActivity() == null) {
                throw IllegalStateException(
                    "Cannot request POST_NOTIFICATIONS permission on Android 13+ without an active foreground Activity."
                )
            }
            val permManager = permissionManagerFor(ctx)
            val resolvedStatus = suspendCancellableCoroutine<PermissionStatus> { cont ->
                permManager.requestPermission(PermissionId("notifications")) { status ->
                    if (cont.isActive) {
                        cont.resume(status)
                    }
                }
            }
            if (resolvedStatus != PermissionStatus.GRANTED) {
                throw IllegalStateException(
                    "Android POST_NOTIFICATIONS permission was not granted (status=$resolvedStatus)."
                )
            }
        }

        val token = suspendCancellableCoroutine<String> { cont ->
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { result ->
                    if (cont.isActive) {
                        if (result.isNullOrBlank()) {
                            cont.resumeWithException(
                                IllegalStateException("FirebaseMessaging returned an empty registration token.")
                            )
                        } else {
                            cont.resume(result)
                        }
                    }
                }
                .addOnFailureListener { error ->
                    if (cont.isActive) {
                        cont.resumeWithException(error)
                    }
                }
        }

        persistRegistration(ctx, token)
        return PushRegistration(
            provider = PushProvider.FCM,
            token = token,
            environment = PushEnvironment.PRODUCTION
        )
    }

    override suspend fun getCurrentRegistration(): PushRegistration? {
        val ctx = resolveContext() ?: return null
        val store = AndroidPreferenceStoreImpl(PREF_STORE_NAME, ctx)
        val token = store.readValue(KEY_TOKEN)?.asString()?.takeIf { it.isNotBlank() } ?: return null
        val providerName = store.readValue(KEY_PROVIDER)?.asString()
        val envName = store.readValue(KEY_ENV)?.asString()
        val provider = providerName?.let { parsePushProvider(it) } ?: PushProvider.FCM
        val environment = envName?.let { parsePushEnvironment(it) } ?: PushEnvironment.PRODUCTION
        return PushRegistration(
            provider = provider,
            token = token,
            environment = environment
        )
    }

    override suspend fun unregister() {
        val ctx = requireContext()
        requireFirebaseConfigured(ctx)
        suspendCancellableCoroutine<Unit> { cont ->
            FirebaseMessaging.getInstance().deleteToken()
                .addOnSuccessListener {
                    if (cont.isActive) {
                        cont.resume(Unit)
                    }
                }
                .addOnFailureListener { error ->
                    if (cont.isActive) {
                        cont.resumeWithException(error)
                    }
                }
        }
        clearPersistedRegistration(ctx)
    }

    override fun registerCategories(categories: List<PushNotificationCategory>) {
        lock.withLock {
            for (category in categories) {
                categoriesById[category.id] = category
            }
        }
        val ctx = resolveContext() ?: return
        for (category in categories) {
            AndroidExtensionRuntimeBridge.ensureNotificationChannel(
                context = ctx,
                channelId = category.id,
                channelName = category.id,
                importance = NotificationManagerCompat.IMPORTANCE_DEFAULT,
                showBadge = true,
                enableVibration = true
            )
        }
    }

    fun registeredCategory(categoryId: String): PushNotificationCategory? =
        lock.withLock { categoriesById[categoryId] }

    fun buildCompatActions(
        context: Context,
        categoryId: String,
        notificationId: String?,
        data: Map<String, String>
    ): List<NotificationCompat.Action> {
        val category = registeredCategory(categoryId) ?: return emptyList()
        val dataBundle = Bundle().apply {
            for ((k, v) in data) {
                putString(k, v)
            }
        }
        return category.actions.mapIndexed { index, action ->
            val intent = Intent(context, GenericUiPushActionReceiver::class.java).apply {
                this.action = GenericUiPushActionReceiver.ACTION_PUSH_NOTIFICATION_ACTION
                putExtra(GenericUiPushActionReceiver.EXTRA_ACTION_ID, action.id)
                putExtra(GenericUiPushActionReceiver.EXTRA_CATEGORY_ID, categoryId)
                if (notificationId != null) {
                    putExtra(GenericUiPushActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
                }
                putExtra(GenericUiPushActionReceiver.EXTRA_FOREGROUND, action.foreground)
                putExtra(GenericUiPushActionReceiver.EXTRA_DATA_BUNDLE, dataBundle)
            }
            val requestCode = ("$categoryId:${action.id}:$index").hashCode()
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                AndroidExtensionRuntimeBridge.defaultPendingIntentFlags()
            )
            NotificationCompat.Action.Builder(0, action.title, pendingIntent).build()
        }
    }

    internal fun persistRegistration(context: Context, token: String) {
        val appCtx = context.applicationContext ?: context
        val store = AndroidPreferenceStoreImpl(PREF_STORE_NAME, appCtx)
        store.writeValue(KEY_TOKEN, BinaryValue.ofString(token))
        store.writeValue(KEY_PROVIDER, BinaryValue.ofString(PushProvider.FCM.name))
        store.writeValue(KEY_ENV, BinaryValue.ofString(PushEnvironment.PRODUCTION.name))
        store.flush()
    }

    internal fun clearPersistedRegistration(context: Context) {
        val appCtx = context.applicationContext ?: context
        val store = AndroidPreferenceStoreImpl(PREF_STORE_NAME, appCtx)
        store.remove(KEY_TOKEN)
        store.remove(KEY_PROVIDER)
        store.remove(KEY_ENV)
        store.flush()
    }

    internal fun resetForTesting() {
        lock.withLock {
            categoriesById.clear()
            cachedPermissionManager?.dispose()
            cachedPermissionManager = null
            cachedPermissionContext = null
        }
    }

    private fun resolveContext(): Context? =
        AndroidExtensionRuntimeBridge.resolveApplicationContext()
            ?: AndroidActivityRegistry.resolveActiveActivity()
            ?: AndroidPreferenceStoreImpl.applicationContext
            ?: AndroidViewHandle.activeContext

    private fun requireContext(): Context =
        resolveContext() ?: throw IllegalStateException(
            "Android Context is unavailable for PushNotifications. Ensure GenericUiAndroidApplication or AndroidPreferenceStoreImpl.applicationContext is initialized."
        )

    private fun requireFirebaseConfigured(context: Context) {
        val apps = try {
            FirebaseApp.getApps(context)
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            throw IllegalStateException(
                "FirebaseApp is not configured for '${context.packageName}': ${t.message}",
                t
            )
        }
        if (apps.isEmpty()) {
            throw IllegalStateException(
                "FirebaseApp is not configured for '${context.packageName}'. Provide google-services.json or call FirebaseApp.initializeApp(context) before registering for push notifications."
            )
        }
    }

    private fun permissionManagerFor(context: Context): AndroidPermissionManagerImpl {
        val appCtx = context.applicationContext ?: context
        return lock.withLock {
            val existing = cachedPermissionManager
            if (existing != null && cachedPermissionContext === appCtx) {
                existing
            } else {
                existing?.dispose()
                AndroidPermissionManagerImpl(appCtx).also {
                    cachedPermissionContext = appCtx
                    cachedPermissionManager = it
                }
            }
        }
    }

    private fun parsePushProvider(raw: String): PushProvider? =
        PushProvider.entries.firstOrNull { it.name == raw }

    private fun parsePushEnvironment(raw: String): PushEnvironment? =
        PushEnvironment.entries.firstOrNull { it.name == raw }
}
