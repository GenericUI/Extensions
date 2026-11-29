package com.nexustools.genericui.ext.media.remote

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.remote.client.RemoteFragment
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val mediaRemoteExtensionSuite: JestSuiteNode = jestSuite("MediaRemoteExtensionTest") {

    it("installs MediaRemoteExtension and replicates VideoPlayer playback control and telemetry cleanly") {
        MediaRemoteExtension.install()
        expect(MediaRemoteExtension.isInstalled()).toBe(true)

        lateinit var serverPlayer: VideoPlayer
        val server = RemoteUiServer(
            config = RemoteServerConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = "media-remote-ep"
            )
        ) {
            object : Fragment() {
                init {
                    pageTitle = "Media Remote"
                    serverPlayer = VideoPlayer("https://example.com/sample.mp4").apply {
                        resizeMode = VideoResizeMode.FILL
                    }
                    addChild(VStack().apply { addChild(serverPlayer) })
                }
            }
        }.start()

        val client = RemoteUiClient(
            RemoteConnectConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = "media-remote-ep"
            ),
            RemoteClientCapabilitiesSnapshot()
        ).connect()

        try {
            val frag = RemoteFragment(client = client)
            val clientPlayer = client.snapshotComponents().values.filterIsInstance<VideoPlayer>().first()
            expect(clientPlayer.sourceUrl).toBe("https://example.com/sample.mp4")

            serverPlayer.setSource("https://example.com/clip2.mp4", seekOffsetSeconds = 5.0)
            serverPlayer.volume = 0.65f
            serverPlayer.isMuted = true
            serverPlayer.playbackSpeed = 1.5f
            serverPlayer.loop = true

            expect(clientPlayer.sourceUrl).toBe("https://example.com/clip2.mp4")
            expect(clientPlayer.volume).toBe(0.65f)
            expect(clientPlayer.isMuted).toBe(true)
            expect(clientPlayer.playbackSpeed).toBe(1.5f)
            expect(clientPlayer.loop).toBe(true)

            var endedOnServer = false
            serverPlayer.onEnded = { endedOnServer = true }
            clientPlayer.onEnded?.invoke()
            expect(endedOnServer).toBe(true)

            frag.onDestroy()
        } finally {
            client.close()
            server.close()
        }
    }
}
