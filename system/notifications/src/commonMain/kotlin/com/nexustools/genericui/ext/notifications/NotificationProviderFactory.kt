package com.nexustools.genericui.ext.notifications

/**
 * Platform factory creating the native [NotificationProvider] for the active GenericUI target.
 */
expect object NotificationProviderFactory {
    fun createProvider(): NotificationProvider
}
