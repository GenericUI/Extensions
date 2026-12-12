package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import java.nio.file.Files

@JestSuite
val wave9GpuProcessJvmSuite: JestSuiteNode = jestSuite("Wave9GpuProcessJvmTest") {

    it("covers KNodeGpuProcessTransport timeout, mid-flight close, and Unix socket endpoint resolution", timeoutMs = 15_000L) {
        val runtimeDir = Files.createTempDirectory("gpu-knode-w9-").toFile()
        val transport = KNodeGpuProcessTransport()
        try {
            val endpoint = "gpu-knode-w9-${System.nanoTime()}"
            val started = transport.startServer(endpoint, runtimeDir.absolutePath) { req ->
                if (req.type == "slow") {
                    delay(400L)
                }
                GpuProcessIpcMessage.ok(req.id, req.clientId)
            }
            expect(started).toBe(true)

            val ch = transport.openClientSession(endpoint, runtimeDir.absolutePath, "w9-c", timeoutMs = 3_000)
            expect(ch).toBeNotNull()

            // Timeout mid-flight triggers catch/pendingReplies.remove
            val timedOut = ch!!.sendRequest(GpuProcessIpcMessage(type = "slow", clientId = "w9-c"), timeoutMs = 40L)
            expect(timedOut.type).toEqual(GpuProcessPacketTypes.RES_ERROR)

            // Unix socket path resolution returns null cleanly when no server listens there
            val unixPath = runtimeDir.toPath().resolve("nonexistent.sock").toString()
            expect(transport.openClientSession(unixPath, runtimeDir.absolutePath, "w9-unix", timeoutMs = 200)).toBeNull()
            ch.close()
        } finally {
            transport.close()
            runtimeDir.deleteRecursively()
        }
    }
}
