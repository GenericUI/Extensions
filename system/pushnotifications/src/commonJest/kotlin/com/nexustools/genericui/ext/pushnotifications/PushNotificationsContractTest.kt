package com.nexustools.genericui.ext.pushnotifications

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred

private class RecordingPushBackgroundHandler : PushBackgroundHandler {
    val receivedMessages = mutableListOf<PushMessage>()
    val receivedActions = mutableListOf<PushActionEvent>()
    val refreshedTokens = mutableListOf<PushRegistration>()

    override fun onPushReceived(message: PushMessage) {
        receivedMessages.add(message)
    }

    override fun onNotificationAction(event: PushActionEvent) {
        receivedActions.add(event)
    }

    override fun onTokenRefreshed(registration: PushRegistration) {
        refreshedTokens.add(registration)
    }
}

private class FakePushNotificationsProvider(
    private val supported: Boolean = true,
    private val initialPermission: PermissionStatus = PermissionStatus.GRANTED,
    private val registrationToReturn: PushRegistration = PushRegistration(
        provider = PushProvider.FCM,
        token = "fake-token-abc",
        environment = PushEnvironment.PRODUCTION
    ),
    private val registrationError: Throwable? = null
) : PushNotificationsProvider {
    var currentReg: PushRegistration? = null
    val registeredCategories = mutableListOf<PushNotificationCategory>()
    var unregisterCount: Int = 0

    override fun isSupported(): Boolean = supported

    override fun permissionStatus(): PermissionStatus = initialPermission

    override suspend fun requestPermissionAndRegister(): PushRegistration {
        registrationError?.let { throw it }
        currentReg = registrationToReturn
        return registrationToReturn
    }

    override suspend fun getCurrentRegistration(): PushRegistration? = currentReg

    override suspend fun unregister() {
        unregisterCount++
        currentReg = null
    }

    override fun registerCategories(categories: List<PushNotificationCategory>) {
        registeredCategories.clear()
        registeredCategories.addAll(categories)
    }
}

@JestSuite
val pushNotificationsContractSuite: JestSuiteNode = jestSuite("PushNotificationsContractTest") {
    afterEach {
        PushNotificationsExtension.resetForTesting()
    }

    it("defaults to UnsupportedPushNotificationsProvider and fails fast on unsupported operations") {
        expect(PushNotifications.isSupported()).toBe(false)
        expect(PushNotifications.permissionStatus()).toEqual(PermissionStatus.DENIED)
        expect(PushNotifications.getCurrentRegistration()).toBeNull()

        PushNotifications.registerCategories(
            listOf(
                PushNotificationCategory(
                    id = "alerts",
                    actions = listOf(PushNotificationAction(id = "ack", title = "Acknowledge"))
                )
            )
        )

        var registerError: Throwable? = null
        try {
            PushNotifications.requestPermissionAndRegister()
        } catch (t: Throwable) {
            registerError = t
        }
        val regUnsupported = registerError as? UnsupportedBackendCapabilityException
            ?: throw AssertionError("Expected UnsupportedBackendCapabilityException, got: $registerError")
        expect(regUnsupported.capability).toEqual("pushNotifications")

        var unregisterError: Throwable? = null
        try {
            PushNotifications.unregister()
        } catch (t: Throwable) {
            unregisterError = t
        }
        val unregUnsupported = unregisterError as? UnsupportedBackendCapabilityException
            ?: throw AssertionError("Expected UnsupportedBackendCapabilityException, got: $unregisterError")
        expect(unregUnsupported.capability).toEqual("pushNotifications")
    }

    it("delegates registration, categories, listeners, background handler, and callback results") {
        val keys = WebPushKeys(p256dh = "p256dh-key", auth = "auth-secret")
        val webReg = PushRegistration(
            provider = PushProvider.WEB_PUSH,
            token = "https://push.example.test/sub/1",
            environment = PushEnvironment.SANDBOX,
            webPushKeys = keys
        )
        val fakeProvider = FakePushNotificationsProvider(registrationToReturn = webReg)
        PushNotificationsExtension.install(fakeProvider)

        val bgHandler = RecordingPushBackgroundHandler()
        PushNotificationsExtension.registerBackgroundHandlerFactory { bgHandler }

        expect(PushNotifications.isSupported()).toBe(true)
        expect(PushNotifications.permissionStatus()).toEqual(PermissionStatus.GRANTED)
        expect(PushNotifications.getCurrentRegistration()).toBeNull()

        val callbackDeferred = CompletableDeferred<Result<PushRegistration>>()
        PushNotifications.requestPermissionAndRegister { result ->
            callbackDeferred.complete(result)
        }
        val callbackResult = callbackDeferred.await()
        expect(callbackResult.isSuccess).toBe(true)
        expect(callbackResult.getOrThrow()).toEqual(webReg)
        expect(PushNotifications.getCurrentRegistration()).toEqual(webReg)

        val category = PushNotificationCategory(
            id = "orders",
            actions = listOf(
                PushNotificationAction(id = "approve", title = "Approve", destructive = false, foreground = true),
                PushNotificationAction(id = "reject", title = "Reject", destructive = true, foreground = false)
            )
        )
        PushNotifications.registerCategories(listOf(category))
        expect(fakeProvider.registeredCategories).toEqual(listOf(category))

        val listenerTokens = mutableListOf<PushRegistration>()
        val listenerMessages = mutableListOf<PushMessage>()
        val listenerActions = mutableListOf<PushActionEvent>()
        val tokenSub = PushNotifications.addTokenRefreshListener { listenerTokens.add(it) }
        val msgSub = PushNotifications.addMessageListener { listenerMessages.add(it) }
        val actSub = PushNotifications.addActionListener { listenerActions.add(it) }

        val refreshed = PushRegistration(PushProvider.APNS, "abcd1234", PushEnvironment.SANDBOX)
        val message = PushMessage(
            messageId = "msg-1",
            title = "Order #42",
            body = "Ready for review",
            data = mapOf("orderId" to "42"),
            receivedInForeground = true,
            categoryId = "orders"
        )
        val actionEvent = PushActionEvent(
            actionId = "approve",
            categoryId = "orders",
            notificationId = "msg-1",
            data = mapOf("orderId" to "42")
        )

        PushNotificationsExtension.dispatchTokenRefresh(refreshed)
        PushNotificationsExtension.dispatchMessage(message)
        PushNotificationsExtension.dispatchAction(actionEvent)

        expect(listenerTokens).toEqual(listOf(refreshed))
        expect(listenerMessages).toEqual(listOf(message))
        expect(listenerActions).toEqual(listOf(actionEvent))
        expect(bgHandler.refreshedTokens).toEqual(listOf(refreshed))
        expect(bgHandler.receivedMessages).toEqual(listOf(message))
        expect(bgHandler.receivedActions).toEqual(listOf(actionEvent))

        tokenSub.dispose()
        msgSub.dispose()
        actSub.dispose()
        PushNotificationsExtension.dispatchMessage(message.copy(messageId = "msg-2"))
        expect(listenerMessages.size).toEqual(1)
        expect(bgHandler.receivedMessages.size).toEqual(2)

        PushNotifications.unregister()
        expect(fakeProvider.unregisterCount).toEqual(1)
        expect(PushNotifications.getCurrentRegistration()).toBeNull()
    }

    it("propagates provider failures into requestPermissionAndRegister callback Result") {
        val boom = IllegalStateException("Push provider misconfigured")
        PushNotificationsExtension.install(FakePushNotificationsProvider(registrationError = boom))

        val deferred = CompletableDeferred<Result<PushRegistration>>()
        PushNotifications.requestPermissionAndRegister { result ->
            deferred.complete(result)
        }
        val outcome = deferred.await()
        expect(outcome.isFailure).toBe(true)
        expect(outcome.exceptionOrNull()?.message).toEqual("Push provider misconfigured")
    }
}
