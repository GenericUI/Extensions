package com.nexustools.genericui.ext.alien.system

import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.imageprocessing.codec.ImageProcessingCodecInstaller

/**
 * Bootstrapper for `:extensions:alien:sharedSystem` on System targets (`:desktop`, `:mobile`, `:swing`).
 */
object SystemAlienBootstrap {
    fun install() {
        ImageProcessingCodecInstaller.install()
        AlienExtension.platformBridge = SystemAlienPlatformBridge
    }
}
