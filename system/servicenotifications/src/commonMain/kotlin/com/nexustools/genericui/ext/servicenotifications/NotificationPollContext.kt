package com.nexustools.genericui.ext.servicenotifications

import com.nexustools.genericui.enums.system.BackendTarget

/**
 * Immutable context snapshot passed to [NotificationPoller.poll] on each scheduled, wake-driven,
 * or manual poll invocation.
 */
class NotificationPollContext(
    val lastCursor: String?,
    val pollSequence: Long,
    val lastSuccessfulPollEpochMs: Long?,
    val isManualTrigger: Boolean,
    val backendTarget: BackendTarget?,
    private val seenIdsSnapshot: Set<String>
) {
    fun hasSeenId(id: String): Boolean = id in seenIdsSnapshot
}
