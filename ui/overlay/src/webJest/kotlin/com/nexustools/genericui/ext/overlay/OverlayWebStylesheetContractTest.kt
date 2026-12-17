package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.ext.overlay.res.R
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.style.theme.ThemeStyleSheetRegistry
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val overlayWebStylesheetContractSuite: JestSuiteNode = jestSuite("OverlayWebStylesheetContractTest") {
    it("keeps precompiled Kotlin stylesheets empty on Web and relies on static CSS links", timeoutMs = 10_000L) {
        val sheet = OverlayExtension.defaultStyleSheet()
        expect(sheet.rules.isEmpty()).toBe(true)
        expect(sheet.keyframes.isEmpty()).toBe(true)

        val registered = OverlayExtension.ensureStyleSheetRegistered()
        expect(registered.rules.isEmpty()).toBe(true)
        expect(
            ThemeStyleSheetRegistry.getCompiledThemeEntries()
                .none { it.first == OverlayExtension.DEFAULT_STYLE_MODULE_ID }
        ).toBe(true)
    }

    it("resolves all 9 overlay vector icon drawable descriptors via Resources without baked bytes", timeoutMs = 10_000L) {
        for (type in OverlayIconType.entries) {
            val resId = OverlayIcons.resourceFor(type)
            expect(resId.canonicalRelativePath).toEqual("gui/ext/ui/overlay/drawable/${resId.name}.svg")
            expect(resId.nativeLibraryGroupId).toEqual("genericui-ext-overlay")
            val drawable = Resources.getDrawable(resId)
            expect(drawable).toBeNotNull()
            expect(drawable!!.format).toEqual("svg")
            expect(drawable.viewBoxWidth).toEqual(24f)
            expect(drawable.viewBoxHeight).toEqual(24f)
        }
        expect(OverlayIcons.resourceFor(OverlayIconType.PLAY)).toEqual(R.drawable.ic_play)
    }
}
