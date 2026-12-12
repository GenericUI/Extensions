@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webviewdevtools.ui

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.ext.webviewdevtools.WebViewDevToolsController
import com.nexustools.genericui.style.css.CssLength
import kotlin.concurrent.atomics.AtomicBoolean

/**
 * Pure GenericUI DevTools Console panel providing level filters, search input, clear button,
 * scrollable message history, and a live NJS REPL expression input.
 */
class DevToolsConsolePanel(
    private val controller: WebViewDevToolsController
) : VStack(gapPx = 6) {

    var activeLevelFilter: String = "all"
        private set
    private val renderLock = AtomicBoolean(false)
    private var lastRenderedFilter: String = ""
    private var lastRenderedSearch: String = ""
    private var lastRenderedEntries: List<com.nexustools.genericui.ext.webviewdevtools.DevToolsConsoleEntry> = emptyList()

    val filterField = TextField(placeholder = "Filter console...")
    val clearButton = Button(text = "Clear", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)
    val allFilterButton = Button(text = "All", type = BootstrapType.PRIMARY, size = BootstrapSize.SM)
    val logFilterButton = Button(text = "Log", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)
    val warnFilterButton = Button(text = "Warn", type = BootstrapType.WARNING, size = BootstrapSize.SM)
    val errorFilterButton = Button(text = "Error", type = BootstrapType.DANGER, size = BootstrapSize.SM)

    val entriesList = VStack(gapPx = 4)
    val logScroll = ScrollView().apply {
        style.flexGrow = 1f
        style.width = CssLength.percent(100f)
        addChild(entriesList)
    }

    val replInput = TextField(placeholder = "Evaluate JavaScript in NJS (\$0, \$(sel), \$\$(sel))")
    val replRunButton = Button(text = "Run", type = BootstrapType.PRIMARY, size = BootstrapSize.SM)

    init {
        style.width = CssLength.percent(100f)
        style.height = CssLength.percent(100f)

        addChild(
            HStack(gapPx = 4).apply {
                addChild(allFilterButton)
                addChild(logFilterButton)
                addChild(warnFilterButton)
                addChild(errorFilterButton)
                filterField.style.flexGrow = 1f
                addChild(filterField)
                addChild(clearButton)
            }
        )
        addChild(logScroll)
        addChild(
            HStack(gapPx = 6).apply {
                replInput.style.flexGrow = 1f
                addChild(replInput)
                addChild(replRunButton)
            }
        )

        allFilterButton.setOnClick { activeLevelFilter = "all"; render() }
        logFilterButton.setOnClick { activeLevelFilter = "log"; render() }
        warnFilterButton.setOnClick { activeLevelFilter = "warn"; render() }
        errorFilterButton.setOnClick { activeLevelFilter = "error"; render() }
        filterField.onValueChanged = { render() }

        clearButton.setOnClick {
            controller.launchAsync { controller.clearConsole() }
        }

        val submitRepl: (String) -> Unit = { expr ->
            if (expr.isNotBlank()) {
                replInput.value = ""
                controller.launchAsync {
                    controller.evaluateConsoleExpression(expr)
                }
            }
        }
        replRunButton.setOnClick { submitRepl(replInput.value) }
        replInput.onSubmit = submitRepl
    }

    fun render() {
        while (!renderLock.compareAndSet(false, true)) {
            // serialize UI rebuilds across background CDP notifications and UI filter events
        }
        try {
            val filter = activeLevelFilter
            val search = filterField.value.trim().lowercase()
            val snapshot = controller.snapshotConsoleEntries()
            val canAppendOnly = filter == lastRenderedFilter &&
                search == lastRenderedSearch &&
                snapshot.size >= lastRenderedEntries.size &&
                (0 until lastRenderedEntries.size).all { idx -> snapshot[idx] === lastRenderedEntries[idx] }

            if (canAppendOnly && snapshot.size == lastRenderedEntries.size) {
                return
            }

            val entriesToAdd = if (canAppendOnly) {
                snapshot.subList(lastRenderedEntries.size, snapshot.size)
            } else {
                entriesList.clearChildren()
                snapshot
            }
            for (entry in entriesToAdd) {
                val lvl = entry.level.lowercase()
                if (filter != "all") {
                    val matchesLvl = when (filter) {
                        "log" -> lvl == "log" || lvl == "info" || lvl == "debug" || lvl == "result" || lvl == "command"
                        "warn" -> lvl == "warn" || lvl == "warning"
                        "error" -> lvl == "error" || entry.isException
                        else -> true
                    }
                    if (!matchesLvl) continue
                }
                if (search.isNotEmpty() && !entry.message.lowercase().contains(search) && !entry.sourceId.lowercase().contains(search)) {
                    continue
                }
                val badgeType = when {
                    lvl == "error" || entry.isException -> BootstrapType.DANGER
                    lvl == "warn" || lvl == "warning" -> BootstrapType.WARNING
                    lvl == "command" -> BootstrapType.INFO
                    else -> BootstrapType.SECONDARY
                }
                entriesList.addChild(
                    HStack(gapPx = 6).apply {
                        addChild(Badge(text = lvl, type = badgeType))
                        addChild(Text(text = entry.message))
                    }
                )
            }
            lastRenderedFilter = filter
            lastRenderedSearch = search
            lastRenderedEntries = snapshot
        } finally {
            renderLock.store(false)
        }
    }
}
