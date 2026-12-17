package com.nexustools.genericui.ext.canvas2d.remote

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.ext.canvas2d.Canvas2DExtension
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFillRule
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferLineCap
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferLineJoin
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextAlign
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextBaseline
import com.nexustools.genericui.ext.remote.client.RemoteFragment
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class CapturingBridge2D : RemoteServerSessionBridge {
    override val sessionId: String = "c2d-unit-bridge"
    override val clientCapabilities: RemoteClientCapabilitiesSnapshot =
        RemoteClientCapabilitiesSnapshot(displayDensityScale = 1.5f)
    val batches = mutableListOf<ByteArray>()
    val messages = mutableListOf<RemoteMessage>()
    override fun allocateComponentId(prefix: String): String = "${prefix}_99"
    override fun send(message: RemoteMessage) { messages.add(message) }
    override fun registerEventListener(componentId: String, listener: (RemoteEventMessage) -> Unit) {}
    override fun unregisterEventListener(componentId: String) {}
    override fun emitCreateComponent(
        componentId: String,
        kind: RemoteComponentKind,
        classPrefix: String,
        htmlTag: String,
        extensionKey: String?,
        initProps: List<RemotePropEntry>
    ) {}
    override fun emitExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {
        batches.add(payload)
    }
}

@JestSuite
val canvas2dRemoteExtensionSuite: JestSuiteNode = jestSuite("Canvas2DRemoteExtensionTest") {

    it("installs Canvas2DRemoteExtension and replays vector draw commands over binary frames") {
        Canvas2DRemoteExtension.install()
        expect(Canvas2DRemoteExtension.isInstalled()).toBe(true)

        var serverCanvas: Canvas2D? = null
        val server = RemoteUiServer(
            config = RemoteServerConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = "c2d-remote-ep"
            )
        ) {
            object : Fragment() {
                init {
                    pageTitle = "Canvas2D Remote"
                    val c = Canvas2D(width = 320, height = 240).apply {
                        serverCanvas = this
                    }
                    addChild(VStack().apply { addChild(c) })
                }
            }
        }.start()

        val client = RemoteUiClient(
            RemoteConnectConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = "c2d-remote-ep"
            ),
            RemoteClientCapabilitiesSnapshot()
        ).connect()

        try {
            val frag = RemoteFragment(client = client)
            val clientCanvas = client.snapshotComponents().values.filterIsInstance<Canvas2D>().first()
            val serverCtx = serverCanvas!!.getContext()
            expect(serverCtx is RemoteCanvas2DContext).toBe(true)

            serverCtx.setFillColor(RgbaColor(16, 185, 129))
            serverCtx.fillRect(10f, 20f, 100f, 80f)
            serverCtx.beginPath()
            serverCtx.moveTo(0f, 0f)
            serverCtx.lineTo(150f, 120f)
            serverCtx.setStrokeColor(RgbaColor(239, 68, 68))
            serverCtx.stroke()
            serverCtx.fillText("Remote Vector", 24f, 48f, null)
            serverCtx.swapBuffers()

            val clientPixels = clientCanvas.getContext().presentFrontBufferRgba()
            expect(clientPixels.any { it != 0.toByte() }).toBe(true)
            expect(clientCanvas.getContext().swapCount > 0L).toBe(true)
            frag.onDestroy()
        } finally {
            client.close()
            server.close()
        }
    }

    it("encodes and replays all Canvas2DRemoteCommandOp operations and exercises RemoteCanvas2DNativeImpl") {
        val bridge = CapturingBridge2D()
        val native = RemoteCanvas2DNativeImpl(
            componentId = "c2d_full",
            initialWidth = 64,
            initialHeight = 64,
            doubleBuffer = true,
            initialAntialias = true,
            session = bridge
        )
        expect(native.getSurfaceWidth()).toEqual(64)
        expect(native.getSurfaceHeight()).toEqual(64)
        expect(native.getDevicePixelRatio()).toEqual(1.5f)
        native.setPointerEventsPassThrough(true)
        native.setOnSurfaceResizedListener { _, _ -> }
        native.setOnBeforeFramePresentListener { _, _ -> }
        native.setVBlankLoopActive(true) {}
        native.requestSingleRender()
        native.setVBlankLoopActive(false) {}

        val ctx = native.getRenderingContext() as RemoteCanvas2DContext
        // Empty flush is no-op
        val batchesBefore = bridge.batches.size
        ctx.flushCommands()
        expect(bridge.batches.size).toEqual(batchesBefore)

        ctx.reset()
        ctx.save()
        ctx.scale(1.2f, 1.2f)
        ctx.rotate(0.1f)
        ctx.translate(2f, 3f)
        ctx.transform(1f, 0f, 0f, 1f, 1f, 1f)
        ctx.setTransform(1f, 0f, 0f, 1f, 0f, 0f)
        ctx.resetTransform()
        ctx.globalAlpha = 0.8f
        ctx.setFillColor(RgbaColor(10, 200, 30, 255))
        ctx.setStrokeColor(RgbaColor(200, 10, 30, 255))
        ctx.lineWidth = 2f
        ctx.setLineWidth(3f, 1f)
        ctx.lineCap = ImageBufferLineCap.ROUND
        ctx.lineJoin = ImageBufferLineJoin.BEVEL
        ctx.setShadow(2f, RgbaColor(0, 0, 0, 128), 1f, 1f)
        ctx.clearShadow()
        ctx.clearRect(0f, 0f, 64f, 64f)
        ctx.fillRect(2f, 2f, 20f, 20f)
        ctx.strokeRect(4f, 4f, 20f, 20f)
        ctx.beginPath()
        ctx.moveTo(10f, 10f)
        ctx.lineTo(30f, 10f)
        ctx.quadraticCurveTo(35f, 20f, 30f, 30f)
        ctx.bezierCurveTo(25f, 35f, 15f, 35f, 10f, 30f)
        ctx.arc(32f, 32f, 8f, 0f, 3.14f, false)
        ctx.ellipse(32f, 32f, 10f, 6f, 0f, 0f, 6.28f, true)
        ctx.rect(6f, 6f, 12f, 12f)
        ctx.roundRect(8f, 8f, 16f, 16f, 3f)
        ctx.closePath()
        ctx.fill(ImageBufferFillRule.EVENODD)
        ctx.stroke()
        ctx.beginPath()
        ctx.rect(0f, 0f, 64f, 64f)
        ctx.clip(ImageBufferFillRule.NONZERO)
        ctx.textAlign = ImageBufferTextAlign.CENTER
        ctx.textBaseline = ImageBufferTextBaseline.MIDDLE
        ctx.setFont("sans-serif", 12f, 700, true)
        ctx.setFont("serif", 14f, 400, ImageBufferFontStyle.NORMAL)
        ctx.fillText("Hi", 32f, 32f, 40f)
        ctx.strokeText("Yo", 32f, 48f, null)
        ctx.restore()
        ctx.swapBuffers()

        expect(bridge.batches.size > batchesBefore).toBe(true)

        val replayBuf = Canvas2DExtension.createImageBuffer(width = 64, height = 64, doubleBuffer = true)
        val replayedOps = Canvas2DRemoteCommandEncoder.replayBatch(bridge.batches.last(), replayBuf.getContext())
        expect(replayedOps > 25).toBe(true)
        expect(replayBuf.swapCount > 0L).toBe(true)

        // Test resize command round-trip
        ctx.resize(96, 80)
        Canvas2DRemoteCommandEncoder.replayBatch(bridge.batches.last(), replayBuf.getContext())
        expect(replayBuf.width).toEqual(96)
        expect(replayBuf.height).toEqual(80)

        expect(native.captureFrameToRgba().size).toEqual(96 * 80 * 4)
        expect(native.captureFrameToJpeg(80).size > 4).toBe(true)

        var badOpErr: IllegalArgumentException? = null
        try {
            Canvas2DRemoteCommandOp.fromCode(127)
        } catch (t: IllegalArgumentException) {
            badOpErr = t
        }
        expect(badOpErr).toBeNotNull()
        replayBuf.dispose()
    }
}
