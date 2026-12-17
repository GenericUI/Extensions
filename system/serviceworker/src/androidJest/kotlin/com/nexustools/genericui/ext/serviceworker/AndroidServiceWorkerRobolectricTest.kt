package com.nexustools.genericui.ext.serviceworker

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import com.nexustools.genericui.android.AndroidExtensionRuntimeBridge
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentRegistry
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.genericui.exception.SystemTrayUnsupportedException
import com.nexustools.knode.ipc.AndroidServiceIpcBinder
import com.nexustools.knode.ipc.AndroidServiceIpcBundleCodec
import com.nexustools.knode.ipc.AndroidServiceIpcClient
import com.nexustools.knode.ipc.AndroidServiceIpcProtocol
import com.nexustools.knode.ipc.IpcPacket
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import com.nexustools.genericui.tests.android.AndroidHostTestKit
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.jest.dsl.expect

private data class EchoReq(val value: String)
private data class EchoResp(val echoed: String)
private class RoboMissingActivityFragment : Fragment()
private class RoboSampleWorker : ServiceWorker() {
    val started = CompletableDeferred<Unit>()
    val actionTriggered = CompletableDeferred<String>()

    override fun onStart() {
        notificationTitle = "Initial Worker"
        notificationText = "Starting"
        extendNotificationActions(
            ServiceWorkerNotificationAction(id = "refresh", label = "Refresh") {
                if (!actionTriggered.isCompleted) {
                    actionTriggered.complete("refresh")
                }
            }
        )
        onRequest<EchoReq> { _, req, reply ->
            reply.send(EchoResp(req.value.uppercase()))
        }
        if (!started.isCompleted) {
            started.complete(Unit)
        }
    }
}
private class TestBootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {}
}

private class TestAndroidSwService : Service() {
    override fun onCreate() {
        super.onCreate()
        val worker = activeTestWorker ?: RoboSampleWorker()
        AndroidServiceWorkerController.onServiceCreated(this) { worker }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        AndroidServiceWorkerController.onServiceStartCommand(this, intent, flags, startId)

    override fun onBind(intent: Intent?): IBinder =
        AndroidServiceWorkerController.onServiceBind(this, intent)

    override fun onDestroy() {
        AndroidServiceWorkerController.onServiceDestroyed(this)
        super.onDestroy()
    }

    companion object {
        var activeTestWorker: RoboSampleWorker? = null
    }
}

@JestSuite
val androidServiceWorkerRobolectricSuite: JestSuiteNode = jestSuite("AndroidServiceWorkerRobolectricTest") {
    beforeEach {

        AndroidServiceWorkerController.resetForTesting()
        ServiceWorkerCodecRegistry.register(
            object : ServiceWorkerMessageCodec<EchoReq> {
                override val typeId: String = "androidtest.EchoReq"
                override val messageClass = EchoReq::class
                override fun encode(value: EchoReq): BinaryValue =
                    BinaryValue.ofObject(mapOf("value" to BinaryValue.ofString(value.value)))

                override fun decode(element: BinaryValue): EchoReq =
                    EchoReq(element.mapEntries["value"]?.asString().orEmpty())
            }
        )
        ServiceWorkerCodecRegistry.register(
            object : ServiceWorkerMessageCodec<EchoResp> {
                override val typeId: String = "androidtest.EchoResp"
                override val messageClass = EchoResp::class
                override fun encode(value: EchoResp): BinaryValue =
                    BinaryValue.ofObject(mapOf("echoed" to BinaryValue.ofString(value.echoed)))

                override fun decode(element: BinaryValue): EchoResp =
                    EchoResp(element.mapEntries["echoed"]?.asString().orEmpty())
            }
        )

    }

    afterEach {

        TestAndroidSwService.activeTestWorker = null
        AndroidServiceWorkerController.resetForTesting()
        FragmentRegistry.clear()
        ServiceWorkerCodecRegistry.unregister("androidtest.EchoReq")
        ServiceWorkerCodecRegistry.unregister("androidtest.EchoResp")

    }


    it("androidForegroundServiceCreatesChannelPostsActionsAndHandlesBinderIpcAndStopIntent") {

        val app = AndroidHostTestKit.application()
        AndroidExtensionRuntimeBridge.notifyApplicationCreate(app)
        val options = ServiceWorkerOptions(
            appId = app.packageName,
            appName = "RoboWorker",
            autostart = true,
            androidForegroundServiceType = "dataSync",
            hasWorker = true
        )
        ServiceWorkerExtension.install(options)
        val worker = RoboSampleWorker()
        TestAndroidSwService.activeTestWorker = worker
        ServiceWorkerExtension.registerWorkerFactory { worker }

        expect(ServiceWorkerExtension.isSupported).toBe(true)
        expect(ServiceWorkerExtension.supportsAutostart).toBe(true)
        expect(ServiceWorkerExtension.supportsOngoingNotification).toBe(true)
        expect(ServiceWorkerExtension.supportsFragmentLaunch).toBe(true)
        expect(ServiceWorkerExtension.supportsDialogFragments).toBe(true)
        expect(ServiceWorkerExtension.supportsSystemTray).toBe(false)
        expect(ServiceWorkerExtension.supportsMultipleWindows).toBe(false)

        val controller = AndroidHostTestKit.buildService(TestAndroidSwService::class.java)
        val service = controller.create().get()
        try {
            withTimeout(5_000) { worker.started.await() }

            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = nm.getNotificationChannel(AndroidServiceWorkerController.resolveChannelId(service))
            expect(channel).toBeNotNull()

            val fgNotif = AndroidHostTestKit.lastForegroundNotification(service)
            expect(fgNotif).toBeNotNull(); if (fgNotif == null) throw AssertionError("Service must call startForeground")
            expect(fgNotif.extras.getString("android.title")).toEqual("RoboWorker")

            val startedNotif = AndroidServiceWorkerController.lastPostedNotification()
            expect(startedNotif).toBeNotNull(); if (startedNotif == null) throw AssertionError("Expected startedNotif to be non-null")
            expect(startedNotif.extras.getString("android.title")).toEqual("Initial Worker")
            expect(startedNotif.extras.getString("android.text")).toEqual("Starting")
            expect(startedNotif.actions?.size).toEqual(2)

            // Live title/text updates refresh notification cleanly
            worker.setNotificationTitle("Updated Title")
            worker.setNotificationText("Processing step 2")
            val updatedNotif = AndroidServiceWorkerController.lastPostedNotification()
            expect(updatedNotif).toBeNotNull(); if (updatedNotif == null) throw AssertionError("Expected updatedNotif to be non-null")
            expect(updatedNotif.extras.getString("android.title")).toEqual("Updated Title")
            expect(updatedNotif.extras.getString("android.text")).toEqual("Processing step 2")
            expect(updatedNotif.actions?.size).toEqual(2)

            // Binder IPC round-trip via ServiceWorkerExtension.channel
            val binder = service.onBind(Intent(app, TestAndroidSwService::class.java))
            expect(binder is AndroidServiceWorkerBinder).toBe(true)
            expect(binder is AndroidServiceIpcBinder).toBe(true)
            val ipcBinder = binder as AndroidServiceWorkerBinder
            expect(ServiceWorkerExtension.channel.connect()).toBe(true)
            val resp = ServiceWorkerExtension.channel.request<EchoResp>(EchoReq("hello android"), timeoutMs = 5_000)
            expect(resp.echoed).toEqual("HELLO ANDROID")
            expect(ipcBinder.callbackCount() >= 1).toBe(true)

            // Notification button intent dispatches custom worker action
            val customActionIntent = Intent(app, TestAndroidSwService::class.java).apply {
                action = AndroidServiceWorkerController.ACTION_NOTIFICATION_BUTTON
                putExtra(AndroidServiceWorkerController.EXTRA_ACTION_ID, "refresh")
            }
            service.onStartCommand(customActionIntent, 0, 1)
            expect(withTimeout(5_000) { worker.actionTriggered.await() }).toEqual("refresh")

            // Default Stop action stops the service cleanly
            val stopIntent = Intent(app, TestAndroidSwService::class.java).apply {
                action = AndroidServiceWorkerController.ACTION_STOP_SERVICE
                putExtra(
                    AndroidServiceWorkerController.EXTRA_ACTION_ID,
                    ServiceWorkerNotificationAction.DEFAULT_STOP_ACTION_ID
                )
            }
            service.onStartCommand(stopIntent, 0, 2)
            withTimeout(5_000) {
                while (!AndroidHostTestKit.isServiceStoppedBySelf(service)) {
                    kotlinx.coroutines.delay(10)
                }
            }
            expect(AndroidHostTestKit.isServiceStoppedBySelf(service)).toBe(true)
        } finally {
            controller.destroy()
        }
        expect(AndroidServiceWorkerController.activeWorker()).toBeNull()

    }


    it("androidAutostartBootReceiverRespectsUserPreferenceToggle", timeoutMs = 10000L) {

        val app = AndroidHostTestKit.application()
        AndroidExtensionRuntimeBridge.notifyApplicationCreate(app)
        val options = ServiceWorkerOptions(
            appId = app.packageName,
            appName = "RoboWorker",
            autostart = false,
            hasWorker = true
        )
        ServiceWorkerExtension.install(options)
        expect(ServiceWorkerExtension.isAutostartEnabled()).toBe(false)

        AndroidServiceWorkerController.registerGeneratedComponents(
            serviceClass = TestAndroidSwService::class.java,
            bootReceiverClass = TestBootReceiver::class.java
        )

        AndroidHostTestKit.clearStartedServices(app)
        AndroidServiceWorkerController.onBootCompleted(app, TestAndroidSwService::class.java)
        expect(AndroidHostTestKit.nextStartedService(app)).toBeNull()

        expect(ServiceWorkerExtension.setAutostartEnabled(true)).toBe(true)
        expect(ServiceWorkerExtension.isAutostartEnabled()).toBe(true)
        val receiverState = app.packageManager.getComponentEnabledSetting(
            android.content.ComponentName(app, TestBootReceiver::class.java)
        )
        expect(receiverState).toEqual(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED)

        AndroidServiceWorkerController.onBootCompleted(app, TestAndroidSwService::class.java)
        val startedIntent = AndroidHostTestKit.nextStartedService(app)
        expect(startedIntent).toBeNotNull(); if (startedIntent == null) throw AssertionError("Boot completed must start foreground service when autostart is enabled")
        expect(startedIntent.component?.className).toEqual(TestAndroidSwService::class.java.name)

    }


    it("androidWorkerRejectsSystemTrayAndUnbackedFragmentLaunch") {

        val app = AndroidHostTestKit.application()
        AndroidExtensionRuntimeBridge.notifyApplicationCreate(app)
        FragmentRegistry.registerMetadata(
            fragmentClass = RoboMissingActivityFragment::class,
            fragmentId = "com.test.RoboMissingActivityFragment",
            route = "/missing"
        )
        val worker = RoboSampleWorker()
        worker.attachAndStart(AndroidServiceWorkerController.runtimeHost, ServiceWorkerOptions(appId = app.packageName))
        try {
            var caughtFailure1: Throwable? = null
            try {
                worker.setTrayTooltip("Unsupported on Android")
            } catch (t: Throwable) {
                caughtFailure1 = t
            }
            expect(caughtFailure1 is SystemTrayUnsupportedException).toBe(true)
            var caughtFailure2: Throwable? = null
            try {
                worker.startFragment<RoboMissingActivityFragment>()
            } catch (t: Throwable) {
                caughtFailure2 = t
            }
            expect(caughtFailure2 is ServiceWorkerFragmentLaunchUnsupportedException).toBe(true)
        } finally {
            worker.performStop()
        }

    }


    it("androidBinderChunkedLargePacketAndBundleCodecRoundTripCleanly") {

        val app = AndroidHostTestKit.application()
        val binder = AndroidServiceWorkerBinder(controller = AndroidServiceWorkerController) { incoming ->
            IpcPacket(
                id = incoming.id,
                type = incoming.type,
                channel = incoming.channel,
                payload = incoming.payload,
                replyToId = incoming.id
            )
        }
        val ipcClient = AndroidServiceIpcClient(app)
        try {
            expect(ipcClient.attachBinder(binder)).toBe(true)
            expect(ipcClient.ping()).toBe(true)

            val largeString = "B".repeat(AndroidServiceIpcProtocol.MAX_DIRECT_PARCEL_BYTES + 64 * 1024)
            val largePacket = IpcPacket(
                id = 77L,
                type = "androidtest.LargeChunk",
                channel = "android-test",
                payload = BinaryValue.ofString(largeString)
            )
            val replyPacket = ipcClient.requestPacket(largePacket)
            expect(replyPacket).toBeNotNull(); if (replyPacket == null) throw AssertionError("Expected replyPacket to be non-null")
            expect(replyPacket.replyToId).toEqual(77L)
            expect(replyPacket.payload.asString()).toEqual(largeString)

            val bundle = Bundle()
            AndroidServiceIpcBundleCodec.writeToBundle(bundle, largePacket)
            val decodedFromBundle = AndroidServiceIpcBundleCodec.readFromBundle(bundle)
            expect(decodedFromBundle).toBeNotNull(); if (decodedFromBundle == null) throw AssertionError("Expected decodedFromBundle to be non-null")
            expect(decodedFromBundle.id).toEqual(largePacket.id)
            expect(decodedFromBundle.type).toEqual(largePacket.type)
            expect(decodedFromBundle.payload.asString()).toEqual(largeString)
        } finally {
            ipcClient.unbind()
        }

    }
}
