package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.form.SearchField
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.form.Switch
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.lazy.LazyList
import com.nexustools.genericui.component.typography.Heading
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.system.SystemClipboard
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.daemon.DaemonLogBuffer
import com.nexustools.knode.daemon.DaemonLogEntry
import com.nexustools.knode.daemon.DaemonLogLevel
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * [LazyList]-backed ring-buffer log viewer [Fragment] with severity filter
 * (`TRACE`/`DEBUG`/`INFO`/`WARN`/`ERROR`/`FATAL`), scope filter, search filter,
 * Follow Tail toggle, live IPC/supervisor streaming, clipboard copy, and Clear / Export callbacks.
 */
open class DaemonLogViewerFragment(
    initialBuffer: DaemonLogBuffer = DaemonLogBuffer()
) : Fragment() {

    private val logger = NullLogger("DaemonLogViewerFragment")
    private val refreshLock = KNodePlatformLock()
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val titleHeading: Heading = Heading("Daemon Logs", level = 4)
    val connectionStatusLabel: Text = Text(DaemonLogStreamController.STATUS_DISCONNECTED)
    val severitySelect: Select = Select(
        options = DaemonLogLevel.entries.map { SelectOption(it.name, it.label) },
        selectedValue = DaemonLogLevel.TRACE.name
    )
    val scopeFilterField: SearchField = SearchField(placeholder = "Filter scope...")
    val searchField: SearchField = SearchField(placeholder = "Filter logs...")
    val followTailSwitch: Switch = Switch(label = "Follow Tail", checked = true)
    val reconnectButton: Button = Button("Reconnect", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)
    val copyButton: Button = Button("Copy", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)
    val clearButton: Button = Button("Clear", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)
    val exportButton: Button = Button("Export", type = BootstrapType.INFO, size = BootstrapSize.SM)
    val emptyLabel: Text = Text("No matching log entries.")
    val logList: LazyList = LazyList(orientation = Orientation.VERTICAL, estimatedItemExtentPx = 28f)

    var minimumLevel: DaemonLogLevel = DaemonLogLevel.TRACE
        private set
    var scopeQuery: String = ""
        private set
    var searchQuery: String = ""
        private set
    var followTail: Boolean = true
        private set

    var onClearRequested: (() -> Unit)? = null
    var onExportRequested: ((String) -> Unit)? = null

    private var logBuffer: DaemonLogBuffer = initialBuffer
    private var streamController: DaemonLogStreamController = createStreamController(initialBuffer)
    private var filteredSnapshot: List<DaemonLogEntry> = emptyList()
    private var explicitlyBound: Boolean = false
    private var lastUiRefreshMs: Long = Long.MIN_VALUE / 2
    private var trailingRefreshJob: Job? = null
    private var destroyed: Boolean = false

    val filteredEntries: List<DaemonLogEntry>
        get() = filteredSnapshot

    init {
        routeKey = "logs"
        pageTitle = "Daemon Logs"
        addClass("gui-daemon-logs")

        val root = VStack(SpacingScale.S3).apply {
            addChild(
                HStack(SpacingScale.S2).apply {
                    addChild(titleHeading)
                    addChild(connectionStatusLabel)
                }
            )
            addChild(
                HStack(SpacingScale.S2).apply {
                    addChild(severitySelect)
                    addChild(scopeFilterField)
                    addChild(searchField)
                    addChild(followTailSwitch)
                    addChild(reconnectButton)
                    addChild(copyButton)
                    addChild(clearButton)
                    addChild(exportButton)
                }
            )
            addChild(emptyLabel)
            addChild(logList)
        }
        addChild(root)

        severitySelect.onSelectionChanged = { selected ->
            setSeverityFilter(DaemonLogLevel.fromLabel(selected))
        }
        scopeFilterField.onValueChanged = { query ->
            setScopeFilter(query)
        }
        searchField.onValueChanged = { query ->
            setSearchFilter(query)
        }
        followTailSwitch.onCheckedChanged = { checked ->
            setFollowTailEnabled(checked)
        }
        reconnectButton.onClick = {
            streamController.reconnect()
        }
        copyButton.onClick = {
            copyFilteredLogsToClipboard()
        }
        clearButton.onClick = {
            clearLogs()
        }
        exportButton.onClick = {
            val exported = exportFilteredLogs()
            onExportRequested?.invoke(exported)
        }

        refreshFilteredLogs()
    }

    override fun onStart() {
        super.onStart()
        if (!explicitlyBound) {
            val activeSup = DaemonGuiExtension.activeSupervisor
            if (activeSup != null) {
                bindSupervisor(activeSup)
            } else {
                val endpoint = DaemonGuiExtension.options.ipcEndpointName.trim()
                if (endpoint.isNotBlank()) {
                    bindIpcBridge(
                        ipcBridge = DaemonIpcBridge(),
                        endpointName = endpoint,
                        runtimeDir = DaemonGuiExtension.options.runtimeDir,
                        ownBridge = true
                    )
                }
            }
        }
    }

    fun bindBuffer(buffer: DaemonLogBuffer) {
        explicitlyBound = true
        streamController.dispose()
        streamController = createStreamController(buffer)
        logBuffer = streamController.buffer
        connectionStatusLabel.text = streamController.connectionStatus
        refreshFilteredLogs()
    }

    fun bindSupervisor(supervisor: DaemonSupervisor) {
        explicitlyBound = true
        if (streamController.isDisposed || streamController.buffer !== supervisor.logs) {
            streamController.dispose()
            streamController = createStreamController(supervisor.logs)
            logBuffer = streamController.buffer
        }
        streamController.bindSupervisor(supervisor)
        refreshLock.withLock {
            lastUiRefreshMs = Long.MIN_VALUE / 2
        }
        connectionStatusLabel.text = streamController.connectionStatus
        refreshFilteredLogs()
    }

    fun bindIpcBridge(
        ipcBridge: DaemonIpcBridge,
        endpointName: String = DaemonGuiExtension.options.ipcEndpointName,
        runtimeDir: String = DaemonGuiExtension.options.runtimeDir,
        ownBridge: Boolean = false
    ) {
        explicitlyBound = true
        if (streamController.isDisposed) {
            streamController = createStreamController(logBuffer)
        }
        streamController.bindIpcBridge(
            ipcBridge = ipcBridge,
            endpointName = endpointName,
            runtimeDir = runtimeDir,
            ownBridge = ownBridge
        )
        connectionStatusLabel.text = streamController.connectionStatus
        refreshFilteredLogs()
    }

    fun appendLog(
        level: DaemonLogLevel,
        source: String,
        message: String,
        timestampMs: Long = 0L
    ): DaemonLogEntry {
        val entry = logBuffer.append(level = level, source = source, message = message, timestampMs = timestampMs)
        refreshFilteredLogs()
        return entry
    }

    fun setSeverityFilter(level: DaemonLogLevel) {
        minimumLevel = level
        if (severitySelect.selectedValue != level.name) {
            severitySelect.selectedValue = level.name
        }
        refreshFilteredLogs()
    }

    fun setScopeFilter(query: String) {
        scopeQuery = query
        if (scopeFilterField.value != query) {
            scopeFilterField.value = query
        }
        refreshFilteredLogs()
    }

    fun setSearchFilter(query: String) {
        searchQuery = query
        if (searchField.value != query) {
            searchField.value = query
        }
        refreshFilteredLogs()
    }

    fun setFollowTailEnabled(enabled: Boolean) {
        followTail = enabled
        if (followTailSwitch.isChecked != enabled) {
            followTailSwitch.isChecked = enabled
        }
        if (enabled && filteredSnapshot.isNotEmpty()) {
            logList.scrollToIndex(filteredSnapshot.lastIndex)
        }
    }

    fun refreshFilteredLogs() {
        val entries = logBuffer.filter(
            minimumLevel = minimumLevel,
            searchQuery = searchQuery,
            scopeQuery = scopeQuery
        )
        filteredSnapshot = entries
        emptyLabel.isVisible = entries.isEmpty()
        val tailIndex = if (followTail && entries.isNotEmpty()) entries.lastIndex else null
        logList.setItems(
            count = entries.size,
            onLoadItem = { index ->
                val item = entries[index]
                Text(item.formatLine()).apply {
                    addClass("gui-daemon-log-row")
                    addClass("gui-daemon-log-level-${item.level.name.lowercase()}")
                }
            },
            initialScrollIndex = tailIndex
        )
    }

    fun clearLogs() {
        streamController.clear()
        onClearRequested?.invoke()
        refreshFilteredLogs()
    }

    fun exportFilteredLogs(): String =
        logBuffer.exportText(
            minimumLevel = minimumLevel,
            searchQuery = searchQuery,
            scopeQuery = scopeQuery
        )

    fun copyFilteredLogsToClipboard(): Boolean {
        val text = exportFilteredLogs()
        if (!SystemClipboard.isSupported) {
            connectionStatusLabel.text = "Clipboard unavailable"
            return false
        }
        return try {
            SystemClipboard.setText(text)
            copyButton.text = "Copied!"
            true
        } catch (t: Throwable) {
            logger.warn("Failed to copy filtered logs to clipboard: ${t.message ?: t::class.simpleName}")
            connectionStatusLabel.text = "Copy failed"
            false
        }
    }

    override fun onDestroy() {
        val jobToCancel = refreshLock.withLock {
            destroyed = true
            val job = trailingRefreshJob
            trailingRefreshJob = null
            job
        }
        jobToCancel?.cancel()
        refreshScope.cancel()
        streamController.dispose()
        super.onDestroy()
    }

    private fun createStreamController(buffer: DaemonLogBuffer): DaemonLogStreamController =
        DaemonLogStreamController(buffer) {
            scheduleStreamRefresh()
        }

    private fun scheduleStreamRefresh() {
        if (refreshLock.withLock { destroyed }) return
        if (!GenericUI.isInitialized) {
            connectionStatusLabel.text = streamController.connectionStatus
            refreshFilteredLogs()
            return
        }
        val nowMs = KNodeEventLoop.default.hook.currentTimeMillis()
        val delayRemainingMs: Long = refreshLock.withLock {
            if (destroyed) {
                -1L
            } else {
                val elapsed = nowMs - lastUiRefreshMs
                if (elapsed >= COALESCE_WINDOW_MS && trailingRefreshJob?.isActive != true) {
                    lastUiRefreshMs = nowMs
                    0L
                } else if (trailingRefreshJob?.isActive == true) {
                    -1L
                } else {
                    (COALESCE_WINDOW_MS - elapsed).coerceAtLeast(1L)
                }
            }
        }
        if (delayRemainingMs == 0L) {
            GenericUiThreading.runOnUi {
                if (!refreshLock.withLock { destroyed }) {
                    connectionStatusLabel.text = streamController.connectionStatus
                    refreshFilteredLogs()
                }
            }
        } else if (delayRemainingMs > 0L) {
            val job = refreshScope.launch(start = CoroutineStart.LAZY) {
                delay(delayRemainingMs)
                val shouldRun = refreshLock.withLock {
                    if (destroyed) {
                        false
                    } else {
                        lastUiRefreshMs = KNodeEventLoop.default.hook.currentTimeMillis()
                        true
                    }
                }
                if (shouldRun) {
                    GenericUiThreading.runOnUi {
                        if (!refreshLock.withLock { destroyed }) {
                            connectionStatusLabel.text = streamController.connectionStatus
                            refreshFilteredLogs()
                        }
                    }
                }
            }
            refreshLock.withLock {
                if (!destroyed) {
                    trailingRefreshJob = job
                } else {
                    job.cancel()
                }
            }
            job.start()
        }
    }

    private companion object {
        const val COALESCE_WINDOW_MS: Long = 50L
    }
}
