package com.nexustools.genericui.ext.remote.protocol

/**
 * Replicates container/tab/dock/root tree structural changes from server to client.
 */
data class RemoteTreeMutationMessage(
    val mutationKind: RemoteTreeMutationKind,
    val parentId: String,
    val childId: String? = null,
    val index: Int = -1,
    val extraId: String? = null
) : RemoteMessage {
    override val messageType: RemoteMessageType
        get() = RemoteMessageType.TREE_MUTATION
}
