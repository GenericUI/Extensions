package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.styled.StyledTextField
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.helper.FragmentHostFragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.ext.remote.client.RemoteClientComponentFactory
import com.nexustools.genericui.ext.remote.client.RemoteConnectFragment
import com.nexustools.genericui.ext.remote.client.RemoteFragment
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.peer.RemoteNativeFactory
import com.nexustools.genericui.ext.remote.peer.RemoteStyleMapper
import com.nexustools.genericui.ext.remote.protocol.RemoteBinaryCodecHelpers
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteCreateComponentMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteGoodbyeMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessageCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteMessageType
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteProtocolFrame
import com.nexustools.genericui.ext.remote.protocol.RemoteStylePayload
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdateStyleMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteWindowChromeMessage
import com.nexustools.genericui.ext.remote.server.RemoteClientSession
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.remote.transport.InMemoryRemoteTransportListener
import com.nexustools.genericui.ext.remote.transport.InMemoryRemoteTransportRegistry
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.ext.remote.transport.SystemRemoteTransportDriver
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.knode.codecs.ByteOrder
import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

private class W13RemoteCliBridge : RemoteClientSessionBridge {
    override fun findComponent(componentId: String): AbstractComponent? = null
    override fun sendEvent(event: com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage) {}
    override fun sendExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {}
}

private fun w13CollectDescendants(root: AbstractComponent, out: MutableList<AbstractComponent>) {
    out.add(root)
    if (root is com.nexustools.genericui.core.AbstractContainer) {
        for (child in root.children) {
            w13CollectDescendants(child, out)
        }
    }
}

@JestSuite
val wave13RemoteCoverageSuite: JestSuiteNode = jestSuite("Wave13RemoteCoverageTest") {

    it("covers RemoteStyleMapper StyledComponent/StyledButton/StyledTextField visual specs and RemoteClientComponentFactory WINDOW/EXTENSION fallback", timeoutMs = 15_000L) {
        val prevFactory = GenericUI.activeFactory
        try {
            val dummySession = object : RemoteServerSessionBridge {
                override val sessionId = "w13-s"
                override val clientCapabilities = RemoteClientCapabilitiesSnapshot()
                override fun allocateComponentId(prefix: String) = "$prefix-1"
                override fun send(message: com.nexustools.genericui.ext.remote.protocol.RemoteMessage) {}
                override fun registerEventListener(componentId: String, listener: (com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage) -> Unit) {}
                override fun unregisterEventListener(componentId: String) {}
                override fun emitCreateComponent(componentId: String, kind: RemoteComponentKind, classPrefix: String, htmlTag: String, extensionKey: String?, initProps: List<RemotePropEntry>) {}
                override fun emitExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {}
            }
            val remoteFactory: NativeFactory = RemoteNativeFactory(dummySession)
            GenericUI.initialize(remoteFactory)

            val visual = RemoteStyleMapper.toVisualSnapshot(
                StyledVisualSpec(
                    backgroundColor = RgbaColor(10, 20, 30, 255),
                    textColor = RgbaColor(240, 240, 240, 255),
                    borderColor = RgbaColor(60, 70, 80, 255),
                    borderWidthPx = 1f,
                    borderRadiusPx = 4f
                )
            )
            val fullMsg = RemoteUpdateStyleMessage(
                componentId = "cmp",
                stylePayload = RemoteStylePayload(
                    styledBaseVisuals = visual,
                    styledHoverVisuals = visual,
                    styledFocusVisuals = visual,
                    styledActiveVisuals = visual,
                    styledDisabledVisuals = visual
                )
            )

            val sc = StyledComponent()
            RemoteClientComponentFactory.applyStyle(sc, fullMsg)
            val sb = StyledButton("W13")
            RemoteClientComponentFactory.applyStyle(sb, fullMsg)
            val stf = StyledTextField("val")
            RemoteClientComponentFactory.applyStyle(stf, fullMsg)

            val cliBridge = W13RemoteCliBridge()
            val winFallback = RemoteClientComponentFactory.createComponent(
                RemoteCreateComponentMessage("w1", RemoteComponentKind.WINDOW, "win", "div"),
                cliBridge
            )
            val extFallback = RemoteClientComponentFactory.createComponent(
                RemoteCreateComponentMessage("e1", RemoteComponentKind.EXTENSION, "ext", "div", extensionKey = "missing-ext"),
                cliBridge
            )
            expect(winFallback).toBeNull()
            expect(extFallback is Container).toBe(true)
        } finally {
            if (prevFactory != null) GenericUI.initialize(prevFactory)
        }
    }

    it("covers RemoteConnectFragment button/select callbacks, FragmentHostFragment mount/chrome, RemoteUiServer/Session, and RemoteUiClient disconnect/error paths", timeoutMs = 15_000L) {
        val prevFactory = GenericUI.activeFactory
        val srv = RemoteUiServer(
            RemoteServerConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = "w13-mem-srv",
                serverName = "W13MemSrv"
            )
        ) {
            object : Fragment() {
                init {
                    pageTitle = "W13 Server Page"
                    addChild(Text("Hello W13"))
                }
            }
        }.start()

        try {
            var connectedSession: RemoteClientSession? = null
            srv.onClientConnected = { connectedSession = it }

            val hostFrag = FragmentHostFragment()
            val connectFrag = RemoteConnectFragment(
                initialConfig = RemoteConnectConfig(
                    transport = RemoteTransportKind.IN_MEMORY,
                    inMemoryEndpointName = "w13-mem-srv"
                ),
                onQuickLoopbackRequested = {
                    RemoteConnectConfig(
                        transport = RemoteTransportKind.IN_MEMORY,
                        inMemoryEndpointName = "w13-mem-srv"
                    )
                }
            )
            hostFrag.setRootFragment(connectFrag)

            val descendants = mutableListOf<AbstractComponent>()
            w13CollectDescendants(connectFrag, descendants)
            val select = descendants.filterIsInstance<Select>().first()
            select.onSelectionChanged?.invoke("UNKNOWN_TRANSPORT")
            expect(connectFrag.buildConnectConfig().transport).toEqual(RemoteTransportKind.TCP)
            select.onSelectionChanged?.invoke(RemoteTransportKind.IN_MEMORY.name)
            expect(connectFrag.buildConnectConfig().transport).toEqual(RemoteTransportKind.IN_MEMORY)

            val cl = connectFrag.connectAndPush(
                RemoteConnectConfig(
                    transport = RemoteTransportKind.IN_MEMORY,
                    inMemoryEndpointName = "w13-mem-srv"
                )
            )
            try {
                withTimeout(3_000L) {
                    while (connectedSession == null) delay(15L)
                }
                val sess = connectedSession!!
                expect(sess.hostedFragment).toBeNotNull()
                expect(sess.hostedWindow).toBeNotNull()

                // RemoteFragment mountRemoteRoot replacement & applyRemoteChrome with windowIcon
                val rf = RemoteFragment(client = cl)
                val firstRoot = Container()
                val secondRoot = Container()
                rf.mountRemoteRoot(firstRoot)
                rf.mountRemoteRoot(firstRoot)
                rf.mountRemoteRoot(secondRoot)
                expect(firstRoot.parent).toBeNull()
                rf.applyRemoteChrome(
                    title = "W13 Title",
                    windowIcon = "icon.png",
                    fullscreen = false,
                    cutoutMode = com.nexustools.genericui.enums.window.DisplayCutoutMode.DEFAULT,
                    titleBar = null,
                    menuBar = null,
                    navBar = null,
                    bottomNavigationBar = null
                )

                // Client receives RemoteGoodbyeMessage
                val discReason = CompletableDeferred<String>()
                cl.onDisconnected = { reason -> if (!discReason.isCompleted) discReason.complete(reason ?: "") }
                sess.send(RemoteGoodbyeMessage(reason = "w13-goodbye", clean = true))
                expect(withTimeout(3_000L) { discReason.await() }).toEqual("w13-goodbye")
                // Second close is a no-op after goodbye
                sess.close(sendGoodbye = false, reason = "ignored")
                sess.handleClientMessage(RemoteGoodbyeMessage("ignored"))
            } finally {
                cl.close()
            }

            // Connect to a raw InMemoryRemoteTransportListener and close server side before HELLO_ACK
            val rawListener = InMemoryRemoteTransportListener("w13-early-close")
            try {
                rawListener.onConnection { conn -> conn.close() }
                val earlyClient = RemoteUiClient(
                    RemoteConnectConfig(
                        transport = RemoteTransportKind.IN_MEMORY,
                        inMemoryEndpointName = "w13-early-close",
                        connectTimeoutMs = 2_000L
                    )
                )
                var threw = false
                try {
                    earlyClient.connect()
                } catch (_: Throwable) {
                    threw = true
                }
                expect(threw).toBe(true)
            } finally {
                rawListener.close()
                InMemoryRemoteTransportRegistry.unregister("w13-early-close", rawListener)
            }
        } finally {
            srv.close()
            if (prevFactory != null) GenericUI.initialize(prevFactory)
        }
    }

    it("covers RemoteMessageCodec enum fallbacks, RemoteBinaryCodecHelpers length guards, and SystemRemoteTransportDriver error branches", timeoutMs = 15_000L) {
        // RemoteMessageCodec WINDOW_CHROME with unknown DisplayCutoutMode and TitleBarControlsPlacement
        val buf = WritableByteBuffer(initialCapacity = 256, byteOrder = ByteOrder.BIG_ENDIAN)
        RemoteBinaryCodecHelpers.writeUtf8(buf, "win-1")
        RemoteBinaryCodecHelpers.writeUtf8(buf, "Title")
        RemoteBinaryCodecHelpers.writeNullableUtf8(buf, null)
        buf.writeBoolean(false)
        RemoteBinaryCodecHelpers.writeUtf8(buf, "NONEXISTENT_CUTOUT")
        buf.writeBoolean(false)
        buf.writeBoolean(false)
        buf.writeBoolean(true) // hasTb = true
        buf.writeBoolean(false)
        buf.writeBoolean(true)
        buf.writeBoolean(true)
        RemoteBinaryCodecHelpers.writeNullableInt(buf, null)
        RemoteBinaryCodecHelpers.writeUtf8(buf, "NONEXISTENT_PLACEMENT")
        buf.writeBoolean(false)
        buf.writeBoolean(true)
        buf.writeBoolean(true)
        buf.writeBoolean(true)
        RemoteBinaryCodecHelpers.writeNullableUtf8(buf, null)
        RemoteBinaryCodecHelpers.writeStringList(buf, emptyList())
        RemoteBinaryCodecHelpers.writeStringList(buf, emptyList())
        RemoteBinaryCodecHelpers.writeStringList(buf, emptyList())
        RemoteBinaryCodecHelpers.writeNullableUtf8(buf, null) // menuBarComponentId
        RemoteBinaryCodecHelpers.writeNullableUtf8(buf, null) // navBarComponentId
        RemoteBinaryCodecHelpers.writeNullableUtf8(buf, null) // bottomNavigationBarComponentId
        val decoded = RemoteMessageCodec.decodeFromFrame(
            RemoteProtocolFrame(
                sequence = 1L,
                messageType = RemoteMessageType.WINDOW_CHROME,
                payload = buf.toByteArray()
            )
        ) as RemoteWindowChromeMessage
        expect(decoded.titleBar?.controlsPlacement).toEqual(com.nexustools.genericui.enums.window.TitleBarControlsPlacement.PLATFORM_DEFAULT)

        // RemoteBinaryCodecHelpers invalid negative length guards
        val negWrite = WritableByteBuffer(initialCapacity = 16, byteOrder = ByteOrder.BIG_ENDIAN)
        negWrite.writeInt(-5)
        val negBuf = ReadableByteBuffer(negWrite.toByteArray(), byteOrder = ByteOrder.BIG_ENDIAN)
        var badUtf8 = false
        try {
            RemoteBinaryCodecHelpers.readUtf8(negBuf)
        } catch (_: IllegalArgumentException) {
            badUtf8 = true
        }
        expect(badUtf8).toBe(true)

        val negArrWrite = WritableByteBuffer(initialCapacity = 16, byteOrder = ByteOrder.BIG_ENDIAN)
        negArrWrite.writeInt(-1)
        val negArr = ReadableByteBuffer(negArrWrite.toByteArray(), byteOrder = ByteOrder.BIG_ENDIAN)
        var badBytes = false
        try {
            RemoteBinaryCodecHelpers.readByteArray(negArr)
        } catch (_: IllegalArgumentException) {
            badBytes = true
        }
        expect(badBytes).toBe(true)

        // SystemRemoteTransportDriver TCP listen collision (listen error path)
        val firstTcp = SystemRemoteTransportDriver.listen(
            RemoteServerConfig(transport = RemoteTransportKind.TCP, host = "127.0.0.1", port = 0)
        )
        try {
            var bindFailed = false
            try {
                val secondTcp = SystemRemoteTransportDriver.listen(
                    RemoteServerConfig(transport = RemoteTransportKind.TCP, host = "127.0.0.1", port = firstTcp.boundPort)
                )
                secondTcp.close()
            } catch (_: Throwable) {
                bindFailed = true
            }
            expect(bindFailed).toBe(true)
        } finally {
            firstTcp.close()
        }
    }
}
