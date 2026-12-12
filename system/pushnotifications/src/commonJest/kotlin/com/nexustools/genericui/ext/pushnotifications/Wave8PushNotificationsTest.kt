package com.nexustools.genericui.ext.pushnotifications

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave8MinimalBackgroundHandler(val tag: String) : PushBackgroundHandler {
    val received = ArrayList<PushMessage>()
    override fun onPushReceived(message: PushMessage) {
        received.add(message)
    }
}

@JestSuite
val wave8PushNotificationsSuite: JestSuiteNode = jestSuite("Wave8PushNotificationsTest") {

    beforeEach {
        PushNotificationsExtension.resetForTesting()
    }

    afterEach {
        PushNotificationsExtension.resetForTesting()
    }

    it("covers PushNotificationsExtension null background handler dispatches, reentrant factory race, and UnsupportedPushNotificationsProvider") {
        val tokenEvents = ArrayList<PushRegistration>()
        val msgEvents = ArrayList<PushMessage>()
        val actionEvents = ArrayList<PushActionEvent>()

        val d1 = PushNotifications.addTokenRefreshListener { tokenEvents.add(it) }
        val d2 = PushNotifications.addMessageListener { msgEvents.add(it) }
        val d3 = PushNotifications.addActionListener { actionEvents.add(it) }

        val reg = PushRegistration(PushProvider.FCM, "tok-w8", PushEnvironment.SANDBOX)
        val msg = PushMessage("m-w8", "T", "B", mapOf("k" to "v"), receivedInForeground = true)
        val act = PushActionEvent("a-w8", "cat", "m-w8", emptyMap())

        // Dispatch with NO background handler registered (resolveBackgroundHandler() == null)
        PushNotificationsExtension.dispatchTokenRefresh(reg)
        PushNotificationsExtension.dispatchMessage(msg)
        PushNotificationsExtension.dispatchAction(act)

        expect(tokenEvents).toEqual(listOf(reg))
        expect(msgEvents).toEqual(listOf(msg))
        expect(actionEvents).toEqual(listOf(act))

        d1.dispose()
        d2.dispose()
        d3.dispose()

        // Reentrant resolveBackgroundHandler() inside factory exercises cachedBackgroundHandler ?: created
        val innerHandler = Wave8MinimalBackgroundHandler("inner")
        val outerHandler = Wave8MinimalBackgroundHandler("outer")
        var insideFactory = false
        PushNotificationsExtension.registerBackgroundHandlerFactory {
            if (!insideFactory) {
                insideFactory = true
                val resolvedInner = PushNotificationsExtension.resolveBackgroundHandler()
                expect(resolvedInner).toBe(innerHandler)
                outerHandler
            } else {
                innerHandler
            }
        }
        val resolved = PushNotificationsExtension.resolveBackgroundHandler()
        expect(resolved).toBe(innerHandler)
        expect(PushNotificationsExtension.resolveBackgroundHandler()).toBe(innerHandler)

        // Default PushBackgroundHandler methods
        PushNotificationsExtension.dispatchTokenRefresh(reg)
        PushNotificationsExtension.dispatchMessage(msg)
        PushNotificationsExtension.dispatchAction(act)
        expect(innerHandler.received).toEqual(listOf(msg))

        // UnsupportedPushNotificationsProvider fallback backend name when activeFactory is null
        val savedFactory = GenericUI.activeFactory
        GenericUI.activeFactory = null
        try {
            var err: UnsupportedBackendCapabilityException? = null
            try {
                UnsupportedPushNotificationsProvider.requestPermissionAndRegister()
            } catch (e: UnsupportedBackendCapabilityException) {
                err = e
            }
            expect(err?.backendName).toEqual("Unknown")
        } finally {
            GenericUI.activeFactory = savedFactory
        }
    }
}
