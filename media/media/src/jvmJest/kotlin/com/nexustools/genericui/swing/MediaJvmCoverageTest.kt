package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.MediaHeadlessBufferPlayer
import com.nexustools.genericui.ext.media.readLocalMediaFileBytes
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.ext.media.system.SystemMediaFrameRingBuffer
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files

@JestSuite
val mediaJvmCoverageSuite: JestSuiteNode = jestSuite("MediaJvmCoverageTest") {
    beforeEach {
        MediaExtension.resetProvidersForTest()
        SwingMediaExtensionProvider.install()
    }

    afterEach {
        MediaExtension.resetProvidersForTest()
    }

    it("covers PlatformLocalMediaReader.jvm, SystemMediaFrameRingBuffer, and local subtitle loading", timeoutMs = 10_000L) {
        val tempDir = Files.createTempDirectory("media-jvm-cov").toFile()
        try {
            val emptyFile = File(tempDir, "empty.bin").apply { writeBytes(ByteArray(0)) }
            val textFile = File(tempDir, "subtitles with spaces.vtt").apply {
                writeText("WEBVTT\n\n00:00:00.000 --> 00:00:02.000\nLocal Cue\n", Charsets.UTF_8)
            }
            val missingFile = File(tempDir, "does-not-exist.mp4")

            expect(readLocalMediaFileBytes(emptyFile.absolutePath)?.size).toBe(0)
            expect(readLocalMediaFileBytes(missingFile.absolutePath)).toBeNull()
            expect(readLocalMediaFileBytes("https://example.com/x.mp4")).toBeNull()

            val normalizedPath = textFile.absolutePath.replace('\\', '/').trimStart('/')
            val fileUriWithSpaces = "file:///$normalizedPath".replace(" ", "%20")
            val loadedBytes = readLocalMediaFileBytes(fileUriWithSpaces)
            expect(loadedBytes).toBeNotNull()
            expect(loadedBytes!!.decodeToString().contains("Local Cue")).toBe(true)

            // MediaHeadlessBufferPlayer loads local subtitle file via file:// URI
            val player = MediaHeadlessBufferPlayer()
            player.setSource("", MediaSourceOptions())
            player.addExternalSubtitleTrack("Local", "en", fileUriWithSpaces)
            expect(player.getSubtitleTracks().size).toBe(1)
            expect(player.getSubtitleCues("sub-0").size).toBe(1)
            player.dispose()

            // SystemMediaFrameRingBuffer clamping & slot rotation
            val ring = SystemMediaFrameRingBuffer(width = 0, height = 0, capacity = 1)
            expect(ring.capacity).toBe(1)
            val s1 = ring.acquireWriteSlot()
            expect(s1.width).toBe(1)
            expect(s1.height).toBe(1)
            expect(ring.latestPresentedSlot()).toBe(s1)
            val s2 = ring.acquireWriteSlot()
            expect(ring.latestPresentedSlot()).toBe(s2)
            val s3 = ring.acquireWriteSlot()
            expect(s3 === s1).toBe(true)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    it("covers SwingMediaExtensionProvider player registry and SwingVideoPlayerImpl headless paint/config paths", timeoutMs = 10_000L) {
        val video = SwingVideoPlayerImpl()
        val audio = SwingAudioPlayerImpl()
        try {
            SwingMediaExtensionProvider.registerVideoPlayer(video)
            SwingMediaExtensionProvider.registerAudioPlayer(audio)

            // Applying VlcConfiguration propagates to registered players without native VLC initialization
            MediaExtension.vlcConfiguration = VlcConfiguration(
                networkCachingMs = 450,
                fileCachingMs = 150,
                spdifPassthrough = true
            )

            // Exercise SwingVideoPlayerImpl JPanel paint with antialiasing enabled/disabled
            video.setResizeMode(VideoResizeMode.FIT)
            video.setAntialiasing(true)
            val img = BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            try {
                video.nativeWidget.setSize(32, 32)
                video.nativeWidget.paint(g)
                video.setAntialiasing(false)
                video.nativeWidget.paint(g)
            } finally {
                g.dispose()
            }

            SwingMediaExtensionProvider.unregisterVideoPlayer(video)
            SwingMediaExtensionProvider.unregisterAudioPlayer(audio)
        } finally {
            video.dispose()
            audio.dispose()
        }
    }
}
