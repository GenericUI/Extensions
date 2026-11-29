package com.nexustools.genericui.ext.canvas3d.remote

import com.nexustools.genericui.component.media.GLCapability
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.component.media.GLPrimitive
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class CapturingBridge3D : RemoteServerSessionBridge {
    override val sessionId: String = "c3d-test"
    override val clientCapabilities: RemoteClientCapabilitiesSnapshot = RemoteClientCapabilitiesSnapshot()
    val commands = mutableListOf<ByteArray>()
    override fun allocateComponentId(prefix: String): String = "${prefix}_1"
    override fun send(message: RemoteMessage) {}
    override fun registerEventListener(componentId: String, listener: (RemoteEventMessage) -> Unit) {}
    override fun unregisterEventListener(componentId: String) {}
    override fun emitCreateComponent(
        componentId: String,
        kind: RemoteComponentKind,
        classPrefix: String,
        htmlTag: String,
        extensionKey: String?,
        initProps: List<RemotePropEntry>
    ) {
    }
    override fun emitExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {
        commands.add(payload)
    }
}

@JestSuite
val canvas3dRemoteExtensionSuite: JestSuiteNode = jestSuite("Canvas3DRemoteExtensionTest") {

    it("installs Canvas3DRemoteExtension and encodes shader/buffer/draw GL commands") {
        Canvas3DRemoteExtension.install()
        expect(Canvas3DRemoteExtension.isInstalled()).toBe(true)

        val bridge = CapturingBridge3D()
        val gl = RemoteGLContext("c3d_1", bridge)

        val vs = gl.createShader(ShaderType.VERTEX, "void main() { gl_Position = vec4(0.0); }")
        val fs = gl.createShader(ShaderType.FRAGMENT, "void main() { gl_FragColor = vec4(1.0); }")
        val prog = gl.createProgram(vs, fs)
        gl.useProgram(prog)
        gl.enable(GLCapability.DEPTH_TEST)
        gl.clearColor(0.1f, 0.2f, 0.3f, 1.0f)
        gl.clear(setOf(GLClearBuffer.COLOR, GLClearBuffer.DEPTH))
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 3)
        gl.flush()

        expect(bridge.commands.size).toBe(1)
        expect(bridge.commands[0].size > 16).toBe(true)
    }
}
