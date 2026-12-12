package com.nexustools.genericui.ext.notifications

actual object NotificationProviderFactory {
    actual fun createProvider(): NotificationProvider = AndroidNotificationsProvider()
}
