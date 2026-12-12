package com.nexustools.genericui.ext.xr.internal

import com.nexustools.genericui.ext.xr.XrEnvironmentBlendMode
import com.nexustools.genericui.ext.xr.XrEye
import com.nexustools.genericui.ext.xr.XrFrameSnapshot
import com.nexustools.genericui.ext.xr.XrProviderSession
import com.nexustools.genericui.ext.xr.XrReferenceSpaceType
import com.nexustools.genericui.ext.xr.XrRenderState
import com.nexustools.genericui.ext.xr.XrRigidTransform
import com.nexustools.genericui.ext.xr.XrSessionMode
import com.nexustools.genericui.ext.xr.XrSessionOptions
import com.nexustools.genericui.ext.xr.XrUnsupportedException
import com.nexustools.genericui.ext.xr.XrView
import com.nexustools.genericui.ext.xr.XrViewerPose
import com.nexustools.genericui.ext.xr.XrVisibilityState
import kotlin.math.PI

/**
 * Generates honest mono inline WebXR session descriptors and projection frames when configured for
 * non-immersive `"inline"` viewport presentation without dedicated OpenXR hardware.
 */
internal object InlineXrSessionHelper {
    private val supportedFeatures = setOf("viewer", "local")

    fun createSessionDescriptor(sessionId: String, options: XrSessionOptions): XrProviderSession {
        for (req in options.requiredFeatures) {
            if (req !in supportedFeatures) {
                throw XrUnsupportedException(
                    backendName = "xr-inline",
                    message = "Required XR feature '$req' is not supported for 'inline' sessions without hardware.",
                    domErrorName = "NotSupportedError"
                )
            }
        }
        val enabled = LinkedHashSet<String>()
        enabled.add("viewer")
        for (opt in options.optionalFeatures) {
            if (opt in supportedFeatures) {
                enabled.add(opt)
            }
        }
        return XrProviderSession(
            sessionId = sessionId,
            mode = XrSessionMode.INLINE,
            environmentBlendMode = XrEnvironmentBlendMode.OPAQUE,
            visibilityState = XrVisibilityState.VISIBLE,
            enabledFeatures = enabled,
            supportedReferenceSpaces = setOf(XrReferenceSpaceType.VIEWER, XrReferenceSpaceType.LOCAL)
        )
    }

    fun stepFrame(predictedDisplayTimeMs: Double, renderState: XrRenderState): XrFrameSnapshot {
        val fovY = renderState.inlineVerticalFieldOfView ?: (PI * 0.5)
        val width = renderState.baseLayerWidth.coerceAtLeast(1)
        val height = renderState.baseLayerHeight.coerceAtLeast(1)
        val aspect = width.toDouble() / height.toDouble()
        val projection = XrView.symmetricPerspectiveMatrix(
            fovYRad = fovY,
            aspect = aspect,
            near = renderState.depthNear,
            far = renderState.depthFar
        )
        val monoView = XrView(
            eye = XrEye.NONE,
            projectionMatrix = projection,
            transform = XrRigidTransform.IDENTITY
        )
        return XrFrameSnapshot(
            predictedDisplayTimeMs = predictedDisplayTimeMs,
            viewerPose = XrViewerPose(
                transform = XrRigidTransform.IDENTITY,
                views = listOf(monoView),
                emulatedPosition = false
            )
        )
    }
}
