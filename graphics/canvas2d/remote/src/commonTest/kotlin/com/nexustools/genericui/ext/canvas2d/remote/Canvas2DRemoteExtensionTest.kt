package com.nexustools.genericui.ext.canvas2d.remote

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.helper.FragmentHostFragment
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.ext.remote.client.RemoteFragment
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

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
}
