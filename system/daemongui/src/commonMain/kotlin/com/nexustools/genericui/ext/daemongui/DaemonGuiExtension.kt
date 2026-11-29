package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.component.shell.IApplication
import com.nexustools.genericui.core.ApplicationLifecycleExtensionHook
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.concurrent.Volatile

/**
 * Central coordinator for the `:extensions:system:daemongui` extension module.
 */
object DaemonGuiExtension : ApplicationLifecycleExtensionHook {

    private val lock = KNodePlatformLock()
    private val fragmentDescriptors = linkedMapOf<String, DaemonGuiFragmentDescriptor>()

    @Volatile
    var options: DaemonGuiOptions = DaemonGuiOptions()
        private set

    @Volatile
    private var lifecycleHookRegistered: Boolean = false

    val isSupported: Boolean
        get() = ServiceWorkerExtension.isSupported

    fun install(configuredOptions: DaemonGuiOptions = DaemonGuiOptions()) {
        options = configuredOptions
        if (!lifecycleHookRegistered || this !in GenericUiExtensionRegistry.registeredLifecycleHooks()) {
            lifecycleHookRegistered = true
            GenericUiExtensionRegistry.registerLifecycleHook(this)
        }
    }

    fun registerFragmentDescriptor(descriptor: DaemonGuiFragmentDescriptor) {
        lock.withLock {
            fragmentDescriptors[descriptor.id] = descriptor
        }
    }

    fun registeredFragmentDescriptors(): List<DaemonGuiFragmentDescriptor> = lock.withLock {
        fragmentDescriptors.values.toList()
    }

    override fun onBeforeAppPrepare(descriptor: GenericUiAppDescriptor) {
        if (options.daemonDisplayName == "Daemon" && descriptor.appName.isNotBlank()) {
            options = options.copy(daemonDisplayName = descriptor.appName)
        }
    }

    override fun onAppShutdown(app: IApplication?) {
        // Managed DaemonGuiServiceWorker handles background shutdown independently.
    }

    fun resetForTests() {
        options = DaemonGuiOptions()
        lifecycleHookRegistered = false
        lock.withLock {
            fragmentDescriptors.clear()
        }
    }
}
