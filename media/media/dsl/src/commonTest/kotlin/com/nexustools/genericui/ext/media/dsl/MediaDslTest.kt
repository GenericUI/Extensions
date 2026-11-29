package com.nexustools.genericui.ext.media.dsl

import com.nexustools.genericui.component.media.AudioPlayer
import com.nexustools.genericui.component.media.ExpandingVolumeSlider
import com.nexustools.genericui.component.media.Player
import com.nexustools.genericui.component.media.SeekBar
import com.nexustools.genericui.component.media.VideoFragment
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.media.overlay.VideoOverlayHost
import com.nexustools.genericui.ext.overlay.AbstractOverlay
import com.nexustools.genericui.ext.overlay.OverlayWindowTitleBarConfig
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val mediaDslSuite: JestSuiteNode = jestSuite("MediaDslTest") {

    it("testMediaDsl") {

        val customOverlay = object : AbstractOverlay("dsl-overlay") {}
        lateinit var scopedAudio: AudioPlayer
        val root = buildDiv {
            val analyzer = audioAnalyzer(fftSize = 1024)
            videoPlayer(sourceUrl = "https://example.com/video.mp4", id = "vid") {
                attachAudioAnalyzer(analyzer)
            }
            scopedAudio = audioPlayer(sourceUrl = "https://example.com/audio.mp3", volume = 0.8f) {
                attachAudioAnalyzer(analyzer)
            }
            videoOverlayHost(
                sourceUrl = "https://example.com/stream.mp4",
                overlay = customOverlay,
                id = "vid-host"
            )
            seekBar(value = 12.5, min = 0.0, max = 120.0, step = 0.5, id = "seek") {
                bufferedValue = 45.0
            }
            expandingVolumeSlider(value = 50.0, muted = false, alwaysExpanded = true, id = "vol")
        }
        val standaloneVol = buildExpandingVolumeSlider(value = 0.0, muted = true, id = "standalone-vol")
        val standaloneAudio = audioPlayer(sourceUrl = "https://example.com/standalone.mp3", volume = 0.6f)
        expect(root.children.size).toEqual(4)
        val vid = root.children[0] as VideoPlayer
        val host = root.children[1] as VideoOverlayHost
        val bar = root.children[2] as SeekBar
        val vol = root.children[3] as ExpandingVolumeSlider
        expect(vid is Player).toBe(true)
        expect(scopedAudio is Player).toBe(true)
        expect(standaloneAudio is Player).toBe(true)
        expect((scopedAudio as Any) is AbstractComponent).toBe(false)
        expect(vid.id).toEqual("vid")
        expect(scopedAudio.sourceUrl).toEqual("https://example.com/audio.mp3")
        expect(scopedAudio.volume).toEqual(0.8f)
        expect(standaloneAudio.sourceUrl).toEqual("https://example.com/standalone.mp3")
        expect(standaloneAudio.volume).toEqual(0.6f)
        expect(host.id).toEqual("vid-host")
        expect(bar.id).toEqual("seek")
        expect(bar.value).toEqual(12.5)
        expect(bar.bufferedValue).toEqual(45.0)
        expect(vol.alwaysExpanded).toBe(true)
        expect(vol.isExpanded).toBe(true)
        expect(vol.hasClass(ExpandingVolumeSlider.CLASS_VOLUME_MEDIUM)).toBe(true)
        expect(vol.id).toEqual("vol")
        expect(standaloneVol.id).toEqual("standalone-vol")
        expect(standaloneVol.hasClass(ExpandingVolumeSlider.CLASS_MUTED)).toBe(true)
        expect(host.videoPlayer.attachedOverlayHost === host).toBe(true)
        expect(host.activeOverlay === customOverlay).toBe(true)
        expect(host.windowDragEnabled).toBe(false)
        expect(vid.keepScreenOn).toBe(true)
        expect(scopedAudio.keepScreenOn).toBe(true)
        expect(standaloneAudio.keepScreenOn).toBe(true)
        expect(host.videoPlayer.keepScreenOn).toBe(true)

        val optOutAudio = audioPlayer(sourceUrl = "https://example.com/bg.mp3", keepScreenOn = false)
        expect(optOutAudio.keepScreenOn).toBe(false)
        vol.dispose()
        standaloneVol.dispose()
        optOutAudio.dispose()
        standaloneAudio.dispose()
        scopedAudio.dispose()

        val frag = videoFragment(
            sourceUrl = "https://example.com/movie.mp4",
            volume = 0.75f,
            windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = true, heightPx = 32, title = "DSL Movie"),
            id = "dsl-video-frag"
        )
        expect(frag is Player).toBe(true)
        expect(frag is VideoFragment).toBe(true)
        expect(frag.prefersUndecoratedWindow).toBe(true)
        expect(frag.windowTitleBarEnabled).toBe(true)
        expect(frag.windowDragEnabled).toBe(true)
        expect(frag.sourceUrl).toEqual("https://example.com/movie.mp4")
        expect(frag.volume).toEqual(0.75f)
        expect(frag.windowTitleBarConfig.title).toEqual("DSL Movie")
        expect(frag.id).toEqual("dsl-video-frag")
        frag.dispose()

        val noDragFrag = videoFragment(
            sourceUrl = "https://example.com/nodrag.mp4",
            windowDragEnabled = false
        )
        expect(noDragFrag.windowDragEnabled).toBe(false)
        noDragFrag.dispose()

    }
}
