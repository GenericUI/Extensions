package com.nexustools.genericui.ext.pushnotifications

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private class MinimalPushBackgroundHandler : PushBackgroundHandler {
    val messages = mutableListOf<PushMessage>()
    override fun onPushReceived(message: PushMessage) {
        messages.add(message)
    }
}

private class CancellingPushProvider : PushNotificationsProvider {
    override fun isSupported(): Boolean = true
    override fun permissionStatus(): PermissionStatus = PermissionStatus.GRANTED
    override suspend fun requestPermissionAndRegister(): PushRegistration {
        throw CancellationException("user cancelled push prompt")
    }
    override suspend fun getCurrentRegistration(): PushRegistration? = null
    override suspend fun unregister() {}
    override fun registerCategories(categories: List<PushNotificationCategory>) {}
}

@JestSuite
val wave6PushNotificationsCoverageSuite: JestSuiteNode = jestSuite("Wave6PushNotificationsCoverageTest") {

    beforeEach {
        PushNotificationsExtension.resetForTesting()
    }

    afterEach {
        PushNotificationsExtension.resetForTesting()
    }

    it("covers PushBackgroundHandler defaults, remove*Listener methods, idempotent dispose, and factory caching") {
        expect(PushNotificationsExtension.resolveBackgroundHandler()).toBeNull()

        var factoryCalls = 0
        val minimalHandler = MinimalPushBackgroundHandler()
        PushNotificationsExtension.registerBackgroundHandlerFactory {
            factoryCalls++
            minimalHandler
        }

        val tokenListener: (PushRegistration) -> Unit = {}
        val messageListener: (PushMessage) -> Unit = {}
        val actionListener: (PushActionEvent) -> Unit = {}

        val d1 = PushNotifications.addTokenRefreshListener(tokenListener)
        val d1Dup = PushNotifications.addTokenRefreshListener(tokenListener)
        val d2 = PushNotifications.addMessageListener(messageListener)
        val d2Dup = PushNotifications.addMessageListener(messageListener)
        val d3 = PushNotifications.addActionListener(actionListener)
        val d3Dup = PushNotifications.addActionListener(actionListener)

        val reg = PushRegistration(PushProvider.FCM, "tok-1", PushEnvironment.PRODUCTION)
        val msg = PushMessage(
            messageId = "m-1",
            title = "Title",
            body = "Body",
            data = mapOf("k" to "v"),
            receivedInForeground = false
        )
        expect(msg.categoryId).toBeNull()
        val act = PushActionEvent(
            actionId = "a-1",
            categoryId = null,
            notificationId = "m-1",
            data = emptyMap()
        )

        // Dispatch calls resolveBackgroundHandler() and exercises default onNotificationAction / onTokenRefreshed
        PushNotificationsExtension.dispatchTokenRefresh(reg)
        PushNotificationsExtension.dispatchMessage(msg)
        PushNotificationsExtension.dispatchAction(act)

        expect(factoryCalls).toEqual(1)
        expect(minimalHandler.messages).toEqual(listOf(msg))

        PushNotifications.removeTokenRefreshListener(tokenListener)
        PushNotifications.removeMessageListener(messageListener)
        PushNotifications.removeActionListener(actionListener)

        d1.dispose()
        d1.dispose()
        d1Dup.dispose()
        d2.dispose()
        d2.dispose()
        d2Dup.dispose()
        d3.dispose()
        d3.dispose()
        d3Dup.dispose()
    }

    it("rethrows CancellationException in callback requestPermissionAndRegister without calling onResult") {
        PushNotificationsExtension.install(CancellingPushProvider())
        var callbackInvoked = false
        PushNotifications.requestPermissionAndRegister {
            callbackInvoked = true
        }
        delay(50L)
        expect(callbackInvoked).toBe(false)
    }
}
