package com.nexustools.genericui.ext.remote.transport

/**
 * Resolves [SystemRemoteTransportDriver] for all system targets (JVM, Android, Windows, macOS, Linux, iOS).
 */
actual fun platformRemoteTransportDriver(): RemoteTransportDriver = SystemRemoteTransportDriver
