@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ios

import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.cinterop.useContents
import platform.UIKit.UIColor
import platform.UIKit.UIScrollViewContentInsetAdjustmentBehavior

@JestSuite
val iosNativeWebViewUnderscrollSuite: JestSuiteNode = jestSuite("IosNativeWebViewUnderscrollTest") {

    it("participates in glass underscroll, disables automatic inset adjustment, and matches theme background") {
        IosWebViewExtensionProvider.install()
        val impl = IosNativeWebViewImpl()
        val sv = impl.wkWebView.scrollView

        expect(impl.participatesInGlassUnderscroll).toBe(true)
        expect(sv.contentInsetAdjustmentBehavior).toEqual(
            UIScrollViewContentInsetAdjustmentBehavior.UIScrollViewContentInsetAdjustmentNever
        )
        expect(sv.automaticallyAdjustsScrollIndicatorInsets).toBe(false)

        impl.setColorScheme(ThemeMode.LIGHT)
        expect(impl.wkWebView.backgroundColor).toEqual(UIColor.whiteColor)
        expect(sv.backgroundColor).toEqual(UIColor.whiteColor)

        impl.setColorScheme(ThemeMode.DARK)
        expect(impl.wkWebView.backgroundColor).toBeNotNull()
        expect(impl.wkWebView.backgroundColor == UIColor.whiteColor).toBe(false)
        expect(sv.backgroundColor).toEqual(impl.wkWebView.backgroundColor)
    }

    it("composes auto glass and explicit content insets onto scrollView and aligns initial top contentOffset") {
        IosWebViewExtensionProvider.install()
        val impl = IosNativeWebViewImpl()
        val wk = impl.wkWebView
        val sv = wk.scrollView

        impl.setContentInsets(EdgeInsets(top = 20, right = 4, bottom = 30, left = 6))
        impl.onAutoGlassContentInsetsChanged(
            topPt = 44.0,
            bottomPt = 50.0,
            leftPt = 2.0,
            rightPt = 3.0
        )

        sv.contentInset.useContents {
            expect(top).toEqual(64.0)
            expect(left).toEqual(8.0)
            expect(bottom).toEqual(80.0)
            expect(right).toEqual(7.0)
        }
        sv.verticalScrollIndicatorInsets.useContents {
            expect(top).toEqual(64.0)
            expect(left).toEqual(8.0)
            expect(bottom).toEqual(80.0)
            expect(right).toEqual(7.0)
        }
        sv.horizontalScrollIndicatorInsets.useContents {
            expect(top).toEqual(64.0)
            expect(left).toEqual(8.0)
            expect(bottom).toEqual(80.0)
            expect(right).toEqual(7.0)
        }
        sv.contentOffset.useContents {
            expect(y).toEqual(-64.0)
        }

        // Clearing all insets resets top contentOffset back to 0.0 when at resting top
        impl.setContentInsets(EdgeInsets.ZERO)
        impl.onAutoGlassContentInsetsChanged(
            topPt = 0.0,
            bottomPt = 0.0,
            leftPt = 0.0,
            rightPt = 0.0
        )
        sv.contentOffset.useContents {
            expect(y).toEqual(0.0)
        }
    }
}
