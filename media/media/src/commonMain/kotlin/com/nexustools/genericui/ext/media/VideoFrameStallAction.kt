package com.nexustools.genericui.ext.media

/**
 * Recovery action determined by [VideoFrameStallDetector] when audio continues advancing while
 * video frames stop presenting.
 */
enum class VideoFrameStallAction {
    NONE,
    STAGE_1_FLUSH,
    STAGE_2_RECREATE,
    EXHAUSTED
}
