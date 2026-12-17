package com.nexustools.genericui.ext.webviewdevtools.ui

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.content.Table
import com.nexustools.genericui.component.content.TableCell
import com.nexustools.genericui.component.content.TableColumn
import com.nexustools.genericui.component.content.TableRow
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.SplitPane
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.ext.webviewdevtools.DevToolsNetworkEntry
import com.nexustools.genericui.ext.webviewdevtools.WebViewDevToolsController
import com.nexustools.genericui.style.css.CssLength

/**
 * Pure GenericUI DevTools Network panel displaying captured HTTP/fetch/XHR/subresource requests
 * in a [Table] waterfall alongside a detail drawer for headers, preview, response, and timing.
 */
class DevToolsNetworkPanel(
    private val controller: WebViewDevToolsController
) : VStack(gapPx = 6) {

    var selectedRequestId: String? = null
        private set
    var activeDrawerTab: String = "headers"
        private set

    val disableCacheCheck = CheckBox(label = "Disable cache", checked = controller.cacheDisabled)
    val clearButton = Button(text = "Clear", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)
    val refreshButton = Button(text = "Refresh", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)

    val waterfallTable = Table().apply {
        style.width = CssLength.percent(100f)
        style.height = CssLength.percent(100f)
        setColumns(
            listOf(
                TableColumn(id = "method", headerText = "Method"),
                TableColumn(id = "url", headerText = "Name / URL"),
                TableColumn(id = "status", headerText = "Status"),
                TableColumn(id = "type", headerText = "Type"),
                TableColumn(id = "cache", headerText = "Source"),
                TableColumn(id = "size", headerText = "Size"),
                TableColumn(id = "time", headerText = "Time")
            )
        )
    }

    val headersTabBtn = Button(text = "Headers", type = BootstrapType.PRIMARY, size = BootstrapSize.SM)
    val responseTabBtn = Button(text = "Response", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)
    val timingTabBtn = Button(text = "Timing", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)
    val detailText = Text(text = "Select a request or refresh to inspect headers, body, and timing.")

    private val detailDrawer = VStack(gapPx = 6).apply {
        addChild(
            HStack(gapPx = 4).apply {
                addChild(headersTabBtn)
                addChild(responseTabBtn)
                addChild(timingTabBtn)
            }
        )
        addChild(
            ScrollView().apply {
                style.flexGrow = 1f
                addChild(detailText)
            }
        )
    }

    private val splitPane = SplitPane(
        orientation = Orientation.VERTICAL,
        dividerPosition = 0.58f
    ).apply {
        style.width = CssLength.percent(100f)
        style.flexGrow = 1f
        setPanes(waterfallTable, detailDrawer)
    }

    init {
        style.width = CssLength.percent(100f)
        style.height = CssLength.percent(100f)

        addChild(
            HStack(gapPx = 8).apply {
                addChild(disableCacheCheck)
                addChild(refreshButton)
                addChild(clearButton)
            }
        )
        addChild(splitPane)

        disableCacheCheck.onCheckedChanged = { checked ->
            controller.launchAsync { controller.setNetworkCacheDisabled(checked) }
        }
        clearButton.setOnClick {
            selectedRequestId = null
            controller.launchAsync { controller.clearNetwork() }
        }
        refreshButton.setOnClick {
            controller.launchAsync { controller.refreshNetwork() }
        }
        headersTabBtn.setOnClick { activeDrawerTab = "headers"; renderDetail() }
        responseTabBtn.setOnClick {
            activeDrawerTab = "response"
            val reqId = selectedRequestId ?: controller.snapshotNetworkEntries().lastOrNull()?.requestId
            if (reqId != null) {
                controller.launchAsync { controller.loadNetworkBody(reqId) }
            }
            renderDetail()
        }
        timingTabBtn.setOnClick { activeDrawerTab = "timing"; renderDetail() }
    }

    fun selectRequest(requestId: String) {
        selectedRequestId = requestId
        controller.launchAsync { controller.loadNetworkBody(requestId) }
        renderDetail()
    }

    fun render() {
        controller.withUiRenderLock {
            disableCacheCheck.isChecked = controller.cacheDisabled
            val entries = controller.snapshotNetworkEntries()
            if (selectedRequestId == null && entries.isNotEmpty()) {
                selectedRequestId = entries.last().requestId
            }
            val rows = entries.map { e ->
                val statusStr = if (e.failed) "FAILED" else e.status.toString()
                TableRow(
                    id = e.requestId,
                    cells = listOf(
                        TableCell(e.method),
                        TableCell(e.url),
                        TableCell(statusStr),
                        TableCell(e.resourceType),
                        TableCell(e.cacheLabel()),
                        TableCell("${e.encodedDataLength} B"),
                        TableCell("${e.totalMs.toInt()} ms")
                    )
                )
            }
            waterfallTable.setRows(rows)
            renderDetail()
        }
    }

    private fun renderDetail() {
        controller.withUiRenderLock {
            val entries = controller.snapshotNetworkEntries()
            val entry: DevToolsNetworkEntry? = entries.firstOrNull { it.requestId == selectedRequestId }
                ?: entries.lastOrNull()
            if (entry == null) {
                detailText.text = "No requests captured."
                return@withUiRenderLock
            }
            detailText.text = when (activeDrawerTab) {
                "response" -> entry.responseBody.ifBlank { "(response body empty or not loaded yet)" }
                "timing" -> buildString {
                    appendLine("Request URL: ${entry.url}")
                    appendLine("DNS: ${entry.dnsMs} ms")
                    appendLine("Connect: ${entry.connectMs} ms")
                    appendLine("TLS: ${entry.tlsMs} ms")
                    appendLine("TTFB: ${entry.ttfbMs} ms")
                    appendLine("Download: ${entry.downloadMs} ms")
                    append("Total: ${entry.totalMs} ms")
                }
                else -> buildString {
                    appendLine("General: ${entry.method} ${entry.url}")
                    appendLine("Status: ${if (entry.failed) entry.errorText else "${entry.status} ${entry.statusText}"}")
                    appendLine("MIME: ${entry.mimeType}")
                    appendLine("Cache: ${entry.cacheLabel()}")
                    for ((k, v) in entry.responseHeaders) {
                        appendLine("$k: $v")
                    }
                }
            }
        }
    }
}
