package com.nexustools.genericui.ext.pushnotifications

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Consumer-facing entry point for remote push notification registration, permissions,
 * interactive categories, and message/action listeners.
 */
object PushNotifications {

    fun isSupported(): Boolean =
        PushNotificationsExtension.currentProvider().isSupported()

    fun permissionStatus(): PermissionStatus =
        PushNotificationsExtension.currentProvider().permissionStatus()

    suspend fun requestPermissionAndRegister(): PushRegistration =
        PushNotificationsExtension.currentProvider().requestPermissionAndRegister()

    fun requestPermissionAndRegister(onResult: (Result<PushRegistration>) -> Unit) {
        GenericUiThreading.logicScope.launch {
            val result = try {
                Result.success(requestPermissionAndRegister())
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Error) {
                throw err
            } catch (t: Throwable) {
                Result.failure(t)
            }
            onResult(result)
        }
    }

    suspend fun getCurrentRegistration(): PushRegistration? =
        PushNotificationsExtension.currentProvider().getCurrentRegistration()

    suspend fun unregister() {
        PushNotificationsExtension.currentProvider().unregister()
    }

    fun registerCategories(categories: List<PushNotificationCategory>) {
        PushNotificationsExtension.currentProvider().registerCategories(categories)
    }

    fun addTokenRefreshListener(listener: (PushRegistration) -> Unit): Disposable =
        PushNotificationsExtension.addTokenRefreshListener(listener)

    fun removeTokenRefreshListener(listener: (PushRegistration) -> Unit) {
        PushNotificationsExtension.removeTokenRefreshListener(listener)
    }

    fun addMessageListener(listener: (PushMessage) -> Unit): Disposable =
        PushNotificationsExtension.addMessageListener(listener)

    fun removeMessageListener(listener: (PushMessage) -> Unit) {
        PushNotificationsExtension.removeMessageListener(listener)
    }

    fun addActionListener(listener: (PushActionEvent) -> Unit): Disposable =
        PushNotificationsExtension.addActionListener(listener)

    fun removeActionListener(listener: (PushActionEvent) -> Unit) {
        PushNotificationsExtension.removeActionListener(listener)
    }
}
