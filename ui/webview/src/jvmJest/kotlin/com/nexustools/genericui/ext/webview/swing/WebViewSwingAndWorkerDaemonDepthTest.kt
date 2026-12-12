@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.swing

import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewDevToolsSession
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridge
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewIpcPacketTypes
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerLauncher
import com.nexustools.genericui.ext.webview.desktop.process.WebViewWorkerMain
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.ipc.IpcConfig
import com.nexustools.knode.ipc.IpcConnection
import com.nexustools.knode.ipc.IpcExtension
import com.nexustools.knode.ipc.IpcPacket
import com.nexustools.knode.ipc.IpcServer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.awt.Component
import java.awt.Container
import java.awt.event.ComponentEvent
import java.awt.event.FocusEvent
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.image.BufferedImage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private fun findWebViewSwingPanel(root: Component): WebViewSwingPanel? {
    if (root is WebViewSwingPanel) return root
    if (root is Container) {
        for (c in root.components) {
            findWebViewSwingPanel(c)?.let { return it }
        }
    }
    return null
}

@JestSuite
val webViewSwingAndWorkerDaemonDepthSuite: JestSuiteNode = jestSuite("WebViewSwingAndWorkerDaemonDepthTest") {

    afterEach {
        WebViewHostUiBridgeTestHooks.reset()
    }

    it("WebViewWorkerMain rejects missing CLI args and runs full WorkerSessionDaemon IPC lifecycle in-process") {
        var argErr: IllegalArgumentException? = null
        try {
            WebViewWorkerMain.main(emptyArray())
        } catch (ex: IllegalArgumentException) {
            argErr = ex
        }
        expect(argErr).toBeNotNull()

        IpcExtension.registerProviders()
        val channelName = "wv-inproc-${System.nanoTime()}"
        val runtimeDir = WebViewWorkerLauncher.resolveRuntimeDirectory("inproc-daemon")
        val connected = CompletableDeferred<IpcConnection>()
        val server = IpcServer()
        val started = server.start(
            channelName = channelName,
            runtimeDir = runtimeDir,
            config = IpcConfig(connectTimeoutMs = 15_000, maxPacketBytes = 32 * 1024 * 1024, pipeBufferSizeBytes = 65_536)
        ) { conn ->
            if (!connected.complete(conn)) conn.close()
        }
        expect(started).toBe(true)
        val addr = server.address!!

        val workerErr = arrayOfNulls<Throwable>(1)
        val workerThread = Thread({
            try {
                WebViewWorkerMain.main(
                    arrayOf(
                        "--ipc-kind=${addr.transportKind}",
                        "--ipc-endpoint=${addr.endpointAddress}",
                        "--webview-id=inproc-daemon"
                    )
                )
            } catch (t: Throwable) {
                workerErr[0] = t
            }
        }, "inproc-webview-worker-daemon").apply {
            isDaemon = true
            start()
        }

        val conn = runBlocking {
            withTimeout(15_000L) { connected.await() }
        }

        val nextId = AtomicLong(1L)
        val readyDeferred = CompletableDeferred<IpcPacket>()
        val replies = ConcurrentHashMap<Long, CompletableDeferred<IpcPacket>>()
        val events = CopyOnWriteArrayList<IpcPacket>()
        val stopReader = AtomicBoolean(false)

        val readerThread = Thread({
            try {
                while (!stopReader.get() && !conn.isClosed) {
                    val pkt = runBlocking { conn.receivePacket(timeoutMs = 150) } ?: continue
                    when (pkt.type) {
                        WebViewIpcPacketTypes.EVT_READY -> readyDeferred.complete(pkt)
                        WebViewIpcPacketTypes.RES_OK, WebViewIpcPacketTypes.RES_ERROR -> {
                            pkt.replyToId?.let { rid -> replies.remove(rid)?.complete(pkt) }
                        }
                        WebViewIpcPacketTypes.EVT_BRIDGE_CALL -> {
                            events.add(pkt)
                            val name = pkt.payload["name"]?.asString().orEmpty()
                            val payloadJson = pkt.payload["payloadJson"]?.asString().orEmpty()
                            val out = if (name == "hostMul") {
                                ((payloadJson.trim().toIntOrNull() ?: 0) * 2).toString()
                            } else {
                                "{}"
                            }
                            conn.sendPacket(
                                IpcPacket(
                                    id = nextId.getAndIncrement(),
                                    type = WebViewIpcPacketTypes.RES_BRIDGE_CALL,
                                    replyToId = pkt.id,
                                    payload = BinaryValue.ofObject(mapOf("result" to BinaryValue.ofString(out)))
                                )
                            )
                        }
                        else -> events.add(pkt)
                    }
                }
            } catch (_: Throwable) {
            }
        }, "inproc-daemon-reader").apply {
            isDaemon = true
            start()
        }

        fun sendRpc(type: String, payload: BinaryValue = BinaryValue.Null): IpcPacket {
            val id = nextId.getAndIncrement()
            val def = CompletableDeferred<IpcPacket>()
            replies[id] = def
            val sent = conn.sendPacket(IpcPacket(id = id, type = type, payload = payload))
            expect(sent).toBe(true)
            return runBlocking { withTimeout(15_000L) { def.await() } }
        }

        try {
            val ready = runBlocking { withTimeout(15_000L) { readyDeferred.await() } }
            expect(ready.payload["webViewId"]?.asString()).toBe("inproc-daemon")

            val initRep = sendRpc(
                WebViewIpcPacketTypes.CMD_INIT,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "width" to BinaryValue.ofInt(320),
                        "height" to BinaryValue.ofInt(240),
                        "enableJavaScript" to BinaryValue.ofBoolean(true),
                        "allowFileAccess" to BinaryValue.ofBoolean(false),
                        "capabilities" to WebViewResolvedCapabilities().toBinaryValue()
                    )
                )
            )
            expect(initRep.type).toBe(WebViewIpcPacketTypes.RES_OK)

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_REGISTER_BRIDGE_FN,
                    BinaryValue.ofObject(mapOf("name" to BinaryValue.ofString("hostMul")))
                ).type
            ).toBe(WebViewIpcPacketTypes.RES_OK)

            val loadHtmlRep = sendRpc(
                WebViewIpcPacketTypes.CMD_LOAD_HTML,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "html" to BinaryValue.ofString(
                            """
                            <!DOCTYPE html>
                            <html>
                            <head><title>DaemonTitle</title><link rel="icon" href="/icon.png"></head>
                            <body>
                              <div id="dbox" style="width:100px;height:40px;background:#ef4444;">daemon</div>
                              <script>
                                window.__mulOut = window.genericUi.callCommunicationFunction('hostMul', '7');
                                window.genericUi.registerCommunicationFunction('guestEcho', function(p) { return 'g:' + p; });
                                console.log('from-daemon');
                                requestAnimationFrame(function() { window.__rafTicked = true; });
                              </script>
                            </body>
                            </html>
                            """.trimIndent()
                        ),
                        "baseUrl" to BinaryValue.ofString("https://daemon.test/page.html")
                    )
                )
            )
            expect(loadHtmlRep.type).toBe(WebViewIpcPacketTypes.RES_OK)
            expect(loadHtmlRep.payload["title"]?.asString()).toBe("DaemonTitle")

            val commRep = sendRpc(
                WebViewIpcPacketTypes.CMD_CALL_COMM_FN,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "name" to BinaryValue.ofString("guestEcho"),
                        "payloadJson" to BinaryValue.ofString("abc")
                    )
                )
            )
            expect(commRep.payload["result"]?.asString()).toBe("g:abc")

            val evalRep = sendRpc(
                WebViewIpcPacketTypes.CMD_EVALUATE_JS,
                BinaryValue.ofObject(
                    mapOf("script" to BinaryValue.ofString("window.genericUi.postMessage('daemon-msg'); window.__mulOut;"))
                )
            )
            expect(evalRep.payload["result"]?.asString()).toBe("14")

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_POST_MESSAGE,
                    BinaryValue.ofObject(mapOf("message" to BinaryValue.ofString("host-to-guest")))
                ).type
            ).toBe(WebViewIpcPacketTypes.RES_OK)

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_RESIZE,
                    BinaryValue.ofObject(mapOf("width" to BinaryValue.ofInt(400), "height" to BinaryValue.ofInt(300)))
                ).type
            ).toBe(WebViewIpcPacketTypes.RES_OK)

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_POINTER_EVENT,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "kind" to BinaryValue.ofString("down"),
                            "x" to BinaryValue.ofDouble(20.0),
                            "y" to BinaryValue.ofDouble(20.0),
                            "button" to BinaryValue.ofInt(0)
                        )
                    )
                ).type
            ).toBe(WebViewIpcPacketTypes.RES_OK)

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_WHEEL_EVENT,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "x" to BinaryValue.ofDouble(20.0),
                            "y" to BinaryValue.ofDouble(20.0),
                            "deltaX" to BinaryValue.ofDouble(0.0),
                            "deltaY" to BinaryValue.ofDouble(12.0)
                        )
                    )
                ).type
            ).toBe(WebViewIpcPacketTypes.RES_OK)

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_KEY_EVENT,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "kind" to BinaryValue.ofString("keydown"),
                            "key" to BinaryValue.ofString("Enter"),
                            "code" to BinaryValue.ofString("Enter"),
                            "keyCode" to BinaryValue.ofInt(13)
                        )
                    )
                ).type
            ).toBe(WebViewIpcPacketTypes.RES_OK)

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_FOCUS_EVENT,
                    BinaryValue.ofObject(mapOf("focused" to BinaryValue.ofBoolean(true)))
                ).type
            ).toBe(WebViewIpcPacketTypes.RES_OK)

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_TICK,
                    BinaryValue.ofObject(mapOf("deltaMs" to BinaryValue.ofDouble(16.0)))
                ).type
            ).toBe(WebViewIpcPacketTypes.RES_OK)

            expect(sendRpc(WebViewIpcPacketTypes.CMD_REQUEST_FRAME).type).toBe(WebViewIpcPacketTypes.RES_OK)

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_DEVTOOLS_ATTACH,
                    BinaryValue.ofObject(mapOf("attached" to BinaryValue.ofBoolean(true)))
                ).type
            ).toBe(WebViewIpcPacketTypes.RES_OK)

            val dtCmdRep = sendRpc(
                WebViewIpcPacketTypes.CMD_DEVTOOLS_COMMAND,
                BinaryValue.ofObject(mapOf("method" to BinaryValue.ofString("DOM.getDocument"), "paramsJson" to BinaryValue.ofString("""{"depth":-1}""")))
            )
            expect(dtCmdRep.payload["resultJson"]?.asString().orEmpty().contains("root")).toBe(true)

            val ctxRep = sendRpc(
                WebViewIpcPacketTypes.CMD_CONTEXT_MENU_HIT_TEST,
                BinaryValue.ofObject(mapOf("x" to BinaryValue.ofDouble(20.0), "y" to BinaryValue.ofDouble(20.0)))
            )
            expect(ctxRep.payload["nodeId"]?.asInt(0) ?: 0 > 0).toBe(true)

            expect(sendRpc(WebViewIpcPacketTypes.CMD_RELOAD).type).toBe(WebViewIpcPacketTypes.RES_OK)
            expect(sendRpc(WebViewIpcPacketTypes.CMD_GO_BACK).type).toBe(WebViewIpcPacketTypes.RES_OK)
            expect(sendRpc(WebViewIpcPacketTypes.CMD_GO_FORWARD).type).toBe(WebViewIpcPacketTypes.RES_OK)
            expect(sendRpc(WebViewIpcPacketTypes.CMD_STOP_LOADING).type).toBe(WebViewIpcPacketTypes.RES_OK)
            expect(sendRpc(WebViewIpcPacketTypes.CMD_PING).payload["alive"]?.asBoolean(false)).toBe(true)
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_UNREGISTER_BRIDGE_FN,
                    BinaryValue.ofObject(mapOf("name" to BinaryValue.ofString("hostMul")))
                ).type
            ).toBe(WebViewIpcPacketTypes.RES_OK)

            val errRep = sendRpc("webview.unknown.command")
            expect(errRep.type).toBe(WebViewIpcPacketTypes.RES_ERROR)

            expect(sendRpc(WebViewIpcPacketTypes.CMD_SHUTDOWN).type).toBe(WebViewIpcPacketTypes.RES_OK)
            workerThread.join(10_000L)
            expect(workerThread.isAlive).toBe(false)
            expect(workerErr[0]).toBeNull()
            expect(events.any { it.type == WebViewIpcPacketTypes.EVT_BRIDGE_CALL }).toBe(true)
            expect(events.any { it.type == WebViewIpcPacketTypes.EVT_WEB_MESSAGE }).toBe(true)
        } finally {
            stopReader.set(true)
            conn.close()
            server.close()
            readerThread.interrupt()
        }
    }

    it("WebViewHostUiBridge, WebViewSwingPanel, and SwingAlienNjsWebViewImpl handle styling, paintComponent, and Swing input events") {
        // WebViewHostUiBridge hooks
        WebViewHostUiBridge.ensureUiThreadBoundIfActive()
        WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(false)
        var ranInline = false
        WebViewHostUiBridge.postToUi(requireUiLoop = false, forceAsync = false) { ranInline = true }
        expect(ranInline).toBe(true)

        val posted = mutableListOf<() -> Unit>()
        WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(true)
        WebViewHostUiBridgeTestHooks.onUiThreadOverride.store(true)
        WebViewHostUiBridgeTestHooks.postToUiOverride.store { block -> posted.add(block) }
        var ranSameThread = false
        WebViewHostUiBridge.postToUi(requireUiLoop = true, forceAsync = false) { ranSameThread = true }
        expect(ranSameThread).toBe(true)
        WebViewHostUiBridge.postToUi(requireUiLoop = true, forceAsync = true) { posted.add {} }
        expect(posted.size).toBe(1)
        posted[0]()
        WebViewHostUiBridgeTestHooks.reset()

        SwingWebViewExtensionProvider.install()
        val impl = SwingAlienNjsWebViewImpl(WebViewConfig(enableJavaScript = true, enableDevTools = true))
        try {
            val panel = findWebViewSwingPanel(impl.nativeWidget)!!
            var ctxMenuCount = 0
            impl.setOnWebViewContextMenuRequested { ctxMenuCount++ }
            impl.setOnTitleChanged {}
            impl.setOnFaviconChanged {}
            impl.setOnLoadingChanged {}
            impl.setOnNavStateChanged { _, _ -> }
            impl.setOnConsoleMessage {}
            impl.setOnJavaScriptError {}
            impl.setViewportRedrawListener {}
            impl.setOnInspectNodeRequested { _, _, _ -> }

            impl.applyComponentStyle(
                ComponentStyle().apply {
                    width = CssLength.px(320f)
                    height = CssLength.px(240f)
                }
            )
            impl.loadHtml(
                "<html><head><title>SwingPanel</title></head><body style='margin:0;background:#10b981;'><div style='width:80px;height:80px;'>box</div></body></html>",
                "https://swing-panel.test/"
            )
            expect(impl.getTitle()).toBe("SwingPanel")
            expect(impl.getUrl()).toBe("https://swing-panel.test/")
            expect(impl.isLoading()).toBe(false)
            expect(impl.canGoBack()).toBe(false)
            expect(impl.canGoForward()).toBe(false)
            impl.reload()
            impl.goBack()
            impl.goForward()
            impl.stopLoading()
            impl.postWebMessage("swing-msg")
            impl.registerCommunicationFunction("ping") { "pong" }
            impl.callCommunicationFunction("ping", "") {}
            impl.unregisterCommunicationFunction("ping")
            val devTools = impl.getCapability(WebViewDevToolsSession::class)
                ?: throw AssertionError("Expected WebViewDevToolsSession capability on SwingAlienNjsWebViewImpl")
            devTools.setAttached(true)
            val dtListener: (String, String) -> Unit = { _, _ -> }
            devTools.addEventListener(dtListener)
            val docRes = runBlocking { devTools.sendCommand("DOM.getDocument", "{}") }
            expect(docRes.contains("root")).toBe(true)
            devTools.removeEventListener(dtListener)
            expect(impl.requestContextMenuHitTest(10f, 10f) != null).toBe(true)

            // Paint WebViewSwingPanel onto BufferedImage
            panel.setSize(320, 240)
            val img = BufferedImage(320, 240, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            panel.paint(g)
            g.dispose()
            val px = img.getRGB(50, 50)
            // #10b981 -> R=16, G=185, B=129
            expect((px ushr 16) and 0xFF).toBe(16)
            expect((px ushr 8) and 0xFF).toBe(185)
            expect(px and 0xFF).toBe(129)

            // Dispatch Swing events to exercise all WebViewSwingPanel adapters
            panel.dispatchEvent(ComponentEvent(panel, ComponentEvent.COMPONENT_RESIZED))
            panel.dispatchEvent(FocusEvent(panel, FocusEvent.FOCUS_GAINED))
            panel.dispatchEvent(FocusEvent(panel, FocusEvent.FOCUS_LOST))

            val now = System.currentTimeMillis()
            panel.dispatchEvent(MouseEvent(panel, MouseEvent.MOUSE_ENTERED, now, 0, 10, 10, 0, false))
            panel.dispatchEvent(MouseEvent(panel, MouseEvent.MOUSE_MOVED, now, 0, 15, 15, 0, false))
            panel.dispatchEvent(MouseEvent(panel, MouseEvent.MOUSE_PRESSED, now, 0, 15, 15, 1, true, MouseEvent.BUTTON1))
            panel.dispatchEvent(MouseEvent(panel, MouseEvent.MOUSE_DRAGGED, now, 0, 20, 20, 1, false, MouseEvent.BUTTON2))
            panel.dispatchEvent(MouseEvent(panel, MouseEvent.MOUSE_RELEASED, now, 0, 20, 20, 1, false, MouseEvent.BUTTON3))
            panel.dispatchEvent(MouseEvent(panel, MouseEvent.MOUSE_EXITED, now, 0, 20, 20, 0, false))
            val ctxDeadlineMs = System.currentTimeMillis() + 2000L
            while (ctxMenuCount < 1 && System.currentTimeMillis() < ctxDeadlineMs) {
                try {
                    javax.swing.SwingUtilities.invokeAndWait {}
                } catch (_: Throwable) {
                }
                if (ctxMenuCount < 1) Thread.sleep(25L)
            }
            expect(ctxMenuCount >= 1).toBe(true)

            panel.dispatchEvent(MouseWheelEvent(panel, MouseEvent.MOUSE_WHEEL, now, 0, 20, 20, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, 2))
            panel.dispatchEvent(MouseWheelEvent(panel, MouseEvent.MOUSE_WHEEL, now, InputEvent.SHIFT_DOWN_MASK, 20, 20, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, -2))

            val keyCodes = listOf(
                KeyEvent.VK_ENTER,
                KeyEvent.VK_ESCAPE,
                KeyEvent.VK_BACK_SPACE,
                KeyEvent.VK_TAB,
                KeyEvent.VK_UP,
                KeyEvent.VK_DOWN,
                KeyEvent.VK_LEFT,
                KeyEvent.VK_RIGHT,
                KeyEvent.VK_A
            )
            for (kc in keyCodes) {
                val ch = if (kc == KeyEvent.VK_A) 'a' else KeyEvent.CHAR_UNDEFINED
                panel.dispatchEvent(KeyEvent(panel, KeyEvent.KEY_PRESSED, now, 0, kc, ch))
                panel.dispatchEvent(KeyEvent(panel, KeyEvent.KEY_RELEASED, now, 0, kc, ch))
            }
            panel.dispatchEvent(KeyEvent(panel, KeyEvent.KEY_TYPED, now, 0, KeyEvent.VK_UNDEFINED, 'a'))

            impl.resizeViewport(300, 220)
            expect(impl.captureViewportSize()).toEqual(300 to 220)
        } finally {
            impl.dispose()
        }
    }
}
