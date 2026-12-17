package com.nexustools.genericui.ext.webviewdevtools.ui

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.content.Table
import com.nexustools.genericui.component.content.TableCell
import com.nexustools.genericui.component.content.TableColumn
import com.nexustools.genericui.component.content.TableRow
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.ext.webviewdevtools.WebViewDevToolsController
import com.nexustools.genericui.style.css.CssLength

/**
 * Pure GenericUI DevTools Application storage inspector supporting `localStorage`,
 * `sessionStorage`, and `Cookies` [Table] viewing, editing, adding, and clearing.
 */
class DevToolsApplicationPanel(
    private val controller: WebViewDevToolsController
) : VStack(gapPx = 6) {

    var activeSection: String = "local"
        private set

    val localStorageBtn = Button(text = "Local Storage", type = BootstrapType.PRIMARY, size = BootstrapSize.SM)
    val sessionStorageBtn = Button(text = "Session Storage", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)
    val cookiesBtn = Button(text = "Cookies", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)
    val refreshBtn = Button(text = "Refresh", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)

    val keyField = TextField(placeholder = "Key / Cookie Name")
    val valueField = TextField(placeholder = "Value")
    val setButton = Button(text = "Set", type = BootstrapType.PRIMARY, size = BootstrapSize.SM)
    val deleteButton = Button(text = "Delete", type = BootstrapType.WARNING, size = BootstrapSize.SM)
    val clearButton = Button(text = "Clear All", type = BootstrapType.DANGER, size = BootstrapSize.SM)

    val sectionHeader = Text(text = "Local Storage")
    val storageTable = Table().apply {
        style.width = CssLength.percent(100f)
        style.flexGrow = 1f
        setColumns(
            listOf(
                TableColumn(id = "key", headerText = "Key"),
                TableColumn(id = "value", headerText = "Value")
            )
        )
    }

    init {
        style.width = CssLength.percent(100f)
        style.height = CssLength.percent(100f)

        addChild(
            HStack(gapPx = 4).apply {
                addChild(localStorageBtn)
                addChild(sessionStorageBtn)
                addChild(cookiesBtn)
                addChild(refreshBtn)
            }
        )
        addChild(sectionHeader)
        addChild(
            HStack(gapPx = 6).apply {
                keyField.style.flexGrow = 1f
                valueField.style.flexGrow = 1f
                addChild(keyField)
                addChild(valueField)
                addChild(setButton)
                addChild(deleteButton)
                addChild(clearButton)
            }
        )
        addChild(storageTable)

        localStorageBtn.setOnClick { activeSection = "local"; render() }
        sessionStorageBtn.setOnClick { activeSection = "session"; render() }
        cookiesBtn.setOnClick { activeSection = "cookies"; render() }
        refreshBtn.setOnClick {
            controller.launchAsync { controller.refreshStorage() }
        }

        setButton.setOnClick {
            val k = keyField.value.trim()
            val v = valueField.value
            if (k.isNotEmpty()) {
                controller.launchAsync {
                    when (activeSection) {
                        "cookies" -> controller.client.setCookie(k, v)
                        else -> controller.client.setStorageItem(activeSection, k, v)
                    }
                    controller.refreshStorage()
                }
            }
        }

        deleteButton.setOnClick {
            val k = keyField.value.trim()
            if (k.isNotEmpty()) {
                controller.launchAsync {
                    when (activeSection) {
                        "cookies" -> controller.client.deleteCookie(k)
                        else -> controller.client.removeStorageItem(activeSection, k)
                    }
                    controller.refreshStorage()
                }
            }
        }

        clearButton.setOnClick {
            controller.launchAsync {
                controller.client.clearStorage(activeSection)
                controller.refreshStorage()
            }
        }
    }

    fun render() {
        controller.withUiRenderLock {
            when (activeSection) {
                "cookies" -> {
                    sectionHeader.text = "Document Cookies (${controller.cookies.size})"
                    storageTable.setColumns(
                        listOf(
                            TableColumn(id = "name", headerText = "Name"),
                            TableColumn(id = "value", headerText = "Value"),
                            TableColumn(id = "domain", headerText = "Domain"),
                            TableColumn(id = "path", headerText = "Path")
                        )
                    )
                    storageTable.setRows(
                        controller.cookies.mapIndexed { i, c ->
                            TableRow(
                                id = "ck-$i",
                                cells = listOf(TableCell(c.name), TableCell(c.value), TableCell(c.domain), TableCell(c.path))
                            )
                        }
                    )
                }
                "session" -> {
                    sectionHeader.text = "Session Storage (${controller.sessionStorageEntries.size})"
                    storageTable.setColumns(
                        listOf(
                            TableColumn(id = "key", headerText = "Key"),
                            TableColumn(id = "value", headerText = "Value")
                        )
                    )
                    storageTable.setRows(
                        controller.sessionStorageEntries.mapIndexed { i, e ->
                            TableRow(id = "ss-$i", cells = listOf(TableCell(e.key), TableCell(e.value)))
                        }
                    )
                }
                else -> {
                    sectionHeader.text = "Local Storage (${controller.localStorageEntries.size})"
                    storageTable.setColumns(
                        listOf(
                            TableColumn(id = "key", headerText = "Key"),
                            TableColumn(id = "value", headerText = "Value")
                        )
                    )
                    storageTable.setRows(
                        controller.localStorageEntries.mapIndexed { i, e ->
                            TableRow(id = "ls-$i", cells = listOf(TableCell(e.key), TableCell(e.value)))
                        }
                    )
                }
            }
        }
    }
}
