package com.nexustools.genericui.ext.codeeditor.analysis.dsl

import com.nexustools.genericui.core.Container
import com.nexustools.genericui.ext.codeeditor.CodeEditorTheme
import com.nexustools.genericui.ext.codeeditor.analysis.IdeWorkspaceComposite
import com.nexustools.genericui.ext.codeeditor.analysis.IdeWorkspaceController

/**
 * DSL builder for adding an [IdeWorkspaceComposite] to a [Container].
 */
fun Container.ideWorkspace(
    controller: IdeWorkspaceController = IdeWorkspaceController(),
    theme: CodeEditorTheme = CodeEditorTheme.DARK_IDE,
    width: Int = 1280,
    height: Int = 800,
    block: IdeWorkspaceComposite.() -> Unit = {}
): IdeWorkspaceComposite {
    val workspace = IdeWorkspaceComposite(
        controller = controller,
        initialTheme = theme,
        width = width,
        height = height
    )
    workspace.block()
    addChild(workspace)
    return workspace
}
