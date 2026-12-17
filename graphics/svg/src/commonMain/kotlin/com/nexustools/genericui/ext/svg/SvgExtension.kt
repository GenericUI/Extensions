package com.nexustools.genericui.ext.svg

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Registry and platform provider bridge for `:extensions:graphics:svg`.
 *
 * - System targets (`Win32`, `macOS`, `GTK`, `KDE`, `Swing`, `Android`, `iOS`) register
 *   `SystemSvgProvider` delegating software-rasterized vector buffers to `factory.createImage()`.
 * - Web targets (`js`, `wasmJs`) register `WebSvgProvider` rendering live namespace-qualified
 *   `<svg>` DOM trees.
 * - `:extensions:graphics:svg:alien` can plug in via `NativeFactory.createExtensionNativeImpl`.
 */
object SvgExtension {
    private val lock = KNodePlatformLock()
    private var svgNativeFactory: ((Svg, NativeFactory) -> SvgNativeImpl<*>)? = null
    private var isInstallingDefaults: Boolean = false

    fun registerProvider(factory: (Svg, NativeFactory) -> SvgNativeImpl<*>) {
        lock.withLock {
            svgNativeFactory = factory
        }
    }

    fun hasRegisteredProvider(): Boolean = lock.withLock {
        svgNativeFactory != null
    }

    fun clearProvider() {
        lock.withLock {
            svgNativeFactory = null
        }
    }

    private fun ensureDefaultProvidersInstalled() {
        val shouldInstall = lock.withLock {
            if (isInstallingDefaults || svgNativeFactory != null) {
                false
            } else {
                isInstallingDefaults = true
                true
            }
        }
        if (!shouldInstall) return
        try {
            installPlatformDefaultSvgProviders()
        } finally {
            lock.withLock {
                isInstallingDefaults = false
            }
        }
    }

    fun createSvgNative(svg: Svg, factory: NativeFactory): SvgNativeImpl<*> {
        ensureDefaultProvidersInstalled()
        val provider = lock.withLock { svgNativeFactory }
            ?: throw IllegalStateException("No SvgNativeImpl provider registered in SvgExtension")
        return provider(svg, factory)
    }
}
