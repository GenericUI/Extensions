package com.nexustools.genericui.ext.pushnotifications

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import com.google.firebase.messaging.RemoteMessage
import com.nexustools.genericui.android.AndroidPreferenceStoreImpl
import com.nexustools.genericui.android.AndroidViewHandle
import com.nexustools.genericui.tests.android.AndroidHostTestKit
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@MainPushHandler
private class ColdHeadlessTestPushHandler : PushBackgroundHandler {
    init {
        lastInstance = this
    }

    val messages = mutableListOf<PushMessage>()
    val actions = mutableListOf<PushActionEvent>()
    val tokens = mutableListOf<PushRegistration>()

    override fun onPushReceived(message: PushMessage) {
        messages.add(message)
    }

    override fun onNotificationAction(event: PushActionEvent) {
        actions.add(event)
    }

    override fun onTokenRefreshed(registration: PushRegistration) {
        tokens.add(registration)
    }

    companion object {
        var lastInstance: ColdHeadlessTestPushHandler? = null
    }
}

private class UnannotatedInvalidPushHandler : PushBackgroundHandler {
    override fun onPushReceived(message: PushMessage) {}
}

private fun setMainPushHandlerMetaData(app: Application, className: String) {
    val bundle = Bundle().apply {
        putString(AndroidPushHandlerBootstrap.META_DATA_MAIN_HANDLER, className)
    }
    app.applicationInfo.metaData = bundle
    AndroidHostTestKit.getMutablePackageInfo(app.packageManager, app.packageName).applicationInfo?.metaData = bundle
}

@JestSuite
val androidPushNotificationsRobolectricSuite: JestSuiteNode = jestSuite("AndroidPushNotificationsRobolectricTest") {

        beforeEach {
            ColdHeadlessTestPushHandler.lastInstance = null
            PushNotificationsExtension.resetForTesting()
            AndroidPushNotificationsProvider.resetForTesting()
            AndroidPreferenceStoreImpl.applicationContext = null
            AndroidViewHandle.activeContext = null
        }

        afterEach {
            val app = AndroidHostTestKit.application()
            app.applicationInfo.metaData = null
            AndroidHostTestKit.getMutablePackageInfo(app.packageManager, app.packageName).applicationInfo?.metaData = null
            AndroidPushNotificationsProvider.clearPersistedRegistration(app)
            ColdHeadlessTestPushHandler.lastInstance = null
            PushNotificationsExtension.resetForTesting()
            AndroidPushNotificationsProvider.resetForTesting()
            AndroidPreferenceStoreImpl.applicationContext = null
            AndroidViewHandle.activeContext = null
        }

        it("fails fast with IllegalStateException when FirebaseApp is absent") {
            val app = AndroidHostTestKit.application()
            AndroidPreferenceStoreImpl.applicationContext = app
            AndroidPushNotificationsExtension.install()

            expect(PushNotifications.isSupported()).toBe(true)
            expect(PushNotifications.getCurrentRegistration()).toBeNull()

            var regError: Throwable? = null
            try {
                PushNotifications.requestPermissionAndRegister()
            } catch (t: Throwable) {
                regError = t
            }
            val regIllegalState = regError as? IllegalStateException
                ?: throw AssertionError("Expected IllegalStateException when FirebaseApp is absent, got: $regError")
            expect(regIllegalState.message?.contains("FirebaseApp") == true).toBe(true)

            var unregError: Throwable? = null
            try {
                PushNotifications.unregister()
            } catch (t: Throwable) {
                unregError = t
            }
            val unregIllegalState = unregError as? IllegalStateException
                ?: throw AssertionError("Expected IllegalStateException on unregister when FirebaseApp is absent, got: $unregError")
            expect(unregIllegalState.message?.contains("FirebaseApp") == true).toBe(true)
        }

        it("wakes up cold via GenericUiFirebaseMessagingService using meta-data @MainPushHandler") {
            val app = AndroidHostTestKit.application()
            setMainPushHandlerMetaData(app, ColdHeadlessTestPushHandler::class.java.name)

            val service = AndroidHostTestKit.buildService(GenericUiFirebaseMessagingService::class.java)
                .create()
                .get()

            service.onNewToken("fcm-cold-token-987")

            val handler = ColdHeadlessTestPushHandler.lastInstance
                ?: throw AssertionError("Expected @MainPushHandler to be instantiated on cold onNewToken wakeup")
            expect(AndroidPreferenceStoreImpl.applicationContext).toBeNotNull()
            expect(handler.tokens).toEqual(
                listOf(PushRegistration(PushProvider.FCM, "fcm-cold-token-987", PushEnvironment.PRODUCTION))
            )
            expect(PushNotifications.getCurrentRegistration()).toEqual(
                PushRegistration(PushProvider.FCM, "fcm-cold-token-987", PushEnvironment.PRODUCTION)
            )

            val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val bgProc = ActivityManager.RunningAppProcessInfo().apply {
                pid = Process.myPid()
                processName = app.packageName
                importance = ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE
            }
            AndroidHostTestKit.setRunningAppProcesses(am, listOf(bgProc))

            val remoteMessage = RemoteMessage.Builder("sender@fcm.googleapis.com")
                .setMessageId("fcm-msg-42")
                .addData("title", "Deploy Ready")
                .addData("body", "Build #108 finished")
                .addData("categoryId", "builds")
                .addData("buildId", "108")
                .build()
            service.onMessageReceived(remoteMessage)

            expect(handler.messages.size).toEqual(1)
            val msg = handler.messages[0]
            expect(msg.messageId).toEqual("fcm-msg-42")
            expect(msg.title).toEqual("Deploy Ready")
            expect(msg.body).toEqual("Build #108 finished")
            expect(msg.categoryId).toEqual("builds")
            expect(msg.data["buildId"]).toEqual("108")
            expect(msg.receivedInForeground).toBe(false)

            val fgProc = ActivityManager.RunningAppProcessInfo().apply {
                pid = Process.myPid()
                processName = app.packageName
                importance = ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
            }
            AndroidHostTestKit.setRunningAppProcesses(am, listOf(fgProc))
            service.onMessageReceived(
                RemoteMessage.Builder("sender@fcm.googleapis.com")
                    .setMessageId("fcm-msg-43")
                    .addData("title", "Live Update")
                    .build()
            )
            expect(handler.messages.size).toEqual(2)
            expect(handler.messages[1].receivedInForeground).toBe(true)
        }

        it("dispatches headless action via GenericUiPushActionReceiver without launching Activity when foreground is false") {
            val app = AndroidHostTestKit.application()
            setMainPushHandlerMetaData(app, ColdHeadlessTestPushHandler::class.java.name)

            val receiver = GenericUiPushActionReceiver()
            val bgIntent = Intent(GenericUiPushActionReceiver.ACTION_PUSH_NOTIFICATION_ACTION).apply {
                putExtra(GenericUiPushActionReceiver.EXTRA_ACTION_ID, "approve")
                putExtra(GenericUiPushActionReceiver.EXTRA_CATEGORY_ID, "builds")
                putExtra(GenericUiPushActionReceiver.EXTRA_NOTIFICATION_ID, "notif-108")
                putExtra(GenericUiPushActionReceiver.EXTRA_FOREGROUND, false)
                putExtra(
                    GenericUiPushActionReceiver.EXTRA_DATA_BUNDLE,
                    Bundle().apply { putString("buildId", "108") }
                )
            }

            receiver.onReceive(app, bgIntent)

            val handler = ColdHeadlessTestPushHandler.lastInstance
                ?: throw AssertionError("Expected @MainPushHandler to be resolved by GenericUiPushActionReceiver")
            expect(handler.actions).toEqual(
                listOf(
                    PushActionEvent(
                        actionId = "approve",
                        categoryId = "builds",
                        notificationId = "notif-108",
                        data = mapOf("buildId" to "108")
                    )
                )
            )
            expect(AndroidHostTestKit.nextStartedActivity(app)).toBeNull()

            val fgIntent = Intent(GenericUiPushActionReceiver.ACTION_PUSH_NOTIFICATION_ACTION).apply {
                putExtra(GenericUiPushActionReceiver.EXTRA_ACTION_ID, "open")
                putExtra(GenericUiPushActionReceiver.EXTRA_CATEGORY_ID, "builds")
                putExtra(GenericUiPushActionReceiver.EXTRA_NOTIFICATION_ID, "notif-109")
                putExtra(GenericUiPushActionReceiver.EXTRA_FOREGROUND, true)
            }
            receiver.onReceive(app, fgIntent)
            expect(handler.actions.size).toEqual(2)
            expect(AndroidHostTestKit.nextStartedActivity(app)).toBeNotNull()
        }

        it("fails fast when meta-data MAIN_HANDLER lacks @MainPushHandler annotation") {
            val app = AndroidHostTestKit.application()
            setMainPushHandlerMetaData(app, UnannotatedInvalidPushHandler::class.java.name)

            val service = AndroidHostTestKit.buildService(GenericUiFirebaseMessagingService::class.java)
                .create()
                .get()

            var caught: Throwable? = null
            try {
                service.onNewToken("should-fail")
            } catch (t: Throwable) {
                caught = t
            }
            val ex = caught as? IllegalStateException
                ?: throw AssertionError("Expected IllegalStateException for unannotated MAIN_HANDLER, got: $caught")
            expect(ex.message?.contains("@MainPushHandler") == true).toBe(true)
        }
}
