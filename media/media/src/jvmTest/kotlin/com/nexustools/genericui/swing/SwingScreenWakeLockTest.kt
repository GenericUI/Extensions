package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.AudioPlayer
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.ext.media.MediaScreenWakeController
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val swingScreenWakeLockSuite: JestSuiteNode = jestSuite("SwingScreenWakeLockTest") {
    beforeEach {

        MediaScreenWakeController.releaseAll()
        SwingMediaExtensionProvider.install()

    }

    afterEach {

        MediaScreenWakeController.releaseAll()

    }


    it("testSwingScreenWakeLockAcquiresDuringPlaybackAndReleasesWhenStoppedOrDisabled") {

        val video = VideoPlayer("https://example.com/movie.mp4")
        val audio = AudioPlayer()

        expect(video.keepScreenOn).toBe(true)
        expect(audio.keepScreenOn).toBe(true)
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(false)

        video.play()
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(true)

        audio.play()
        video.pause()
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(true)

        audio.keepScreenOn = false
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(false)

        audio.keepScreenOn = true
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(true)

        audio.stop()
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(false)

        video.dispose()
        audio.dispose()

    }
}
