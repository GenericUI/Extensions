package com.nexustools.genericui.ext.xr

import com.nexustools.genericui.ext.xr.internal.OpenXrManifestParser
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI
import kotlin.math.abs

private class DeepFakeXrProvider : XrProvider {
    override val backendId: String = "deep-fake-xr"

    override fun isRuntimeAvailable(): Boolean = true

    override fun probeRuntimeDetails(): XrRuntimeInfo = XrRuntimeInfo(
        available = true,
        backendId = backendId,
        runtimeName = "DeepFakeOpenXR",
        reason = "Active"
    )

    override suspend fun isSessionSupported(mode: XrSessionMode): Boolean =
        mode == XrSessionMode.IMMERSIVE_VR

    override suspend fun requestSession(mode: XrSessionMode, options: XrSessionOptions): XrProviderSession =
        XrProviderSession(
            sessionId = "deep-xr-1",
            mode = mode,
            environmentBlendMode = XrEnvironmentBlendMode.OPAQUE,
            visibilityState = XrVisibilityState.VISIBLE,
            enabledFeatures = setOf("viewer", "local"),
            supportedReferenceSpaces = setOf(XrReferenceSpaceType.VIEWER, XrReferenceSpaceType.LOCAL)
        )

    override fun stepFrame(sessionId: String, predictedDisplayTimeMs: Double, renderState: XrRenderState): XrFrameSnapshot =
        XrFrameSnapshot(
            predictedDisplayTimeMs = predictedDisplayTimeMs,
            viewerPose = XrViewerPose(
                transform = XrRigidTransform(XrPoint(1.0, 2.0, 3.0, 1.0)),
                views = listOf(
                    XrView(
                        eye = XrEye.LEFT,
                        projectionMatrix = XrView.symmetricPerspectiveMatrix(PI * 0.5, 1.0, 0.1, 100.0)
                    )
                )
            ),
            inputSources = listOf(
                XrInputSource(
                    id = "ctrl-left",
                    handedness = XrHandedness.LEFT,
                    targetRayMode = XrTargetRayMode.TRACKED_POINTER,
                    targetRayPose = XrPose(XrRigidTransform(XrPoint(0.2, 1.0, -0.5, 1.0)))
                )
            ),
            visibilityState = XrVisibilityState.VISIBLE_BLURRED
        )

    override fun updateRenderState(sessionId: String, renderState: XrRenderState) {}
    override fun endSession(sessionId: String) {}
}

@JestSuite
val xrDeepCoverageSuite: JestSuiteNode = jestSuite("XrDeepCoverageTest") {

    beforeEach {
        XrExtension.endAllSessions()
        XrExtension.resetProvider()
        XrExtension.manager.setInlineFallbackEnabled(false)
    }

    afterEach {
        XrExtension.endAllSessions()
        XrExtension.resetProvider()
        XrExtension.manager.setInlineFallbackEnabled(false)
    }

    it("covers XrRigidTransform.fromMatrix branches, XrView projections/equality, XrPose/XrViewerPose/XrViewport, and OpenXrManifestParser", timeoutMs = 15_000L) {
        // 180 deg rotation around X (m00=1, m11=-1, m22=-1 -> m00 > m11 && m00 > m22 branch)
        val rotX180 = XrRigidTransform(XrPoint(1.0, 2.0, 3.0, 1.0), XrQuaternion(1.0, 0.0, 0.0, 0.0))
        val fromX = XrRigidTransform.fromMatrix(rotX180.matrix)
        expect(abs(abs(fromX.orientation.x) - 1.0) < 1e-4).toBe(true)

        // 180 deg rotation around Y (m00=-1, m11=1, m22=-1 -> m11 > m22 branch)
        val rotY180 = XrRigidTransform(XrPoint(0.0, 0.0, 0.0, 1.0), XrQuaternion(0.0, 1.0, 0.0, 0.0))
        val fromY = XrRigidTransform.fromMatrix(rotY180.matrix)
        expect(abs(abs(fromY.orientation.y) - 1.0) < 1e-4).toBe(true)

        // 180 deg rotation around Z (m00=-1, m11=-1, m22=1 -> else branch)
        val rotZ180 = XrRigidTransform(XrPoint(0.0, 0.0, 0.0, 1.0), XrQuaternion(0.0, 0.0, 1.0, 0.0))
        val fromZ = XrRigidTransform.fromMatrix(rotZ180.matrix)
        expect(abs(abs(fromZ.orientation.z) - 1.0) < 1e-4).toBe(true)

        // RigidTransform equals/hashCode/toString
        expect(rotX180 == rotX180).toBe(true)
        expect(rotX180.equals("not-tf")).toBe(false)
        expect(rotX180 == rotY180).toBe(false)
        expect(rotX180.hashCode() != rotY180.hashCode()).toBe(true)
        expect(rotX180.toString().contains("XrRigidTransform")).toBe(true)

        // XrView symmetric infinite far + asymmetric finite/infinite + equals/hashCode
        val symInf = XrView.symmetricPerspectiveMatrix(PI * 0.5, 1.5, 0.1, Double.POSITIVE_INFINITY)
        expect(symInf[10]).toEqual(-1.0f)
        val asymFin = XrView.asymmetricPerspectiveMatrix(-0.5, 0.5, -0.4, 0.4, 0.1, 100.0)
        expect(asymFin.size).toEqual(16)
        val asymInf = XrView.asymmetricPerspectiveMatrix(-0.5, 0.5, -0.4, 0.4, 0.1, Double.POSITIVE_INFINITY)
        expect(asymInf[10]).toEqual(-1.0f)

        val v1 = XrView(XrEye.LEFT, asymFin, rotX180, 1.0)
        val v2 = XrView(XrEye.LEFT, asymFin, rotX180, 1.0)
        val v3 = XrView(XrEye.RIGHT, asymInf, rotY180, null)
        expect(v1 == v1).toBe(true)
        expect(v1.equals("other")).toBe(false)
        expect(v1 == v2).toBe(true)
        expect(v1 == v3).toBe(false)
        expect(v1.hashCode()).toEqual(v2.hashCode())
        expect(v3.hashCode() != 0).toBe(true)

        // XrPose, XrViewerPose, XrViewport
        val p1 = XrPose(rotX180, emulatedPosition = true, linearVelocity = XrPoint(1.0, 0.0, 0.0, 0.0))
        val p2 = XrPose(rotX180, emulatedPosition = true, linearVelocity = XrPoint(1.0, 0.0, 0.0, 0.0))
        expect(p1 == p1).toBe(true)
        expect(p1.equals("nope")).toBe(false)
        expect(p1 == p2).toBe(true)
        expect(p1.hashCode()).toEqual(p2.hashCode())

        val vp1 = XrViewerPose(rotX180, listOf(v1), emulatedPosition = false)
        val vp2 = XrViewerPose(rotX180, listOf(v2), emulatedPosition = false)
        expect(vp1 == vp1).toBe(true)
        expect(vp1.equals(p1)).toBe(false)
        expect(vp1 == vp2).toBe(true)
        expect(vp1.hashCode()).toEqual(vp2.hashCode())

        val viewport = XrViewport(0, 0, 1024, 768)
        expect(viewport.width).toEqual(1024)
        expect(viewport.height).toEqual(768)

        // OpenXrManifestParser escape sequences
        val parsed = OpenXrManifestParser.parse(
            """{"runtime":{"name":"Test\\Runtime\"A\/\n\r\t\z","library_path":"C:\\xr\\loader.dll"}}"""
        )
        expect(parsed.runtimeName!!.contains("Test\\Runtime\"A/")).toBe(true)
        expect(parsed.libraryPath).toEqual("C:\\xr\\loader.dll")
    }

    it("covers XrSessionManager listeners, stepFrame/endSession, XrSession error guards, XrFrame overloads, and InlineXrSessionHelper errors", timeoutMs = 15_000L) {
        val mgr = XrSessionManager()
        var deviceChanges = 0
        val listener: () -> Unit = { deviceChanges++ }
        mgr.addDeviceChangeListener(listener)
        mgr.addDeviceChangeListener(listener)

        expect(mgr.hasProviderOverride()).toBe(false)
        expect(mgr.isInlineFallbackEnabled()).toBe(false)
        mgr.setInlineFallbackEnabled(true)
        expect(mgr.isInlineFallbackEnabled()).toBe(true)

        // Unsupported required feature on inline fallback throws NotSupportedError
        var inlineErr: XrUnsupportedException? = null
        try {
            mgr.requestSession(XrSessionMode.INLINE, XrSessionOptions(requiredFeatures = listOf("hand-tracking")))
        } catch (e: XrUnsupportedException) {
            inlineErr = e
        }
        expect(inlineErr?.domErrorName).toEqual("NotSupportedError")

        // Inline session with optional feature hits optional branch
        val inlineSess = mgr.requestSession(XrSessionMode.INLINE, XrSessionOptions(optionalFeatures = listOf("local", "unknown-feat")))
        expect("local" in inlineSess.enabledFeatures).toBe(true)
        inlineSess.endSync()

        mgr.setProviderOverride(DeepFakeXrProvider())
        expect(mgr.hasProviderOverride()).toBe(true)
        expect(deviceChanges).toEqual(1)

        val sess = mgr.requestSession(XrSessionMode.IMMERSIVE_VR)
        expect(mgr.getSession(sess.sessionId)).toBe(sess)
        expect(sess.visibilityState).toEqual(XrVisibilityState.VISIBLE)
        expect(sess.renderState.depthNear).toEqual(0.1)

        // Step frame via manager and verify XrFrame convenience overloads
        val frame = mgr.stepFrame(sess.sessionId, 16.0)
        expect(sess.visibilityState).toEqual(XrVisibilityState.VISIBLE_BLURRED)
        expect(frame.inputSources.size).toEqual(1)
        expect(frame.getViewerPose(XrReferenceSpaceType.LOCAL)).toBeNotNull()
        val localSpace = sess.requestReferenceSpaceSync(XrReferenceSpaceType.LOCAL)
        expect(frame.getPose(XrRigidTransform.IDENTITY, localSpace)).toBeNotNull()
        expect(frame.getPose(null as XrPose?, localSpace)).toBeNull()

        // Unsupported reference space -> NotSupportedError
        var refErr: XrUnsupportedException? = null
        try {
            sess.requestReferenceSpaceSync(XrReferenceSpaceType.UNBOUNDED)
        } catch (e: XrUnsupportedException) {
            refErr = e
        }
        expect(refErr?.domErrorName).toEqual("NotSupportedError")

        // removeEndListener & endSession
        var removedCalled = false
        val endCb: (XrSession) -> Unit = { removedCalled = true }
        sess.addEndListener(endCb)
        sess.removeEndListener(endCb)
        expect(mgr.endSession(sess.sessionId)).toBe(true)
        expect(mgr.endSession("missing-id")).toBe(false)
        expect(removedCalled).toBe(false)
        sess.endSync() // idempotent when already ended

        // Ended session guards
        var endedUpdateErr: XrUnsupportedException? = null
        try {
            sess.updateRenderState(depthNear = 0.2)
        } catch (e: XrUnsupportedException) {
            endedUpdateErr = e
        }
        expect(endedUpdateErr?.domErrorName).toEqual("InvalidStateError")

        var endedRefErr: XrUnsupportedException? = null
        try {
            sess.requestReferenceSpaceSync(XrReferenceSpaceType.LOCAL)
        } catch (e: XrUnsupportedException) {
            endedRefErr = e
        }
        expect(endedRefErr?.domErrorName).toEqual("InvalidStateError")

        var endedStepErr: XrUnsupportedException? = null
        try {
            sess.stepFrame(32.0)
        } catch (e: XrUnsupportedException) {
            endedStepErr = e
        }
        expect(endedStepErr?.domErrorName).toEqual("InvalidStateError")

        var missingStepErr: XrUnsupportedException? = null
        try {
            mgr.stepFrame("no-such-session", 0.0)
        } catch (e: XrUnsupportedException) {
            missingStepErr = e
        }
        expect(missingStepErr?.domErrorName).toEqual("InvalidStateError")

        mgr.removeDeviceChangeListener(listener)
        mgr.endAllSessions()
        mgr.resetProvider()
    }
}
