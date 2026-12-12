package com.nexustools.genericui.ext.pushnotifications

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred

@JestSuite
val jvmPushNotificationsUnsupportedSuite: JestSuiteNode = jestSuite("JvmPushNotificationsUnsupportedTest") {
    afterEach {
        PushNotificationsExtension.resetForTesting()
    }

    it("reports unsupported on JVM desktop and fails fast with UnsupportedBackendCapabilityException") {
        expect(PushNotifications.isSupported()).toBe(false)
        expect(PushNotifications.permissionStatus()).toEqual(PermissionStatus.DENIED)
        expect(PushNotifications.getCurrentRegistration()).toBeNull()

        var regEx: Throwable? = null
        try {
            PushNotifications.requestPermissionAndRegister()
        } catch (t: Throwable) {
            regEx = t
        }
        expect(regEx is UnsupportedBackendCapabilityException).toBe(true)

        val callbackResult = CompletableDeferred<Result<PushRegistration>>()
        PushNotifications.requestPermissionAndRegister { result ->
            callbackResult.complete(result)
        }
        val resolved = callbackResult.await()
        expect(resolved.isFailure).toBe(true)
        expect(resolved.exceptionOrNull() is UnsupportedBackendCapabilityException).toBe(true)

        var unregEx: Throwable? = null
        try {
            PushNotifications.unregister()
        } catch (t: Throwable) {
            unregEx = t
        }
        expect(unregEx is UnsupportedBackendCapabilityException).toBe(true)
    }
}
