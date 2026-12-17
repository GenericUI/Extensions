package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.BackendTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.reflect.KClass

/**
 * Capability and IPC context exposed to [ServiceWorkerModule] instances without leaking
 * internal [ServiceWorkerRuntimeHost] state.
 */
class ServiceWorkerModuleContext internal constructor(
    val worker: ServiceWorker
) {
    val workerScope: CoroutineScope
        get() = worker.moduleWorkerScope

    val isSupported: Boolean
        get() = ServiceWorkerExtension.isSupported

    val backendTarget: BackendTarget?
        get() = worker.currentTarget ?: ServiceWorkerExtension.currentBackendTarget()

    val backendName: String
        get() = worker.resolvedBackendNamePublic()

    val options: ServiceWorkerOptions
        get() = worker.attachedOptions

    val isRunning: Boolean
        get() = worker.isRunning

    val connectedClients: List<ServiceWorkerClient>
        get() = worker.connectedClients

    val supportsMultipleWindows: Boolean
        get() = worker.supportsMultipleWindows

    val supportsFragmentLaunch: Boolean
        get() = worker.supportsFragmentLaunch

    val supportsDialogFragments: Boolean
        get() = worker.supportsDialogFragments

    val supportsSystemTray: Boolean
        get() = worker.supportsSystemTray

    val supportsOngoingNotification: Boolean
        get() = worker.supportsOngoingNotification

    val supportsAutostart: Boolean
        get() = worker.supportsAutostart

    fun launch(block: suspend CoroutineScope.() -> Unit): Job =
        workerScope.launch(block = block)

    fun <T : Any> onMessage(
        type: KClass<T>,
        handler: suspend (client: ServiceWorkerClient, message: T) -> Unit
    ): Disposable = worker.trackModuleDisposable(worker.onMessage(type, handler))

    inline fun <reified T : Any> onMessage(
        noinline handler: suspend (client: ServiceWorkerClient, message: T) -> Unit
    ): Disposable = onMessage(T::class, handler)

    fun <T : Any> onRequest(
        type: KClass<T>,
        handler: suspend (client: ServiceWorkerClient, request: T, reply: ServiceWorkerReply) -> Unit
    ): Disposable = worker.trackModuleDisposable(worker.onRequest(type, handler))

    inline fun <reified T : Any> onRequest(
        noinline handler: suspend (client: ServiceWorkerClient, request: T, reply: ServiceWorkerReply) -> Unit
    ): Disposable = onRequest(T::class, handler)

    @Suppress("UNUSED_PARAMETER")
    fun <T : Any, R : Any> onRequest(
        requestType: KClass<T>,
        responseType: KClass<R>,
        handler: suspend (client: ServiceWorkerClient, request: T) -> R
    ): Disposable = onRequest(requestType) { client, request, reply ->
        try {
            reply.send(handler(client, request))
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            if (!reply.isCompleted) {
                reply.fail(t.message ?: t::class.simpleName ?: "ServiceWorker module request error")
            }
        }
    }

    inline fun <reified T : Any, reified R : Any> onRequest(
        noinline handler: suspend (client: ServiceWorkerClient, request: T) -> R
    ): Disposable = onRequest(T::class, R::class, handler)

    suspend fun broadcast(message: Any): Int =
        worker.broadcast(message)

    suspend fun sendToClient(client: ServiceWorkerClient, message: Any) {
        client.send(message)
    }

    suspend fun sendToClient(clientId: String, message: Any): Boolean {
        val client = worker.findConnectedClient(clientId) ?: return false
        if (!client.isConnected) return false
        client.send(message)
        return true
    }

    fun openMainWindow(route: String? = null) {
        worker.openMainWindow(route)
    }

    fun closeMainWindow() {
        worker.closeMainWindow()
    }

    fun <F : Fragment> startFragment(
        fragmentClass: KClass<F>,
        args: FragmentBundle? = null,
        openAdditionalWindow: Boolean = false,
        clearTask: Boolean = false,
        bringToFront: Boolean = true
    ) {
        worker.startFragment(
            fragmentClass = fragmentClass,
            args = args,
            openAdditionalWindow = openAdditionalWindow,
            clearTask = clearTask,
            bringToFront = bringToFront
        )
    }

    inline fun <reified F : Fragment> startFragment(
        args: FragmentBundle? = null,
        openAdditionalWindow: Boolean = false,
        clearTask: Boolean = false,
        bringToFront: Boolean = true
    ) {
        startFragment(
            fragmentClass = F::class,
            args = args,
            openAdditionalWindow = openAdditionalWindow,
            clearTask = clearTask,
            bringToFront = bringToFront
        )
    }

    suspend fun <F : Fragment> startFragmentAndAwait(
        fragmentClass: KClass<F>,
        args: FragmentBundle? = null,
        openAdditionalWindow: Boolean = false,
        clearTask: Boolean = false,
        bringToFront: Boolean = true,
        timeoutMs: Long = 10_000L
    ): ServiceWorkerFragmentHandle = worker.startFragmentAndAwait(
        fragmentClass = fragmentClass,
        args = args,
        openAdditionalWindow = openAdditionalWindow,
        clearTask = clearTask,
        bringToFront = bringToFront,
        timeoutMs = timeoutMs
    )

    suspend inline fun <reified F : Fragment> startFragmentAndAwait(
        args: FragmentBundle? = null,
        openAdditionalWindow: Boolean = false,
        clearTask: Boolean = false,
        bringToFront: Boolean = true,
        timeoutMs: Long = 10_000L
    ): ServiceWorkerFragmentHandle = startFragmentAndAwait(
        fragmentClass = F::class,
        args = args,
        openAdditionalWindow = openAdditionalWindow,
        clearTask = clearTask,
        bringToFront = bringToFront,
        timeoutMs = timeoutMs
    )
}
