package com.nexustools.genericui.ext.serviceworker

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class NeverInstantiatedWorker : ServiceWorker() {
    override fun onStart() = Unit
}

@JestSuite
val appleMobileServiceWorkerSuite: JestSuiteNode = jestSuite("AppleMobileServiceWorkerTest") {

    it("iosNeverInstantiatesOrSimulatesServiceWorkerAndExposesUnsupportedCapabilities") {

        expect(ServiceWorkerExtension.isSupported).toBe(false)
        expect(ServiceWorkerExtension.supportsMultipleWindows).toBe(false)
        expect(ServiceWorkerExtension.supportsFragmentLaunch).toBe(false)
        expect(ServiceWorkerExtension.supportsDialogFragments).toBe(false)
        expect(ServiceWorkerExtension.supportsSystemTray).toBe(false)
        expect(ServiceWorkerExtension.supportsOngoingNotification).toBe(false)
        expect(ServiceWorkerExtension.supportsAutostart).toBe(false)
        expect(ServiceWorkerExtension.channel.isConnected).toBe(false)
        expect(ServiceWorkerExtension.isAutostartEnabled()).toBe(false)
        var caughtFailure1: Throwable? = null
        try {
            ServiceWorkerExtension.setAutostartEnabled(true)
        } catch (t: Throwable) {
            caughtFailure1 = t
        }
        expect(caughtFailure1 is ServiceWorkerAutostartUnsupportedException).toBe(true)
        expect(ServiceWorkerExtension.activeWorker()).toBeNull()

        var factoryInvoked = false
        ServiceWorkerExtension.registerWorkerFactory {
            factoryInvoked = true
            NeverInstantiatedWorker()
        }
        expect(ServiceWorkerExtension.hasRegisteredWorkerFactory()).toBe(false)
        var caughtFailure2: Throwable? = null
        try {
            ServiceWorkerExtension.ensureStarted()
        } catch (t: Throwable) {
            caughtFailure2 = t
        }
        expect(caughtFailure2 is ServiceWorkerUnsupportedException).toBe(true)
        expect(factoryInvoked).toBe(false)
        expect(ServiceWorkerExtension.prepareDesktopMainLaunch(emptyArray())).toBe(true)

        var sendFailure: Throwable? = null
        val sendBlock: suspend () -> Unit = {
            ServiceWorkerExtension.channel.send("ping")
        }
        sendBlock.startCoroutine(
            Continuation(EmptyCoroutineContext) { result ->
                sendFailure = result.exceptionOrNull()
            }
        )
        expect(sendFailure is ServiceWorkerUnsupportedException).toBe(true)
        var requestOutcome: Result<String>? = null
        val reqBlock: suspend () -> Result<String> = {
            ServiceWorkerExtension.channel.tryRequest<String>("ping")
        }
        reqBlock.startCoroutine(
            Continuation(EmptyCoroutineContext) { result ->
                requestOutcome = result.getOrNull()
            }
        )
        expect(requestOutcome?.isFailure == true).toBe(true)
        expect(requestOutcome?.exceptionOrNull() is ServiceWorkerUnsupportedException).toBe(true)
    }
}
