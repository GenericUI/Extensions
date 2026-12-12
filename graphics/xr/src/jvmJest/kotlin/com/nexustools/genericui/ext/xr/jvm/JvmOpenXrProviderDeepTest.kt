package com.nexustools.genericui.ext.xr.jvm

import com.nexustools.genericui.ext.xr.XrRenderState
import com.nexustools.genericui.ext.xr.XrSessionMode
import com.nexustools.genericui.ext.xr.XrSessionOptions
import com.nexustools.genericui.ext.xr.XrUnsupportedException
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val jvmOpenXrProviderDeepSuite: JestSuiteNode = jestSuite("JvmOpenXrProviderDeepTest") {

    it("covers JvmOpenXrProvider runtime probing, mode support checks, and InvalidStateError/NotSupportedError guards", timeoutMs = 15_000L) {
        val provider = JvmOpenXrProvider()
        expect(provider.backendId.startsWith("jvm-")).toBe(true)

        val info = provider.probeRuntimeDetails()
        expect(provider.isRuntimeAvailable()).toEqual(info.available)
        expect(info.backendId).toEqual(provider.backendId)

        expect(provider.isSessionSupported(XrSessionMode.INLINE)).toBe(false)
        expect(provider.isSessionSupported(XrSessionMode.IMMERSIVE_AR)).toBe(false)
        expect(provider.isSessionSupported(XrSessionMode.IMMERSIVE_VR)).toEqual(info.available)

        var reqErr: XrUnsupportedException? = null
        try {
            provider.requestSession(XrSessionMode.IMMERSIVE_VR, XrSessionOptions())
        } catch (e: XrUnsupportedException) {
            reqErr = e
        }
        expect(reqErr?.domErrorName).toEqual("NotSupportedError")

        var stepErr: XrUnsupportedException? = null
        try {
            provider.stepFrame("missing-xr-sess", 16.0, XrRenderState())
        } catch (e: XrUnsupportedException) {
            stepErr = e
        }
        expect(stepErr?.domErrorName).toEqual("InvalidStateError")

        provider.endSession("missing-xr-sess")
    }
}
