@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.exception.GenericUiException
import com.nexustools.knode.api.KNodeChildProcess
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.ipc.IpcExtension
import com.nexustools.knode.ipc.IpcServer
import com.nexustools.knode.model.KNodeFsMkdirOptions
import com.nexustools.knode.model.KNodeSpawnOptions
import com.nexustools.knode.modules.childprocess.KNodeChildProcessModuleImpl
import com.nexustools.knode.modules.fs.KNodeFs
import com.nexustools.knode.modules.os.KNodeOs
import com.nexustools.knode.modules.path.KNodePath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.atomics.AtomicBoolean

/**
 * Desktop launcher spawning the isolated `-gpu` process via [KNodeChildProcessModuleImpl] and
 * awaiting readiness notification on an owner-private IPC endpoint.
 */
internal actual object PlatformGpuProcessLauncher {
    actual fun shouldLaunchSubprocess(config: GpuProcessConfig, transport: GpuProcessTransport): Boolean =
        DesktopGpuProcessTarget.shouldLaunchSubprocess(config, transport)

    actual fun launchSubprocess(
        config: GpuProcessConfig,
        endpointName: String,
        authToken: String,
        epochId: Long,
        backendKind: GpuProcessBackendKind,
        forceSoftwareCompute: Boolean,
        useInMemorySurfaces: Boolean
    ): LaunchedGpuSubprocess {
        val pidPart = PlatformGpuProcessSupport.currentProcessId() ?: 0L
        val runtimeDir = KNodePath.join(KNodeOs.tmpdir(), "genericui-gpu-$pidPart-$epochId")
        if (!KNodeFs.existsSync(runtimeDir)) {
            KNodeFs.mkdirSync(runtimeDir, KNodeFsMkdirOptions(recursive = true))
        }
        val readyEndpoint = "$endpointName-ready"

        val commonArgs = buildList {
            add("--ipc-endpoint=$endpointName")
            add("--runtime-dir=$runtimeDir")
            add("--auth-token=$authToken")
            add("--epoch=$epochId")
            add("--backend=${backendKind.name}")
            add("--ready-endpoint=$readyEndpoint")
            if (forceSoftwareCompute) {
                add("--software-only")
            }
            if (useInMemorySurfaces) {
                add("--in-memory-surfaces")
            }
        }
        val (command, fullArgs) = DesktopGpuProcessTarget.resolveCommandAndArgs(config, commonArgs)

        IpcExtension.registerProviders()
        val readyServer = IpcServer()
        val readyDeferred = CompletableDeferred<Unit>()
        if (!readyServer.start(readyEndpoint, runtimeDir) { conn ->
                readyDeferred.complete(Unit)
                conn.onClose { }
            }
        ) {
            readyServer.close()
            throw GenericUiException("Failed to bind GPU subprocess readiness IPC server on '$readyEndpoint'")
        }

        val child = try {
            KNodeChildProcessModuleImpl.spawn(
                command = command,
                args = fullArgs,
                options = KNodeSpawnOptions(windowsHide = true)
            ).also { it.unref() }
        } catch (e: CancellationException) {
            readyServer.close()
            throw e
        } catch (err: Error) {
            readyServer.close()
            throw err
        } catch (t: Exception) {
            readyServer.close()
            throw GenericUiException("Failed to spawn GPU subprocess '$command': ${t.message}", t)
        }

        val handle = KNodeGpuSubprocessHandle(child)
        val startupExitDisp = child.onExit { code, signal ->
            if (!readyDeferred.isCompleted) {
                readyDeferred.completeExceptionally(
                    GenericUiException("GPU subprocess exited before ready handshake (code=$code, signal=$signal)")
                )
            }
        }

        val timeoutMs = config.watchdogTimeoutMs.coerceAtLeast(1_000L)
        try {
            runBlocking {
                withTimeout(timeoutMs) {
                    readyDeferred.await()
                }
            }
        } catch (e: CancellationException) {
            handle.kill()
            throw e
        } catch (err: Error) {
            handle.kill()
            throw err
        } catch (t: Exception) {
            handle.kill()
            throw GenericUiException("Timed out waiting for GPU subprocess '$endpointName': ${t.message}", t)
        } finally {
            startupExitDisp.dispose()
            readyServer.close()
        }

        val clientTransport = KNodeGpuProcessTransport()
        val watchdogClient = GpuProcessClient("__watchdog__")
        val authenticated = try {
            runBlocking {
                watchdogClient.connect(
                    transport = clientTransport,
                    endpointName = endpointName,
                    authToken = authToken,
                    runtimeDir = runtimeDir,
                    timeoutMs = timeoutMs.toInt()
                )
            }
        } catch (e: CancellationException) {
            watchdogClient.close()
            clientTransport.close()
            handle.kill()
            throw e
        } catch (err: Error) {
            watchdogClient.close()
            clientTransport.close()
            handle.kill()
            throw err
        } catch (t: Exception) {
            watchdogClient.close()
            clientTransport.close()
            handle.kill()
            throw GenericUiException("Watchdog IPC connect failed for GPU subprocess: ${t.message}", t)
        }

        if (!authenticated) {
            val errMsg = watchdogClient.lastError ?: "authentication rejected"
            watchdogClient.close()
            clientTransport.close()
            handle.kill()
            throw GenericUiException("Watchdog GPU subprocess authentication failed: $errMsg")
        }

        return LaunchedGpuSubprocess(
            handle = handle,
            clientTransport = clientTransport,
            watchdogClient = watchdogClient,
            endpointName = endpointName,
            runtimeDir = runtimeDir,
            capabilities = watchdogClient.capabilities ?: GpuProcessCapabilities()
        )
    }

    private class KNodeGpuSubprocessHandle(
        private val child: KNodeChildProcess
    ) : GpuSubprocessHandle {
        private val alive = AtomicBoolean(true)
        private val exitDisp: KNodeDisposable = child.onExit { _, _ ->
            alive.store(false)
        }

        override val pid: Long?
            get() = child.pid?.toLong()

        override fun isAlive(): Boolean =
            alive.load() && child.exitCode == null && child.signalCode == null

        override fun kill() {
            alive.store(false)
            exitDisp.dispose()
            if (child.exitCode == null && child.signalCode == null) {
                child.kill("SIGKILL")
            }
            child.dispose()
        }
    }
}
