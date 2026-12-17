package com.nexustools.genericui.ext.pushnotifications

import android.content.Context
import android.content.pm.PackageManager
import com.nexustools.genericui.android.AndroidPreferenceStoreImpl
import com.nexustools.genericui.android.AndroidViewHandle

/**
 * Shared headless initialization helper ensuring [AndroidPreferenceStoreImpl.applicationContext],
 * [AndroidPushNotificationsProvider], and `<meta-data android:name="com.nexustools.genericui.push.MAIN_HANDLER">`
 * are resolved when woken up cold by FCM or a notification action broadcast.
 */
internal object AndroidPushHandlerBootstrap {

    const val META_DATA_MAIN_HANDLER: String = "com.nexustools.genericui.push.MAIN_HANDLER"

    fun ensureHeadlessInitialized(context: Context) {
        val appCtx = context.applicationContext ?: context
        AndroidPreferenceStoreImpl.applicationContext = appCtx
        if (AndroidViewHandle.activeContext == null) {
            AndroidViewHandle.activeContext = appCtx
        }
        if (PushNotificationsExtension.currentProvider() === UnsupportedPushNotificationsProvider) {
            PushNotificationsExtension.install(AndroidPushNotificationsProvider)
        }
        if (PushNotificationsExtension.resolveBackgroundHandler() == null) {
            resolveMetaDataMainHandler(appCtx)?.let { handler ->
                PushNotificationsExtension.registerBackgroundHandlerFactory { handler }
            }
        }
    }

    private fun resolveMetaDataMainHandler(context: Context): PushBackgroundHandler? {
        val appInfo = try {
            context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            throw IllegalStateException(
                "Failed to query Android ApplicationInfo metadata for '$META_DATA_MAIN_HANDLER'.",
                t
            )
        }
        val className = appInfo.metaData?.getString(META_DATA_MAIN_HANDLER)?.trim()
        if (className.isNullOrEmpty()) {
            return null
        }
        val clazz = try {
            Class.forName(className, true, context.classLoader ?: AndroidPushHandlerBootstrap::class.java.classLoader)
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            throw IllegalStateException(
                "Unable to load @MainPushHandler class '$className' declared in '$META_DATA_MAIN_HANDLER'.",
                t
            )
        }
        if (!clazz.isAnnotationPresent(MainPushHandler::class.java)) {
            throw IllegalStateException(
                "Class '$className' declared in '$META_DATA_MAIN_HANDLER' must be annotated with @MainPushHandler."
            )
        }
        if (!PushBackgroundHandler::class.java.isAssignableFrom(clazz)) {
            throw IllegalStateException(
                "Class '$className' declared in '$META_DATA_MAIN_HANDLER' must implement PushBackgroundHandler."
            )
        }
        return try {
            clazz.getConstructor().newInstance() as PushBackgroundHandler
        } catch (err: Error) {
            throw err
        } catch (ex: Exception) {
            throw IllegalStateException(
                "Failed to instantiate @MainPushHandler '$className' via public no-arg constructor.",
                ex
            )
        }
    }
}
