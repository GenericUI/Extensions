package com.nexustools.genericui.ext.serviceworker

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val windowsDesktopOsHelpersWakeSuite: JestSuiteNode = jestSuite("WindowsDesktopOsHelpersWakeTest") {

    it("tryWakeRegisteredBackgroundService returns false cleanly when no Windows service or scheduled task is registered") {
        val missingId = "com.nexustools.genericui.nonexistent.${DesktopOsHelpers.currentProcessId()}"
        expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService(missingId)).toBe(false)
        expect(DesktopOsHelpers.serviceNameCandidates("com.nexustools.winapp")).toEqual(
            listOf(
                "com.nexustools.winapp.serviceworker",
                "com.nexustools.winapp-serviceworker",
                "com.nexustools.winapp"
            )
        )
    }
}
