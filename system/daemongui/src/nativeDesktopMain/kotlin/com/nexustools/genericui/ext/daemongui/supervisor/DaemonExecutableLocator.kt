package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.genericui.ext.daemongui.DaemonGuiOptions
import com.nexustools.knode.modules.fs.KNodeFs
import com.nexustools.knode.modules.path.KNodePath
import com.nexustools.knode.runtime.KNodeProcess

/**
 * `nativeDesktopMain` [DaemonExecutableLocator] reading `daemongui-bundle.properties` next to
 * `KNodeProcess.execPath` (or in `Contents/Resources` for a macOS `.app` bundle).
 */
actual object DaemonExecutableLocator {

    internal const val BUNDLE_PROPERTIES_FILE: String = "daemongui-bundle.properties"

    actual fun resolve(options: DaemonGuiOptions): DaemonLaunchTarget =
        resolveForExecPath(options, KNodeProcess.execPath)

    internal fun resolveForExecPath(
        options: DaemonGuiOptions,
        execPath: String
    ): DaemonLaunchTarget {
        val cleanExecPath = execPath.trim()
        if (cleanExecPath.isEmpty()) {
            throw DaemonExecutableNotFoundException(
                "Cannot locate co-bundled daemon executable for '${options.daemonId}': current process execPath is blank."
            )
        }
        val execDir = KNodePath.dirname(cleanExecPath)
        val normalizedExecDir = execDir.replace('\\', '/').trimEnd('/')
        val isMacAppBundle = normalizedExecDir.endsWith("/Contents/MacOS")

        val candidates = buildList {
            if (isMacAppBundle) {
                val contentsDir = KNodePath.dirname(execDir)
                add(KNodePath.join(contentsDir, "Resources", BUNDLE_PROPERTIES_FILE))
            }
            add(KNodePath.join(execDir, BUNDLE_PROPERTIES_FILE))
        }

        val propsPath = candidates.firstOrNull { KNodeFs.existsSync(it) }
            ?: throw DaemonExecutableNotFoundException(
                "Missing '$BUNDLE_PROPERTIES_FILE' next to '$execDir' (checked: ${candidates.joinToString()})."
            )

        val props = DaemonBundlePropertiesParser.parse(KNodeFs.readTextFileSync(propsPath))
        val launchKind = props["daemon.launchKind"]?.trim()?.lowercase()
        if (launchKind != null && launchKind.isNotEmpty() && launchKind != "native") {
            throw DaemonExecutableNotFoundException(
                "Expected native daemon bundle in '$propsPath', found daemon.launchKind='$launchKind'."
            )
        }
        val relPath = props["daemon.executableRelativePath"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw DaemonExecutableNotFoundException(
                "Bundle descriptor '$propsPath' is missing 'daemon.executableRelativePath'."
            )

        val resolvedExecutable = resolveRelativeToDir(execDir, relPath)
        if (!KNodeFs.existsSync(resolvedExecutable) || !KNodeFs.statSync(resolvedExecutable).isFile) {
            throw DaemonExecutableNotFoundException(
                "Co-bundled daemon executable not found at '$resolvedExecutable' (from '$propsPath')."
            )
        }
        return DaemonLaunchTarget.NativeExecutable(resolvedExecutable)
    }

    private fun resolveRelativeToDir(baseDir: String, path: String): String {
        val trimmed = path.trim()
        val isAbsoluteWin = trimmed.length >= 3 && trimmed[0].isLetter() && trimmed[1] == ':' &&
            (trimmed[2] == '\\' || trimmed[2] == '/')
        if (trimmed.startsWith("/") || trimmed.startsWith("\\") || isAbsoluteWin) {
            return trimmed
        }
        return KNodePath.join(baseDir, trimmed)
    }
}
