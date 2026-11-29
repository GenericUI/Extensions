package com.nexustools.genericui.ext.remote.protocol

/**
 * Transport mechanism carrying framed binary GenericUI remote messages.
 */
enum class RemoteTransportKind(val id: String, val defaultPort: Int) {
    TCP("tcp", 9440),
    TLS("tls", 9441),
    IPC("ipc", 0),
    WEBSOCKET("websocket", 9442),
    IN_MEMORY("in_memory", 0);

    companion object {
        fun fromId(raw: String?): RemoteTransportKind {
            val norm = raw?.trim()?.lowercase() ?: return IN_MEMORY
            return entries.firstOrNull {
                it.id == norm || it.name.equals(norm, ignoreCase = true)
            } ?: IN_MEMORY
        }
    }
}
