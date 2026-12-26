package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.fragment.FragmentContainer
import com.nexustools.genericui.component.fragment.helper.TabItemSpec
import com.nexustools.genericui.component.fragment.helper.TabbedFragment
import com.nexustools.genericui.component.fragment.helper.TabbedFragmentConfig
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class HeadlessTrackingFragment : Fragment() {
    var destroyCount: Int = 0
    override fun onDestroy() {
        destroyCount++
        super.onDestroy()
    }
}

@JestSuite
val serviceWorkerHeadlessFragmentSuite = jestSuite("ServiceWorkerHeadlessFragment") {
    it("round-trips headless flag in ServiceWorkerFragmentLaunchRequest control payload") {
        val request = ServiceWorkerFragmentLaunchRequest(
            fragmentId = "editor.main",
            route = "/editor",
            arguments = FragmentBundle.of("tab" to "doc-1"),
            openAdditionalWindow = true,
            clearTask = false,
            bringToFront = false,
            headless = true
        )
        val decoded = ServiceWorkerFragmentLaunchRequest.fromControlPayloadElement(
            request.toControlPayloadElement()
        )
        expect(decoded != null).toBe(true)
        expect(decoded!!.fragmentId).toBe("editor.main")
        expect(decoded.headless).toBe(true)
        expect(decoded.bringToFront).toBe(false)
        expect(decoded.openAdditionalWindow).toBe(true)
    }

    it("parses --headless CLI flags into FragmentBundle.KEY_LAUNCH_HEADLESS") {
        val flagBundle = FragmentBundle.fromCommandLineArgs(arrayOf("--fragment=editor.main", "--headless"))
        expect(flagBundle.getBoolean(FragmentBundle.KEY_LAUNCH_HEADLESS, false)).toBe(true)

        val trueBundle = FragmentBundle.fromCommandLineArgs(arrayOf("--fragment=editor.main", "--headless=true"))
        expect(trueBundle.getBoolean(FragmentBundle.KEY_LAUNCH_HEADLESS, false)).toBe(true)

        val falseBundle = FragmentBundle.fromCommandLineArgs(arrayOf("--fragment=editor.main", "--headless=false"))
        expect(falseBundle.getBoolean(FragmentBundle.KEY_LAUNCH_HEADLESS, true)).toBe(false)
    }

    it("detaches current fragment from FragmentContainer without destroying it") {
        val container = FragmentContainer()
        val fragment = HeadlessTrackingFragment()
        container.setFragment(fragment)

        val detached = container.detachCurrentFragment()
        expect(detached === fragment).toBe(true)
        expect(container.currentFragment == null).toBe(true)
        expect(fragment.fragmentHost == null).toBe(true)
        expect(fragment.attachedWindow == null).toBe(true)
        expect(fragment.destroyCount).toBe(0)
    }

    it("attaches and detaches live fragments in TabbedFragment without destroying them") {
        val sourceContainer = FragmentContainer()
        val fragment = HeadlessTrackingFragment()
        sourceContainer.setFragment(fragment)

        val tabbed = TabbedFragment(TabbedFragmentConfig(allowCloseLastTab = true))
        val spec = TabItemSpec(
            tabId = "live-1",
            title = "Live Tab",
            fragmentFactory = { fragment }
        )
        tabbed.attachTabFragment(spec, fragment, selectImmediately = true)
        expect(sourceContainer.currentFragment == null).toBe(true)
        expect(tabbed.tabCount).toBe(1)
        expect(tabbed.activeTabId).toBe("live-1")
        expect(fragment.destroyCount).toBe(0)

        val detached = tabbed.detachTabFragment("live-1")
        expect(detached === fragment).toBe(true)
        expect(tabbed.tabCount).toBe(0)
        expect(tabbed.activeTabId == null).toBe(true)
        expect(fragment.destroyCount).toBe(0)
    }
}
