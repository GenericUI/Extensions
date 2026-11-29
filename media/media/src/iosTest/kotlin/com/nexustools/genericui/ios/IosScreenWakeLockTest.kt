package com.nexustools.genericui.ios

import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.form.styled.StyledSlider
import com.nexustools.genericui.component.media.AudioPlayer
import com.nexustools.genericui.component.media.SeekBar
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.component.system.MediaSessionManager
import com.nexustools.genericui.component.system.MediaSessionMetadata
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.media.MediaScreenWakeController
import platform.UIKit.UIView
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val iosScreenWakeLockSuite: JestSuiteNode = jestSuite("IosScreenWakeLockTest") {
    var previousFactory: NativeFactory? = null

    beforeEach {

        previousFactory = GenericUI.activeFactory
        GenericUI.initialize(IosNativeFactory())
        MediaScreenWakeController.releaseAll()
        IosMediaProvider.install(BackendTarget.IPadOS)

    }

    afterEach {

        MediaScreenWakeController.releaseAll()
        GenericUI.activeFactory = previousFactory

    }


    it("iosVideoAndAudioPlayersAcquireAndReleaseScreenWakeLockByDefault") {

        expect(IosMediaProvider.supportsTarget(BackendTarget.IOS)).toBe(true)
        expect(IosMediaProvider.supportsTarget(BackendTarget.IPadOS)).toBe(true)
        expect(IosMediaProvider.supportsTarget(BackendTarget.Android)).toBe(false)

        val video = VideoPlayer("https://example.com/movie.mp4")
        val audio = AudioPlayer()
        val seekBar = SeekBar()
        val sessionManager = MediaSessionManager()

        expect(seekBar is StyledSlider).toBe(true)
        expect(seekBar is Composite).toBe(true)
        val videoNative = (video.ensureNativeImpl()).also { expect(it).toBeNotNull() }!!
        val seekBarNative = (seekBar.ensureNativeImpl()).also { expect(it).toBeNotNull() }!!
        expect(videoNative.nativeWidget is UikitViewHandle).toBe(true)
        expect(seekBarNative.nativeWidget is UikitViewHandle).toBe(true)
        expect((seekBarNative.nativeWidget as UikitViewHandle).uiView is UIView).toBe(true)
        var playedCount = 0
        sessionManager.setTransportCallbacks(onPlay = { playedCount++ })
        sessionManager.updateMetadata(MediaSessionMetadata(title = "iPadOS Film", artist = "GenericUI"))
        sessionManager.updatePlaybackState(isPlaying = true, positionSeconds = 5.0, durationSeconds = 120.0)
        expect(playedCount.let { 1 }).toEqual(1)

        expect(video.keepScreenOn).toBe(true)
        expect(audio.keepScreenOn).toBe(true)
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(false)

        video.play()
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(true)
        expect(MediaScreenWakeController.activePlayerCount).toEqual(1)

        audio.play()
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(true)
        expect(MediaScreenWakeController.activePlayerCount).toEqual(2)

        video.keepScreenOn = false
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(true)
        expect(MediaScreenWakeController.activePlayerCount).toEqual(1)

        audio.pause()
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(false)
        expect(MediaScreenWakeController.activePlayerCount).toEqual(0)

        sessionManager.dispose()
        seekBar.dispose()
        video.dispose()
        audio.dispose()

    }
}
