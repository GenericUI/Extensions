package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.component.action.ToggleButton
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.knode.aitooling.providers.AiReasoningLevel
import com.nexustools.knode.aitooling.providers.AiReasoningMode
import com.nexustools.knode.aitooling.session.DEFAULT_REASONING_LEVEL_OPTIONS

/**
 * Reusable [Composite] pairing a Fast Send toggle ([ToggleButton], mapping to
 * [AiReasoningMode.NONE]) with a reasoning-level selector populated from
 * [DEFAULT_REASONING_LEVEL_OPTIONS].
 */
class AiReasoningControls(
    initialLevel: AiReasoningLevel = AiReasoningLevel.MEDIUM,
    initialFastSend: Boolean = false
) : Composite(classPrefix = "ai-reasoning-controls") {

    private val controlsRow: HStack = HStack(gap = SpacingScale.S1).apply {
        bootstrap.alignItems = AlignItems.CENTER
    }

    val fastSendToggle: ToggleButton = ToggleButton(
        text = "⚡ Fast Send",
        selected = initialFastSend,
        type = BootstrapType.SECONDARY,
        size = BootstrapSize.SM
    )

    val reasoningLevelSelect: Select = Select(
        options = DEFAULT_REASONING_LEVEL_OPTIONS.map { opt ->
            SelectOption(
                value = opt.level.wireValue,
                label = "🧠 ${opt.shortLabel ?: opt.title}"
            )
        },
        selectedValue = initialLevel.wireValue
    )

    var selectedReasoningLevel: AiReasoningLevel = initialLevel
        set(value) {
            if (field == value) return
            field = value
            suppressSelectionSync = true
            try {
                reasoningLevelSelect.selectedValue = value.wireValue
            } finally {
                suppressSelectionSync = false
            }
            onReasoningLevelChanged?.invoke(value)
        }

    var isFastSendEnabled: Boolean = initialFastSend
        set(value) {
            if (field == value) return
            field = value
            suppressToggleSync = true
            try {
                fastSendToggle.isSelected = value
            } finally {
                suppressToggleSync = false
            }
            reasoningLevelSelect.isEnabled = !value
            onFastSendToggled?.invoke(value)
        }

    val effectiveReasoningMode: AiReasoningMode
        get() = if (isFastSendEnabled) {
            AiReasoningMode.NONE
        } else {
            AiReasoningMode.fromLevel(selectedReasoningLevel)
        }

    var onReasoningLevelChanged: ((AiReasoningLevel) -> Unit)? = null
    var onFastSendToggled: ((Boolean) -> Unit)? = null

    private var suppressSelectionSync: Boolean = false
    private var suppressToggleSync: Boolean = false

    init {
        AiChatExtension.ensureStyleSheetRegistered()
        addClass("ai-reasoning-controls")

        reasoningLevelSelect.isEnabled = !initialFastSend
        fastSendToggle.onToggleChanged = { selected ->
            if (!suppressToggleSync) {
                isFastSendEnabled = selected
            }
        }
        reasoningLevelSelect.onSelectionChanged = { wireValue ->
            if (!suppressSelectionSync) {
                val resolved = AiReasoningLevel.fromWireValue(wireValue) ?: AiReasoningLevel.MEDIUM
                selectedReasoningLevel = resolved
            }
        }

        controlsRow.addChild(fastSendToggle)
        controlsRow.addChild(reasoningLevelSelect)
        addCompositeChild(controlsRow)
    }
}
