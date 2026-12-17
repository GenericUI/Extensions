package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.component.shell.IApplication
import com.nexustools.genericui.core.ApplicationLifecycleExtensionHook
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import kotlin.concurrent.Volatile

/**
 * Entry point for `:extensions:graphics:gpuprocess` coordinating isolated out-of-process GPU
 * initialization, lifecycle registration, and runtime capability queries.
 */
object GpuProcessExtension : ApplicationLifecycleExtensionHook {

    @Volatile
    var isEnabled: Boolean = false
        private set

    @Volatile
    var config: GpuProcessConfig = GpuProcessConfig()
        private set

    @Volatile
    private var hookRegistered: Boolean = false

    val activeExecutionMode: GpuExecutionMode
        get() = GpuProcessManager.shared.activeExecutionMode

    val activeAdapterName: String
        get() = GpuProcessManager.shared.activeAdapterName

    val activeEpochId: Long
        get() = GpuProcessManager.shared.epochId

    fun install(configured: GpuProcessConfig = GpuProcessConfig()) {
        config = configured
        isEnabled = true
        GpuProcessManager.shared.configure(configured)
        if (!hookRegistered || this !in GenericUiExtensionRegistry.registeredLifecycleHooks()) {
            hookRegistered = true
            GenericUiExtensionRegistry.registerLifecycleHook(this)
        }
        syncTelemetryToRegistry()
    }

    fun ensureStarted(): GpuProcessCapabilities {
        if (!isEnabled) {
            install(config)
        }
        val caps = GpuProcessManager.shared.ensureStarted()
        syncTelemetryToRegistry()
        return caps
    }

    fun telemetrySnapshot(): GpuProcessTelemetrySnapshot =
        GpuProcessManager.shared.telemetrySnapshot()

    fun shutdown() {
        GpuProcessManager.shared.shutdown()
        isEnabled = false
        config = GpuProcessConfig()
        hookRegistered = false
        GpuProcessManager.shared.configure(config)
        GenericUiExtensionRegistry.unregisterLifecycleHook(this)
        syncTelemetryToRegistry()
    }

    private fun syncTelemetryToRegistry() {
        val snap = GpuProcessManager.shared.telemetrySnapshot()
        GenericUiExtensionRegistry.setExtensionProperty("gpu.active", GpuProcessManager.shared.isRunning)
        GenericUiExtensionRegistry.setExtensionProperty("gpu.executionMode", snap.executionMode.name)
        GenericUiExtensionRegistry.setExtensionProperty("gpu.backend", snap.backendKind.name)
        GenericUiExtensionRegistry.setExtensionProperty("gpu.adapterName", snap.adapterName)
        GenericUiExtensionRegistry.setExtensionProperty("gpu.vramBytes", snap.estimatedVramBytes)
        GenericUiExtensionRegistry.setExtensionProperty("gpu.restartCount", snap.restartCount)
    }

    override fun onAppShutdown(app: IApplication?) {
        shutdown()
    }
}
