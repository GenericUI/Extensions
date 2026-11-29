package com.nexustools.genericui.ext.remote.transport

/**
 * Resolves [WebRemoteTransportDriver] for browser/web targets.
 */
actual fun platformRemoteTransportDriver(): RemoteTransportDriver = WebRemoteTransportDriver
