package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.knode.runtime.KNodePlatformLock

internal object NjsCompileSync {
    private val lock = KNodePlatformLock()

    fun <T> withLock(block: () -> T): T = lock.withLock(block)
}
