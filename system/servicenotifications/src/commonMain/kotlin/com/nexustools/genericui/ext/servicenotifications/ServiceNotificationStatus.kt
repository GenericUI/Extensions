package com.nexustools.genericui.ext.servicenotifications

/**
 * Snapshot of [PollingNotificationServiceWorkerModule] runtime, cursor, and backoff state.
 */
data class ServiceNotificationStatus(
    val isSupported: Boolean,
    val isRunning: Boolean,
    val isPaused: Boolean,
    val lastCursor: String? = null,
    val pollSequence: Long = 0L,
    val lastSuccessfulPollEpochMs: Long? = null,
    val consecutiveFailures: Int = 0,
    val lastError: String? = null,
    val seenIdCount: Int = 0,
    val activeNotificationCount: Int = 0
)
