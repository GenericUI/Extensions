package com.nexustools.genericui.ext.codeeditor.analysis

import com.nexustools.genericui.ext.codeeditor.CodeEditorTheme
import com.nexustools.genericui.ext.codeeditor.CodeLanguage
import com.nexustools.genericui.test.JestElectricRunner
import com.nexustools.knode.jest.JestSuite
import com.nexustools.knode.jest.expect

@JestSuite
val ideWorkspaceCompositeTest = JestElectricRunner.suite("IdeWorkspaceComposite") {
    it("opens files, switches tabs, toggles panels, and switches themes") {
        val controller = IdeWorkspaceController()
        controller.openFile(
            IdeWorkspaceProjectFile(
                uri = "workspace:///Main.kt",
                displayName = "Main.kt",
                language = CodeLanguage.KOTLIN,
                initialText = "fun main() {\n    val x = 42\n}\n"
            )
        )
        controller.openFile(
            IdeWorkspaceProjectFile(
                uri = "workspace:///Helper.kt",
                displayName = "Helper.kt",
                language = CodeLanguage.KOTLIN,
                initialText = "fun helper(): Int = 7\n"
            ),
            makeActive = false
        )

        val workspace = IdeWorkspaceComposite(controller = controller)
        expect(controller.activeFileUri).toBe("workspace:///Main.kt")
        expect(controller.files().size).toBe(2)

        workspace.sidebarVisible = false
        expect(workspace.sidebarVisible).toBe(false)
        workspace.sidebarVisible = true
        expect(workspace.sidebarVisible).toBe(true)

        workspace.drawerVisible = false
        expect(workspace.drawerVisible).toBe(false)
        workspace.findBarVisible = true
        expect(workspace.findBarVisible).toBe(true)

        expect(controller.selectFile("workspace:///Helper.kt")).toBe(true)
        expect(controller.activeFileUri).toBe("workspace:///Helper.kt")

        workspace.setTheme(CodeEditorTheme.LIGHT_IDE)
        expect(workspace.editor.theme).toBe(CodeEditorTheme.LIGHT_IDE)

        workspace.disposeBridge()
    }
}
