package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.FlexWrap

/**
 * Decoupled rich-text formatting toolbar [Composite] wired to a [WysiwygCommandController]
 * (or [WysiwygEditor]), automatically updating active mark states and disabling formatting
 * actions when not in [WysiwygEditMode.USER_STYLED].
 */
open class WysiwygToolbar(
    controller: WysiwygCommandController? = null
) : Composite(
    classPrefix = "wysiwyg-toolbar",
    tagName = "genericui:wysiwyg-toolbar"
) {
    private val row = HStack(gapPx = 4).apply {
        addClass("wysiwyg-toolbar")
        flexWrap = FlexWrap.WRAP
        bootstrap.alignItems = AlignItems.CENTER
    }

    val boldButton: StyledButton = toolbarButton("B", "Bold (Ctrl+B)") { activeController?.toggleBold() }
    val italicButton: StyledButton = toolbarButton("I", "Italic (Ctrl+I)") { activeController?.toggleItalic() }
    val underlineButton: StyledButton = toolbarButton("U", "Underline (Ctrl+U)") { activeController?.toggleUnderline() }
    val strikeButton: StyledButton = toolbarButton("S", "Strikethrough") { activeController?.toggleStrikethrough() }
    val inlineCodeButton: StyledButton = toolbarButton("<>", "Inline Code") { activeController?.toggleInlineCode() }
    val heading1Button: StyledButton = toolbarButton("H1", "Heading 1") { activeController?.setHeading(1) }
    val heading2Button: StyledButton = toolbarButton("H2", "Heading 2") { activeController?.setHeading(2) }
    val heading3Button: StyledButton = toolbarButton("H3", "Heading 3") { activeController?.setHeading(3) }
    val bulletListButton: StyledButton = toolbarButton("• List", "Bullet List") { activeController?.toggleBulletList() }
    val orderedListButton: StyledButton = toolbarButton("1. List", "Ordered List") { activeController?.toggleOrderedList() }
    val taskListButton: StyledButton = toolbarButton("☑ Task", "Task List") { activeController?.toggleTaskList() }
    val blockquoteButton: StyledButton = toolbarButton("❝", "Blockquote") { activeController?.toggleBlockquote() }
    val codeBlockButton: StyledButton = toolbarButton("{ }", "Code Block") { activeController?.toggleCodeBlock() }
    val tableButton: StyledButton = toolbarButton("Table", "Insert Table") { activeController?.insertTable() }
    val dividerButton: StyledButton = toolbarButton("―", "Insert Divider") { activeController?.insertDivider() }
    val clearFormatButton: StyledButton = toolbarButton("Tx", "Clear Formatting") { activeController?.clearFormatting() }
    val undoButton: StyledButton = toolbarButton("↶", "Undo (Ctrl+Z)") { activeController?.undo() }
    val redoButton: StyledButton = toolbarButton("↷", "Redo (Ctrl+Shift+Z)") { activeController?.redo() }

    private val formattingButtons: List<StyledButton> = listOf(
        boldButton, italicButton, underlineButton, strikeButton, inlineCodeButton,
        heading1Button, heading2Button, heading3Button,
        bulletListButton, orderedListButton, taskListButton,
        blockquoteButton, codeBlockButton, tableButton, dividerButton, clearFormatButton
    )

    private var boundController: WysiwygCommandController? = null
    private val docChangeSync: (WysiwygDocumentChangeEvent) -> Unit = { syncActiveStates() }
    private val selChangeSync: (WysiwygSelection) -> Unit = { syncActiveStates() }

    val activeController: WysiwygCommandController?
        get() = boundController

    init {
        WysiwygExtension.ensureStyleSheetRegistered()
        addClass("wysiwyg-toolbar")
        val allButtons = formattingButtons + listOf(undoButton, redoButton)
        for (btn in allButtons) {
            row.addChild(btn)
        }
        addCompositeChild(row)
        bindController(controller)
    }

    fun bindEditor(editor: WysiwygEditor?) {
        bindController(editor?.commandController)
    }

    fun bindController(controller: WysiwygCommandController?) {
        boundController?.document?.let { prevDoc ->
            prevDoc.removeDocumentChangeListener(docChangeSync)
            prevDoc.removeSelectionChangeListener(selChangeSync)
        }
        boundController = controller
        controller?.document?.let { nextDoc ->
            nextDoc.addDocumentChangeListener(docChangeSync)
            nextDoc.addSelectionChangeListener(selChangeSync)
        }
        syncActiveStates()
    }

    fun syncActiveStates() {
        val ctrl = boundController
        val richAllowed = ctrl?.canFormatRichText == true
        for (btn in formattingButtons) {
            btn.isEnabled = richAllowed
        }
        undoButton.isEnabled = ctrl?.canUndo == true
        redoButton.isEnabled = ctrl?.canRedo == true

        val style = ctrl?.activeInlineStyle() ?: WysiwygInlineStyle.DEFAULT
        val block = ctrl?.activeBlock()

        toggleActive(boldButton, style.bold)
        toggleActive(italicButton, style.italic)
        toggleActive(underlineButton, style.underline || style.underlineDecoration == WysiwygUnderlineStyle.SOLID)
        toggleActive(strikeButton, style.strikethrough)
        toggleActive(inlineCodeButton, style.inlineCode)
        toggleActive(heading1Button, block is WysiwygHeadingBlock && block.clampedLevel == 1)
        toggleActive(heading2Button, block is WysiwygHeadingBlock && block.clampedLevel == 2)
        toggleActive(heading3Button, block is WysiwygHeadingBlock && block.clampedLevel == 3)
        toggleActive(bulletListButton, block is WysiwygListBlock && block.kind == WysiwygListKind.BULLET)
        toggleActive(orderedListButton, block is WysiwygListBlock && block.kind == WysiwygListKind.ORDERED)
        toggleActive(taskListButton, block is WysiwygListBlock && block.kind == WysiwygListKind.TASK)
        toggleActive(blockquoteButton, block is WysiwygBlockquoteBlock)
        toggleActive(codeBlockButton, block is WysiwygCodeBlock)
    }

    private fun toggleActive(button: StyledButton, active: Boolean) {
        if (active) button.addClass("active") else button.removeClass("active")
    }

    private fun toolbarButton(
        label: String,
        tooltip: String,
        action: () -> Unit
    ): StyledButton = StyledButton(
        text = label,
        type = null,
        size = BootstrapSize.SM
    ).apply {
        addClass("wysiwyg-toolbar-btn")
        tooltipText = tooltip
        onClick = {
            action()
            syncActiveStates()
        }
    }
}
