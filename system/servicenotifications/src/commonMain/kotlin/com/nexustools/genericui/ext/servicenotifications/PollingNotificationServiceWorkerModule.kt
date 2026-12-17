package com.nexustools.genericui.ext.servicenotifications

import com.nexustools.genericui.component.system.PreferenceStore
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.ext.notifications.LocalNotificationChannel
import com.nexustools.genericui.ext.notifications.NotificationInteractionEvent
import com.nexustools.genericui.ext.notifications.NotificationInteractionKind
import com.nexustools.genericui.ext.notifications.NotificationProvider
import com.nexustools.genericui.ext.notifications.NotificationsExtension
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerModule
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerModuleContext
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * [ServiceWorkerModule] executing a non-blocking coroutine polling loop inside the host
 * `ServiceWorker`, persisting cursors and bounded seen notification IDs, enforcing exponential
 * backoff on failures, delivering new notifications via `:extensions:system:notifications`
 * ([NotificationProvider]), and handling typed `servicenotifications.*` IPC commands.
 */
class PollingNotificationServiceWorkerModule(
    private val pollerProvider: () -> NotificationPoller? = { ServiceNotificationsExtension.resolvePoller() },
    private val policyProvider: () -> NotificationPollingPolicy = { ServiceNotificationsExtension.policy },
    private val providerProvider: () -> NotificationProvider = { NotificationsExtension.currentProvider() },
    private val stateStoreProvider: () -> PreferenceStore = { ServiceNotificationsExtension.stateStore() },
    private val storageNamespace: String = DEFAULT_STORAGE_NAMESPACE,
    private val clockEpochMsProvider: () -> Long = { KNodeEventLoop.default.hook.currentTimeMillis() }
) : ServiceWorkerModule {

    constructor(
        poller: NotificationPoller,
        policy: NotificationPollingPolicy = NotificationPollingPolicy(),
        provider: NotificationProvider = NotificationsExtension.currentProvider(),
        stateStore: PreferenceStore = ServiceNotificationsExtension.stateStore(),
        storageNamespace: String = DEFAULT_STORAGE_NAMESPACE
    ) : this(
        pollerProvider = { poller },
        policyProvider = { policy },
        providerProvider = { provider },
        stateStoreProvider = { stateStore },
        storageNamespace = storageNamespace
    )

    override val moduleId: String = MODULE_ID

    private val stateLock = KNodePlatformLock()
    private val pollMutex = Mutex()
    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)
    private val handlerDisposables = mutableListOf<Disposable>()

    private val seenIds = linkedSetOf<String>()
    private val activeNotificationIds = linkedSetOf<String>()
    private val activePayloadsById = linkedMapOf<String, Map<String, String>>()
    private val activeActionsById = linkedMapOf<String, List<PolledNotificationAction>>()

    private var moduleContext: ServiceWorkerModuleContext? = null
    private var pollingJob: Job? = null
    private var running: Boolean = false
    private var paused: Boolean = false
    private var skipNextLoopPoll: Boolean = false
    private var stateLoaded: Boolean = false

    private var lastCursor: String? = null
    private var pollSequence: Long = 0L
    private var lastSuccessfulPollEpochMs: Long? = null
    private var consecutiveFailures: Int = 0
    private var lastError: String? = null
    internal var lastComputedDelayMs: Long = 0L
        private set

    override suspend fun onAttach(context: ServiceWorkerModuleContext) {
        ServiceNotificationsCodecRegistrar.ensureRegistered()
        val provider = providerProvider()
        if (!ServiceWorkerExtension.isSupported || !context.isSupported || !provider.isSupported) {
            throw ServiceNotificationsUnsupportedException(resolveUnsupportedBackendName(context, provider))
        }
        moduleContext = context
        loadPersistedState(policyProvider().maxRetainedIds)
        ServiceNotificationsExtension.attachActiveModule(this)
    }

    override suspend fun onStart(context: ServiceWorkerModuleContext) {
        val provider = providerProvider()
        if (!ServiceWorkerExtension.isSupported || !context.isSupported || !provider.isSupported) {
            throw ServiceNotificationsUnsupportedException(resolveUnsupportedBackendName(context, provider))
        }
        moduleContext = context
        if (!stateLoaded) {
            loadPersistedState(policyProvider().maxRetainedIds)
        }
        val policy = policyProvider()
        provider.ensureChannel(
            LocalNotificationChannel(
                id = policy.defaultChannelId,
                name = policy.defaultChannelName
            )
        )

        registerIpcHandlers(context)
        registerGlobalInteractionListener()

        val shouldAutoStart = policy.autoStart
        stateLock.withLock {
            running = true
            paused = !shouldAutoStart
            skipNextLoopPoll = false
        }

        pollingJob?.cancel()
        pollingJob = context.launch {
            runPollingLoop()
        }
    }

    override suspend fun onStop(context: ServiceWorkerModuleContext) {
        stateLock.withLock {
            running = false
            skipNextLoopPoll = false
        }
        pollingJob?.cancel()
        pollingJob = null
        disposeRegisteredHandlers()
        moduleContext = null
        ServiceNotificationsExtension.detachActiveModule(this)
    }

    override suspend fun onPeriodicWake(context: ServiceWorkerModuleContext) {
        val provider = providerProvider()
        if (!ServiceWorkerExtension.isSupported || !context.isSupported || !provider.isSupported) {
            throw ServiceNotificationsUnsupportedException(resolveUnsupportedBackendName(context, provider))
        }
        val isPausedNow = stateLock.withLock { paused }
        if (!isPausedNow) {
            pollNow()
        }
    }

    suspend fun pollNow(): ServiceNotificationStatus {
        ensureSupportedOrThrow()
        executePollCycle(isManualTrigger = true)
        return statusSnapshot()
    }

    fun pause(): ServiceNotificationStatus {
        ensureSupportedOrThrow()
        stateLock.withLock {
            paused = true
        }
        wakeSignal.trySend(Unit)
        return statusSnapshot()
    }

    suspend fun resume(pollImmediately: Boolean = false): ServiceNotificationStatus {
        ensureSupportedOrThrow()
        stateLock.withLock {
            paused = false
            if (pollImmediately) {
                skipNextLoopPoll = true
            }
        }
        if (pollImmediately) {
            executePollCycle(isManualTrigger = true)
        }
        wakeSignal.trySend(Unit)
        return statusSnapshot()
    }

    fun dismiss(notificationId: String) {
        ensureSupportedOrThrow()
        providerProvider().dismissNotification(notificationId)
        stateLock.withLock {
            activeNotificationIds.remove(notificationId)
            activePayloadsById.remove(notificationId)
            activeActionsById.remove(notificationId)
        }
    }

    fun dismissAll(clearSeenIds: Boolean = false): ServiceNotificationStatus {
        ensureSupportedOrThrow()
        providerProvider().dismissAllNotifications()
        stateLock.withLock {
            activeNotificationIds.clear()
            activePayloadsById.clear()
            activeActionsById.clear()
            if (clearSeenIds) {
                seenIds.clear()
                persistSeenIdsLocked()
            }
        }
        return statusSnapshot()
    }

    suspend fun dispatchInteraction(
        kind: NotificationInteractionKind,
        event: NotificationInteractionEvent
    ) {
        ensureSupportedOrThrow()
        val poller = pollerProvider() ?: return
        val (mergedEvent, matchingAction) = stateLock.withLock {
            val storedPayload = activePayloadsById[event.notificationId]
            val mergedPayload = if (storedPayload.isNullOrEmpty()) {
                event.payload
            } else if (event.payload.isEmpty()) {
                storedPayload
            } else {
                storedPayload + event.payload
            }
            val action = event.actionId?.let { actionId ->
                activeActionsById[event.notificationId]?.firstOrNull { it.id == actionId }
            }
            if (kind == NotificationInteractionKind.DISMISSED) {
                activeNotificationIds.remove(event.notificationId)
                activePayloadsById.remove(event.notificationId)
                activeActionsById.remove(event.notificationId)
            }
            event.copy(payload = mergedPayload) to action
        }

        when (kind) {
            NotificationInteractionKind.CLICKED -> poller.onNotificationClicked(mergedEvent)
            NotificationInteractionKind.ACTION -> {
                poller.onNotificationAction(mergedEvent)
                val ctx = moduleContext
                if (matchingAction?.opensApp == true &&
                    ctx != null &&
                    (ctx.connectedClients.isNotEmpty() || ctx.backendTarget?.isBrowser != true)
                ) {
                    ctx.openMainWindow()
                }
            }
            NotificationInteractionKind.DISMISSED -> poller.onNotificationDismissed(mergedEvent)
        }
    }

    fun statusSnapshot(): ServiceNotificationStatus {
        val provider = providerProvider()
        val supported = ServiceWorkerExtension.isSupported &&
            (moduleContext?.isSupported ?: true) &&
            provider.isSupported
        return stateLock.withLock {
            ServiceNotificationStatus(
                isSupported = supported,
                isRunning = running,
                isPaused = paused,
                lastCursor = lastCursor,
                pollSequence = pollSequence,
                lastSuccessfulPollEpochMs = lastSuccessfulPollEpochMs,
                consecutiveFailures = consecutiveFailures,
                lastError = lastError,
                seenIdCount = seenIds.size,
                activeNotificationCount = activeNotificationIds.size
            )
        }
    }

    internal fun clearPersistedState() {
        stateLock.withLock {
            seenIds.clear()
            activeNotificationIds.clear()
            activePayloadsById.clear()
            activeActionsById.clear()
            lastCursor = null
            pollSequence = 0L
            lastSuccessfulPollEpochMs = null
            consecutiveFailures = 0
            lastError = null
            lastComputedDelayMs = 0L
            skipNextLoopPoll = false
            stateLoaded = false
        }
        val store = stateStoreProvider()
        store.remove(keyLastCursor())
        store.remove(keySeenIds())
        store.remove(keyPollSequence())
        store.remove(keyLastSuccessEpoch())
        store.flush()
    }

    private suspend fun runPollingLoop() {
        val initialDelay = policyProvider().initialDelayMs
        if (initialDelay > 0L) {
            withTimeoutOrNull(initialDelay) {
                wakeSignal.receive()
            }
        }
        while (currentCoroutineContext().isActive) {
            val isStillRunning = stateLock.withLock { running }
            if (!isStillRunning) break

            val isCurrentlyPaused = stateLock.withLock { paused }
            if (isCurrentlyPaused) {
                wakeSignal.receive()
                continue
            }

            val shouldSkipPoll = stateLock.withLock {
                val skip = skipNextLoopPoll
                skipNextLoopPoll = false
                skip
            }
            if (!shouldSkipPoll && pollerProvider() != null) {
                executePollCycle(isManualTrigger = false)
            }

            val delayMs = computeNextDelayMs()
            stateLock.withLock {
                lastComputedDelayMs = delayMs
            }
            if (delayMs > 0L) {
                withTimeoutOrNull(delayMs) {
                    wakeSignal.receive()
                }
            }
        }
    }

    private suspend fun executePollCycle(isManualTrigger: Boolean) {
        pollMutex.withLock {
            ensureSupportedOrThrow()
            val poller = pollerProvider()
            if (poller == null) {
                if (isManualTrigger) {
                    throw IllegalStateException("No NotificationPoller is registered with ServiceNotificationsExtension.")
                }
                return@withLock
            }
            val policy = policyProvider()
            val provider = providerProvider()
            val pollContext = stateLock.withLock {
                pollSequence += 1L
                NotificationPollContext(
                    lastCursor = lastCursor,
                    pollSequence = pollSequence,
                    lastSuccessfulPollEpochMs = lastSuccessfulPollEpochMs,
                    isManualTrigger = isManualTrigger,
                    backendTarget = moduleContext?.backendTarget ?: provider.backendTarget,
                    seenIdsSnapshot = seenIds.toSet()
                )
            }

            try {
                val items = poller.poll(pollContext)
                val nowEpoch = clockEpochMsProvider()
                val toDeliver = mutableListOf<PolledNotification>()
                var latestCursor: String? = null

                stateLock.withLock {
                    consecutiveFailures = 0
                    lastError = null
                    lastSuccessfulPollEpochMs = nowEpoch
                    for (item in items) {
                        val cursor = item.cursorToken?.takeIf { it.isNotBlank() }
                        if (cursor != null) {
                            latestCursor = cursor
                        }
                        if (item.id !in seenIds) {
                            recordSeenIdLocked(item.id, policy.maxRetainedIds)
                            activeNotificationIds.add(item.id)
                            activePayloadsById[item.id] = item.payload
                            activeActionsById[item.id] = item.actions
                            toDeliver.add(item)
                        }
                    }
                    if (latestCursor != null) {
                        lastCursor = latestCursor
                    }
                    persistStateLocked()
                }

                for (notification in toDeliver) {
                    val channelName = if (notification.channelId == policy.defaultChannelId) {
                        policy.defaultChannelName
                    } else {
                        notification.channelId
                    }
                    provider.ensureChannel(
                        LocalNotificationChannel(
                            id = notification.channelId,
                            name = channelName
                        )
                    )
                    provider.showNotification(notification.toLocalNotification()) { kind, event ->
                        val scope = moduleContext?.workerScope
                        if (scope != null && scope.isActive) {
                            scope.launch {
                                dispatchInteraction(kind, event)
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Error) {
                throw err
            } catch (unsupported: ServiceNotificationsUnsupportedException) {
                throw unsupported
            } catch (t: Throwable) {
                val errorMessage = t.message ?: t::class.simpleName ?: "Notification poll failed"
                stateLock.withLock {
                    consecutiveFailures += 1
                    lastError = errorMessage
                    persistPollSequenceLocked()
                }
            }
        }
    }

    private fun registerIpcHandlers(context: ServiceWorkerModuleContext) {
        disposeRegisteredHandlers()

        val registered = listOf(
            context.onRequest<ServiceNotificationsPollNowRequest, ServiceNotificationStatus> { _, _ ->
                pollNow()
            },
            context.onRequest<ServiceNotificationsPauseRequest, ServiceNotificationStatus> { _, _ ->
                pause()
            },
            context.onRequest<ServiceNotificationsResumeRequest, ServiceNotificationStatus> { _, req ->
                resume(pollImmediately = req.pollImmediately)
            },
            context.onRequest<ServiceNotificationsDismissRequest, Boolean> { _, req ->
                dismiss(req.notificationId)
                true
            },
            context.onRequest<ServiceNotificationsDismissAllRequest, ServiceNotificationStatus> { _, req ->
                dismissAll(clearSeenIds = req.clearSeenIds)
            },
            context.onRequest<ServiceNotificationsStatusRequest, ServiceNotificationStatus> { _, _ ->
                statusSnapshot()
            },
            context.onMessage<ServiceNotificationsInteractionMessage> { _, msg ->
                dispatchInteraction(
                    kind = msg.kind,
                    event = NotificationInteractionEvent(
                        notificationId = msg.notificationId,
                        actionId = msg.actionId,
                        payload = msg.payload
                    )
                )
            }
        )
        stateLock.withLock {
            handlerDisposables.addAll(registered)
        }
    }

    private fun registerGlobalInteractionListener() {
        val disposable = NotificationsExtension.addInteractionListener { kind, event ->
            val shouldForward = stateLock.withLock {
                event.notificationId in activeNotificationIds || event.notificationId in seenIds
            }
            if (!shouldForward) return@addInteractionListener
            val scope = moduleContext?.workerScope
            if (scope != null && scope.isActive) {
                scope.launch {
                    dispatchInteraction(kind, event)
                }
            }
        }
        stateLock.withLock {
            handlerDisposables.add(disposable)
        }
    }

    private fun disposeRegisteredHandlers() {
        val disposables = stateLock.withLock {
            val copy = handlerDisposables.toList()
            handlerDisposables.clear()
            copy
        }
        for (disposable in disposables) {
            disposable.dispose()
        }
    }

    private fun computeNextDelayMs(): Long {
        val policy = policyProvider()
        val failures = stateLock.withLock { consecutiveFailures }
        return computeBackoffDelayMs(failures, policy)
    }

    private fun ensureSupportedOrThrow() {
        val provider = providerProvider()
        val swSupported = ServiceWorkerExtension.isSupported && (moduleContext?.isSupported ?: true)
        if (!swSupported || !provider.isSupported) {
            val backend = if (!swSupported) {
                moduleContext?.backendName
                    ?: ServiceWorkerExtension.currentBackendTarget()?.displayName
                    ?: provider.backendTarget?.displayName
                    ?: "Unknown"
            } else {
                provider.backendTarget?.displayName
                    ?: moduleContext?.backendName
                    ?: ServiceWorkerExtension.currentBackendTarget()?.displayName
                    ?: "Unknown"
            }
            throw ServiceNotificationsUnsupportedException(backend)
        }
    }

    private fun resolveUnsupportedBackendName(
        context: ServiceWorkerModuleContext,
        provider: NotificationProvider
    ): String {
        val swSupported = ServiceWorkerExtension.isSupported && context.isSupported
        return if (!swSupported) {
            context.backendName
        } else {
            provider.backendTarget?.displayName ?: context.backendName
        }
    }

    private fun loadPersistedState(maxRetainedIds: Int) {
        val store = stateStoreProvider()
        val loadedCursor = store.getString(keyLastCursor())?.takeIf { it.isNotBlank() }
        val loadedSeen = store.getStringList(keySeenIds())
        val loadedSeq = store.getLong(keyPollSequence(), 0L)
        val loadedEpoch = if (store.contains(keyLastSuccessEpoch())) {
            store.getLong(keyLastSuccessEpoch(), 0L)
        } else {
            null
        }
        stateLock.withLock {
            if (stateLoaded) return@withLock
            stateLoaded = true
            lastCursor = loadedCursor
            pollSequence = loadedSeq
            lastSuccessfulPollEpochMs = loadedEpoch
            seenIds.clear()
            val startIndex = (loadedSeen.size - maxRetainedIds).coerceAtLeast(0)
            for (i in startIndex until loadedSeen.size) {
                seenIds.add(loadedSeen[i])
            }
        }
    }

    private fun recordSeenIdLocked(id: String, maxRetainedIds: Int) {
        if (id in seenIds) {
            seenIds.remove(id)
        }
        seenIds.add(id)
        while (seenIds.size > maxRetainedIds) {
            val iter = seenIds.iterator()
            if (iter.hasNext()) {
                iter.next()
                iter.remove()
            } else {
                break
            }
        }
    }

    private fun persistStateLocked() {
        val store = stateStoreProvider()
        if (lastCursor != null) {
            store.putString(keyLastCursor(), lastCursor)
        }
        store.putStringList(keySeenIds(), seenIds.toList())
        store.putLong(keyPollSequence(), pollSequence)
        lastSuccessfulPollEpochMs?.let { store.putLong(keyLastSuccessEpoch(), it) }
        store.flush()
    }

    private fun persistPollSequenceLocked() {
        val store = stateStoreProvider()
        store.putLong(keyPollSequence(), pollSequence)
        store.flush()
    }

    private fun persistSeenIdsLocked() {
        val store = stateStoreProvider()
        store.putStringList(keySeenIds(), seenIds.toList())
        store.flush()
    }

    private fun keyLastCursor(): String = "$storageNamespace.lastCursor"
    private fun keySeenIds(): String = "$storageNamespace.seenIds"
    private fun keyPollSequence(): String = "$storageNamespace.pollSequence"
    private fun keyLastSuccessEpoch(): String = "$storageNamespace.lastSuccessEpochMs"

    companion object {
        const val MODULE_ID: String = "genericui.servicenotifications.polling"
        const val DEFAULT_STORAGE_NAMESPACE: String = "genericui.servicenotifications"

        internal fun computeBackoffDelayMs(
            consecutiveFailures: Int,
            policy: NotificationPollingPolicy
        ): Long {
            if (consecutiveFailures <= 0) return policy.intervalMs
            var delay = policy.minBackoffMs
            val shifts = (consecutiveFailures - 1).coerceAtMost(30)
            for (i in 0 until shifts) {
                if (delay >= policy.maxBackoffMs) return policy.maxBackoffMs
                delay = if (delay > Long.MAX_VALUE / 2L) Long.MAX_VALUE else delay * 2L
            }
            return delay.coerceAtMost(policy.maxBackoffMs)
        }
    }
}
