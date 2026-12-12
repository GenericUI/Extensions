package com.nexustools.genericui.ext.media

/**
 * Tracks video frame presentation progress relative to the playback clock to detect and escalate
 * recovery when hardware video decoding stalls while audio keeps playing.
 */
class VideoFrameStallDetector(
    val stallDurationMs: Long = DEFAULT_STALL_DURATION_MS,
    val minAudioAdvanceSec: Double = DEFAULT_MIN_AUDIO_ADVANCE_SEC,
    val recoveryCooldownMs: Long = DEFAULT_RECOVERY_COOLDOWN_MS,
    val healthyResetDurationMs: Long = DEFAULT_HEALTHY_RESET_DURATION_MS,
    val maxRecoveryAttempts: Int = DEFAULT_MAX_RECOVERY_ATTEMPTS
) {
    private var lastFrameElapsedMs: Long = -1L
    private var lastFramePositionSec: Double = 0.0
    private var activeGraceStartMs: Long = -1L
    private var lastRecoveryElapsedMs: Long = -1L
    private var recoveryAttemptsBacking: Int = 0
    private var continuousHealthyStartMs: Long = -1L
    private var exhaustedNotified: Boolean = false

    val recoveryAttempts: Int
        get() = recoveryAttemptsBacking

    fun reset() {
        lastFrameElapsedMs = -1L
        lastFramePositionSec = 0.0
        activeGraceStartMs = -1L
        lastRecoveryElapsedMs = -1L
        recoveryAttemptsBacking = 0
        continuousHealthyStartMs = -1L
        exhaustedNotified = false
    }

    fun onPlaybackPaused() {
        activeGraceStartMs = -1L
        continuousHealthyStartMs = -1L
    }

    fun onPlaybackResumed(nowElapsedMs: Long, currentPositionSec: Double) {
        activeGraceStartMs = nowElapsedMs
        if (lastFrameElapsedMs < 0L) {
            lastFrameElapsedMs = nowElapsedMs
            lastFramePositionSec = currentPositionSec
        }
    }

    fun onVideoFramePresented(nowElapsedMs: Long, currentPositionSec: Double) {
        lastFrameElapsedMs = nowElapsedMs
        lastFramePositionSec = currentPositionSec
        exhaustedNotified = false
        if (recoveryAttemptsBacking > 0) {
            val start = continuousHealthyStartMs
            if (start < 0L) {
                continuousHealthyStartMs = nowElapsedMs
            } else if ((nowElapsedMs - start) >= healthyResetDurationMs) {
                recoveryAttemptsBacking = 0
                continuousHealthyStartMs = -1L
            }
        }
    }

    fun evaluate(
        nowElapsedMs: Long,
        currentPositionSec: Double,
        isPlaying: Boolean,
        isBuffering: Boolean,
        hasVideoTrack: Boolean
    ): VideoFrameStallAction {
        if (!isPlaying || isBuffering || !hasVideoTrack) {
            return VideoFrameStallAction.NONE
        }
        val graceStart = activeGraceStartMs
        if (graceStart < 0L) {
            activeGraceStartMs = nowElapsedMs
            if (lastFrameElapsedMs < 0L) {
                lastFrameElapsedMs = nowElapsedMs
                lastFramePositionSec = currentPositionSec
            }
            return VideoFrameStallAction.NONE
        }
        if ((nowElapsedMs - graceStart) < stallDurationMs) {
            return VideoFrameStallAction.NONE
        }
        if (lastFrameElapsedMs < 0L) {
            lastFrameElapsedMs = nowElapsedMs
            lastFramePositionSec = currentPositionSec
            return VideoFrameStallAction.NONE
        }
        val frameGapMs = nowElapsedMs - lastFrameElapsedMs
        val posAdvanceSec = currentPositionSec - lastFramePositionSec
        if (frameGapMs < stallDurationMs || posAdvanceSec < minAudioAdvanceSec) {
            return VideoFrameStallAction.NONE
        }
        val lastRec = lastRecoveryElapsedMs
        if (lastRec >= 0L && (nowElapsedMs - lastRec) < recoveryCooldownMs) {
            return VideoFrameStallAction.NONE
        }
        if (recoveryAttemptsBacking >= maxRecoveryAttempts) {
            if (exhaustedNotified) {
                return VideoFrameStallAction.NONE
            }
            exhaustedNotified = true
            return VideoFrameStallAction.EXHAUSTED
        }
        recoveryAttemptsBacking += 1
        lastRecoveryElapsedMs = nowElapsedMs
        continuousHealthyStartMs = -1L
        return if (recoveryAttemptsBacking == 1) {
            VideoFrameStallAction.STAGE_1_FLUSH
        } else {
            VideoFrameStallAction.STAGE_2_RECREATE
        }
    }

    companion object {
        const val DEFAULT_STALL_DURATION_MS: Long = 2_500L
        const val DEFAULT_MIN_AUDIO_ADVANCE_SEC: Double = 1.5
        const val DEFAULT_RECOVERY_COOLDOWN_MS: Long = 3_500L
        const val DEFAULT_HEALTHY_RESET_DURATION_MS: Long = 3_000L
        const val DEFAULT_MAX_RECOVERY_ATTEMPTS: Int = 3
    }
}
