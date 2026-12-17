package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@JestSuite
val desktopServiceWorkerWave3ExtraSuite: JestSuiteNode = jestSuite("DesktopServiceWorkerWave3ExtraTest") {

    it("covers DesktopServiceWorkerRuntime live endpoint discovery, launch-fragment control forwarding, and host autostart", timeoutMs = 20_000L) {
        val uniqueId = "com.nexustools.w3runtime.${System.nanoTime()}"
        val appName = "W3Runtime${System.nanoTime()}"
        val runtimeDataDir = File(DesktopOsHelpers.runtimeDataDirectory(uniqueId))
        val workerRuntime = DesktopServiceWorkerRuntime(BackendTarget.Swing)
        val callerRuntime = DesktopServiceWorkerRuntime(BackendTarget.Swing)
        val secondaryCallerRuntime = DesktopServiceWorkerRuntime(BackendTarget.Swing)
        try {
            val workerOpts = ServiceWorkerOptions(
                appId = uniqueId,
                appName = appName,
                hasWorker = true,
                openWindowOnLaunch = false,
                swingWorkerMainClass = "com.example.W3WorkerMain"
            )
            val hostWorker = object : ServiceWorker() {
                override fun onStart() {
                    val enabled = setAutostartEnabled(true)
                    if (enabled) {
                        setAutostartEnabled(false)
                    }
                }
            }
            val loopStarted = CountDownLatch(1)
            val loopStopSignal = CountDownLatch(1)

            val workerThread = Thread({
                workerRuntime.runDesktopWorkerMain(
                    args = emptyArray(),
                    options = workerOpts,
                    workerFactory = { hostWorker },
                    backendInit = {},
                    eventLoopRunner = {
                        loopStarted.countDown()
                        loopStopSignal.await(10_000L, TimeUnit.MILLISECONDS)
                    },
                    eventLoopStopper = {
                        loopStopSignal.countDown()
                    },
                    mainBinaryBaseName = "w3app"
                )
            }, "W3-DesktopSW-Worker")
            workerThread.isDaemon = true
            workerThread.start()

            expect(loopStarted.await(8_000L, TimeUnit.MILLISECONDS)).toBe(true)

            // Wait for endpoint file to be published by the worker host
            val endpointFile = File(runtimeDataDir, "serviceworker-endpoint.json")
            val deadline = System.currentTimeMillis() + 5_000L
            while (!endpointFile.isFile && System.currentTimeMillis() < deadline) {
                Thread.sleep(20L)
            }
            expect(endpointFile.isFile).toBe(true)

            // Connect a UI client via callerRuntime so launched fragments can be observed
            val incomingTypes = ArrayList<String>()
            val connected = callerRuntime.connectClient(
                options = workerOpts,
                onIncomingEnvelope = { env ->
                    synchronized(incomingTypes) { incomingTypes.add(env.typeId) }
                },
                onConnectionChanged = {}
            )
            expect(connected).toBe(true)

            // prepareDesktopMainLaunch when worker is already alive and openWindowOnLaunch=false:
            // queries shouldOpenMainWindow and returns false; with --open-window activates main window
            val shouldProceedNoOpen = callerRuntime.prepareDesktopMainLaunch(emptyArray(), workerOpts, "w3app-sw")
            expect(shouldProceedNoOpen).toBe(false)

            // With --fragment & --fragment-args-b64 & --open-additional-window & --clear-task -> sends CONTROL_REQUEST_LAUNCH_FRAGMENT
            val bundle = FragmentBundle.of(
                FragmentBundle.KEY_LAUNCH_FRAGMENT_ID to "w3.frag",
                FragmentBundle.KEY_LAUNCH_ROUTE to "/w3/frag",
                FragmentBundle.KEY_LAUNCH_OPEN_ADDITIONAL_WINDOW to true
            )
            val launchArgs = arrayOf(
                "--fragment=w3.frag",
                "--fragment-args-b64=${bundle.toBase64Url()}",
                "--open-additional-window=true",
                "--clear-task=true"
            )
            val shouldProceedFragPrimary = callerRuntime.prepareDesktopMainLaunch(launchArgs, workerOpts, "w3app-sw")
            expect(shouldProceedFragPrimary).toBe(true)

            val shouldProceedFragSecondary = secondaryCallerRuntime.prepareDesktopMainLaunch(launchArgs, workerOpts, "w3app-sw")
            expect(shouldProceedFragSecondary).toBe(false)

            // Also cover ensureBackgroundStarted hitting live endpoint from callerRuntime
            expect(callerRuntime.ensureBackgroundStarted(workerOpts, null)).toBe(true)

            // Exercise runtime setAutostartEnabled directly and restore
            expect(callerRuntime.setAutostartEnabled(workerOpts, true)).toBe(true)
            expect(callerRuntime.isAutostartEnabled(workerOpts)).toBe(true)
            expect(callerRuntime.setAutostartEnabled(workerOpts, false)).toBe(true)
            expect(callerRuntime.isAutostartEnabled(workerOpts)).toBe(false)

            // Cleanly disconnect caller & stop worker
            callerRuntime.disconnectClient()
            callerRuntime.onMainAppShutdown()
            hostWorker.stopSelf()
            workerThread.join(5_000L)
            expect(workerThread.isAlive).toBe(false)
        } finally {
            try {
                DesktopOsHelpers.setAutostartEnabled(uniqueId, appName, "w3.exe", emptyList(), enabled = false)
            } catch (t: Exception) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                println("Cleanup warning (setAutostartEnabled): ${t.message}")
            }
            secondaryCallerRuntime.resetRuntimeState()
            callerRuntime.resetRuntimeState()
            workerRuntime.resetRuntimeState()
            runtimeDataDir.deleteRecursively()
        }
    }
}
