package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.AudioPlayer
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.system.ScreenWakeLockManager
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val swingScreenWakeLockSuite: JestSuiteNode = jestSuite("SwingScreenWakeLockTest") {
    var previousFactory: NativeFactory? = null

    beforeEach {
        previousFactory = GenericUI.activeFactory
        GenericUI.initialize(SwingNativeFactory())
        SwingMediaExtensionProvider.install()
    }

    afterEach {
        GenericUI.activeFactory = previousFactory
    }

    it("testSwingScreenWakeLockAcquiresDuringPlaybackAndReleasesWhenStoppedOrDisabled", timeoutMs = 10_000L) {
        expect(ScreenWakeLockManager.isSupported).toBe(true)
        val initialLocks = ScreenWakeLockManager.activeLockCount
        val video = VideoPlayer("https://example.com/movie.mp4")
        val audio = AudioPlayer()

        try {
            expect(video.keepScreenOn).toBe(true)
            expect(audio.keepScreenOn).toBe(true)
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks)

            video.play()
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 1)

            audio.play()
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 2)
            video.pause()
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 1)

            audio.keepScreenOn = false
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks)

            audio.keepScreenOn = true
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 1)

            audio.stop()
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks)
        } finally {
            video.dispose()
            audio.dispose()
        }
    }
}
