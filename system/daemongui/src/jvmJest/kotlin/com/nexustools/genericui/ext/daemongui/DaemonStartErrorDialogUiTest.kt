package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.core.AbstractContainerNativeImpl
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.dialog.DialogPresentationStyle
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonExecutableNotFoundException
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSpec
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonStartupFailure
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.genericui.nativeimpl.dialog.DialogWindowNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.swing.SwingContainerImpl
import com.nexustools.genericui.swing.SwingNativeFactory
import com.nexustools.genericui.system.ClipboardService
import com.nexustools.genericui.system.SystemClipboard
import com.nexustools.genericui.threading.DefaultUiThreadDispatcherNativeImpl
import com.nexustools.genericui.threading.UiThreadDispatcherNativeImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class InMemoryTestClipboardService : ClipboardService {
    var stored: String? = null
    override var isDisposed: Boolean = false
    override fun hasText(): Boolean = stored != null
    override fun getText(): String? = stored
    override fun setText(text: String) {
        stored = text
    }
    override fun clear() {
        stored = null
    }
    override fun dispose() {
        isDisposed = true
    }
}

private class HeadlessTestDialogWindowNativeImpl(
    private val delegate: SwingContainerImpl = SwingContainerImpl("dialog")
) : DialogWindowNativeImpl<Any>, AbstractContainerNativeImpl<Any> by delegate {

    private var titleText: String = ""
    private var presentation: DialogPresentationStyle = DialogPresentationStyle.MODELESS
    private var closeListener: (() -> Unit)? = null

    var showCalls: Int = 0
    var lastOwner: WindowNativeImpl<*>? = null
    var lastModal: Boolean = true
    var closed: Boolean = false

    override fun setTitle(title: String) {
        titleText = title
    }

    override fun getTitle(): String = titleText

    override fun setPresentationStyle(style: DialogPresentationStyle) {
        presentation = style
    }

    override fun getPresentationStyle(): DialogPresentationStyle = presentation

    override fun setModal(modal: Boolean) {
        lastModal = modal
    }

    override fun setFullscreen(fullscreen: Boolean) {}

    override fun showDialog(ownerWindow: WindowNativeImpl<*>?) {
        showCalls++
        lastOwner = ownerWindow
        closed = false
    }

    override fun closeDialog() {
        closed = true
        closeListener?.invoke()
    }

    override fun setOnDialogClosed(listener: (() -> Unit)?) {
        closeListener = listener
    }
}

private class HeadlessTestStandardDialogs : StandardDialogsNativeImpl {
    val alerts = mutableListOf<Pair<String, String>>()
    override var isDisposed: Boolean = false
    override fun dispose() {
        isDisposed = true
    }
    override fun showAlert(
        owner: WindowNativeImpl<*>?,
        title: String,
        message: String,
        type: BootstrapType,
        okButtonText: String,
        onDismissed: () -> Unit
    ) {
        alerts += title to message
    }
    override fun showConfirm(
        owner: WindowNativeImpl<*>?,
        title: String,
        message: String,
        confirmText: String,
        cancelText: String,
        type: BootstrapType,
        onResult: (Boolean) -> Unit
    ) {}
    override fun showPrompt(
        owner: WindowNativeImpl<*>?,
        title: String,
        message: String,
        defaultValue: String,
        placeholder: String,
        confirmText: String,
        cancelText: String,
        onResult: (String?) -> Unit
    ) {}
    override fun showChoice(
        owner: WindowNativeImpl<*>?,
        title: String,
        message: String,
        options: List<String>,
        selectedIndex: Int,
        onResult: (Int?) -> Unit
    ) {}
    override fun showColorChooser(
        owner: WindowNativeImpl<*>?,
        title: String,
        initialColor: RgbaColor,
        onResult: (RgbaColor?) -> Unit
    ) {}
}

private class HeadlessDaemonUiFactory(
    delegate: SwingNativeFactory = SwingNativeFactory(),
    override val supportsDialogWindows: Boolean = true
) : NativeFactory by delegate {
    val clipboard = InMemoryTestClipboardService()
    val createdDialogs = mutableListOf<HeadlessTestDialogWindowNativeImpl>()
    val standardDialogs = HeadlessTestStandardDialogs()
    private val dispatcher = DefaultUiThreadDispatcherNativeImpl(isSplitThreadingEnabled = false)

    override val supportsClipboardService: Boolean = true
    override fun createClipboardService(): ClipboardService = clipboard
    override fun createDialogWindow(): DialogWindowNativeImpl<*> =
        HeadlessTestDialogWindowNativeImpl().also { createdDialogs += it }
    override fun createStandardDialogs(): StandardDialogsNativeImpl = standardDialogs
    override fun createUiThreadDispatcher(): UiThreadDispatcherNativeImpl = dispatcher
}

@JestSuite
val daemonStartErrorDialogUiSuite: JestSuiteNode = jestSuite("DaemonStartErrorDialogUiTest") {

    beforeEach {
        GenericUI.resetForTests()
        ServiceWorkerExtension.resetForTests()
        DaemonGuiExtension.resetForTesting()
    }

    afterEach {
        GenericUI.resetForTests()
        ServiceWorkerExtension.resetForTests()
        DaemonGuiExtension.resetForTesting()
    }

    it("copies full report to SystemClipboard and reuses single modeless dialog in DaemonGuiServiceWorker", timeoutMs = 15_000L) {
        val factory = HeadlessDaemonUiFactory(supportsDialogWindows = true)
        GenericUI.initialize(factory)

        val failure = DaemonStartupFailure(
            daemonId = "caster-daemon",
            displayName = "Episode Caster Daemon",
            stage = "locate",
            summary = "Missing executable",
            executablePath = "caster-daemon",
            stackTrace = "DaemonExecutableNotFoundException: missing"
        )
        val dialog = DaemonStartErrorDialog(failure)
        expect(dialog.copyReportToClipboard()).toBe(true)
        expect(dialog.copyButton.text).toBe("Copied!")
        expect(dialog.clipboardStatusText.text).toBe("Error report copied to clipboard.")
        expect(SystemClipboard.getText()).toBe(failure.formatCopyableReport())

        // ServiceWorker opens one modeless ownerless dialog and updates it on repeated errors
        DaemonGuiExtension.install(
            DaemonGuiOptions(
                daemonId = "caster-daemon",
                daemonDisplayName = "Episode Caster Daemon",
                daemonExecutableName = "caster-daemon",
                ipcEndpointName = "caster-ipc"
            )
        )
        ServiceWorkerExtension.installLoopbackRuntime(isSupported = true, backendTarget = BackendTarget.Swing)
        val worker = object : DaemonGuiServiceWorker() {
            override fun createDaemonSpec(): DaemonSpec {
                throw DaemonExecutableNotFoundException("Not bundled")
            }
        }
        ServiceWorkerExtension.registerWorkerFactory { worker }
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)

        expect(factory.createdDialogs.size).toEqual(1)
        val nativeDlg = factory.createdDialogs.single()
        expect(nativeDlg.lastModal).toBe(false)
        expect(nativeDlg.lastOwner).toBeNull()
        expect(nativeDlg.showCalls).toEqual(1)
        expect(nativeDlg.getTitle()).toBe("Failed to Start Episode Caster Daemon")

        // Second error reuses the same open dialog instead of creating a second window
        worker.startOrRetryDaemon()
        expect(factory.createdDialogs.size).toEqual(1)
        expect(nativeDlg.showCalls).toEqual(2)

        worker.performStop()
        expect(nativeDlg.closed).toBe(true)
    }

    it("falls back to Dialogs.alert when active factory does not support dialog windows", timeoutMs = 15_000L) {
        val factory = HeadlessDaemonUiFactory(supportsDialogWindows = false)
        GenericUI.initialize(factory)

        DaemonGuiExtension.install(
            DaemonGuiOptions(
                daemonId = "alert-daemon",
                daemonDisplayName = "Alert Daemon",
                daemonExecutableName = "alert-daemon"
            )
        )
        ServiceWorkerExtension.installLoopbackRuntime(isSupported = true, backendTarget = BackendTarget.Swing)
        val worker = object : DaemonGuiServiceWorker() {
            override fun createDaemonSpec(): DaemonSpec {
                throw DaemonExecutableNotFoundException("Missing binary for alert fallback")
            }
        }
        ServiceWorkerExtension.registerWorkerFactory { worker }
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)

        expect(factory.createdDialogs.isEmpty()).toBe(true)
        expect(factory.standardDialogs.alerts.size).toEqual(1)
        expect(factory.standardDialogs.alerts.single().first).toBe("Failed to Start Alert Daemon")
        expect(factory.standardDialogs.alerts.single().second.contains("Missing binary for alert fallback")).toBe(true)

        worker.performStop()
    }

    it("DaemonLogViewerFragment copies filtered logs to SystemClipboard and marshals live supervisor updates onto UI thread", timeoutMs = 15_000L) {
        val factory = HeadlessDaemonUiFactory(supportsDialogWindows = true)
        GenericUI.initialize(factory)

        val viewer = DaemonLogViewerFragment()
        viewer.appendLog(com.nexustools.knode.daemon.DaemonLogLevel.INFO, "HTTP", "request ok", 10L)
        viewer.appendLog(com.nexustools.knode.daemon.DaemonLogLevel.ERROR, "SQL", "query failed", 20L)
        viewer.setScopeFilter("SQL")

        expect(viewer.copyFilteredLogsToClipboard()).toBe(true)
        expect(viewer.copyButton.text).toBe("Copied!")
        expect(SystemClipboard.getText()).toBe(viewer.exportFilteredLogs())
        expect(SystemClipboard.getText()?.contains("query failed")).toBe(true)
        expect(SystemClipboard.getText()?.contains("request ok")).toBe(false)

        val sup = com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor()
        viewer.setScopeFilter("")
        viewer.bindSupervisor(sup)
        sup.appendLog(com.nexustools.knode.daemon.DaemonLogLevel.WARN, "Relay", "ui marshaled line 1")
        expect(viewer.filteredEntries.any { it.message == "ui marshaled line 1" }).toBe(true)

        // Burst within 50ms coalesces and delivers trailing update onto UI thread
        sup.appendLog(com.nexustools.knode.daemon.DaemonLogLevel.ERROR, "Relay", "ui coalesced burst 2")
        var attempts = 0
        while (viewer.filteredEntries.none { it.message == "ui coalesced burst 2" } && attempts < 50) {
            kotlinx.coroutines.delay(15L)
            attempts++
        }
        expect(viewer.filteredEntries.any { it.message == "ui coalesced burst 2" }).toBe(true)

        viewer.onDestroy()
        sup.dispose()
    }
}
