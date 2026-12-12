package com.nexustools.genericui.ext.xr

/**
 * Frame telemetry snapshot returned by [XrProvider.stepFrame].
 */
data class XrFrameSnapshot(
    val predictedDisplayTimeMs: Double,
    val viewerPose: XrViewerPose?,
    val inputSources: List<XrInputSource> = emptyList(),
    val visibilityState: XrVisibilityState = XrVisibilityState.VISIBLE
)
