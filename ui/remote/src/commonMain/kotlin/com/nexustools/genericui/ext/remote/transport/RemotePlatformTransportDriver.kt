package com.nexustools.genericui.ext.remote.transport

/**
 * Resolves the platform-specific [RemoteTransportDriver].
 */
expect fun platformRemoteTransportDriver(): RemoteTransportDriver
