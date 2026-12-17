package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.exception.GenericUiException
import com.nexustools.knode.modules.fs.KNodeFs
import com.nexustools.knode.modules.path.KNodePath
import com.nexustools.knode.runtime.KNodeProcess
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.OsFamily
import kotlin.native.Platform

/**
 * Native desktop target launcher locating the co-located `${baseName}-gpu` executable.
 */
internal actual object DesktopGpuProcessTarget {
    actual fun shouldLaunchSubprocess(config: GpuProcessConfig, transport: GpuProcessTransport): Boolean =
        transport is KNodeGpuProcessTransport

    @OptIn(ExperimentalNativeApi::class)
    actual fun resolveCommandAndArgs(config: GpuProcessConfig, commonArgs: List<String>): Pair<String, List<String>> {
        val isWin = Platform.osFamily == OsFamily.WINDOWS
        fun toExeName(stem: String): String =
            if (isWin && !stem.endsWith(".exe", ignoreCase = true)) "$stem.exe" else stem

        val rawBase = config.resolveDesktopBinaryBaseName().trim()
            .ifEmpty { GpuProcessConfig.DEFAULT_DESKTOP_BINARY_BASE_NAME }
        val exeNames = linkedSetOf(toExeName(rawBase))
        if (!rawBase.endsWith("-gpu") && !rawBase.endsWith("-gpu.exe", ignoreCase = true)) {
            exeNames.add(toExeName("$rawBase-gpu"))
        }
        exeNames.add(toExeName(GpuProcessConfig.DEFAULT_DESKTOP_BINARY_BASE_NAME))

        val hostExe = KNodeProcess.execPath
        val candidates = ArrayList<String>()
        if (hostExe.isNotBlank()) {
            val exeDir = KNodePath.dirname(hostExe)
            for (name in exeNames) {
                candidates.add(KNodePath.join(exeDir, name))
            }
            if (Platform.osFamily == OsFamily.MACOSX) {
                val bundleContentsDir = KNodePath.dirname(exeDir)
                for (name in exeNames) {
                    candidates.add(KNodePath.join(bundleContentsDir, "Helpers", name))
                    candidates.add(KNodePath.join(bundleContentsDir, "Frameworks", name))
                }
            }
        }

        for (candidate in candidates) {
            if (KNodeFs.existsSync(candidate) && KNodeFs.statSync(candidate).isFile) {
                return candidate to commonArgs
            }
        }

        throw GenericUiException(
            "Unable to locate desktop GPU subprocess executable '${toExeName(rawBase)}'. " +
                "Searched: ${candidates.joinToString(", ")}"
        )
    }
}
