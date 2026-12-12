package com.nexustools.genericui.ext.xr

import com.nexustools.genericui.ext.xr.internal.OpenXrManifestParser
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private class SyntheticTestXrProvider(
    private val supportedModes: Set<XrSessionMode> = setOf(XrSessionMode.INLINE, XrSessionMode.IMMERSIVE_VR)
) : XrProvider {
    override val backendId: String = "test-synthetic-xr"

    val endedSessionIds = ArrayList<String>()
    val updatedRenderStates = ArrayList<XrRenderState>()
    var frameStepCount: Int = 0
    private var nextId: Int = 1

    override fun isRuntimeAvailable(): Boolean = supportedModes.isNotEmpty()

    override fun probeRuntimeDetails(): XrRuntimeInfo = XrRuntimeInfo(
        available = isRuntimeAvailable(),
        backendId = backendId,
        runtimeName = "SyntheticTestOpenXR",
        reason = if (isRuntimeAvailable()) "Test XR runtime active." else "No modes supported."
    )

    override suspend fun isSessionSupported(mode: XrSessionMode): Boolean = mode in supportedModes

    override suspend fun requestSession(
        mode: XrSessionMode,
        options: XrSessionOptions
    ): XrProviderSession {
        if (mode !in supportedModes) {
            throw XrUnsupportedException(
                backendName = backendId,
                message = "Test XR mode '${mode.webName}' is unsupported.",
                domErrorName = "NotSupportedError"
            )
        }
        val supportedFeatures = setOf("viewer", "local", "local-floor", "bounded-floor", "hand-tracking")
        for (req in options.requiredFeatures) {
            if (req !in supportedFeatures) {
                throw XrUnsupportedException(
                    backendName = backendId,
                    message = "Required feature '$req' is not supported.",
                    domErrorName = "NotSupportedError"
                )
            }
        }
        val enabled = LinkedHashSet<String>().apply {
            add("viewer")
            add("local")
            addAll(options.requiredFeatures)
            for (opt in options.optionalFeatures) {
                if (opt in supportedFeatures) add(opt)
            }
        }
        return XrProviderSession(
            sessionId = "test-xr-${nextId++}",
            mode = mode,
            environmentBlendMode = if (mode == XrSessionMode.IMMERSIVE_AR) {
                XrEnvironmentBlendMode.ALPHA_BLEND
            } else {
                XrEnvironmentBlendMode.OPAQUE
            },
            visibilityState = XrVisibilityState.VISIBLE,
            enabledFeatures = enabled,
            supportedReferenceSpaces = setOf(
                XrReferenceSpaceType.VIEWER,
                XrReferenceSpaceType.LOCAL,
                XrReferenceSpaceType.LOCAL_FLOOR,
                XrReferenceSpaceType.BOUNDED_FLOOR
            ),
            boundsGeometry = listOf(
                XrPoint(-1.5, 0.0, -1.5, 1.0),
                XrPoint(1.5, 0.0, -1.5, 1.0),
                XrPoint(1.5, 0.0, 1.5, 1.0),
                XrPoint(-1.5, 0.0, 1.5, 1.0)
            )
        )
    }

    override fun stepFrame(
        sessionId: String,
        predictedDisplayTimeMs: Double,
        renderState: XrRenderState
    ): XrFrameSnapshot {
        frameStepCount++
        val headTransform = XrRigidTransform(
            position = XrPoint(0.25, 1.65, -0.5, 1.0),
            orientation = XrQuaternion(0.0, 0.0, 0.0, 1.0)
        )
        val aspect = (renderState.baseLayerWidth.coerceAtLeast(1).toDouble() * 0.5) /
            renderState.baseLayerHeight.coerceAtLeast(1).toDouble()
        val proj = XrView.symmetricPerspectiveMatrix(
            fovYRad = PI * 0.5,
            aspect = aspect,
            near = renderState.depthNear,
            far = renderState.depthFar
        )
        val leftView = XrView(
            eye = XrEye.LEFT,
            projectionMatrix = proj,
            transform = XrRigidTransform(position = XrPoint(0.218, 1.65, -0.5, 1.0)),
            recommendedViewportScale = 1.0
        )
        val rightView = XrView(
            eye = XrEye.RIGHT,
            projectionMatrix = proj,
            transform = XrRigidTransform(position = XrPoint(0.282, 1.65, -0.5, 1.0)),
            recommendedViewportScale = 1.0
        )
        val controller = XrInputSource(
            id = "ctrl-right",
            handedness = XrHandedness.RIGHT,
            targetRayMode = XrTargetRayMode.TRACKED_POINTER,
            profiles = listOf("oculus-touch-v3", "generic-trigger-squeeze-thumbstick"),
            targetRayPose = XrPose(
                transform = XrRigidTransform(position = XrPoint(0.45, 1.2, -0.8, 1.0))
            ),
            gripPose = XrPose(
                transform = XrRigidTransform(position = XrPoint(0.45, 1.15, -0.75, 1.0))
            ),
            selectPressed = true
        )
        return XrFrameSnapshot(
            predictedDisplayTimeMs = predictedDisplayTimeMs,
            viewerPose = XrViewerPose(
                transform = headTransform,
                views = listOf(leftView, rightView),
                emulatedPosition = false
            ),
            inputSources = listOf(controller),
            visibilityState = XrVisibilityState.VISIBLE
        )
    }

    override fun updateRenderState(sessionId: String, renderState: XrRenderState) {
        updatedRenderStates.add(renderState)
    }

    override fun endSession(sessionId: String) {
        endedSessionIds.add(sessionId)
    }
}

private fun assertNear(actual: Double, expected: Double, eps: Double = 1e-5) {
    if (abs(actual - expected) > eps) {
        throw AssertionError("Expected $actual to be within $eps of $expected")
    }
}

@JestSuite
val xrExtensionSuite: JestSuiteNode = jestSuite("XrExtensionTest") {

    beforeEach {
        XrExtension.manager.setInlineFallbackEnabled(false)
        XrExtension.resetProvider()
        XrExtension.endAllSessions()
    }

    afterEach {
        XrExtension.endAllSessions()
        XrExtension.resetProvider()
        XrExtension.manager.setInlineFallbackEnabled(false)
    }

    it("probes host OpenXR runtime honestly and rejects unsupported immersive-vr with NotSupportedError", timeoutMs = 15_000L) {
        val defaultProv = XrProviderFactory.createDefaultProvider()
        expect(defaultProv.backendId.isNotBlank()).toBe(true)

        val info = XrExtension.probeRuntime()
        expect(info.backendId).toEqual(defaultProv.backendId)

        val vrSupported = XrExtension.isSessionSupported(XrSessionMode.IMMERSIVE_VR)
        if (!info.available) {
            expect(vrSupported).toBe(false)
            var thrown: XrUnsupportedException? = null
            try {
                XrExtension.requestSession(XrSessionMode.IMMERSIVE_VR)
            } catch (ex: XrUnsupportedException) {
                thrown = ex
            }
            expect(thrown).toBeNotNull()
            expect(thrown!!.domErrorName).toEqual("NotSupportedError")
        } else {
            expect(vrSupported).toBe(true)
        }

        // OpenXR active_runtime.json manifest parsing
        val parsed = OpenXrManifestParser.parse(
            """
            {
              "file_format_version": "1.0.0",
              "runtime": {
                "name": "Monado",
                "library_path": "/usr/lib/libopenxr_monado.so"
              }
            }
            """.trimIndent()
        )
        expect(parsed.runtimeName).toEqual("Monado")
        expect(parsed.libraryPath).toEqual("/usr/lib/libopenxr_monado.so")
    }

    it("computes accurate XrRigidTransform 4x4 matrices, inverses, compositions, and projections", timeoutMs = 15_000L) {
        val halfAngle = PI * 0.25 // 90 deg CCW around +Z
        val qZ90 = XrQuaternion(0.0, 0.0, sin(halfAngle), cos(halfAngle))
        val tf = XrRigidTransform(
            position = XrPoint(2.0, 3.0, 4.0, 1.0),
            orientation = qZ90
        )

        val m = tf.matrix
        expect(m.size).toEqual(16)
        assertNear(m[0].toDouble(), 0.0)
        assertNear(m[1].toDouble(), 1.0)
        assertNear(m[4].toDouble(), -1.0)
        assertNear(m[5].toDouble(), 0.0)
        assertNear(m[10].toDouble(), 1.0)
        assertNear(m[12].toDouble(), 2.0)
        assertNear(m[13].toDouble(), 3.0)
        assertNear(m[14].toDouble(), 4.0)
        assertNear(m[15].toDouble(), 1.0)

        // Transforming (1, 0, 0) rotated 90 deg around Z -> (0, 1, 0), plus (2, 3, 4) -> (2, 4, 4)
        val pOut = tf.transformPoint(XrPoint(1.0, 0.0, 0.0, 1.0))
        assertNear(pOut.x, 2.0)
        assertNear(pOut.y, 4.0)
        assertNear(pOut.z, 4.0)
        assertNear(pOut.w, 1.0)

        // Inverse round-trips to identity
        val inv = tf.inverse()
        val composed = tf.multiply(inv)
        assertNear(composed.position.x, 0.0)
        assertNear(composed.position.y, 0.0)
        assertNear(composed.position.z, 0.0)
        assertNear(composed.orientation.x, 0.0)
        assertNear(composed.orientation.y, 0.0)
        assertNear(composed.orientation.z, 0.0)
        assertNear(abs(composed.orientation.w), 1.0)

        val pRoundTrip = inv.transformPoint(pOut)
        assertNear(pRoundTrip.x, 1.0)
        assertNear(pRoundTrip.y, 0.0)
        assertNear(pRoundTrip.z, 0.0)

        // fromMatrix round-trip
        val reconstructed = XrRigidTransform.fromMatrix(m)
        assertNear(reconstructed.position.x, 2.0)
        assertNear(reconstructed.position.y, 3.0)
        assertNear(reconstructed.position.z, 4.0)
        assertNear(reconstructed.orientation.z, sin(halfAngle))
        assertNear(reconstructed.orientation.w, cos(halfAngle))

        // Symmetric perspective projection sanity check
        val proj = XrView.symmetricPerspectiveMatrix(fovYRad = PI * 0.5, aspect = 1.0, near = 0.1, far = 100.0)
        assertNear(proj[0].toDouble(), 1.0)
        assertNear(proj[5].toDouble(), 1.0)
        assertNear(proj[11].toDouble(), -1.0)
    }

    it("executes full XRSession lifecycle via setProviderOverride and inline fallback", timeoutMs = 15_000L) {
        val testProvider = SyntheticTestXrProvider()
        XrExtension.setProviderOverride(testProvider)

        expect(XrExtension.isSessionSupported(XrSessionMode.IMMERSIVE_VR)).toBe(true)
        expect(XrExtension.isSessionSupported(XrSessionMode.IMMERSIVE_AR)).toBe(false)

        val session = XrExtension.requestSession(
            mode = XrSessionMode.IMMERSIVE_VR,
            options = XrSessionOptions(
                requiredFeatures = listOf("local-floor"),
                optionalFeatures = listOf("bounded-floor", "unsupported-feature")
            )
        )
        expect(session.mode).toEqual(XrSessionMode.IMMERSIVE_VR)
        expect(session.isEnded).toBe(false)
        expect("local-floor" in session.enabledFeatures).toBe(true)
        expect("unsupported-feature" in session.enabledFeatures).toBe(false)

        session.updateRenderState(depthNear = 0.05, depthFar = 500.0, baseLayerWidth = 2048, baseLayerHeight = 1024)
        expect(testProvider.updatedRenderStates.size).toEqual(1)

        val localSpace = session.requestReferenceSpace(XrReferenceSpaceType.LOCAL)
        val viewerSpace = session.requestReferenceSpace(XrReferenceSpaceType.VIEWER)
        val boundedSpace = session.requestReferenceSpace(XrReferenceSpaceType.BOUNDED_FLOOR)
        expect(boundedSpace.boundsGeometry.size).toEqual(4)

        val offsetLocal = localSpace.getOffsetReferenceSpace(
            XrRigidTransform(position = XrPoint(0.25, 0.0, 0.0, 1.0))
        )

        val frame = session.stepFrame(16.67)
        expect(testProvider.frameStepCount).toEqual(1)
        expect(session.inputSources.size).toEqual(1)
        expect(session.inputSources[0].handedness).toEqual(XrHandedness.RIGHT)

        val localViewer = frame.getViewerPose(localSpace)
        expect(localViewer).toBeNotNull()
        assertNear(localViewer!!.transform.position.x, 0.25)
        assertNear(localViewer.transform.position.y, 1.65)
        expect(localViewer.views.size).toEqual(2)
        expect(localViewer.views[0].eye).toEqual(XrEye.LEFT)
        expect(localViewer.views[1].eye).toEqual(XrEye.RIGHT)

        // Viewer space centers head at origin (0,0,0)
        val selfViewer = frame.getViewerPose(viewerSpace)
        expect(selfViewer).toBeNotNull()
        assertNear(selfViewer!!.transform.position.x, 0.0)
        assertNear(selfViewer.transform.position.y, 0.0)
        assertNear(selfViewer.transform.position.z, 0.0)

        // Offset reference space shifts local X by -0.25 -> 0.0
        val offsetViewer = frame.getViewerPose(offsetLocal)
        expect(offsetViewer).toBeNotNull()
        assertNear(offsetViewer!!.transform.position.x, 0.0)

        val rayPose = frame.getPose(session.inputSources[0].targetRayPose, localSpace)
        expect(rayPose).toBeNotNull()
        assertNear(rayPose!!.transform.position.x, 0.45)

        var endNotified = false
        session.addEndListener { endNotified = true }
        session.end()
        expect(session.isEnded).toBe(true)
        expect(endNotified).toBe(true)
        expect(testProvider.endedSessionIds).toEqual(listOf(session.sessionId))

        // Inline fallback works cleanly when explicitly enabled without provider override
        XrExtension.resetProvider()
        XrExtension.manager.setInlineFallbackEnabled(true)
        expect(XrExtension.isSessionSupported(XrSessionMode.INLINE)).toBe(true)
        val inlineSession = XrExtension.requestSession(XrSessionMode.INLINE)
        val inlineRef = inlineSession.requestReferenceSpace(XrReferenceSpaceType.VIEWER)
        val inlineFrame = inlineSession.stepFrame(33.33)
        val inlinePose = inlineFrame.getViewerPose(inlineRef)
        expect(inlinePose).toBeNotNull()
        expect(inlinePose!!.views.size).toEqual(1)
        expect(inlinePose.views[0].eye).toEqual(XrEye.NONE)
        inlineSession.end()
        expect(inlineSession.isEnded).toBe(true)
    }
}
