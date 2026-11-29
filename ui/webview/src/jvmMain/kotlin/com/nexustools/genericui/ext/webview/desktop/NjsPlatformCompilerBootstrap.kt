package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.njs.compiler.JavaTranspiler
import com.nexustools.njs.compiler.cache.NjsCompilationCache

actual object NjsPlatformCompilerBootstrap {
    actual fun ensureInitialized(cache: NjsCompilationCache?) {
        JavaTranspiler.installIntoRuntimeCompiler(cache)
    }

    actual fun activeEngineName(): String = "JavaTranspiler"
}
