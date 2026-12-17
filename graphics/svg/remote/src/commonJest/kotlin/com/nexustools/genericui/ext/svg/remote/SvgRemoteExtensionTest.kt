package com.nexustools.genericui.ext.svg.remote

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.ext.remote.client.RemoteFragment
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.ext.svg.Svg
import com.nexustools.genericui.ext.svg.SvgCircle
import com.nexustools.genericui.ext.svg.SvgPaint
import com.nexustools.genericui.ext.svg.SvgRect
import com.nexustools.genericui.ext.svg.SvgViewBox
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val svgRemoteExtensionSuite: JestSuiteNode = jestSuite("SvgRemoteExtensionTest") {

    it("installs SvgRemoteExtension and replicates live vector Svg DOM mutations cleanly") {
        SvgRemoteExtension.install()
        expect(SvgRemoteExtension.isInstalled()).toBe(true)

        lateinit var serverSvg: Svg
        val server = RemoteUiServer(
            config = RemoteServerConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = "svg-remote-ep"
            )
        ) {
            object : Fragment() {
                init {
                    pageTitle = "SVG Remote"
                    serverSvg = Svg(
                        viewBox = SvgViewBox(0f, 0f, 200f, 120f),
                        svgWidth = 200f,
                        svgHeight = 120f
                    ).apply {
                        addChild(SvgRect(x = 10f, y = 10f, width = 80f, height = 50f).apply {
                            fill = SvgPaint.SolidColor(RgbaColor(59, 130, 246))
                        })
                    }
                    addChild(VStack().apply { addChild(serverSvg) })
                }
            }
        }.start()

        val client = RemoteUiClient(
            RemoteConnectConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = "svg-remote-ep"
            ),
            RemoteClientCapabilitiesSnapshot()
        ).connect()

        try {
            val frag = RemoteFragment(client = client)
            val clientSvg = client.snapshotComponents().values.filterIsInstance<Svg>().first()
            expect(clientSvg.children.size).toBe(1)

            serverSvg.addChild(SvgCircle(cx = 140f, cy = 60f, r = 24f).apply {
                fill = SvgPaint.SolidColor(RgbaColor(234, 179, 8))
            })

            expect(clientSvg.children.size).toBe(2)
            expect(clientSvg.svgWidth).toBe(200f)
            frag.onDestroy()
        } finally {
            client.close()
            server.close()
        }
    }

    it("encodesAndDecodesInvalidateAndXmlSceneCommandsAndRejectsUnknownOps") {
        val invPayload = SvgRemoteCommandCodec.encodeInvalidate()
        var invalidated = 0
        var syncedMarkup = ""
        SvgRemoteCommandCodec.decodeAndApply(
            payload = invPayload,
            onSyncXml = { syncedMarkup = it },
            onInvalidate = { invalidated++ }
        )
        expect(invalidated).toEqual(1)
        expect(syncedMarkup).toEqual("")

        val xmlPayload = SvgRemoteCommandCodec.encodeSyncXml("<svg viewBox=\"0 0 10 10\"/>")
        SvgRemoteCommandCodec.decodeAndApply(
            payload = xmlPayload,
            onSyncXml = { syncedMarkup = it },
            onInvalidate = { invalidated++ }
        )
        expect(syncedMarkup).toEqual("<svg viewBox=\"0 0 10 10\"/>")
        expect(invalidated).toEqual(1)

        var badOpErr: IllegalArgumentException? = null
        try {
            SvgRemoteCommandOp.fromCode(99)
        } catch (t: IllegalArgumentException) {
            badOpErr = t
        }
        expect(badOpErr).toBeNotNull()
    }
}
