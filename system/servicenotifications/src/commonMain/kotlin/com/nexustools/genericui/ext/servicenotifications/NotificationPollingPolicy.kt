package com.nexustools.genericui.ext.servicenotifications

/**
 * Scheduling, exponential backoff, deduplication retention, and default channel configuration
 * for [PollingNotificationServiceWorkerModule].
 */
data class NotificationPollingPolicy(
    val intervalMs: Long = 60_000L,
    val initialDelayMs: Long = 0L,
    val minBackoffMs: Long = 15_000L,
    val maxBackoffMs: Long = 900_000L,
    val maxRetainedIds: Int = 512,
    val autoStart: Boolean = true,
    val defaultChannelId: String = PolledNotification.DEFAULT_CHANNEL_ID,
    val defaultChannelName: String = "Notifications"
) {
    init {
        require(intervalMs > 0L) { "intervalMs must be positive, got $intervalMs." }
        require(initialDelayMs >= 0L) { "initialDelayMs must be non-negative, got $initialDelayMs." }
        require(minBackoffMs > 0L) { "minBackoffMs must be positive, got $minBackoffMs." }
        require(maxBackoffMs >= minBackoffMs) {
            "maxBackoffMs ($maxBackoffMs) must be >= minBackoffMs ($minBackoffMs)."
        }
        require(maxRetainedIds > 0) { "maxRetainedIds must be positive, got $maxRetainedIds." }
        require(defaultChannelId.isNotBlank()) { "defaultChannelId must not be blank." }
        require(defaultChannelName.isNotBlank()) { "defaultChannelName must not be blank." }
    }
}
