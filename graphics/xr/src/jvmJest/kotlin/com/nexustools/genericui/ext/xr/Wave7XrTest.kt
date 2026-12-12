package com.nexustools.genericui.ext.xr

import com.nexustools.genericui.ext.xr.jvm.JvmOpenXrProvider
import com.nexustools.genericui.ext.xr.res.RC
import com.nexustools.genericui.ext.xr.res.Resource
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class MinimalXrProvider : XrProvider {
    override val backendId: String = "minimal-xr"
    override fun isRuntimeAvailable(): Boolean = true
    override fun probeRuntimeDetails(): XrRuntimeInfo = XrRuntimeInfo(available = true, backendId = backendId)
    override suspend fun isSessionSupported(mode: XrSessionMode): Boolean = true
    override suspend fun requestSession(mode: XrSessionMode, options: XrSessionOptions): XrProviderSession =
        XrProviderSession(sessionId = "min-sess-1", mode = mode)
    override fun stepFrame(sessionId: String, predictedDisplayTimeMs: Double, renderState: XrRenderState): XrFrameSnapshot =
        XrFrameSnapshot(predictedDisplayTimeMs = predictedDisplayTimeMs, viewerPose = null)
    override fun endSession(sessionId: String) {}
}

@JestSuite
val wave7XrSuite: JestSuiteNode = jestSuite("Wave7XrTest") {

    it("covers XrProvider defaults, XrSessionManager session teardown, enum fromWebName, model defaults, and RC/Resource", timeoutMs = 10_000L) {
        val provider = MinimalXrProvider()
        val mgr = XrSessionManager(initialProvider = provider, initialInlineFallbackEnabled = false)

        // XrProvider.requestSession default options and updateRenderState default no-op
        val directSess = provider.requestSession(XrSessionMode.INLINE)
        expect(directSess.supportedReferenceSpaces.contains(XrReferenceSpaceType.VIEWER)).toBe(true)
        provider.updateRenderState(directSess.sessionId, XrRenderState())

        // Request session via manager, exercise default XrSession.updateRenderState() and XrFrame.getViewerPose()
        val s1 = mgr.requestSession(XrSessionMode.IMMERSIVE_VR)
        s1.updateRenderState()
        val frame = mgr.stepFrame(s1.sessionId, 16.0)
        expect(frame.getViewerPose()).toBeNull()

        // setProviderOverride ends active sessions
        val replacement = MinimalXrProvider()
        mgr.setProviderOverride(replacement)
        expect(s1.isEnded).toBe(true)
        expect(mgr.activeSessions().isEmpty()).toBe(true)

        // endAllSessions ends active sessions
        val s2 = mgr.requestSession(XrSessionMode.INLINE)
        expect(mgr.activeSessions().size).toEqual(1)
        mgr.endAllSessions()
        expect(s2.isEnded).toBe(true)
        expect(mgr.activeSessions().isEmpty()).toBe(true)

        // Model defaults & enum fromWebName helpers
        val pt = XrPoint()
        val q = XrQuaternion()
        val info = XrRuntimeInfo(available = false, backendId = "test")
        expect(pt.w).toEqual(1.0)
        expect(q.w).toEqual(1.0)
        expect(info.runtimeName).toBeNull()

        expect(XrReferenceSpaceType.fromWebName("viewer")).toEqual(XrReferenceSpaceType.VIEWER)
        expect(XrReferenceSpaceType.fromWebName("unknown")).toBeNull()
        expect(XrTargetRayMode.fromWebName("tracked-pointer")).toEqual(XrTargetRayMode.TRACKED_POINTER)
        expect(XrTargetRayMode.fromWebName("unknown")).toBeNull()
        expect(XrVisibilityState.fromWebName("visible")).toEqual(XrVisibilityState.VISIBLE)
        expect(XrVisibilityState.fromWebName("unknown")).toBeNull()
        expect(XrHandedness.fromWebName("left")).toEqual(XrHandedness.LEFT)
        expect(XrHandedness.fromWebName("unknown")).toBeNull()
        expect(XrEnvironmentBlendMode.fromWebName("opaque")).toEqual(XrEnvironmentBlendMode.OPAQUE)
        expect(XrEnvironmentBlendMode.fromWebName("unknown")).toBeNull()
        expect(XrSessionMode.fromWebName("inline")).toEqual(XrSessionMode.INLINE)
        expect(XrSessionMode.fromWebName("unknown")).toBeNull()
        expect(XrEye.fromWebName("left")).toEqual(XrEye.LEFT)
        expect(XrEye.fromWebName("unknown")).toBeNull()

        // Generated RC / Resource accessors
        expect(RC.drawable === Resource.drawable).toBe(true)
        expect(RC.string === Resource.string).toBe(true)
        expect(RC.color === Resource.color).toBe(true)
        expect(RC.dimen === Resource.dimen).toBe(true)
        expect(RC.integer === Resource.integer).toBe(true)
        expect(RC.bool === Resource.bool).toBe(true)
        expect(RC.raw === Resource.raw).toBe(true)
        expect(RC.font === Resource.font).toBe(true)
        expect(RC.xml === Resource.xml).toBe(true)
        expect(RC.style === Resource.style).toBe(true)
    }

    it("covers JvmOpenXrProvider OS-branch detection for Linux, macOS, and generic OS", timeoutMs = 10_000L) {
        val origOs = System.getProperty("os.name")
        try {
            System.setProperty("os.name", "Linux")
            val linuxProvider = JvmOpenXrProvider()
            expect(linuxProvider.backendId).toEqual("jvm-linux-openxr")
            expect(linuxProvider.probeRuntimeDetails().backendId).toEqual("jvm-linux-openxr")

            System.setProperty("os.name", "Mac OS X")
            val macProvider = JvmOpenXrProvider()
            expect(macProvider.backendId).toEqual("jvm-macos-openxr")
            expect(macProvider.probeRuntimeDetails().backendId).toEqual("jvm-macos-openxr")

            System.setProperty("os.name", "FreeBSD")
            val genericProvider = JvmOpenXrProvider()
            expect(genericProvider.backendId).toEqual("jvm-generic-openxr")
            expect(genericProvider.probeRuntimeDetails().backendId).toEqual("jvm-generic-openxr")
        } finally {
            if (origOs != null) {
                System.setProperty("os.name", origOs)
            }
        }
    }
}
