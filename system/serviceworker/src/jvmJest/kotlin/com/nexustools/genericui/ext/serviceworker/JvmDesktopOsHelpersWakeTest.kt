package com.nexustools.genericui.ext.serviceworker

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.io.File
import java.nio.file.Files

@JestSuite
val jvmDesktopOsHelpersWakeSuite: JestSuiteNode = jestSuite("JvmDesktopOsHelpersWakeTest") {

    it("tryWakeRegisteredBackgroundService returns false cleanly when no OS service is registered") {
        val nonExistentId = "com.nexustools.genericui.nonexistent.${System.nanoTime()}"
        expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService(nonExistentId)).toBe(false)
    }

    it("findRegisteredSystemdUserUnit discovers registered unit files across candidate names and search dirs") {
        val tempDir = Files.createTempDirectory("sw-systemd-test").toFile()
        try {
            val appId = "com.nexustools.testapp"
            expect(DesktopOsHelpers.findRegisteredSystemdUserUnit(appId, listOf(tempDir))).toBeNull()

            val unitFile = File(tempDir, "com.nexustools.testapp-serviceworker.service")
            unitFile.writeText("[Unit]\nDescription=Test\n", Charsets.UTF_8)
            expect(DesktopOsHelpers.findRegisteredSystemdUserUnit(appId, listOf(tempDir)))
                .toBe("com.nexustools.testapp-serviceworker.service")

            val candidates = DesktopOsHelpers.serviceNameCandidates(appId)
            expect(candidates).toEqual(
                listOf(
                    "com.nexustools.testapp.serviceworker",
                    "com.nexustools.testapp-serviceworker",
                    "com.nexustools.testapp"
                )
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
