package com.nexustools.genericui.ext.capture

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import java.awt.GraphicsEnvironment
import kotlin.time.TimeSource

@JestSuite
val jvmMediaCaptureDeepSuite: JestSuiteNode = jestSuite("JvmMediaCaptureDeepTest") {

    it("covers JvmMediaCaptureProvider display capture and audio request paths safely", timeoutMs = 15_000L) {
        val provider = JvmMediaCaptureProvider()
        try {
            if (GraphicsEnvironment.isHeadless()) {
                var err: MediaCaptureException? = null
                try {
                    provider.requestDisplayMedia(MediaCaptureConstraints(videoEnabled = true, displayMedia = true))
                } catch (e: MediaCaptureException) {
                    err = e
                }
                expect(err?.errorName).toEqual(MediaCaptureException.NOT_SUPPORTED_ERROR)
            } else {
                val tracks = provider.requestDisplayMedia(
                    MediaCaptureConstraints(videoEnabled = true, displayMedia = true, width = 64, height = 48, frameRate = 15.0)
                )
                expect(tracks.size).toEqual(1)
                val frame = tracks[0].readFrame()
                expect(frame).toBeNotNull()
                expect(frame!!.width <= 64).toBe(true)
                expect(frame.height <= 48).toBe(true)
                tracks.forEach { it.stop() }
            }

            // Exercise requestUserMedia(audioEnabled = true) with graceful fallback when no physical mic exists in CI
            try {
                val audioTracks = provider.requestUserMedia(
                    MediaCaptureConstraints(audioEnabled = true, sampleRate = 44100, channelCount = 1)
                )
                if (audioTracks.isNotEmpty()) {
                    var f: CapturedMediaFrame? = null
                    val deadline = TimeSource.Monotonic.markNow()
                    while (f == null && deadline.elapsedNow().inWholeMilliseconds < 500L) {
                        f = audioTracks[0].readFrame()
                        if (f == null) delay(20L)
                    }
                    if (f != null) {
                        expect(f.kind).toEqual(CapturedTrackKind.AUDIO)
                        expect((f.pcm16Samples?.size ?: 0) > 0).toBe(true)
                    }
                    audioTracks.forEach { it.stop() }
                }
            } catch (e: MediaCaptureException) {
                expect(
                    e.errorName == MediaCaptureException.NOT_FOUND_ERROR ||
                        e.errorName == MediaCaptureException.NOT_READABLE_ERROR
                ).toBe(true)
            }
        } finally {
            provider.dispose()
        }
    }
}
