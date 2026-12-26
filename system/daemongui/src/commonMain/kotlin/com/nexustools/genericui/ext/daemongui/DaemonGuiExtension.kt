package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.component.fragment.FragmentRegistry
import com.nexustools.genericui.component.shell.IApplication
import com.nexustools.genericui.core.ApplicationLifecycleExtensionHook
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.knode.schema.ObjectSchema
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
    var settingsSchema: ObjectSchema? = null

    @Volatile
    var activeSupervisor: DaemonSupervisor? = null

    @Volatile
    var activeIpcBridge: DaemonIpcBridge? = null

    @Volatile
    private var lifecycleHookRegistered: Boolean = false

    @Volatile
    private var registeredDefaultLogsFragment: Boolean = false

    @Volatile
    private var registeredDefaultDashboardFragment: Boolean = false

    val isSupported: Boolean
        get() = ServiceWorkerExtension.isSupported

    fun install(configuredOptions: DaemonGuiOptions = DaemonGuiOptions()) {
        options = configuredOptions
        if (configuredOptions.settingsSchema != null) {
            settingsSchema = configuredOptions.settingsSchema
        }
        if (!lifecycleHookRegistered || this !in GenericUiExtensionRegistry.registeredLifecycleHooks()) {
            lifecycleHookRegistered = true
            GenericUiExtensionRegistry.registerLifecycleHook(this)
        }
        registerDefaultFragments()
    }

    private fun registerDefaultFragments() {
        if (!FragmentRegistry.canInstantiate(DaemonLogViewerFragment::class) &&
            FragmentRegistry.resolveFragmentClass("logs") == null &&
            FragmentRegistry.resolveFragmentClass("/logs") == null
        ) {
            FragmentRegistry.register(
                fragmentClass = DaemonLogViewerFragment::class,
                fragmentId = FragmentRegistry.resolveFragmentId(DaemonLogViewerFragment::class),
                route = "logs",
                label = "Daemon Logs"
            ) { _ -> DaemonLogViewerFragment() }
            registeredDefaultLogsFragment = true
        }
        if (!FragmentRegistry.canInstantiate(DaemonDashboardFragment::class) &&
            FragmentRegistry.resolveFragmentClass("dashboard") == null &&
            FragmentRegistry.resolveFragmentClass("/dashboard") == null
        ) {
            FragmentRegistry.register(
                fragmentClass = DaemonDashboardFragment::class,
                fragmentId = FragmentRegistry.resolveFragmentId(DaemonDashboardFragment::class),
                route = "dashboard",
                label = "Daemon Dashboard"
            ) { _ -> DaemonDashboardFragment() }
            registeredDefaultDashboardFragment = true
        }
    }

    fun resolveSettingsSchema(): ObjectSchema? = settingsSchema ?: options.settingsSchema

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

    fun resetForTesting() {
        options = DaemonGuiOptions()
        settingsSchema = null
        activeSupervisor = null
        activeIpcBridge = null
        lifecycleHookRegistered = false
        if (registeredDefaultLogsFragment) {
            FragmentRegistry.unregister(DaemonLogViewerFragment::class)
            registeredDefaultLogsFragment = false
        }
        if (registeredDefaultDashboardFragment) {
            FragmentRegistry.unregister(DaemonDashboardFragment::class)
            registeredDefaultDashboardFragment = false
        }
        lock.withLock {
            fragmentDescriptors.clear()
        }
    }
}
