@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.serviceworker

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import platform.posix.getpid
import platform.posix.rmdir

@JestSuite
val linuxDesktopOsHelpersWakeSuite: JestSuiteNode = jestSuite("LinuxDesktopOsHelpersWakeTest") {

    it("tryWakeRegisteredBackgroundService returns false when no systemd unit exists and finds unit files when present") {
        val missingId = "com.nexustools.genericui.nonexistent.${getpid()}"
        expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService(missingId)).toBe(false)

        val tempDir = "/tmp/sw-systemd-linux-${getpid()}"
        expect(DesktopOsHelpers.ensureDirectoryExists(tempDir)).toBe(true)
        val unitPath = "$tempDir/com.nexustools.linuxtest-serviceworker.service"
        try {
            expect(DesktopOsHelpers.findRegisteredSystemdUserUnit("com.nexustools.linuxtest", listOf(tempDir))).toBeNull()
            expect(DesktopOsHelpers.atomicWriteTextFile(unitPath, "[Unit]\nDescription=Test\n", false)).toBe(true)
            expect(DesktopOsHelpers.findRegisteredSystemdUserUnit("com.nexustools.linuxtest", listOf(tempDir)))
                .toBe("com.nexustools.linuxtest-serviceworker.service")
        } finally {
            DesktopOsHelpers.deleteFileIfExists(unitPath)
            rmdir(tempDir)
        }
    }
}
