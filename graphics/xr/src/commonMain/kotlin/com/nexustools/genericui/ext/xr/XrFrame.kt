package com.nexustools.genericui.ext.xr

/**
 * Per-frame XR timing and pose query object (`XRFrame`).
 */
class XrFrame(
    val session: XrSession,
    val predictedDisplayTimeMs: Double,
    private val snapshot: XrFrameSnapshot
) {
    val inputSources: List<XrInputSource>
        get() = snapshot.inputSources

    /**
     * Resolves the viewer head pose and per-eye views relative to [referenceSpace].
     */
    fun getViewerPose(referenceSpace: XrReferenceSpace): XrViewerPose? {
        val rawViewer = snapshot.viewerPose ?: return null
        val refTransform = resolveSpaceTransform(referenceSpace, rawViewer.transform)
        val refInv = refTransform.inverse()
        val poseInRef = refInv.multiply(rawViewer.transform)
        val viewsInRef = rawViewer.views.map { view ->
            XrView(
                eye = view.eye,
                projectionMatrix = view.projectionMatrix,
                transform = refInv.multiply(view.transform),
                recommendedViewportScale = view.recommendedViewportScale
            )
        }
        return XrViewerPose(
            transform = poseInRef,
            views = viewsInRef,
            emulatedPosition = rawViewer.emulatedPosition,
            linearVelocity = rawViewer.linearVelocity,
            angularVelocity = rawViewer.angularVelocity
        )
    }

    /**
     * Convenience overload resolving the viewer pose in [type] with optional [originOffset].
     */
    fun getViewerPose(
        type: XrReferenceSpaceType = XrReferenceSpaceType.LOCAL,
        originOffset: XrRigidTransform = XrRigidTransform.IDENTITY
    ): XrViewerPose? = getViewerPose(XrReferenceSpace(type = type, originOffset = originOffset))

    /**
     * Expresses [spaceTransform] relative to [baseSpace].
     */
    fun getPose(
        spaceTransform: XrRigidTransform,
        baseSpace: XrReferenceSpace
    ): XrPose {
        val rawViewerTransform = snapshot.viewerPose?.transform ?: XrRigidTransform.IDENTITY
        val baseTransform = resolveSpaceTransform(baseSpace, rawViewerTransform)
        return XrPose(transform = baseTransform.inverse().multiply(spaceTransform))
    }

    /**
     * Expresses [pose] relative to [baseSpace], returning `null` if [pose] is `null`.
     */
    fun getPose(
        pose: XrPose?,
        baseSpace: XrReferenceSpace
    ): XrPose? {
        if (pose == null) return null
        val rawViewerTransform = snapshot.viewerPose?.transform ?: XrRigidTransform.IDENTITY
        val baseTransform = resolveSpaceTransform(baseSpace, rawViewerTransform)
        return XrPose(
            transform = baseTransform.inverse().multiply(pose.transform),
            emulatedPosition = pose.emulatedPosition,
            linearVelocity = pose.linearVelocity,
            angularVelocity = pose.angularVelocity
        )
    }

    private fun resolveSpaceTransform(
        space: XrReferenceSpace,
        viewerTransform: XrRigidTransform
    ): XrRigidTransform = when (space.type) {
        XrReferenceSpaceType.VIEWER -> viewerTransform.multiply(space.originOffset)
        XrReferenceSpaceType.LOCAL,
        XrReferenceSpaceType.LOCAL_FLOOR,
        XrReferenceSpaceType.BOUNDED_FLOOR,
        XrReferenceSpaceType.UNBOUNDED -> space.originOffset
    }
}
