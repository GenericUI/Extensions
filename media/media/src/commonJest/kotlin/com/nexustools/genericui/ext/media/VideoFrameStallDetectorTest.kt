package com.nexustools.genericui.ext.media

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val videoFrameStallDetectorSuite: JestSuiteNode = jestSuite("VideoFrameStallDetectorTest") {
    it("triggers Stage 1 flush then Stage 2 recreate then Exhausted when audio advances without video frames", timeoutMs = 10_000L) {
        val detector = VideoFrameStallDetector(
            stallDurationMs = 2_500L,
            minAudioAdvanceSec = 1.5,
            recoveryCooldownMs = 3_500L,
            healthyResetDurationMs = 3_000L,
            maxRecoveryAttempts = 3
        )
        detector.onPlaybackResumed(nowElapsedMs = 1_000L, currentPositionSec = 10.0)
        detector.onVideoFramePresented(nowElapsedMs = 1_100L, currentPositionSec = 10.1)

        // Healthy frames arriving
        detector.onVideoFramePresented(nowElapsedMs = 2_000L, currentPositionSec = 11.0)
        expect(
            detector.evaluate(2_200L, 11.2, isPlaying = true, isBuffering = false, hasVideoTrack = true)
        ).toBe(VideoFrameStallAction.NONE)

        // Audio advances >= 1.5s while video stops for >= 2.5s -> STAGE_1_FLUSH
        expect(
            detector.evaluate(4_600L, 13.6, isPlaying = true, isBuffering = false, hasVideoTrack = true)
        ).toBe(VideoFrameStallAction.STAGE_1_FLUSH)
        expect(detector.recoveryAttempts).toEqual(1)

        // Within cooldown -> NONE
        expect(
            detector.evaluate(6_000L, 15.0, isPlaying = true, isBuffering = false, hasVideoTrack = true)
        ).toBe(VideoFrameStallAction.NONE)

        // Cooldown expires, still stalled -> STAGE_2_RECREATE (attempts 2, 3)
        expect(
            detector.evaluate(8_200L, 17.2, isPlaying = true, isBuffering = false, hasVideoTrack = true)
        ).toBe(VideoFrameStallAction.STAGE_2_RECREATE)
        expect(
            detector.evaluate(12_000L, 21.0, isPlaying = true, isBuffering = false, hasVideoTrack = true)
        ).toBe(VideoFrameStallAction.STAGE_2_RECREATE)

        // Past maxRecoveryAttempts -> EXHAUSTED once, then NONE
        expect(
            detector.evaluate(16_000L, 25.0, isPlaying = true, isBuffering = false, hasVideoTrack = true)
        ).toBe(VideoFrameStallAction.EXHAUSTED)
        expect(
            detector.evaluate(20_000L, 29.0, isPlaying = true, isBuffering = false, hasVideoTrack = true)
        ).toBe(VideoFrameStallAction.NONE)
    }

    it("suppresses stall detection during buffering and resets recovery count after healthy playback", timeoutMs = 10_000L) {
        val detector = VideoFrameStallDetector(
            stallDurationMs = 2_500L,
            minAudioAdvanceSec = 1.5,
            recoveryCooldownMs = 3_500L,
            healthyResetDurationMs = 3_000L,
            maxRecoveryAttempts = 3
        )
        detector.onPlaybackResumed(nowElapsedMs = 0L, currentPositionSec = 0.0)
        detector.onVideoFramePresented(nowElapsedMs = 100L, currentPositionSec = 0.1)

        // Buffering suppresses action
        expect(
            detector.evaluate(3_000L, 3.0, isPlaying = true, isBuffering = true, hasVideoTrack = true)
        ).toBe(VideoFrameStallAction.NONE)

        // Trigger 1st recovery
        expect(
            detector.evaluate(3_100L, 3.1, isPlaying = true, isBuffering = false, hasVideoTrack = true)
        ).toBe(VideoFrameStallAction.STAGE_1_FLUSH)
        expect(detector.recoveryAttempts).toEqual(1)

        // Healthy frames for >= 3.0s reset recovery attempts
        detector.onVideoFramePresented(nowElapsedMs = 3_500L, currentPositionSec = 3.5)
        detector.onVideoFramePresented(nowElapsedMs = 6_600L, currentPositionSec = 6.6)
        expect(detector.recoveryAttempts).toEqual(0)
    }
}
