package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.genericui.ext.daemongui.DaemonGuiOptions
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.model.KNodeFsMkdirOptions
import com.nexustools.knode.modules.fs.KNodeFs
import com.nexustools.knode.modules.os.KNodeOs
import com.nexustools.knode.modules.path.KNodePath
import com.nexustools.knode.runtime.KNodeProcess

@JestSuite
val daemonNativeExecutableLocatorSuite: JestSuiteNode = jestSuite("DaemonNativeExecutableLocatorTest") {

    it("resolves flat Windows/Linux dist layout and macOS .app Contents/Resources layout, and throws when missing", timeoutMs = 10_000L) {
        val baseTmp = KNodePath.join(KNodeOs.tmpdir(), "daemongui-native-loc-${KNodeProcess.pid}")
        KNodeFs.mkdirSync(baseTmp, KNodeFsMkdirOptions(recursive = true))

        // 1. Flat dist layout (Windows/Linux)
        val flatDist = KNodePath.join(baseTmp, "flat-dist")
        KNodeFs.mkdirSync(flatDist, KNodeFsMkdirOptions(recursive = true))
        val flatGuiExe = KNodePath.join(flatDist, "my-gui")
        val flatDaemonExe = KNodePath.join(flatDist, "my-daemon")
        KNodeFs.writeTextFileSync(flatGuiExe, "gui")
        KNodeFs.writeTextFileSync(flatDaemonExe, "daemon")
        KNodeFs.writeTextFileSync(
            KNodePath.join(flatDist, "daemongui-bundle.properties"),
            """
            daemon.launchKind=native
            daemon.executableName=my-daemon
            daemon.executableRelativePath=my-daemon
            """.trimIndent() + "\n"
        )

        val flatTarget = DaemonExecutableLocator.resolveForExecPath(
            options = DaemonGuiOptions(daemonId = "my-daemon", daemonExecutableName = "my-daemon"),
            execPath = flatGuiExe
        )
        expect(flatTarget is DaemonLaunchTarget.NativeExecutable).toBe(true)
        expect((flatTarget as DaemonLaunchTarget.NativeExecutable).path).toBe(KNodePath.join(flatDist, "my-daemon"))

        // 2. macOS .app bundle layout (Contents/MacOS/<gui> + Contents/Resources/daemongui-bundle.properties)
        val macContents = KNodePath.join(baseTmp, "MyApp.app", "Contents")
        val macOsDir = KNodePath.join(macContents, "MacOS")
        val macResDir = KNodePath.join(macContents, "Resources")
        KNodeFs.mkdirSync(macOsDir, KNodeFsMkdirOptions(recursive = true))
        KNodeFs.mkdirSync(macResDir, KNodeFsMkdirOptions(recursive = true))
        val macGuiExe = KNodePath.join(macOsDir, "MyApp")
        val macDaemonExe = KNodePath.join(macOsDir, "my-daemon")
        KNodeFs.writeTextFileSync(macGuiExe, "gui")
        KNodeFs.writeTextFileSync(macDaemonExe, "daemon")
        KNodeFs.writeTextFileSync(
            KNodePath.join(macResDir, "daemongui-bundle.properties"),
            """
            daemon.launchKind=native
            daemon.executableName=my-daemon
            daemon.executableRelativePath=my-daemon
            """.trimIndent() + "\n"
        )

        val macTarget = DaemonExecutableLocator.resolveForExecPath(
            options = DaemonGuiOptions(daemonId = "my-daemon", daemonExecutableName = "my-daemon"),
            execPath = macGuiExe
        )
        expect(macTarget is DaemonLaunchTarget.NativeExecutable).toBe(true)
        expect((macTarget as DaemonLaunchTarget.NativeExecutable).path).toBe(KNodePath.join(macOsDir, "my-daemon"))

        // 3. Missing bundle properties -> DaemonExecutableNotFoundException
        val missingDir = KNodePath.join(baseTmp, "missing-dist")
        KNodeFs.mkdirSync(missingDir, KNodeFsMkdirOptions(recursive = true))
        var threwMissingBundle = false
        try {
            DaemonExecutableLocator.resolveForExecPath(
                options = DaemonGuiOptions(daemonId = "my-daemon", daemonExecutableName = "my-daemon"),
                execPath = KNodePath.join(missingDir, "my-gui")
            )
        } catch (_: DaemonExecutableNotFoundException) {
            threwMissingBundle = true
        }
        expect(threwMissingBundle).toBe(true)

        // 4. Bundle properties pointing to missing daemon binary -> DaemonExecutableNotFoundException
        val missingBinDir = KNodePath.join(baseTmp, "missing-bin")
        KNodeFs.mkdirSync(missingBinDir, KNodeFsMkdirOptions(recursive = true))
        KNodeFs.writeTextFileSync(
            KNodePath.join(missingBinDir, "daemongui-bundle.properties"),
            "daemon.launchKind=native\ndaemon.executableRelativePath=does-not-exist\n"
        )
        var threwMissingBinary = false
        try {
            DaemonExecutableLocator.resolveForExecPath(
                options = DaemonGuiOptions(daemonId = "my-daemon", daemonExecutableName = "does-not-exist"),
                execPath = KNodePath.join(missingBinDir, "my-gui")
            )
        } catch (_: DaemonExecutableNotFoundException) {
            threwMissingBinary = true
        }
        expect(threwMissingBinary).toBe(true)
    }
}
