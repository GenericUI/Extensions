package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.genericui.component.layout.LayoutFactory
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.nativeimpl.image.ImageCodecNativeImpl
import com.nexustools.genericui.nativeimpl.system.AnimationNativeImpl
import com.nexustools.genericui.nativeimpl.system.DatabaseNativeImpl
import com.nexustools.genericui.nativeimpl.system.PreferenceStoreNativeImpl
import com.nexustools.genericui.nativeimpl.system.UiTimerNativeImpl
import com.nexustools.genericui.nativeimpl.system.UserDirectoryNativeImpl
import com.nexustools.genericui.resources.ResourceResolverNativeImpl
import com.nexustools.genericui.threading.UiThreadDispatcherNativeImpl
import com.nexustools.knode.loop.KNodeEventLoop

/**
 * Provides headless platform-native image codecs, WebSocket client adapters, preferences, timers,
 * and KNode runtime configuration inside an isolated desktop WebView worker process without
 * initializing any host GUI toolkit window.
 */
expect object WorkerPlatformServices {
    val backendTarget: BackendTarget
    val backendName: String
    val layoutFactory: LayoutFactory
    fun configureKNodeRuntime(eventLoop: KNodeEventLoop = KNodeEventLoop.default)
    fun createImageCodec(): ImageCodecNativeImpl?
    fun createPreferenceStore(appName: String): PreferenceStoreNativeImpl
    fun createConfigDirectory(appName: String, subdirectory: String): UserDirectoryNativeImpl
    fun createCacheDirectory(appName: String, subdirectory: String): UserDirectoryNativeImpl
    fun createDatabase(databaseName: String, filePath: String?, version: Int): DatabaseNativeImpl
    fun createResourceResolver(): ResourceResolverNativeImpl
    fun createWebSocket(): KNodeWebSocketNativeAdapter
    fun createUiThreadDispatcher(): UiThreadDispatcherNativeImpl
    fun createUiTimerScheduler(): UiTimerNativeImpl
    fun createAnimationScheduler(): AnimationNativeImpl
}
