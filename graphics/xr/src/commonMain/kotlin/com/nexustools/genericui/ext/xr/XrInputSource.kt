package com.nexustools.genericui.ext.xr

/**
 * Tracked controller, gaze, or hand input source (`XRInputSource`).
 */
data class XrInputSource(
    val id: String,
    val handedness: XrHandedness = XrHandedness.NONE,
    val targetRayMode: XrTargetRayMode = XrTargetRayMode.GAZE,
    val profiles: List<String> = emptyList(),
    val targetRayPose: XrPose? = null,
    val gripPose: XrPose? = null,
    val selectPressed: Boolean = false,
    val squeezePressed: Boolean = false
)
