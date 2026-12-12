@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.swing

import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.DesktopWebViewTestHarness
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerHostSession
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

@JestSuite
val wave8WorkerHostSessionSuite: JestSuiteNode = jestSuite("Wave8WorkerHostSessionTest") {

    afterEach {
        WebViewHostUiBridgeTestHooks.reset()
    }

    it("covers WebViewWorkerHostSession smart async nav, history, reload, stopLoadingSmart, and disposeSmart", timeoutMs = 30_000L) {
        DesktopWebViewTestHarness.installProvider()
        val session = WebViewWorkerHostSession(
            WebViewConfig(enableJavaScript = true, enableDevTools = true),
            initialWidth = 320,
            initialHeight = 240
        )
        try {
            session.ensureStarted()

            val uiQueue = Channel<() -> Unit>(Channel.UNLIMITED)
            WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(true)
            WebViewHostUiBridgeTestHooks.onUiThreadOverride.store(true)
            WebViewHostUiBridgeTestHooks.postToUiOverride.store { block -> uiQueue.trySend(block) }

            val loadingStates = ArrayList<Boolean>()
            val titles = ArrayList<String>()
            val finishedUrls = ArrayList<String>()
            val jsErrors = ArrayList<String>()

            session.onLoadingChanged = { loadingStates.add(it) }
            session.onTitleChanged = { titles.add(it) }
            session.onPageFinished = { finishedUrls.add(it) }
            session.onJavaScriptError = { jsErrors.add(it) }

            fun drainUiUntil(step: String, timeoutMs: Long = 5_000L, cond: () -> Boolean) {
                try {
                    runBlocking {
                        withTimeout(timeoutMs) {
                            while (!cond()) {
                                val fn = uiQueue.receive()
                                fn()
                            }
                            while (true) {
                                val rem = uiQueue.tryReceive().getOrNull() ?: break
                                rem()
                            }
                        }
                    }
                } catch (e: TimeoutCancellationException) {
                    throw AssertionError(
                        "drainUiUntil timed out at step='$step': finishedUrls=$finishedUrls titles=$titles " +
                            "loadingStates=$loadingStates curUrl=${session.getCurrentUrl()} curTitle=${session.getCurrentTitle()} " +
                            "canBack=${session.canGoBack()} canFwd=${session.canGoForward()} jsErrors=$jsErrors",
                        e
                    )
                }
            }

            session.loadUrlSmart("data:text/html,%3Ctitle%3EW8Page1%3C/title%3E%3Cbody%3Ep1%3C/body%3E")
            drainUiUntil("load1") { finishedUrls.size >= 1 }
            expect(titles.contains("W8Page1")).toBe(true)
            expect(loadingStates.contains(true)).toBe(true)
            expect(loadingStates.contains(false)).toBe(true)

            session.loadUrlSmart("data:text/html,%3Ctitle%3EW8Page2%3C/title%3E%3Cbody%3Ep2%3C/body%3E")
            drainUiUntil("load2") { finishedUrls.size >= 2 }
            expect(session.getCurrentTitle()).toEqual("W8Page2")

            session.goBackSmart()
            drainUiUntil("goBack") { finishedUrls.size >= 3 }
            expect(session.getCurrentTitle()).toEqual("W8Page1")

            session.goForwardSmart()
            drainUiUntil("goForward") { finishedUrls.size >= 4 }
            expect(session.getCurrentTitle()).toEqual("W8Page2")

            session.reloadSmart()
            drainUiUntil("reload") { finishedUrls.size >= 5 }
            session.stopLoadingSmart()

            session.disposeSmart()
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            session.dispose()
        }
    }

    it("covers WebViewWorkerHostSession loadHtmlSmart, smart input/resize, communication functions, fullscreen, pointerLock, and emitWorkerPluginEvent", timeoutMs = 30_000L) {
        DesktopWebViewTestHarness.installProvider()
        val session = WebViewWorkerHostSession(
            WebViewConfig(enableJavaScript = true, enableDevTools = true),
            initialWidth = 320,
            initialHeight = 240
        )
        try {
            session.ensureStarted()

            val uiQueue = Channel<() -> Unit>(Channel.UNLIMITED)
            WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(true)
            WebViewHostUiBridgeTestHooks.onUiThreadOverride.store(true)
            WebViewHostUiBridgeTestHooks.postToUiOverride.store { block -> uiQueue.trySend(block) }

            val finishedUrls = ArrayList<String>()
            val fullscreenStates = ArrayList<Boolean>()
            val pointerLockStates = ArrayList<Boolean>()

            session.onPageFinished = { finishedUrls.add(it) }
            session.onFullscreenRequested = { fullscreenStates.add(it) }
            session.onPointerLockRequested = { pointerLockStates.add(it) }

            fun drainUiUntil(timeoutMs: Long = 5_000L, cond: () -> Boolean) {
                runBlocking {
                    withTimeout(timeoutMs) {
                        while (!cond()) {
                            val fn = uiQueue.receive()
                            fn()
                        }
                        while (true) {
                            val rem = uiQueue.tryReceive().getOrNull() ?: break
                            rem()
                        }
                    }
                }
            }

            val html1 = """
                <!DOCTYPE html>
                <html>
                <head>
                    <title>W8Html1</title>
                    <link rel="icon" href="data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=">
                </head>
                <body>
                    <button id="b">ok</button>
                    <script>
                        genericUi.registerCommunicationFunction('guestEcho', function(p) { return 'echo:' + p; });
                    </script>
                </body>
                </html>
            """.trimIndent()
            session.loadHtmlSmart(html1, "https://w8-host.test/p1")
            drainUiUntil { finishedUrls.size >= 1 }
            expect(session.getCurrentTitle()).toEqual("W8Html1")

            session.resizeSmart(400, 300)
            session.dispatchPointerEventSmart("move", 10f, 10f, 0)
            session.dispatchWheelEventSmart(10f, 10f, 0f, 12f)
            session.dispatchKeyEventSmart("down", "a", "KeyA", 65)
            session.dispatchKeyEventSmart("up", "a", "KeyA", 65)
            session.dispatchFocusEventSmart(true)
            session.dispatchContextMenuHitTestSmart(10f, 10f)

            session.registerCommunicationFunctionSmart("hostPing") { payload -> "pong:$payload" }
            var syncCommOut: String? = null
            session.callCommunicationFunction("guestEcho", "hi") { syncCommOut = it }
            expect(syncCommOut).toEqual("echo:hi")

            var smartCommDone = false
            var smartCommOut: String? = null
            session.callCommunicationFunctionSmart("guestEcho", "smart") {
                smartCommOut = it
                smartCommDone = true
            }
            drainUiUntil { smartCommDone }
            expect(smartCommOut).toEqual("echo:smart")
            session.unregisterCommunicationFunctionSmart("hostPing")

            var emptySync = "unset"
            session.callCommunicationFunction("  ", "x") { emptySync = it ?: "null" }
            expect(emptySync).toEqual("null")
            var emptySmart = "unset"
            session.callCommunicationFunctionSmart("", "x") { emptySmart = it ?: "null" }
            expect(emptySmart).toEqual("null")

            var fsDone = false
            session.evaluateJavascriptSmart("document.documentElement.requestFullscreen(); document.body.requestPointerLock(); 'ok'") {
                fsDone = true
            }
            drainUiUntil { fsDone }
            expect(session.emitWorkerPluginEvent("w8.plugin", "ping", null)).toBe(true)
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            session.dispose()
        }
    }

    it("covers WebViewWorkerHostSession sendRequestSuspend crash recovery on evaluateJavascriptSmart", timeoutMs = 30_000L) {
        DesktopWebViewTestHarness.installProvider()
        val session = WebViewWorkerHostSession(
            WebViewConfig(enableJavaScript = true, enableDevTools = false),
            initialWidth = 320,
            initialHeight = 240
        )
        try {
            session.ensureStarted()
            session.loadHtml("<!DOCTYPE html><html><title>W8Crash</title><body>ok</body></html>", "https://w8-crash.test/")

            val uiQueue = Channel<() -> Unit>(Channel.UNLIMITED)
            WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(true)
            WebViewHostUiBridgeTestHooks.onUiThreadOverride.store(true)
            WebViewHostUiBridgeTestHooks.postToUiOverride.store { block -> uiQueue.trySend(block) }

            val killedPid = session.terminateWorkerProcessForCrashRecovery()
            expect(killedPid != null).toBe(true)

            runBlocking {
                for (i in 0 until 20) {
                    if (!session.isWorkerAlive) break
                    delay(25L)
                }
            }

            var postCrashVal: String? = null
            var postCrashDone = false
            session.evaluateJavascriptSmart("20 + 22") {
                postCrashVal = it
                postCrashDone = true
            }
            runBlocking {
                withTimeout(15_000L) {
                    while (!postCrashDone) {
                        val fn = uiQueue.receive()
                        fn()
                    }
                    while (true) {
                        val rem = uiQueue.tryReceive().getOrNull() ?: break
                        rem()
                    }
                }
            }
            expect(postCrashVal).toEqual("42")
            expect(session.workerRestartCount >= 1).toBe(true)
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            session.dispose()
        }
    }
}
