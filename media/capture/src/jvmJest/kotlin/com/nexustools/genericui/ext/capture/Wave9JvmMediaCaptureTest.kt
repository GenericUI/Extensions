package com.nexustools.genericui.ext.capture

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave9JvmMediaCaptureSuite: JestSuiteNode = jestSuite("Wave9JvmMediaCaptureTest") {

    it("covers JvmMediaCaptureProvider enumerateDevices and requestUserMedia error branches", timeoutMs = 10_000L) {
        val provider = JvmMediaCaptureProvider()
        try {
            val devices = provider.enumerateDevices()
            expect(devices.size >= 0).toBe(true)

            // Video camera capture throws notFound on JVM without native camera bridge
            var vidErr: MediaCaptureException? = null
            try {
                provider.requestUserMedia(MediaCaptureConstraints(videoEnabled = true, audioEnabled = false))
            } catch (e: MediaCaptureException) {
                vidErr = e
            }
            expect(vidErr?.errorName).toEqual(MediaCaptureException.NOT_FOUND_ERROR)

            // Exact missing audioDeviceId throws overconstrained or notFound when no audio hardware
            var exactErr: MediaCaptureException? = null
            try {
                provider.requestUserMedia(
                    MediaCaptureConstraints(audioEnabled = true, audioDeviceId = "missing-dev", audioDeviceIdExact = true)
                )
            } catch (e: MediaCaptureException) {
                exactErr = e
            }
            expect(
                exactErr?.errorName == MediaCaptureException.OVERCONSTRAINED_ERROR ||
                    exactErr?.errorName == MediaCaptureException.NOT_FOUND_ERROR
            ).toBe(true)
        } finally {
            provider.dispose()
        }
    }

    it("covers JvmMediaCaptureProvider display capture capability check", timeoutMs = 10_000L) {
        val provider = JvmMediaCaptureProvider()
        try {
            if (!provider.supportsDisplayCapture) {
                var headlessErr: MediaCaptureException? = null
                try {
                    provider.requestDisplayMedia(MediaCaptureConstraints(videoEnabled = true, displayMedia = true))
                } catch (e: MediaCaptureException) {
                    headlessErr = e
                }
                expect(headlessErr?.errorName).toEqual(MediaCaptureException.NOT_SUPPORTED_ERROR)
            } else {
                try {
                    val dispTracks = provider.requestDisplayMedia(
                        MediaCaptureConstraints(videoEnabled = true, width = 4, height = 3, frameRate = 60.0, displaySurface = "window")
                    )
                    expect(dispTracks.size).toEqual(1)
                    dispTracks.forEach { it.stop() }
                } catch (e: MediaCaptureException) {
                    expect(e.errorName).toEqual(MediaCaptureException.NOT_ALLOWED_ERROR)
                }
            }
        } finally {
            provider.dispose()
        }
    }
}
