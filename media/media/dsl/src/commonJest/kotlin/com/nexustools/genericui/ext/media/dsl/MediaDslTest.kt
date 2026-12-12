package com.nexustools.genericui.ext.media.dsl

import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.AudioFftSize
import com.nexustools.genericui.component.media.AudioPlayer
import com.nexustools.genericui.component.media.ExpandingVolumeSlider
import com.nexustools.genericui.component.media.Player
import com.nexustools.genericui.component.media.SeekBar
import com.nexustools.genericui.component.media.VideoFragment
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.media.overlay.VideoOverlayHost
import com.nexustools.genericui.ext.overlay.AbstractOverlay
import com.nexustools.genericui.ext.overlay.OverlayWindowTitleBarConfig
import com.nexustools.genericui.window.WindowChromePreference
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val mediaDslSuite: JestSuiteNode = jestSuite("MediaDslTest") {

    it("testMediaDsl", timeoutMs = 10_000L) {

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
        expect(host.videoPlayer.fullscreenDelegate === host).toBe(true)
        expect(host.overlay === customOverlay).toBe(true)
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
        expect(frag.windowChromePreference).toBe(WindowChromePreference.CUSTOM_OVERLAY_CHROME)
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

    it("covers all standalone and container DSL builder overloads", timeoutMs = 10_000L) {
        val standaloneAnalyzer = audioAnalyzer(fftSize = 512)
        expect(standaloneAnalyzer.fftSize).toEqual(512)
        standaloneAnalyzer.dispose()

        val configAnalyzer = audioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_1024))
        expect(configAnalyzer.fftSize).toEqual(1024)
        configAnalyzer.dispose()

        val existingPlayer = VideoPlayer(sourceUrl = "https://example.com/existing.mp4")
        val standaloneHost1 = videoOverlayHost(
            sourceUrl = "https://example.com/h1.mp4",
            volume = 0.5f,
            muted = true,
            playbackSpeed = 1.25f,
            resizeMode = VideoResizeMode.FILL,
            keepScreenOn = false,
            themeColorHex = "#336699",
            windowDragEnabled = true,
            id = "standalone-host-1",
            classes = "custom-host"
        )
        expect(standaloneHost1.id).toEqual("standalone-host-1")
        expect(standaloneHost1.hasClass("custom-host")).toBe(true)
        expect(standaloneHost1.themeColorHex).toEqual("#336699")
        expect(standaloneHost1.windowDragEnabled).toBe(true)
        expect(standaloneHost1.videoPlayer.isMuted).toBe(true)
        expect(standaloneHost1.videoPlayer.playbackSpeed).toEqual(1.25f)
        expect(standaloneHost1.videoPlayer.resizeMode).toEqual(VideoResizeMode.FILL)
        expect(standaloneHost1.videoPlayer.keepScreenOn).toBe(false)
        standaloneHost1.dispose()

        val standaloneHost2 = videoOverlayHost(
            videoPlayer = existingPlayer,
            themeColorHex = "#112233",
            windowDragEnabled = true,
            id = "standalone-host-2",
            classes = "wrapped-host"
        )
        expect(standaloneHost2.videoPlayer === existingPlayer).toBe(true)
        expect(standaloneHost2.id).toEqual("standalone-host-2")
        standaloneHost2.dispose()

        val container = buildDiv {
            val containerAnalyzer = audioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_256))
            expect(containerAnalyzer.fftSize).toEqual(256)
            containerAnalyzer.dispose()

            val wrappedPlayer = VideoPlayer(sourceUrl = "https://example.com/in-container.mp4")
            videoOverlayHost(
                videoPlayer = wrappedPlayer,
                themeColorHex = "#445566",
                windowDragEnabled = true,
                id = "in-container-host",
                classes = "inner-host"
            )
            expandingVolumeSlider(
                value = 30.0,
                compactPopupMode = true,
                classes = "popup-vol",
                id = "popup-vol-id"
            )
        }
        expect(container.children.size).toEqual(2)
        val compactVol = container.children[1] as ExpandingVolumeSlider
        expect(compactVol.compactPopupMode).toBe(true)
        expect(compactVol.hasClass("popup-vol")).toBe(true)
        container.dispose()

        val noTitleFrag = videoFragment(
            sourceUrl = "https://example.com/notitle.mp4",
            muted = true,
            playbackSpeed = 1.5f,
            resizeMode = VideoResizeMode.STRETCH,
            keepScreenOn = false,
            windowTitleBarEnabled = false,
            classes = "cinema-frag",
            id = "no-title-frag"
        )
        expect(noTitleFrag.windowTitleBarEnabled).toBe(false)
        expect(noTitleFrag.isMuted).toBe(true)
        expect(noTitleFrag.playbackSpeed).toEqual(1.5f)
        expect(noTitleFrag.resizeMode).toEqual(VideoResizeMode.STRETCH)
        expect(noTitleFrag.keepScreenOn).toBe(false)
        expect(noTitleFrag.hasClass("cinema-frag")).toBe(true)
        noTitleFrag.dispose()

        // Cover remaining overloads, non-null classes/block branches, and analyzer block callbacks
        var analyzerBlockCalled = false
        val standaloneBlockAnalyzer = audioAnalyzer(fftSize = 256) {
            analyzerBlockCalled = true
        }
        expect(analyzerBlockCalled).toBe(true)
        standaloneBlockAnalyzer.dispose()

        var configBlockCalled = false
        val standaloneConfigBlockAnalyzer = audioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_512)) {
            configBlockCalled = true
        }
        expect(configBlockCalled).toBe(true)
        standaloneConfigBlockAnalyzer.dispose()

        var hostBlockCalled = false
        val standaloneHostBlock = videoOverlayHost(
            sourceUrl = "https://example.com/block.mp4",
            overlay = object : AbstractOverlay("h-ov") {},
            block = { hostBlockCalled = true }
        )
        expect(hostBlockCalled).toBe(true)
        standaloneHostBlock.dispose()

        val wrappedExisting2 = VideoPlayer(sourceUrl = "https://example.com/wrapped2.mp4")
        var wrappedHostBlockCalled = false
        val standaloneHost2Block = videoOverlayHost(
            videoPlayer = wrappedExisting2,
            block = { wrappedHostBlockCalled = true }
        )
        expect(wrappedHostBlockCalled).toBe(true)
        standaloneHost2Block.dispose()

        var sliderBlockCalled = false
        val builtVol = buildExpandingVolumeSlider(
            value = 80.0,
            alwaysExpanded = true,
            compactPopupMode = true,
            classes = "vol-extra",
            id = "vol-extra-id"
        ) {
            sliderBlockCalled = true
        }
        expect(sliderBlockCalled).toBe(true)
        expect(builtVol.hasClass("vol-extra")).toBe(true)
        builtVol.dispose()

        var fragBlockCalled = false
        val blockFrag = videoFragment(
            sourceUrl = "https://example.com/frag-block.mp4",
            id = "frag-block",
            classes = "frag-cls"
        ) {
            fragBlockCalled = true
        }
        expect(fragBlockCalled).toBe(true)
        expect(blockFrag.hasClass("frag-cls")).toBe(true)
        blockFrag.dispose()

        var containerVideoVisited = false
        var containerAnalyzerVisited = false
        var containerConfigAnalyzerVisited = false
        var containerHost1Visited = false
        var containerHost2Visited = false
        var containerVolVisited = false
        val fullDiv = buildDiv {
            audioAnalyzer(fftSize = 512) { containerAnalyzerVisited = true }.dispose()
            audioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_1024)) {
                containerConfigAnalyzerVisited = true
            }.dispose()
            videoPlayer(
                sourceUrl = "https://example.com/v2.mp4",
                volume = 0.7f,
                muted = true,
                playbackSpeed = 1.25f,
                resizeMode = VideoResizeMode.STRETCH,
                keepScreenOn = false,
                id = "v2",
                classes = "v2-cls"
            ) {
                containerVideoVisited = true
            }
            seekBar(value = 10.0, min = 0.0, max = 50.0, step = 1.0, id = "sb2", classes = "sb2-cls") {}
            videoOverlayHost(
                sourceUrl = "https://example.com/ch1.mp4",
                themeColorHex = "#123456",
                windowDragEnabled = true,
                id = "ch1",
                classes = "ch1-cls"
            ) {
                containerHost1Visited = true
            }
            val p2 = VideoPlayer(sourceUrl = "https://example.com/p2.mp4")
            videoOverlayHost(videoPlayer = p2, id = "ch2", classes = "ch2-cls") {
                containerHost2Visited = true
            }
            expandingVolumeSlider(value = 40.0, id = "ev2", classes = "ev2-cls") {
                containerVolVisited = true
            }
        }
        expect(containerVideoVisited).toBe(true)
        expect(containerAnalyzerVisited).toBe(true)
        expect(containerConfigAnalyzerVisited).toBe(true)
        expect(containerHost1Visited).toBe(true)
        expect(containerHost2Visited).toBe(true)
        expect(containerVolVisited).toBe(true)
        expect(fullDiv.children.size).toEqual(5)
        fullDiv.dispose()
    }
}
