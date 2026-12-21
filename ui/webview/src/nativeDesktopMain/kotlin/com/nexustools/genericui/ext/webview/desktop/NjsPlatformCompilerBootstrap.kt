package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.njs.compiler.NativeJitCompiler
import com.nexustools.njs.compiler.cache.NjsCompilationCache

actual object NjsPlatformCompilerBootstrap {
    actual fun ensureInitialized(cache: NjsCompilationCache?) {
        NativeJitCompiler.installIntoRuntimeCompiler(cache, policy = NativeJitCompiler.tieredBrowserPolicy)
    }

    actual fun activeEngineName(): String = "NativeJitCompiler"
}
