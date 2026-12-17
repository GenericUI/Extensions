package com.nexustools.genericui.ext.media.desktop.libvlc

internal expect fun isAppleMainThread(): Boolean

internal expect fun startLibVlcDaemonThread(name: String, block: () -> Unit): Boolean
