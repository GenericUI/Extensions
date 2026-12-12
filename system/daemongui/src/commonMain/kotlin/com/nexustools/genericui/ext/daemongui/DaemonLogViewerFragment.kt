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
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisorListener
import com.nexustools.knode.daemon.DaemonLogBuffer
import com.nexustools.knode.daemon.DaemonLogEntry
import com.nexustools.knode.daemon.DaemonLogLevel

/**
 * [LazyList]-backed ring-buffer log viewer [Fragment] with severity filter
 * (`TRACE`/`DEBUG`/`INFO`/`WARN`/`ERROR`), search filter, Follow Tail toggle,
 * and Clear / Export callbacks.
 */
open class DaemonLogViewerFragment(
    initialBuffer: DaemonLogBuffer = DaemonLogBuffer()
) : Fragment() {

    val titleHeading: Heading = Heading("Daemon Logs", level = 4)
    val severitySelect: Select = Select(
        options = DaemonLogLevel.entries.map { SelectOption(it.name, it.label) },
        selectedValue = DaemonLogLevel.TRACE.name
    )
    val searchField: SearchField = SearchField(placeholder = "Filter logs...")
    val followTailSwitch: Switch = Switch(label = "Follow Tail", checked = true)
    val clearButton: Button = Button("Clear", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)
    val exportButton: Button = Button("Export", type = BootstrapType.INFO, size = BootstrapSize.SM)
    val emptyLabel: Text = Text("No matching log entries.")
    val logList: LazyList = LazyList(orientation = Orientation.VERTICAL, estimatedItemExtentPx = 28f)

    var minimumLevel: DaemonLogLevel = DaemonLogLevel.TRACE
        private set
    var searchQuery: String = ""
        private set
    var followTail: Boolean = true
        private set

    var onClearRequested: (() -> Unit)? = null
    var onExportRequested: ((String) -> Unit)? = null

    private var logBuffer: DaemonLogBuffer = initialBuffer
    private var filteredSnapshot: List<DaemonLogEntry> = emptyList()
    private var supervisorListenerDispose: (() -> Unit)? = null

    val filteredEntries: List<DaemonLogEntry>
        get() = filteredSnapshot

    init {
        routeKey = "logs"
        pageTitle = "Daemon Logs"
        addClass("gui-daemon-logs")

        val root = VStack(SpacingScale.S3).apply {
            addChild(titleHeading)
            addChild(
                HStack(SpacingScale.S2).apply {
                    addChild(severitySelect)
                    addChild(searchField)
                    addChild(followTailSwitch)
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
        searchField.onValueChanged = { query ->
            setSearchFilter(query)
        }
        followTailSwitch.onCheckedChanged = { checked ->
            setFollowTailEnabled(checked)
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

    fun bindBuffer(buffer: DaemonLogBuffer) {
        logBuffer = buffer
        refreshFilteredLogs()
    }

    fun bindSupervisor(supervisor: DaemonSupervisor) {
        supervisorListenerDispose?.invoke()
        logBuffer = supervisor.logs
        supervisorListenerDispose = supervisor.addListener(object : DaemonSupervisorListener {
            override fun onLogAppended(entry: DaemonLogEntry) {
                refreshFilteredLogs()
            }
        })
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
        val entries = logBuffer.filter(minimumLevel, searchQuery)
        filteredSnapshot = entries
        emptyLabel.isVisible = entries.isEmpty()
        val tailIndex = if (followTail && entries.isNotEmpty()) entries.lastIndex else null
        logList.setItems(
            count = entries.size,
            onLoadItem = { index ->
                val item = entries[index]
                Text(item.formatLine()).apply {
                    addClass("gui-daemon-log-row")
                }
            },
            initialScrollIndex = tailIndex
        )
    }

    fun clearLogs() {
        logBuffer.clear()
        onClearRequested?.invoke()
        refreshFilteredLogs()
    }

    fun exportFilteredLogs(): String =
        logBuffer.exportText(minimumLevel, searchQuery)

    override fun onDestroy() {
        supervisorListenerDispose?.invoke()
        supervisorListenerDispose = null
        super.onDestroy()
    }
}
