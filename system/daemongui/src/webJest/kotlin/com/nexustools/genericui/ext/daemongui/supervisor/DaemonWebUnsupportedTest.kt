package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.daemongui.DaemonGuiOptions
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val daemonWebUnsupportedSuite: JestSuiteNode = jestSuite("DaemonWebUnsupportedTest") {

    it("reports unsupported spawning and locator cleanly in browser environments") {
        expect(PlatformDaemonProcessSpawner.isSupported).toBe(false)

        var spawnThrew = false
        try {
            PlatformDaemonProcessSpawner.spawn(DaemonSpec(executablePath = "/bin/daemon"))
        } catch (_: UnsupportedBackendCapabilityException) {
            spawnThrew = true
        }
        expect(spawnThrew).toBe(true)

        var locatorThrew = false
        try {
            DaemonExecutableLocator.resolve(DaemonGuiOptions(daemonId = "d", daemonExecutableName = "d"))
        } catch (_: UnsupportedBackendCapabilityException) {
            locatorThrew = true
        }
        expect(locatorThrew).toBe(true)
    }
}
