package com.nexustools.genericui.ext.media.dsl

import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.AudioFftSize
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave14MediaDslCoverageSuite: JestSuiteNode = jestSuite("Wave14MediaDslCoverage") {

    it("exercises every DslMediaBuilders overload with all default arguments and blank id/classes", timeoutMs = 10_000L) {
        val existingForContainer = VideoPlayer()
        val existingForStandalone = VideoPlayer()

        lateinit var defaultContainerAudio: com.nexustools.genericui.component.media.AudioPlayer
        val root = buildDiv {
            val vp = videoPlayer()
            expect(vp.volume).toEqual(1.0f)
            expect(vp.isMuted).toBe(false)
            expect(vp.playbackSpeed).toEqual(1.0f)
            expect(vp.resizeMode).toEqual(VideoResizeMode.FIT)
            expect(vp.keepScreenOn).toBe(true)

            defaultContainerAudio = audioPlayer()
            expect(defaultContainerAudio.volume).toEqual(1.0f)
            expect(defaultContainerAudio.keepScreenOn).toBe(true)

            val sb = seekBar()
            expect(sb.value).toEqual(0.0)
            expect(sb.min).toEqual(0.0)
            expect(sb.max).toEqual(100.0)
            expect(sb.step).toEqual(0.25)

            val aaInt = audioAnalyzer()
            expect(aaInt.fftSize).toEqual(2048)
            aaInt.dispose()

            val aaCfg = audioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_512))
            expect(aaCfg.fftSize).toEqual(512)
            aaCfg.dispose()

            val vohSrc = videoOverlayHost()
            expect(vohSrc.videoPlayer.volume).toEqual(1.0f)
            expect(vohSrc.windowDragEnabled).toBe(false)

            val vohWrapped = videoOverlayHost(videoPlayer = existingForContainer)
            expect(vohWrapped.videoPlayer === existingForContainer).toBe(true)
            expect(vohWrapped.windowDragEnabled).toBe(false)

            val evs = expandingVolumeSlider()
            expect(evs.value).toEqual(100.0)
            expect(evs.isMuted).toBe(false)
            expect(evs.alwaysExpanded).toBe(false)
            expect(evs.compactPopupMode).toBe(false)

            // Also cover explicit blank id/classes branches
            videoPlayer(sourceUrl = null, id = "  ", classes = "  ")
            seekBar(id = " ", classes = " ")
            videoOverlayHost(id = " ", classes = " ")
            expandingVolumeSlider(id = " ", classes = " ")
        }
        expect(root.children.size).toEqual(9)
        defaultContainerAudio.dispose()
        root.dispose()

        val standaloneAudio = audioPlayer()
        expect(standaloneAudio.volume).toEqual(1.0f)
        expect(standaloneAudio.keepScreenOn).toBe(true)
        standaloneAudio.dispose()

        val standaloneAnalyzer = audioAnalyzer()
        expect(standaloneAnalyzer.fftSize).toEqual(2048)
        standaloneAnalyzer.dispose()

        val standaloneAnalyzerCfg = audioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_256))
        expect(standaloneAnalyzerCfg.fftSize).toEqual(256)
        standaloneAnalyzerCfg.dispose()

        val standaloneHostSrc = videoOverlayHost()
        expect(standaloneHostSrc.videoPlayer.volume).toEqual(1.0f)
        standaloneHostSrc.dispose()

        val standaloneHostWrapped = videoOverlayHost(videoPlayer = existingForStandalone)
        expect(standaloneHostWrapped.videoPlayer === existingForStandalone).toBe(true)
        standaloneHostWrapped.dispose()

        val standaloneSlider = buildExpandingVolumeSlider()
        expect(standaloneSlider.value).toEqual(100.0)
        expect(standaloneSlider.isMuted).toBe(false)
        standaloneSlider.dispose()

        val blankSlider = buildExpandingVolumeSlider(id = " ", classes = " ")
        blankSlider.dispose()

        val defaultFrag = videoFragment()
        expect(defaultFrag.volume).toEqual(1.0f)
        expect(defaultFrag.windowTitleBarEnabled).toBe(true)
        expect(defaultFrag.windowDragEnabled).toBe(true)
        defaultFrag.dispose()
    }
}
