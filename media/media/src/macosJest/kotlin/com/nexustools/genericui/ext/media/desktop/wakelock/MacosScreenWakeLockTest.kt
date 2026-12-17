@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.wakelock

import com.nexustools.genericui.component.media.AudioPlayer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.desktop.DesktopVlcMediaExtensionProvider
import com.nexustools.genericui.ext.media.desktop.libvlc.DesktopLibVlcVideoPlayerImpl
import com.nexustools.genericui.macos.MacosNativeFactory
import com.nexustools.genericui.system.ScreenWakeLockManager
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.usleep

private fun resolveTestMp4Path(): String? {
    val candidates = listOf(
        "test.mp4",
        "extensions/media/media/test.mp4",
        "../extensions/media/media/test.mp4",
        "../../extensions/media/media/test.mp4",
        "../../../extensions/media/media/test.mp4",
        "../test.mp4",
        "../../test.mp4",
        "../../../test.mp4"
    )
    for (path in candidates) {
        val fp = fopen(path, "rb")
        if (fp != null) {
            fclose(fp)
            return path
        }
    }
    return null
}

@JestSuite
val macosScreenWakeLockSuite: JestSuiteNode = jestSuite("MacosScreenWakeLockTest") {
    var previousFactory: NativeFactory? = null

    beforeEach {
        previousFactory = GenericUI.activeFactory
        GenericUI.initialize(MacosNativeFactory())
        DesktopVlcMediaExtensionProvider.install("macOS")
    }

    afterEach {
        MediaExtension.resetProvidersForTest()
        if (previousFactory != null) {
            GenericUI.initialize(previousFactory!!)
        } else {
            GenericUI.resetForTests()
        }
    }

    it("testVideoAndAudioPlayersAcquireAndReleaseRealMacosIoKitAssertionByDefault", timeoutMs = 15_000L) {
        expect(ScreenWakeLockManager.isSupported).toBe(true)
        val initialLocks = ScreenWakeLockManager.activeLockCount
        val video = VideoPlayer()
        val audio = AudioPlayer()

        try {
            expect(video.keepScreenOn).toBe(true)
            expect(audio.keepScreenOn).toBe(true)
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks)

            // Playing VideoPlayer acquires macOS wake lock via ScreenWakeLockManager
            video.play()
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 1)

            // Playing AudioPlayer keeps assertion active across pause of VideoPlayer
            audio.play()
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 2)
            video.pause()
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 1)

            // Disabling keepScreenOn on AudioPlayer releases wake lock immediately
            audio.keepScreenOn = false
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks)

            // Re-enabling keepScreenOn while AudioPlayer is still playing re-acquires wake lock
            audio.keepScreenOn = true
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 1)

            // Stopping AudioPlayer releases wake lock cleanly
            audio.stop()
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks)
        } finally {
            video.dispose()
            audio.dispose()
        }
    }

    it("testPausedFirstFramePrerollDoesNotHoldScreenWakeLockUntilPlayCalled", timeoutMs = 15_000L) {
        val path = resolveTestMp4Path() ?: return@it
        val initialLocks = ScreenWakeLockManager.activeLockCount
        val player = VideoPlayer()
        try {
            player.isMuted = true
            player.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            val impl = player.ensureNativeImpl() as? DesktopLibVlcVideoPlayerImpl<*>
            usleep(40_000u)
            impl?.tickVBlank()

            // During paused first-frame preroll, wake lock MUST NOT be acquired
            expect(player.isPlaying).toBe(false)
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks)

            // Calling play() acquires the wake lock immediately
            player.play()
            expect(player.isPlaying).toBe(true)
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 1)

            // Calling pause() releases the wake lock immediately
            player.pause()
            expect(player.isPlaying).toBe(false)
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks)
        } finally {
            player.dispose()
        }
    }
}
