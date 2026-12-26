package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisorListener
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.daemon.DaemonIpcOp
import com.nexustools.knode.daemon.DaemonLogBuffer
import com.nexustools.knode.daemon.DaemonLogEntry
import com.nexustools.knode.daemon.DaemonLogLevel
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/**
 * Coordinates live log streaming into a [DaemonLogBuffer] from either an in-process
 * [DaemonSupervisor] or a standalone [DaemonIpcBridge] client connection (with `get-logs`
 * backfill, sequence deduplication, and `EVENT_LOG` subscription).
 */
class DaemonLogStreamController(
    val buffer: DaemonLogBuffer = DaemonLogBuffer(),
    private val onUpdated: (() -> Unit)? = null
) : Disposable {

    private val lock = KNodePlatformLock()
    private val logger = NullLogger("DaemonLogStreamController")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var boundSupervisor: DaemonSupervisor? = null
    private var supervisorDispose: (() -> Unit)? = null
    private var boundIpcBridge: DaemonIpcBridge? = null
    private var boundEndpointName: String = ""
    private var boundRuntimeDir: String = ""
    private var ownsIpcBridge: Boolean = false
    private var ipcEventDispose: (() -> Unit)? = null
    private var ipcSyncJob: Job? = null
    private var lastSequence: Long = 0L
    private var isBackfilling: Boolean = false
    private val pendingEvents = mutableListOf<DaemonLogEntry>()

    @Volatile
    override var isDisposed: Boolean = false
        private set

    @Volatile
    var connectionStatus: String = STATUS_DISCONNECTED
        private set

    fun bindSupervisor(supervisor: DaemonSupervisor) {
        if (isDisposed) return
        unbindCurrent(closeOwnedBridge = true)
        val snapshot = supervisor.logs.snapshot()
        val bound = lock.withLock {
            if (isDisposed) {
                false
            } else {
                boundSupervisor = supervisor
                connectionStatus = STATUS_SUPERVISOR
                lastSequence = 0L
                if (buffer !== supervisor.logs) {
                    buffer.clear()
                    for (entry in snapshot) {
                        buffer.appendEntry(entry)
                        if (entry.sequence > lastSequence) {
                            lastSequence = entry.sequence
                        }
                    }
                } else {
                    for (entry in snapshot) {
                        if (entry.sequence > lastSequence) {
                            lastSequence = entry.sequence
                        }
                    }
                }
                true
            }
        }
        if (!bound) return
        val disposeListener = supervisor.addListener(object : DaemonSupervisorListener {
            override fun onLogAppended(entry: DaemonLogEntry) {
                if (isDisposed) return
                val stillBound = lock.withLock {
                    if (boundSupervisor !== supervisor) {
                        false
                    } else {
                        if (buffer !== supervisor.logs) {
                            buffer.appendEntry(entry)
                        }
                        if (entry.sequence > lastSequence) {
                            lastSequence = entry.sequence
                        }
                        true
                    }
                }
                if (stillBound) {
                    onUpdated?.invoke()
                }
            }
        })
        val cleanupEarly = lock.withLock {
            if (isDisposed || boundSupervisor !== supervisor) {
                true
            } else {
                supervisorDispose = disposeListener
                false
            }
        }
        if (cleanupEarly) {
            disposeListener()
            return
        }
        onUpdated?.invoke()
    }

    fun bindIpcBridge(
        ipcBridge: DaemonIpcBridge,
        endpointName: String,
        runtimeDir: String = "",
        ownBridge: Boolean = false
    ) {
        if (isDisposed) return
        val normalizedEndpoint = endpointName.trim()
        val sameBridge = lock.withLock { boundIpcBridge === ipcBridge }
        unbindCurrent(closeOwnedBridge = !sameBridge)
        if (normalizedEndpoint.isEmpty()) {
            lock.withLock {
                connectionStatus = STATUS_DISCONNECTED
            }
            onUpdated?.invoke()
            return
        }

        val eventUnsub = ipcBridge.onEvent { ev ->
            if (ev.eventName == DaemonIpcOp.EVENT_LOG) {
                val entry = DaemonIpcBridge.decodeLogEntry(ev.payload) ?: return@onEvent
                handleIpcLogEvent(ipcBridge, entry)
            }
        }

        val jobToStart: Job? = lock.withLock {
            if (isDisposed) {
                null
            } else {
                boundIpcBridge = ipcBridge
                boundEndpointName = normalizedEndpoint
                boundRuntimeDir = runtimeDir
                ownsIpcBridge = ownBridge
                ipcEventDispose = eventUnsub
                isBackfilling = true
                pendingEvents.clear()
                connectionStatus = if (ipcBridge.isClientConnected) {
                    STATUS_CONNECTED
                } else {
                    STATUS_CONNECTING
                }
                scope.launch(start = CoroutineStart.LAZY) {
                    syncAndBackfillIpc(ipcBridge, normalizedEndpoint, runtimeDir)
                }.also { created ->
                    ipcSyncJob = created
                }
            }
        }
        if (jobToStart == null) {
            eventUnsub()
            return
        }
        onUpdated?.invoke()
        jobToStart.start()
    }

    fun reconnect() {
        if (isDisposed) return
        val (sup, bridge, endpoint, runtimeDir, ownBridge) = lock.withLock {
            ReconnectTarget(
                supervisor = boundSupervisor,
                bridge = boundIpcBridge,
                endpoint = boundEndpointName,
                runtimeDir = boundRuntimeDir,
                ownBridge = ownsIpcBridge
            )
        }
        if (sup != null) {
            bindSupervisor(sup)
        } else if (bridge != null && endpoint.isNotBlank()) {
            bindIpcBridge(bridge, endpoint, runtimeDir, ownBridge)
        }
    }

    fun clear() {
        if (isDisposed) return
        lock.withLock {
            buffer.clear()
            lastSequence = 0L
            pendingEvents.clear()
        }
        onUpdated?.invoke()
    }

    override fun dispose() {
        val state = lock.withLock {
            if (isDisposed) {
                null
            } else {
                isDisposed = true
                connectionStatus = STATUS_DISCONNECTED
                val captured = UnbindState(
                    supDispose = supervisorDispose,
                    ipcDispose = ipcEventDispose,
                    bridgeToClose = if (ownsIpcBridge) boundIpcBridge else null,
                    syncJob = ipcSyncJob
                )
                supervisorDispose = null
                ipcEventDispose = null
                ipcSyncJob = null
                boundSupervisor = null
                boundIpcBridge = null
                boundEndpointName = ""
                boundRuntimeDir = ""
                ownsIpcBridge = false
                isBackfilling = false
                pendingEvents.clear()
                captured
            }
        } ?: return
        state.syncJob?.cancel()
        state.supDispose?.invoke()
        state.ipcDispose?.invoke()
        state.bridgeToClose?.close()
        scope.cancel()
    }

    private suspend fun syncAndBackfillIpc(
        ipcBridge: DaemonIpcBridge,
        endpointName: String,
        runtimeDir: String
    ) {
        var changed = false
        try {
            if (!ipcBridge.isClientConnected) {
                val connected = try {
                    ipcBridge.connectClientAsync(endpointName, runtimeDir)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    logger.warn("Failed to connect IPC log stream '$endpointName': ${t.message ?: t::class.simpleName}")
                    false
                }
                if (!connected && !ipcBridge.isClientConnected) {
                    lock.withLock {
                        if (!isDisposed && boundIpcBridge === ipcBridge) {
                            connectionStatus = STATUS_DISCONNECTED
                        }
                    }
                    onUpdated?.invoke()
                    return
                }
            }

            val statusUpdated = lock.withLock {
                if (isDisposed || boundIpcBridge !== ipcBridge) {
                    false
                } else {
                    val prev = connectionStatus
                    connectionStatus = STATUS_CONNECTED
                    prev != STATUS_CONNECTED
                }
            }
            if (statusUpdated) {
                onUpdated?.invoke()
            }

            val afterSeq = lock.withLock { lastSequence }
            val fetched = try {
                ipcBridge.getLogs(
                    minimumLevel = DaemonLogLevel.TRACE,
                    limit = buffer.capacity,
                    afterSequence = afterSeq
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                logger.warn("Failed to backfill IPC logs from '$endpointName': ${t.message ?: t::class.simpleName}")
                emptyList()
            }

            changed = lock.withLock {
                if (isDisposed || boundIpcBridge !== ipcBridge) {
                    false
                } else {
                    var appendedAny = false
                    for (entry in fetched.sortedBy { it.sequence }) {
                        if (appendIpcEntryLocked(entry)) {
                            appendedAny = true
                        }
                    }
                    appendedAny
                }
            }
        } finally {
            val bufferedChanged = lock.withLock {
                isBackfilling = false
                if (isDisposed || boundIpcBridge !== ipcBridge) {
                    pendingEvents.clear()
                    false
                } else {
                    var appendedAny = false
                    for (entry in pendingEvents.sortedBy { it.sequence }) {
                        if (appendIpcEntryLocked(entry)) {
                            appendedAny = true
                        }
                    }
                    pendingEvents.clear()
                    appendedAny
                }
            }
            if ((changed || bufferedChanged) && !isDisposed && scope.isActive) {
                onUpdated?.invoke()
            }
        }
    }

    private fun handleIpcLogEvent(ipcBridge: DaemonIpcBridge, entry: DaemonLogEntry) {
        val appended = lock.withLock {
            if (isDisposed || boundIpcBridge !== ipcBridge) {
                false
            } else if (isBackfilling) {
                pendingEvents.add(entry)
                false
            } else {
                appendIpcEntryLocked(entry)
            }
        }
        if (appended) {
            onUpdated?.invoke()
        }
    }

    private fun appendIpcEntryLocked(entry: DaemonLogEntry): Boolean {
        if (entry.sequence > 0L && entry.sequence <= lastSequence) {
            return false
        }
        if (entry.sequence > 0L) {
            lastSequence = entry.sequence
        }
        buffer.appendEntry(entry)
        return true
    }

    private fun unbindCurrent(closeOwnedBridge: Boolean) {
        val state = lock.withLock {
            val captured = UnbindState(
                supDispose = supervisorDispose,
                ipcDispose = ipcEventDispose,
                bridgeToClose = if (closeOwnedBridge && ownsIpcBridge) boundIpcBridge else null,
                syncJob = ipcSyncJob
            )
            supervisorDispose = null
            ipcEventDispose = null
            ipcSyncJob = null
            boundSupervisor = null
            if (closeOwnedBridge) {
                boundIpcBridge = null
                boundEndpointName = ""
                boundRuntimeDir = ""
                ownsIpcBridge = false
            }
            isBackfilling = false
            pendingEvents.clear()
            captured
        }
        state.syncJob?.cancel()
        state.supDispose?.invoke()
        state.ipcDispose?.invoke()
        state.bridgeToClose?.close()
    }

    private data class UnbindState(
        val supDispose: (() -> Unit)?,
        val ipcDispose: (() -> Unit)?,
        val bridgeToClose: DaemonIpcBridge?,
        val syncJob: Job?
    )

    private data class ReconnectTarget(
        val supervisor: DaemonSupervisor?,
        val bridge: DaemonIpcBridge?,
        val endpoint: String,
        val runtimeDir: String,
        val ownBridge: Boolean
    )

    companion object {
        const val STATUS_SUPERVISOR: String = "Supervisor Buffer"
        const val STATUS_CONNECTING: String = "Connecting..."
        const val STATUS_CONNECTED: String = "Connected (Live)"
        const val STATUS_DISCONNECTED: String = "Disconnected"
    }
}
