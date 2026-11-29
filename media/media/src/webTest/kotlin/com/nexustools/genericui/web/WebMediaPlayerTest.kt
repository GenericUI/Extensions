package com.nexustools.genericui.web

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.AudioFftSize
import com.nexustools.genericui.component.media.AudioPlayer
import com.nexustools.genericui.component.media.Player
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.ext.media.MediaScreenWakeController
import com.nexustools.genericui.ext.media.web.WebMediaExtensionProvider
import com.nexustools.genericui.nativeimpl.media.AudioPlayerNativeImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webMediaPlayerSuite: JestSuiteNode = jestSuite("WebMediaPlayerTest") {

    it("testWebAudioPlayerImplIsDirectAudioPlayerNativeImplWithDetachedAudioElement") {

        val impl = WebAudioPlayerImpl()
        expect(impl is AudioPlayerNativeImpl).toBe(true)
        expect((impl as Any) is NativeImpl<*>).toBe(false)

        expect(impl.audioElement.tagName).toEqual("audio")
        expect(impl.audioElement.getAttribute("crossorigin")).toEqual("anonymous")
        expect(impl.audioElement.getAttribute("preload")).toEqual("auto")
        expect(impl.audioElement.style["display"]).toEqual("none")

        var readyFired = false
        var timeUpdated = -1.0
        var endedFired = false
        impl.setOnMediaReady { readyFired = true }
        impl.setOnTimeUpdate { timeUpdated = it }
        impl.setOnEnded { endedFired = true }

        val analyzer = AudioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_1024))
        impl.attachAudioAnalyzer(analyzer)

        impl.setVolume(0.65f)
        expect(kotlin.math.abs((impl.getVolume()) - (0.65f)) <= (0.001f)).toBe(true)

        impl.setSource("https://example.com/track.mp3", seekOffsetSeconds = 5.0)
        expect(impl.audioElement.getAttribute("src")).toEqual("https://example.com/track.mp3")
        expect(impl.getCurrentTimeSeconds()).toEqual(5.0)
        if (WebBrowserDomBridge.isBrowserEnvironment) {
            impl.audioElement.dispatchFromBrowser("loadeddata", null)
        }
        expect(impl.isMediaReady()).toBe(true)
        expect(readyFired).toBe(true)

        impl.play()
        expect(impl.isPlaying()).toBe(true)
        expect(impl.audioElement.getAttribute("data-playing")).toEqual("true")

        impl.seekTo(18.0)
        expect(impl.getCurrentTimeSeconds()).toEqual(18.0)
        expect(timeUpdated).toEqual(18.0)

        impl.audioElement.dispatchFromBrowser("ended", null)
        expect(impl.isPlaying()).toBe(false)
        expect(endedFired).toBe(true)

        impl.play()
        expect(impl.isPlaying()).toBe(true)
        impl.pause()
        expect(impl.isPlaying()).toBe(false)

        impl.stop()
        expect(impl.isPlaying()).toBe(false)
        expect(impl.getCurrentTimeSeconds()).toEqual(0.0)

        impl.dispose()
        analyzer.dispose()

    }


    it("testWebVideoPlayerImplPreloadAndLoadedDataSeekedMediaReadyEvents") {

        val videoImpl = WebVideoPlayerImpl()
        expect(videoImpl.nativeWidget.getAttribute("preload")).toEqual("auto")

        var readyCallbacks = 0
        videoImpl.setOnMediaReady { readyCallbacks++ }

        // Dispatching loadeddata or seeked marks media ready
        videoImpl.nativeWidget.dispatchFromBrowser("loadeddata", null)
        expect(videoImpl.isMediaReady()).toBe(true)
        expect(videoImpl.nativeWidget.getAttribute("data-media-ready")).toEqual("true")
        expect(readyCallbacks).toEqual(1)

        // Reset via setSource with blank URL then test seeked event
        videoImpl.setSource("", 0.0, null)
        expect(videoImpl.isMediaReady()).toBe(false)
        videoImpl.nativeWidget.dispatchFromBrowser("seeked", null)
        expect(videoImpl.isMediaReady()).toBe(true)
        expect(readyCallbacks).toEqual(2)

        videoImpl.dispose()

    }


    it("testWebMediaExtensionProviderAndRequestAnimationFrameBridge") {

        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.initialize(WebNativeFactory())
            WebMediaExtensionProvider.install()

            val audio: Player = AudioPlayer("https://example.com/song.ogg")
            val video: Player = VideoPlayer("https://example.com/clip.mp4")

            expect(audio.sourceUrl).toEqual("https://example.com/song.ogg")
            expect(video.sourceUrl).toEqual("https://example.com/clip.mp4")
            expect(audio.keepScreenOn).toBe(true)
            expect(video.keepScreenOn).toBe(true)
            expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(false)

            audio.play()
            expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(true)
            expect(WebWakeLockBridge.isWakeLockHeld).toBe(true)

            video.play()
            audio.pause()
            expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(true)

            video.keepScreenOn = false
            expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(false)
            expect(WebWakeLockBridge.isWakeLockHeld).toBe(false)

            video.keepScreenOn = true
            expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(true)

            video.stop()
            expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(false)
            expect(WebWakeLockBridge.isWakeLockHeld).toBe(false)

            val rafHandle = WebBrowserDomBridge.requestAnimationFrame {}
            WebBrowserDomBridge.cancelAnimationFrame(rafHandle)

            audio.dispose()
            video.dispose()
        } finally {
            MediaScreenWakeController.releaseAll()
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            } else {
                GenericUI.activeFactory = null
            }
        }

    }
}
