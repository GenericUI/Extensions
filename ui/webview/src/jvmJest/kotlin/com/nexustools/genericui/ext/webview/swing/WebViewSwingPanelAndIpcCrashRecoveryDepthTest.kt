@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.swing

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewDevToolsSession
import com.nexustools.genericui.ext.webview.WebViewExtension
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerHostSession
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.awt.Component
import java.awt.Container
import java.awt.event.FocusEvent
import java.awt.event.KeyEvent
import java.util.concurrent.atomic.AtomicInteger

private fun findSwingPanelRecursive(root: Component): WebViewSwingPanel? {
    if (root is WebViewSwingPanel) return root
    if (root is Container) {
        for (c in root.components) {
            findSwingPanelRecursive(c)?.let { return it }
        }
    }
    return null
}

@JestSuite
val webViewSwingPanelAndIpcCrashRecoveryDepthSuite: JestSuiteNode =
    jestSuite("WebViewSwingPanelAndIpcCrashRecoveryDepthTest") {

        afterEach {
            WebViewHostUiBridgeTestHooks.reset()
        }

        it("webViewSwingPanelFocusAndKeyListenersForwardAllKeyMappings", timeoutMs = 20_000L) {
            val prevActiveFactory = GenericUI.activeFactory
            val prevWvFactory = WebViewExtension.nativeImplFactory
            val prevEngine = WebViewExtension.activeEngineType
            SwingWebViewExtensionProvider.install()
            val impl = SwingAlienNjsWebViewImpl(WebViewConfig(enableJavaScript = true))
            try {
                impl.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html><body>
                      <input id="inp" type="text" style="width:200px;height:30px;"/>
                      <script>
                        window.__events = [];
                        window.addEventListener('keydown', function(e) { window.__events.push('d:' + e.key); });
                        window.addEventListener('keyup', function(e) { window.__events.push('u:' + e.key); });
                        window.addEventListener('input', function(e) { window.__events.push('i:' + e.key); });
                      </script>
                    </body></html>
                    """.trimIndent(),
                    "https://swing-keys.test/"
                )
                val panel = findSwingPanelRecursive(impl.nativeWidget)!!
                val now = System.currentTimeMillis()

                for (fl in panel.focusListeners) {
                    fl.focusGained(FocusEvent(panel, FocusEvent.FOCUS_GAINED))
                    fl.focusLost(FocusEvent(panel, FocusEvent.FOCUS_LOST))
                }

                val keyMappings = listOf(
                    KeyEvent.VK_ENTER to KeyEvent.CHAR_UNDEFINED,
                    KeyEvent.VK_ESCAPE to KeyEvent.CHAR_UNDEFINED,
                    KeyEvent.VK_BACK_SPACE to KeyEvent.CHAR_UNDEFINED,
                    KeyEvent.VK_TAB to KeyEvent.CHAR_UNDEFINED,
                    KeyEvent.VK_UP to KeyEvent.CHAR_UNDEFINED,
                    KeyEvent.VK_DOWN to KeyEvent.CHAR_UNDEFINED,
                    KeyEvent.VK_LEFT to KeyEvent.CHAR_UNDEFINED,
                    KeyEvent.VK_RIGHT to KeyEvent.CHAR_UNDEFINED,
                    KeyEvent.VK_SHIFT to KeyEvent.CHAR_UNDEFINED,
                    KeyEvent.VK_Z to 'z'
                )
                for (kl in panel.keyListeners) {
                    for ((kc, ch) in keyMappings) {
                        kl.keyPressed(KeyEvent(panel, KeyEvent.KEY_PRESSED, now, 0, kc, ch))
                        kl.keyReleased(KeyEvent(panel, KeyEvent.KEY_RELEASED, now, 0, kc, ch))
                    }
                    kl.keyTyped(KeyEvent(panel, KeyEvent.KEY_TYPED, now, 0, KeyEvent.VK_UNDEFINED, 'q'))
                    // Control character ignored by keyTyped
                    kl.keyTyped(KeyEvent(panel, KeyEvent.KEY_TYPED, now, 0, KeyEvent.VK_UNDEFINED, '\n'))
                }

                var eventsOut: String? = null
                impl.evaluateJavascript("window.__events.join(',')") { eventsOut = it }
                expect(eventsOut.orEmpty().contains("d:Enter")).toBe(true)
                expect(eventsOut.orEmpty().contains("u:Escape")).toBe(true)
                expect(eventsOut.orEmpty().contains("d:ArrowUp")).toBe(true)
                expect(eventsOut.orEmpty().contains("u:ArrowRight")).toBe(true)
                expect(eventsOut.orEmpty().contains("d:z")).toBe(true)
                expect(eventsOut.orEmpty().contains("i:q")).toBe(true)
            } finally {
                impl.dispose()
                GenericUI.activeFactory = prevActiveFactory
                if (prevWvFactory != null) {
                    WebViewExtension.registerProvider(prevEngine, prevWvFactory)
                }
            }
        }

        it("workerHostSessionCoversSmartAsyncNavPluginRequestBridgeErrorsAndCrashRecovery", timeoutMs = 30_000L) {
            val prevActiveFactory = GenericUI.activeFactory
            val prevWvFactory = WebViewExtension.nativeImplFactory
            val prevEngine = WebViewExtension.activeEngineType
            SwingWebViewExtensionProvider.install()
            val session = WebViewWorkerHostSession(
                WebViewConfig(enableJavaScript = true, enableDevTools = true),
                initialWidth = 400,
                initialHeight = 300
            )
            try {
                session.ensureStartedSmart()
                var faviconResult: String? = null
                val titleChanges = ArrayList<String>()
                val loadingStates = ArrayList<Boolean>()
                val navStates = ArrayList<Pair<Boolean, Boolean>>()
                val pageFinishedUrls = ArrayList<String>()
                val restartedCount = AtomicInteger(0)

                session.onFaviconChanged = { faviconResult = it }
                session.onTitleChanged = { titleChanges.add(it) }
                session.onLoadingChanged = { loadingStates.add(it) }
                session.onNavStateChanged = { b, f -> navStates.add(b to f) }
                session.onPageFinished = { pageFinishedUrls.add(it) }
                session.onWorkerRestarted = { _, count -> restartedCount.set(count) }

                session.registerCommunicationFunction("throwingBridge") {
                    throw IllegalStateException("boom-bridge")
                }

                val dataPng = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
                session.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html>
                    <head>
                      <title>CrashRecoveryTitle</title>
                      <link rel="icon" href="$dataPng"/>
                    </head>
                    <body>
                      <div id="el">ok</div>
                      <script>
                        window.__bridgeErr = window.genericUi.callCommunicationFunction('throwingBridge', '{}');
                        if (navigator.clipboard && navigator.clipboard.writeText) {
                          navigator.clipboard.writeText('clip-from-guest');
                        }
                      </script>
                    </body>
                    </html>
                    """.trimIndent(),
                    "https://recovery.test/page1"
                )
                expect(session.getCurrentTitle()).toBe("CrashRecoveryTitle")
                expect(faviconResult == dataPng || session.getCurrentFaviconUrl() == dataPng).toBe(true)

                var bridgeErrJson: String? = null
                session.evaluateJavascript("window.__bridgeErr") { bridgeErrJson = it }
                expect(bridgeErrJson.orEmpty().contains("boom-bridge")).toBe(true)

                // Async/Smart navigation flows under mocked active UI loop
                val uiQueue = Channel<() -> Unit>(Channel.UNLIMITED)
                WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(true)
                WebViewHostUiBridgeTestHooks.onUiThreadOverride.store(false)
                WebViewHostUiBridgeTestHooks.postToUiOverride.store { block -> uiQueue.trySend(block) }

                session.loadUrlSmart("data:text/html,%3Ctitle%3EData2%3C/title%3E%3Ch1%3ED2%3C/h1%3E")
                runBlocking {
                    withTimeout(15_000L) {
                        while (!pageFinishedUrls.any { it.startsWith("data:text/html") }) {
                            uiQueue.receive().invoke()
                        }
                        while (true) {
                            val rem = uiQueue.tryReceive().getOrNull() ?: break
                            rem()
                        }
                    }
                }
                expect(session.getCurrentTitle()).toBe("Data2")

                val beforeReloadCount = pageFinishedUrls.size
                session.goBackSmart()
                session.goForwardSmart()
                session.reloadSmart()
                runBlocking {
                    withTimeout(15_000L) {
                        while (pageFinishedUrls.size < beforeReloadCount + 1) {
                            uiQueue.receive().invoke()
                        }
                        while (true) {
                            val rem = uiQueue.tryReceive().getOrNull() ?: break
                            rem()
                        }
                    }
                }
                WebViewHostUiBridgeTestHooks.reset()

                // Kill worker process and verify automatic crash recovery & document replay
                session.loadHtml("<html><head><title>ReplayMe</title></head><body>replayed</body></html>", "https://replay.test/")
                val pid = session.currentWorkerPid
                if (pid != null && pid > 0L && pid != ProcessHandle.current().pid()) {
                    ProcessHandle.of(pid).ifPresent { it.destroyForcibly() }
                    runBlocking {
                        withTimeout(20_000L) {
                            while (restartedCount.get() < 1) {
                                delay(25L)
                            }
                        }
                    }
                    expect(session.workerCrashCount >= 1).toBe(true)
                    expect(session.workerRestartCount >= 1).toBe(true)
                    expect(session.getCurrentTitle()).toBe("ReplayMe")
                }

                // WebView common JS-disabled guards
                val disabledWv = WebView(config = WebViewConfig(enableJavaScript = false, enableDevTools = false))
                var evalDisabled: String? = "sentinel"
                var commDisabled: String? = "sentinel"
                disabledWv.evaluateJavascript("1+1") { evalDisabled = it }
                disabledWv.callCommunicationFunction("x", "{}") { commDisabled = it }
                expect(evalDisabled).toBeNull()
                expect(commDisabled).toBeNull()
                expect(disabledWv.getCapability<WebViewDevToolsSession>() != null).toBe(true)
                disabledWv.dispose()
            } finally {
                WebViewHostUiBridgeTestHooks.reset()
                session.dispose()
                GenericUI.activeFactory = prevActiveFactory
                if (prevWvFactory != null) {
                    WebViewExtension.registerProvider(prevEngine, prevWvFactory)
                }
            }
        }
    }
