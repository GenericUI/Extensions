package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.GraphicsEnvironment

@JestSuite
val wave2JvmMediaCaptureSuite: JestSuiteNode = jestSuite("Wave2JvmMediaCaptureTest") {

    it("covers JvmMediaCaptureProvider offline enumeration, permission checks, and constraint guards", timeoutMs = 15_000L) {
        val provider = JvmMediaCaptureProvider()
        try {
            expect(provider.backendId).toEqual("jvm-sampled-audio-awt")
            expect(provider.isSupported).toBe(true)
            expect(provider.supportsDisplayCapture).toEqual(!GraphicsEnvironment.isHeadless())

            val devices = provider.enumerateDevices()
            expect(devices.all { it.deviceId.isNotBlank() && it.label.isNotBlank() }).toBe(true)

            expect(provider.checkAudioPermission()).toEqual(PermissionStatus.PROMPT_REQUIRED)
            expect(provider.checkVideoPermission()).toEqual(PermissionStatus.PROMPT_REQUIRED)

            val disp = provider.addDeviceChangeListener { }
            disp.dispose()
            disp.dispose()

            // Video camera capture is honestly unsupported on JVM without native camera bridge
            var videoErr: MediaCaptureException? = null
            try {
                provider.requestUserMedia(MediaCaptureConstraints(videoEnabled = true))
            } catch (e: MediaCaptureException) {
                videoErr = e
            }
            expect(videoErr?.errorName).toEqual(MediaCaptureException.NOT_FOUND_ERROR)

            // Exact missing audio deviceId fails fast with OverconstrainedError without touching hardware
            var overErr: MediaCaptureException? = null
            try {
                provider.requestUserMedia(
                    MediaCaptureConstraints(
                        audioEnabled = true,
                        audioDeviceId = "nonexistent-jvm-mic-device-id",
                        audioDeviceIdExact = true
                    )
                )
            } catch (e: MediaCaptureException) {
                overErr = e
            }
            expect(overErr?.errorName).toEqual(MediaCaptureException.OVERCONSTRAINED_ERROR)
        } finally {
            provider.dispose()
        }
    }
}
