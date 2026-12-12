package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.modules.crypto.KNodeCryptoModuleProvider
import com.nexustools.knode.modules.dns.KNodeDnsModuleProvider
import com.nexustools.knode.modules.fetch.KNodeFetchModuleProvider
import com.nexustools.knode.modules.http.KNodeHttpModuleProvider
import com.nexustools.knode.modules.https.KNodeHttpsModuleProvider
import com.nexustools.knode.modules.net.KNodeNetModuleProvider
import com.nexustools.knode.modules.path.KNodePathModuleProvider
import com.nexustools.knode.modules.tls.KNodeTlsModuleProvider
import com.nexustools.knode.modules.url.KNodeUrlModuleProvider
import com.nexustools.knode.modules.zlib.KNodeZlibModuleProvider
import com.nexustools.knode.runtime.KNodeBuiltinModule
import com.nexustools.knode.runtime.KNodeBuiltinModuleProvider
import com.nexustools.knode.runtime.KNodeModuleRegistry

/**
 * Registers GenericUI core KNode modules plus the additional KNode built-in modules required by
 * Desktop WebView networking, fetch, origin storage, TLS, URL parsing, CSP/WebCrypto, and zlib.
 */
object WebViewKNodeBootstrap {

    private val webViewProviders: List<KNodeBuiltinModuleProvider<out KNodeBuiltinModule>> = listOf(
        KNodePathModuleProvider,
        KNodeUrlModuleProvider,
        KNodeNetModuleProvider,
        KNodeTlsModuleProvider,
        KNodeDnsModuleProvider,
        KNodeHttpModuleProvider,
        KNodeHttpsModuleProvider,
        KNodeFetchModuleProvider,
        KNodeCryptoModuleProvider,
        KNodeZlibModuleProvider
    )

    fun ensureDefaultModulesRegistered() {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        for (provider in webViewProviders) {
            if (!KNodeModuleRegistry.isRegistered(provider.moduleId)) {
                KNodeModuleRegistry.registerProvider(provider)
            }
        }
    }
}
