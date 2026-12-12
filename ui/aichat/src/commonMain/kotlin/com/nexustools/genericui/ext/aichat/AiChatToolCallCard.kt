package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.component.content.ImageView
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue

/**
 * Interactive UI card representing a single [AiChatToolCallInfo], displaying:
 * - Live / completed tool status label (`getLiveStatusLabel` / `getCompletedStatusLabel`)
 * - Partial-JSON argument pills rendered from streaming `partialArgs`
 * - Decoded `previewBase64` snapshot image via [ImageSource.fromBytes]
 * - Expandable JSON inspector rendered via [AiChatCodeBlockRenderer]
 */
class AiChatToolCallCard(
    toolCall: AiChatToolCallInfo,
    initiallyExpanded: Boolean = false,
    private val codeBlockRenderer: AiChatCodeBlockRenderer = AiChatExtension.codeBlockRenderer
) : VStack(gap = SpacingScale.S1) {

    var currentToolCall: AiChatToolCallInfo = toolCall
        private set

    var isDetailsExpanded: Boolean = initiallyExpanded
        private set

    var lastPreviewImageSource: ImageSource? = null
        private set

    private val headerRow = HStack(gap = SpacingScale.S1).apply {
        bootstrap.alignItems = AlignItems.CENTER
    }
    private val headerText = Text()
    val argPillsRow: HStack = HStack(gap = SpacingScale.S1).apply {
        addClass("ai-tool-arg-pills")
        bootstrap.flexWrap = FlexWrap.WRAP
        isVisible = false
    }
    val previewImageView: ImageView = ImageView(objectFit = ObjectFit.CONTAIN, placeholderUrl = null).apply {
        addClass("ai-tool-preview-image")
        style.maxWidth = CssLength.px(320)
        style.maxHeight = CssLength.px(240)
        isVisible = false
    }
    private val argPills = mutableListOf<Badge>()

    private val detailsCodeBlock = codeBlockRenderer.renderCodeBlock(
        code = formatInspectorPayload(toolCall),
        languageTag = "json",
        widthPx = 520,
        heightPx = 160
    ).also { rendered ->
        rendered.component.isVisible = initiallyExpanded
    }

    init {
        AiChatExtension.ensureStyleSheetRegistered()
        addClass("ai-tool-call-card")

        headerRow.addChild(headerText)
        headerRow.setOnClick {
            toggleDetails()
        }

        addChild(headerRow)
        addChild(argPillsRow)
        addChild(previewImageView)
        addChild(detailsCodeBlock.component)
        refreshUi()
    }

    val summaryLabel: String
        get() {
            val icon = when (currentToolCall.status) {
                AiToolCallStatus.STREAMING_ARGS, AiToolCallStatus.PENDING -> "⋯"
                AiToolCallStatus.RUNNING -> "⟳"
                AiToolCallStatus.COMPLETED -> "✓"
                AiToolCallStatus.FAILED -> "✕"
                AiToolCallStatus.CANCELLED -> "⊘"
            }
            val customLabel = currentToolCall.statusLabel.trim()
            val body = if (customLabel.isNotEmpty()) {
                customLabel
            } else {
                "Tool: ${currentToolCall.name} — ${currentToolCall.status.label}"
            }
            val durationSuffix = currentToolCall.durationMs.takeIf { it > 0 }?.let { " (${it}ms)" }.orEmpty()
            return "$icon $body$durationSuffix"
        }

    fun getArgPills(): List<Badge> = argPills.toList()

    fun updateToolCall(toolCall: AiChatToolCallInfo) {
        currentToolCall = toolCall
        detailsCodeBlock.updateCode(formatInspectorPayload(toolCall), "json")
        refreshUi()
    }

    fun toggleDetails() {
        isDetailsExpanded = !isDetailsExpanded
        detailsCodeBlock.component.isVisible = isDetailsExpanded
    }

    private fun refreshUi() {
        headerText.text = summaryLabel
        applyStatusStyling()
        rebuildArgPills()
        refreshPreviewImage()
    }

    private fun rebuildArgPills() {
        argPillsRow.clearChildren()
        argPills.clear()

        val entries = currentToolCall.partialArgs.mapEntries
        if (entries.isEmpty()) {
            argPillsRow.isVisible = false
            return
        }

        for ((key, value) in entries) {
            val formattedVal = formatPillValue(value)
            val badge = Badge(
                text = "$key: $formattedVal",
                type = BootstrapType.SECONDARY,
                pill = true
            ).apply {
                addClass("ai-tool-arg-pill")
            }
            argPills.add(badge)
            argPillsRow.addChild(badge)
        }
        argPillsRow.isVisible = true
    }

    private fun refreshPreviewImage() {
        val rawBase64 = currentToolCall.previewBase64?.trim().orEmpty()
        if (rawBase64.isEmpty()) {
            lastPreviewImageSource = null
            previewImageView.isVisible = false
            return
        }
        val cleanBase64 = rawBase64.substringAfter("base64,", rawBase64).trim()
        val decoded = KNodeBuffer.from(cleanBase64, KNodeBufferEncoding.BASE64).toByteArray()
        if (decoded.isEmpty()) {
            lastPreviewImageSource = null
            previewImageView.isVisible = false
            return
        }
        val source = ImageSource.fromBytes(decoded)
        lastPreviewImageSource = source
        previewImageView.loadImage(source)
        previewImageView.isVisible = true
    }

    private fun applyStatusStyling() {
        removeClass("ai-tool-status-completed")
        removeClass("ai-tool-status-failed")
        removeClass("ai-tool-status-running")
        removeClass("ai-tool-status-cancelled")
        removeClass("ai-tool-status-pending")
        val statusClass = when (currentToolCall.status) {
            AiToolCallStatus.COMPLETED -> "ai-tool-status-completed"
            AiToolCallStatus.FAILED -> "ai-tool-status-failed"
            AiToolCallStatus.RUNNING, AiToolCallStatus.STREAMING_ARGS -> "ai-tool-status-running"
            AiToolCallStatus.CANCELLED -> "ai-tool-status-cancelled"
            AiToolCallStatus.PENDING -> "ai-tool-status-pending"
        }
        addClass(statusClass)
    }

    private fun formatPillValue(value: BinaryValue): String = when {
        value.isNull -> "null"
        value.isString -> value.asString().orEmpty()
        value.isBoolean -> value.asBoolean().toString()
        value.isInteger -> value.asLong().toString()
        value.isFloatingPoint -> value.asDouble().toString()
        else -> BinaryObjectCodec.valueToJson(value)
    }

    companion object {
        fun formatInspectorPayload(call: AiChatToolCallInfo): String = buildString {
            appendLine("// Tool Call: ${call.name} (id: ${call.id})")
            appendLine("// Arguments:")
            appendLine(call.rawArgs.ifBlank { "{}" })
            val err = call.errorMessage
            val res = call.resultText
            if (!err.isNullOrBlank()) {
                appendLine()
                appendLine("// Error:")
                append(err)
            } else if (!res.isNullOrBlank()) {
                appendLine()
                appendLine("// Result:")
                append(res)
            }
        }
    }
}
