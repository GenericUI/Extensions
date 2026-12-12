package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.image.BufferedImage

private fun buildWave3MinimalFmp4(): ByteArray {
    fun box(t: String, payload: ByteArray): ByteArray {
        val out = ByteArray(8 + payload.size)
        val n = out.size
        out[0] = ((n ushr 24) and 0xFF).toByte()
        out[1] = ((n ushr 16) and 0xFF).toByte()
        out[2] = ((n ushr 8) and 0xFF).toByte()
        out[3] = (n and 0xFF).toByte()
        for (i in 0 until 4) out[4 + i] = t[i].code.toByte()
        payload.copyInto(out, 8)
        return out
    }
    fun be32(dst: ByteArray, off: Int, v: Int) {
        dst[off] = ((v ushr 24) and 0xFF).toByte()
        dst[off + 1] = ((v ushr 16) and 0xFF).toByte()
        dst[off + 2] = ((v ushr 8) and 0xFF).toByte()
        dst[off + 3] = (v and 0xFF).toByte()
    }
    val ftyp = box("ftyp", ByteArray(8).apply {
        "isom".forEachIndexed { i, c -> this[i] = c.code.toByte() }
        be32(this, 4, 512)
    })
    val mvhd = box("mvhd", ByteArray(100).apply {
        be32(this, 12, 1000)
        be32(this, 16, 4000)
    })
    val tkhd = box("tkhd", ByteArray(84).apply {
        be32(this, 12, 1)
        be32(this, 76, 160 shl 16)
        be32(this, 80, 120 shl 16)
    })
    val mdhd = box("mdhd", ByteArray(24).apply {
        be32(this, 12, 1000)
        be32(this, 16, 4000)
    })
    val hdlr = box("hdlr", ByteArray(25).apply {
        "vide".forEachIndexed { i, c -> this[8 + i] = c.code.toByte() }
    })
    val mdia = box("mdia", mdhd + hdlr)
    val trak = box("trak", tkhd + mdia)
    val moov = box("moov", mvhd + trak)
    return ftyp + moov
}

@JestSuite
val swingMediaWave3CoverageExtraSuite: JestSuiteNode = jestSuite("SwingMediaWave3CoverageExtraTest") {

    beforeEach {
        MediaExtension.resetProvidersForTest()
        SwingMediaExtensionProvider.install()
    }

    afterEach {
        MediaExtension.resetProvidersForTest()
    }

    it("covers SwingMediaExtensionProvider query/factory helpers and SwingVideoPlayerImpl headless fMP4 fallback lifecycle", timeoutMs = 15_000L) {
        SwingMediaExtensionProvider.isLibVlcRuntimeAvailable()
        val badFactory = SwingMediaExtensionProvider.createMediaPlayerFactorySafely(listOf("--nonexistent-vlc-opt-xyz"))
        badFactory?.release()

        val video = SwingVideoPlayerImpl()
        val audio = SwingAudioPlayerImpl()
        val prevVlcConfig = MediaExtension.vlcConfiguration
        try {
            // Updating vlcConfiguration triggers SwingMediaExtensionProvider.vlcConfigHandler.onVlcConfigurationChanged,
            // exercising snapshotActiveVideoPlayers/snapshotActiveAudioPlayers and applyVlcConfiguration.
            MediaExtension.vlcConfiguration = prevVlcConfig.copy(networkCachingMs = prevVlcConfig.networkCachingMs + 10)
            MediaExtension.listVlcAudioOutputModules()
            MediaExtension.listSupportedVlcHardwareDecodeModes()
            MediaExtension.listSupportedVlcVideoRenderers()

            // Blank source reset path
            video.setSource("", MediaSourceOptions())
            expect(video.getDurationSeconds()).toEqual(0.0)

            // Data URL fMP4 triggers MediaHeadlessBufferPlayer fallback inside SwingVideoPlayerImpl
            val mp4Url = DataUrlCodec.encodeBytes(buildWave3MinimalFmp4(), "video/mp4")
            video.enableOffscreenFrameCapture(true)
            video.setSource(mp4Url, MediaSourceOptions(seekOffsetSeconds = 0.0))
            expect(video.isMediaReady()).toBe(true)
            expect(video.getNaturalVideoWidth()).toEqual(160)
            expect(video.getNaturalVideoHeight()).toEqual(120)

            video.play()
            video.stepHeadlessPlaybackIfNeeded(0.05)
            video.updateDurationOverride(8.0)
            expect(video.getDurationSeconds()).toEqual(8.0)
            expect(video.copyLatestVideoFrame()).toBeNotNull()
            video.seekTo(1.5)
            expect(video.getCurrentTimeSeconds() >= 1.5).toBe(true)
            video.pause()
            video.stop()

            for (mode in listOf(VideoResizeMode.FIT, VideoResizeMode.FILL, VideoResizeMode.STRETCH)) {
                video.setResizeMode(mode)
                val img = BufferedImage(80, 60, BufferedImage.TYPE_INT_ARGB)
                val g = img.createGraphics()
                try {
                    video.nativeWidget.setSize(80, 60)
                    video.nativeWidget.paint(g)
                } finally {
                    g.dispose()
                }
            }
        } finally {
            MediaExtension.vlcConfiguration = prevVlcConfig
            video.dispose()
            audio.dispose()
        }
    }
}
