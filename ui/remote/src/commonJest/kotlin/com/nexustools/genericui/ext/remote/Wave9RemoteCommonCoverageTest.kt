package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.form.styled.StyledTextField
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.helper.FragmentHostFragment
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.ext.remote.client.RemoteConnectFragment
import com.nexustools.genericui.ext.remote.client.RemoteFragment
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.peer.RemoteApplicationNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteStyleMapper
import com.nexustools.genericui.ext.remote.protocol.RemoteCapabilitiesMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteExtensionCommandMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteGoodbyeMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteHelloAckMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteHelloMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessageCodec
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteStylePayload
import com.nexustools.genericui.ext.remote.protocol.RemoteStyledVisualsSnapshot
import com.nexustools.genericui.ext.remote.protocol.RemoteTitleBarSnapshot
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdatePropsMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdateStyleMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteWindowChromeMessage
import com.nexustools.genericui.ext.remote.server.RemoteClientSession
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteComponentProxyHandler
import com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.remote.transport.InMemoryRemoteTransportRegistry
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

private class W9RecordingProxyHandler : RemoteComponentProxyHandler {
    override val extensionKey: String = "w9.remote.ext"
    val clientCmds = mutableListOf<String>()
    val serviceCmds = mutableListOf<String>()
    override fun supportsServerComponent(component: AbstractComponent): Boolean = false
    override fun createServerNativeImpl(component: AbstractComponent, session: RemoteServerSessionBridge): NativeImpl<*>? = null
    override fun createClientComponent(
        componentId: String,
        classPrefix: String,
        htmlTag: String,
        initProps: List<RemotePropEntry>,
        session: RemoteClientSessionBridge
    ): AbstractComponent? = null
    override fun handleClientExtensionCommand(
        componentId: String,
        component: AbstractComponent,
        payload: ByteArray,
        session: RemoteClientSessionBridge
    ) {
        clientCmds.add("$componentId:${payload.decodeToString()}")
    }
    override fun handleClientServiceCommand(
        serviceId: String,
        payload: ByteArray,
        session: RemoteClientSessionBridge
    ) {
        serviceCmds.add("$serviceId:${payload.decodeToString()}")
    }
}

@JestSuite
val wave9RemoteCommonCoverageSuite: JestSuiteNode = jestSuite("Wave9RemoteCommonCoverageTest") {

    afterEach {
        for (key in RemoteComponentRegistry.registeredExtensionKeys()) {
            RemoteComponentRegistry.unregisterByKey(key)
        }
    }

    it("covers RemoteTransportKind.fromId, InMemoryRemoteTransportRegistry errors/listeners, and RemoteStyleMapper styled variants", timeoutMs = 10_000L) {
        expect(RemoteTransportKind.fromId("tcp")).toEqual(RemoteTransportKind.TCP)
        expect(RemoteTransportKind.fromId("WEBSOCKET")).toEqual(RemoteTransportKind.WEBSOCKET)
        expect(RemoteTransportKind.fromId(null)).toEqual(RemoteTransportKind.IN_MEMORY)
        expect(RemoteTransportKind.fromId("bogus")).toEqual(RemoteTransportKind.IN_MEMORY)

        var missingThrew = false
        try {
            InMemoryRemoteTransportRegistry.connect("w9-missing-ep")
        } catch (_: IllegalStateException) {
            missingThrew = true
        }
        expect(missingThrew).toBe(true)

        val listener = InMemoryRemoteTransportRegistry.bind("w9-listener-ep")
        val errDisp = listener.onError { }
        errDisp.dispose()
        errDisp.dispose()
        listener.close()
        expect(listener.isListening).toBe(false)
        expect(listener.isDisposed).toBe(true)

        // RemoteStyleMapper across StyledContainer, StyledComponent, StyledButton, StyledTextField
        val prevFactory = GenericUI.activeFactory
        val caps = RemoteClientCapabilitiesSnapshot(
            backendTarget = BackendTarget.Swing,
            viewportWidth = 800,
            viewportHeight = 600,
            titleCapabilities = TitleCapabilities(isSupported = true)
        )
        GenericUI.initialize(RemoteTestRecordingFactory(caps))
        try {
            val baseVis = RemoteStyledVisualsSnapshot(backgroundColorArgb = 0xFF102030.toInt(), opacity = 0.9f)
            val hoverVis = RemoteStyledVisualsSnapshot(backgroundColorArgb = 0xFF203040.toInt())
            val focusVis = RemoteStyledVisualsSnapshot(borderColorArgb = 0xFF405060.toInt(), borderWidthPx = 2f)
            val activeVis = RemoteStyledVisualsSnapshot(textColorArgb = 0xFFFFFFFF.toInt())
            val disabledVis = RemoteStyledVisualsSnapshot(opacity = 0.5f)

            val payload = RemoteStylePayload(
                borderRadiusPx = 8f,
                fontSizePx = 15f,
                fontWeightNumeric = 600,
                textAlign = TextAlignment.CENTER.name,
                styledBaseVisuals = baseVis,
                styledHoverVisuals = hoverVis,
                styledFocusVisuals = focusVis,
                styledActiveVisuals = activeVis,
                styledDisabledVisuals = disabledVis
            )
            val sc = StyledContainer("sc").apply { ensureNativeImpl() }
            val sComp = StyledComponent("scomp").apply { ensureNativeImpl() }
            val sBtn = StyledButton("Go").apply { ensureNativeImpl() }
            val sTf = StyledTextField(styledClassPrefix = "stf").apply { ensureNativeImpl() }
            listOf(sc, sComp, sBtn, sTf).forEachIndexed { idx, target ->
                RemoteStyleMapper.applyStyleMessage(target, RemoteUpdateStyleMessage(componentId = "id-$idx", stylePayload = payload))
            }
            expect(sc.style.borderRadius).toBeNotNull()
            expect(sBtn.style.fontWeightNumeric).toEqual(600)
            expect(sTf.style.textAlign).toEqual(TextAlignment.CENTER)
        } finally {
            if (prevFactory != null) GenericUI.initialize(prevFactory) else GenericUI.resetForTests()
        }
    }

    it("covers RemoteUiServer handshake errors, RemoteUiClient app props/extension commands, and RemoteFragment lifecycle", timeoutMs = 15_000L) {
        val prevFactory = GenericUI.activeFactory
        val caps = RemoteClientCapabilitiesSnapshot(
            backendTarget = BackendTarget.Swing,
            viewportWidth = 1024,
            viewportHeight = 768,
            titleCapabilities = TitleCapabilities(isSupported = true, defaultControlsPlacement = TitleBarControlsPlacement.TRAILING)
        )
        GenericUI.initialize(RemoteTestRecordingFactory(caps))
        try {
            val handler = W9RecordingProxyHandler()
            RemoteComponentRegistry.registerHandler(handler)

            val ep = "w9-srv-ep"
            var connectedSess: RemoteClientSession? = null
            var disconnectedCount = 0
            val server = RemoteUiServer(
                config = RemoteServerConfig(
                    transport = RemoteTransportKind.IN_MEMORY,
                    inMemoryEndpointName = ep,
                    requireToken = "secret-tok",
                    serverName = "W9Server"
                )
            ) {
                object : Fragment() {
                    init {
                        pageTitle = "W9 Root"
                        addChild(Text("Root Body").apply { id = "w9-txt" })
                    }
                }
            }.apply {
                onClientConnected = { connectedSess = it }
                onClientDisconnected = { disconnectedCount++ }
                onError = {}
            }.start()

            try {
                // 1. Wrong token rejected by RemoteUiClient.connect()
                var tokenRejected = false
                try {
                    RemoteUiClient(
                        RemoteConnectConfig(
                            transport = RemoteTransportKind.IN_MEMORY,
                            inMemoryEndpointName = ep,
                            sessionToken = "wrong"
                        ),
                        caps
                    ).connect()
                } catch (_: IllegalStateException) {
                    tokenRejected = true
                }
                expect(tokenRejected).toBe(true)

                // 2. Protocol version mismatch & RemoteCapabilitiesMessage before HELLO accepted
                val raw1 = InMemoryRemoteTransportRegistry.connect(ep)
                val ack1 = CompletableDeferred<RemoteHelloAckMessage>()
                raw1.onFrame { f ->
                    val m = RemoteMessageCodec.decodeFromFrame(f)
                    if (m is RemoteHelloAckMessage) ack1.complete(m)
                }
                raw1.sendFrame(RemoteMessageCodec.encodeToFrame(RemoteHelloMessage(protocolVersion = 999, sessionToken = "secret-tok"), 1L))
                expect(withTimeout(2_000L) { ack1.await() }.accepted).toBe(false)
                raw1.close()

                val raw2 = InMemoryRemoteTransportRegistry.connect(ep)
                raw2.sendFrame(RemoteMessageCodec.encodeToFrame(RemoteCapabilitiesMessage(caps), 1L))
                withTimeout(2_000L) { while (raw2.isOpen) delay(10L) }

                // 3. Valid client connection, attach to RemoteFragment, app props, extension commands, chrome, goodbye
                val client = RemoteUiClient(
                    RemoteConnectConfig(
                        transport = RemoteTransportKind.IN_MEMORY,
                        inMemoryEndpointName = ep,
                        sessionToken = "secret-tok"
                    ),
                    caps
                ).connect()
                withTimeout(2_000L) {
                    while (connectedSess == null || client.componentCount() == 0) delay(10L)
                }
                expect(server.activeSessions().size).toEqual(1)
                expect(client.activeRootComponent).toBeNotNull()
                client.reportConnectivity(true)
                client.reportConnectivity(false)

                val frag = RemoteFragment(client = client, disconnectOnDestroy = false)
                frag.onCreate(null)
                frag.onResume()
                frag.attachClient(client) // idempotent attach

                val sess = connectedSess!!
                // Simulate server sending app props, extension commands, and titlebar chrome
                sess.send(
                    RemoteUpdatePropsMessage(
                        componentId = RemoteApplicationNativeImpl.APP_COMPONENT_ID,
                        props = listOf(
                            RemotePropEntry.ofString("themeMode", ThemeMode.DARK.name),
                            RemotePropEntry.ofString("themeColorHex", "#112233"),
                            RemotePropEntry.ofString("addStyleSheetPath", "styles/a.css"),
                            RemotePropEntry.ofString("addStyleSheetCss", ".a{}")
                        )
                    )
                )
                sess.send(
                    RemoteUpdatePropsMessage(
                        componentId = RemoteApplicationNativeImpl.APP_COMPONENT_ID,
                        props = listOf(RemotePropEntry.ofString("removeStyleSheetPath", "styles/a.css"))
                    )
                )
                val compId = client.snapshotComponents().keys.first()
                sess.send(RemoteExtensionCommandMessage(handler.extensionKey, compId, "hello-comp".encodeToByteArray()))
                sess.send(RemoteExtensionCommandMessage(handler.extensionKey, "svc-missing", "hello-svc".encodeToByteArray()))
                sess.send(
                    RemoteWindowChromeMessage(
                        windowId = RemoteApplicationNativeImpl.APP_COMPONENT_ID,
                        title = "Remote Title",
                        fullscreen = true,
                        titleBar = RemoteTitleBarSnapshot(
                            showWindowTitle = true,
                            controlsPlacement = TitleBarControlsPlacement.PLATFORM_DEFAULT
                        )
                    )
                )
                withTimeout(2_000L) {
                    while (client.activeRemoteThemeMode != ThemeMode.DARK ||
                        handler.clientCmds.isEmpty() ||
                        handler.serviceCmds.isEmpty() ||
                        client.latestWindowChrome == null
                    ) {
                        delay(10L)
                    }
                }
                expect(client.activeRemoteThemeColorHex).toEqual("#112233")
                expect(client.activeRemoteStyleSheets.isEmpty()).toBe(true)

                frag.onStop()
                frag.onDestroy()

                var goodbyeReason: String? = null
                client.onDisconnected = { goodbyeReason = it }
                sess.send(RemoteGoodbyeMessage(reason = "done", clean = true))
                withTimeout(2_000L) { while (goodbyeReason == null) delay(10L) }
                expect(goodbyeReason).toEqual("done")
            } finally {
                server.close()
                server.close() // idempotent second close
            }
        } finally {
            if (prevFactory != null) GenericUI.initialize(prevFactory) else GenericUI.resetForTests()
        }
    }

    it("covers RemoteConnectFragment config building, connectWithConfig success/failure, and connectAndPush", timeoutMs = 15_000L) {
        val prevFactory = GenericUI.activeFactory
        val caps = RemoteClientCapabilitiesSnapshot(backendTarget = BackendTarget.Swing, viewportWidth = 800, viewportHeight = 600)
        GenericUI.initialize(RemoteTestRecordingFactory(caps))
        try {
            val ep = "w9-connect-frag-ep"
            val server = RemoteUiServer(
                RemoteServerConfig(
                    transport = RemoteTransportKind.IN_MEMORY,
                    inMemoryEndpointName = ep,
                    serverName = "W9ConnectSrv"
                )
            ) {
                object : Fragment() {
                    init { addChild(Text("Connected View")) }
                }
            }.start()

            try {
                // 1. buildConnectConfig across WEBSOCKET/IPC/IN_MEMORY + connectWithConfig failure
                val wsFrag = RemoteConnectFragment(
                    initialConfig = RemoteConnectConfig(transport = RemoteTransportKind.WEBSOCKET, wsUrl = "ws://localhost:8080/ws")
                )
                wsFrag.onCreate(null)
                expect(wsFrag.buildConnectConfig().wsUrl).toEqual("ws://localhost:8080/ws")

                val ipcFrag = RemoteConnectFragment(
                    initialConfig = RemoteConnectConfig(transport = RemoteTransportKind.IPC, ipcChannelName = "ch-1")
                )
                ipcFrag.onCreate(null)
                expect(ipcFrag.buildConnectConfig().ipcChannelName).toEqual("ch-1")

                // Failed connectWithConfig to missing IN_MEMORY endpoint
                val failFrag = RemoteConnectFragment(
                    initialConfig = RemoteConnectConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = "nonexistent-ep")
                )
                failFrag.onCreate(null)
                failFrag.connectWithConfig(failFrag.buildConnectConfig())
                withTimeout(2_000L) {
                    GenericUiThreading.flushAllQueues()
                    delay(50L)
                    GenericUiThreading.flushAllQueues()
                }

                // 2. Success via connectWithConfig + onConnected callback & connectAndPush onto FragmentHostFragment
                var callbackClient: RemoteUiClient? = null
                val okFrag = RemoteConnectFragment(
                    initialConfig = RemoteConnectConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = ep),
                    onQuickLoopbackRequested = {
                        RemoteConnectConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = ep)
                    },
                    onConnected = { client, _ -> callbackClient = client }
                )
                okFrag.onCreate(null)
                okFrag.connectWithConfig(okFrag.buildConnectConfig())
                withTimeout(2_000L) {
                    while (callbackClient == null) {
                        GenericUiThreading.flushAllQueues()
                        delay(15L)
                    }
                }
                callbackClient?.close()

                val factory = RemoteTestRecordingFactory(caps)
                GenericUI.initialize(factory)
                val win = Window("W9Push", Size(800, 600))
                val hostFrag = FragmentHostFragment()
                val pushFrag = RemoteConnectFragment(
                    initialConfig = RemoteConnectConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = ep)
                )
                hostFrag.setRootFragment(pushFrag)
                win.setFragment(hostFrag)
                win.show(factory)
                val pushedClient = pushFrag.connectAndPush(
                    RemoteConnectConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = ep)
                )
                expect(pushedClient.isConnected).toBe(true)
                pushedClient.close()
                win.close()
            } finally {
                server.close()
            }
        } finally {
            if (prevFactory != null) GenericUI.initialize(prevFactory) else GenericUI.resetForTests()
        }
    }
}
