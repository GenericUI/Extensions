package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.form.TextArea
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Heading
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.css.CssGenericFontFamily
import com.nexustools.genericui.enums.dialog.DialogPresentationStyle
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonStartupFailure
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssFontFamily
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.system.SystemClipboard
import com.nexustools.knode.daemon.DaemonExitCodes

/**
 * Modeless top-level diagnostic dialog displaying structured [DaemonStartupFailure] details,
 * a read-only selectable multiline report area, clipboard copy, optional retry, and close actions.
 */
open class DaemonStartErrorDialog(
    initialFailure: DaemonStartupFailure,
    private var onRetry: (() -> Unit)? = null
) : DialogWindow(
    title = buildDialogTitle(initialFailure),
    modal = false,
    presentationStyle = DialogPresentationStyle.MODELESS
) {
    private var currentFailure: DaemonStartupFailure = initialFailure

    val heading: Heading = Heading(
        text = buildHeadingText(initialFailure),
        level = 4
    )
    val summaryText: Text = Text(
        text = initialFailure.summary,
        paragraph = true
    )
    val detailsText: Text = Text(
        text = buildDetailsLine(initialFailure),
        paragraph = true
    )
    val reportArea: TextArea = TextArea(
        value = initialFailure.formatCopyableReport(),
        rows = 14
    ).apply {
        isReadOnly = true
        style.fontFamily = CssFontFamily.generic(CssGenericFontFamily.MONOSPACE)
        style.fontSize = CssLength.px(12)
        style.width = CssLength.percent(100f)
        style.flexGrow = 1f
    }
    val clipboardStatusText: Text = Text("").apply {
        isVisible = false
    }
    val copyButton: Button = Button(
        text = "Copy Stacktrace",
        type = BootstrapType.PRIMARY,
        size = BootstrapSize.SM
    )
    val retryButton: Button = Button(
        text = "Retry Start",
        type = BootstrapType.WARNING,
        size = BootstrapSize.SM
    )
    val closeButton: Button

    val currentStartupFailure: DaemonStartupFailure
        get() = currentFailure

    init {
        addClass("gui-daemon-start-error-dialog")
        setPreferredSize(Size(680, 460))
        setMinWindowSize(Size(480, 320))

        detailsText.isVisible = detailsText.text.isNotBlank()
        retryButton.isVisible = onRetry != null

        val content = VStack(SpacingScale.S2).apply {
            style.padding = CssEdgeLengths.all(CssLength.px(16))
            style.width = CssLength.percent(100f)
            style.height = CssLength.percent(100f)
            style.flexGrow = 1f
            addChild(heading)
            addChild(summaryText)
            addChild(detailsText)
            addChild(reportArea)
            addChild(clipboardStatusText)
        }
        setContent(content)

        copyButton.onClick = { copyReportToClipboard() }
        retryButton.onClick = {
            val retryCallback = onRetry
            close()
            retryCallback?.invoke()
        }

        addLeftButton(copyButton)
        addRightButton(retryButton)
        closeButton = addCloseButton(
            text = "Close",
            type = BootstrapType.SECONDARY,
            size = BootstrapSize.SM
        )
    }

    fun update(
        failure: DaemonStartupFailure,
        onRetry: (() -> Unit)? = this.onRetry
    ) {
        currentFailure = failure
        this.onRetry = onRetry
        title = buildDialogTitle(failure)
        heading.text = buildHeadingText(failure)
        summaryText.text = failure.summary
        val details = buildDetailsLine(failure)
        detailsText.text = details
        detailsText.isVisible = details.isNotBlank()
        reportArea.value = failure.formatCopyableReport()
        copyButton.text = "Copy Stacktrace"
        clipboardStatusText.text = ""
        clipboardStatusText.isVisible = false
        retryButton.isVisible = onRetry != null
    }

    fun copyReportToClipboard(): Boolean {
        val report = currentFailure.formatCopyableReport()
        if (!SystemClipboard.isSupported) {
            clipboardStatusText.text = "Clipboard unavailable on this backend — select and copy from the box above."
            clipboardStatusText.isVisible = true
            return false
        }
        return try {
            SystemClipboard.setText(report)
            copyButton.text = "Copied!"
            clipboardStatusText.text = "Error report copied to clipboard."
            clipboardStatusText.isVisible = true
            true
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            clipboardStatusText.text = "Could not copy to clipboard: ${t.message ?: "select and copy above."}"
            clipboardStatusText.isVisible = true
            false
        }
    }

    private companion object {
        fun buildDialogTitle(failure: DaemonStartupFailure): String {
            val name = failure.displayName.ifBlank { failure.daemonId.ifBlank { "Daemon" } }
            return "Failed to Start $name"
        }

        fun buildHeadingText(failure: DaemonStartupFailure): String {
            val name = failure.displayName.ifBlank { failure.daemonId.ifBlank { "Daemon" } }
            return "$name could not be started (${failure.stage})"
        }

        fun buildDetailsLine(failure: DaemonStartupFailure): String = buildList {
            if (failure.exitCode != null) {
                add("Exit: ${failure.exitCode} (${DaemonExitCodes.describe(failure.exitCode)})")
            } else if (!failure.signal.isNullOrBlank()) {
                add("Signal: ${failure.signal}")
            }
            if (failure.executablePath.isNotBlank()) {
                add("Executable: ${failure.executablePath}")
            }
            if (failure.ipcEndpoint.isNotBlank()) {
                add("IPC: ${failure.ipcEndpoint}")
            }
        }.joinToString(" | ")
    }
}
