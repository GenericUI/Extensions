@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.wakelock

import com.nexustools.genericui.component.media.AudioPlayer
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.ext.media.MediaScreenWakeController
import com.nexustools.genericui.ext.media.desktop.DesktopVlcMediaExtensionProvider
import com.nexustools.genericui.ext.media.desktop.libvlc.DesktopLibVlcVideoPlayerImpl
import platform.CoreFoundation.CFRelease
import platform.IOKit.IOPMAssertionCopyProperties
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.usleep
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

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
    beforeEach {

        MediaScreenWakeController.releaseAll()
        DesktopVlcMediaExtensionProvider.install("macOS")

    }

    afterEach {

        MediaScreenWakeController.releaseAll()

    }


    it("testVideoAndAudioPlayersAcquireAndReleaseRealMacosIoKitAssertionByDefault") {

        val video = VideoPlayer()
        val audio = AudioPlayer()

        expect(video.keepScreenOn).toBe(true)
        expect(audio.keepScreenOn).toBe(true)
        expect(DesktopScreenWakePlatformBridge.activeDisplayAssertionId).toEqual(0u)
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(false)

        // Playing VideoPlayer acquires real macOS IOKit PreventUserIdleDisplaySleep assertion
        video.play()
        val assertionId = DesktopScreenWakePlatformBridge.activeDisplayAssertionId
        expect(assertionId).not.toEqual(0u)
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(true)

        val props = IOPMAssertionCopyProperties(assertionId)
        expect(props).toBeNotNull(); if (props == null) throw AssertionError("Expected props to be non-null")
        CFRelease(props)

        // Playing AudioPlayer keeps assertion active across pause of VideoPlayer
        audio.play()
        video.pause()
        expect(DesktopScreenWakePlatformBridge.activeDisplayAssertionId).not.toEqual(0u)
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(true)

        // Disabling keepScreenOn on AudioPlayer releases IOKit assertion immediately
        audio.keepScreenOn = false
        expect(DesktopScreenWakePlatformBridge.activeDisplayAssertionId).toEqual(0u)
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(false)

        // Re-enabling keepScreenOn while AudioPlayer is still playing re-acquires IOKit assertion
        audio.keepScreenOn = true
        expect(DesktopScreenWakePlatformBridge.activeDisplayAssertionId).not.toEqual(0u)
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(true)

        // Stopping AudioPlayer releases IOKit assertion cleanly
        audio.stop()
        expect(DesktopScreenWakePlatformBridge.activeDisplayAssertionId).toEqual(0u)
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(false)

        video.dispose()
        audio.dispose()

    }


    it("testPausedFirstFramePrerollDoesNotHoldScreenWakeLockUntilPlayCalled") {

        val path = resolveTestMp4Path() ?: return
        val widget = DesktopNativeWidget("macOS", "libvlc-video")
        val impl = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "macOS")
        try {
            impl.setMuted(true)
            impl.setSource(path, 0.0, null)
            usleep(40_000u)
            impl.tickVBlank()

            // During paused first-frame preroll, wake lock MUST remain false
            expect(impl.isPlaying()).toBe(false)
            expect(DesktopScreenWakePlatformBridge.activeDisplayAssertionId).toEqual(0u)
            expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(false)

            // Calling play() immediately acquires the IOKit assertion
            impl.play()
            expect(impl.isPlaying()).toBe(true)
            expect(DesktopScreenWakePlatformBridge.activeDisplayAssertionId).not.toEqual(0u)
            expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(true)

            // Calling pause() immediately releases the IOKit assertion
            impl.pause()
            expect(impl.isPlaying()).toBe(false)
            expect(DesktopScreenWakePlatformBridge.activeDisplayAssertionId).toEqual(0u)
            expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(false)
        } finally {
            impl.dispose()
        }

    }
}
