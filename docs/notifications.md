# `:extensions:system:notifications` & `:extensions:system:notifications:webview` — Local Notifications & WebView `Notification` Bridge

> **Navigation**: [**GenericUI Root (`../../README.md`)**](../../README.md) · [**Extensions Index (`../README.md`)**](../README.md) · [**Push Notifications (`pushnotifications.md`)**](pushnotifications.md) · [**WebView Extension (`webview.md`)**](webview.md)

`:extensions:system:notifications` (`com.nexustools.genericui.ext.notifications`) provides direct, cross-platform local notifications across **Desktop**, **Android**, **iOS / iPadOS**, and **Web** with **zero extra extension dependencies** (`commonMain` depends solely on `:common` and `kotlinx-coroutines-core`).

For desktop `:extensions:ui:webview` hosts, the companion module `:extensions:system:notifications:webview` (`com.nexustools.genericui.ext.notifications.webview`) plugs into `WebViewFeaturePluginRegistry` (`pluginId = "genericui.notifications"`) to provide a full W3C `window.Notification` API inside isolated `:NJS` WebView worker processes backed by host `Notifications`.

---

## 1. Platform Delivery Matrix

| Target Platform | `isSupported` | Native Provider & Delivery Mechanism |
| :--- | :--- | :--- |
| **Apple (`macOS`, `iOS`, `iPadOS`)** | **`true`** | [`AppleNotificationsProvider`](../system/notifications/src/appleMain/kotlin/com/nexustools/genericui/ext/notifications/AppleNotificationsProvider.kt) backed directly by `UNUserNotificationCenter` (guarded on `NSBundle.mainBundle.bundleIdentifier`, querying/requesting real authorization, supporting sound/silent, action categories, attachments, `threadIdentifier`, tag replacement, and chaining any pre-existing `UNUserNotificationCenter.delegate` such as PushNotifications). |
| **Desktop (`Windows`, `Gtk`, `Kde`)** | **`true`** | [`DesktopNotificationsProvider`](../system/notifications/src/desktopMain/kotlin/com/nexustools/genericui/ext/notifications/DesktopNotificationsProvider.kt) delegating to `GenericUI.activeFactory?.createNotificationManager()` (`Shell_NotifyIconW` on Windows, `org.freedesktop.Notifications` D-Bus on Linux), with tag deduplication and click/action/dismiss classification. |
| **Desktop JVM (`Swing`)** | `!headless && SystemTray.isSupported()` | [`DesktopNotificationsProvider`](../system/notifications/src/desktopMain/kotlin/com/nexustools/genericui/ext/notifications/DesktopNotificationsProvider.kt) backed by `SwingNotificationManagerImpl` (`java.awt.TrayIcon.displayMessage`), reporting `false` honestly and failing fast with `NotificationsUnsupportedException` in headless environments. |
| **Android (`:android`)** | **`true`** | [`AndroidNotificationsProvider`](../system/notifications/src/androidMain/kotlin/com/nexustools/genericui/ext/notifications/AndroidNotificationsProvider.kt) using `NotificationManagerCompat`, `NotificationChannel` (API 26+), Android 13+ `POST_NOTIFICATIONS` permission checks/requests, and `PendingIntent` routing through [`AndroidNotificationActionReceiver`](../system/notifications/src/androidMain/kotlin/com/nexustools/genericui/ext/notifications/AndroidNotificationActionReceiver.kt) and [`AndroidNotificationDispatcher`](../system/notifications/src/androidMain/kotlin/com/nexustools/genericui/ext/notifications/AndroidNotificationDispatcher.kt). |
| **Web (`:js`, `:wasmJs`)** | `Notification` / SW API available | [`WebNotificationsProvider`](../system/notifications/src/webMain/kotlin/com/nexustools/genericui/ext/notifications/WebNotificationsProvider.kt) + [`WebNotificationInterop`](../system/notifications/src/webMain/kotlin/com/nexustools/genericui/ext/notifications/WebNotificationInterop.kt) wrapping `window.Notification`, `Notification.requestPermission()`, and `ServiceWorkerRegistration.showNotification(...)`. |

---

## 2. Core API (`com.nexustools.genericui.ext.notifications`)

| Symbol | File | Role |
| :--- | :--- | :--- |
| `Notifications` | [`Notifications.kt`](../system/notifications/src/commonMain/kotlin/com/nexustools/genericui/ext/notifications/Notifications.kt) | Primary consumer facade (`isSupported`, `permissionStatus()`, `suspend fun requestPermission()`, `ensureChannel(...)`, `show(...)`, `dismiss(...)`, `dismissAll()`, `addInteractionListener(...)`, `removeInteractionListener(...)`). |
| `NotificationsExtension` | [`NotificationsExtension.kt`](../system/notifications/src/commonMain/kotlin/com/nexustools/genericui/ext/notifications/NotificationsExtension.kt) | Coordinator holding `NotificationOptions`, active `NotificationProvider` resolution (`currentProvider()`), test override hook (`installProviderOverrideForTests`), global interaction dispatch, and `resetForTesting()`. |
| `NotificationOptions` | [`NotificationOptions.kt`](../system/notifications/src/commonMain/kotlin/com/nexustools/genericui/ext/notifications/NotificationOptions.kt) | Global extension configuration (`defaultChannelId`, `defaultChannelName`). |
| `LocalNotification` | [`LocalNotification.kt`](../system/notifications/src/commonMain/kotlin/com/nexustools/genericui/ext/notifications/LocalNotification.kt) | Cross-platform notification payload (`id`, `title`, `body`, `channelId`, `tag`, `groupKey`, `timestampEpochMs`, `icon`, `iconUrl`, `badgeUrl`, `silent`, `requireInteraction`, `renotify`, `dir`, `lang`, `actions`, `payload`). |
| `LocalNotificationChannel` | [`LocalNotificationChannel.kt`](../system/notifications/src/commonMain/kotlin/com/nexustools/genericui/ext/notifications/LocalNotificationChannel.kt) | Channel/category descriptor (`id`, `name`, `description`, `highImportance`, `showBadge`, `enableVibration`). |
| `NotificationAction` | [`NotificationAction.kt`](../system/notifications/src/commonMain/kotlin/com/nexustools/genericui/ext/notifications/NotificationAction.kt) | Action button descriptor (`id`, `title`, `iconUrl`, `opensApp`). |
| `NotificationInteractionKind` | [`NotificationInteractionKind.kt`](../system/notifications/src/commonMain/kotlin/com/nexustools/genericui/ext/notifications/NotificationInteractionKind.kt) | Interaction kind enum (`CLICKED`, `ACTION`, `DISMISSED`). |
| `NotificationInteractionEvent` | [`NotificationInteractionEvent.kt`](../system/notifications/src/commonMain/kotlin/com/nexustools/genericui/ext/notifications/NotificationInteractionEvent.kt) | Delivered event (`notificationId`, `actionId`, `payload`). |
| `NotificationProvider` | [`NotificationProvider.kt`](../system/notifications/src/commonMain/kotlin/com/nexustools/genericui/ext/notifications/NotificationProvider.kt) | Platform backend contract instantiated by [`NotificationProviderFactory`](../system/notifications/src/commonMain/kotlin/com/nexustools/genericui/ext/notifications/NotificationProviderFactory.kt). |
| `NotificationsUnsupportedException` | [`NotificationsUnsupportedException.kt`](../system/notifications/src/commonMain/kotlin/com/nexustools/genericui/ext/notifications/NotificationsUnsupportedException.kt) | `UnsupportedBackendCapabilityException("notifications", ...)` thrown when notifications are unavailable on the active backend. |

---

## 3. Desktop WebView Companion (`:extensions:system:notifications:webview`)

For desktop apps embedding `:extensions:ui:webview`, `:extensions:system:notifications:webview` provides:

- [`NotificationsWebViewExtension`](../system/notifications/webview/src/desktopCommonMain/kotlin/com/nexustools/genericui/ext/notifications/webview/NotificationsWebViewExtension.kt): Call `NotificationsWebViewExtension.register()` during host and worker bootstrap to register `NotificationsWebViewFeaturePlugin`.
- [`NotificationsWebViewFeaturePlugin`](../system/notifications/webview/src/desktopCommonMain/kotlin/com/nexustools/genericui/ext/notifications/webview/NotificationsWebViewFeaturePlugin.kt): Implements `WebViewFeaturePlugin` (`pluginId = "genericui.notifications"`), handling `"permission"`, `"requestPermission"`, `"show"`, and `"close"` requests via host `Notifications`, binding per-WebView notification IDs (cleaned up in `onHostSessionDetached`), and emitting `"click"` / `"close"` events back to the worker.
- [`NjsNotificationBridge`](../system/notifications/webview/src/desktopCommonMain/kotlin/com/nexustools/genericui/ext/notifications/webview/NjsNotificationBridge.kt): Installed when `context.capabilities.notifications == true`, implementing W3C `window.Notification` (`EventTarget` inheritance, `Notification.permission`, `Notification.maxActions`, `Notification.requestPermission(callback?)` returning a `Promise`, `onclick`/`onshow`/`onerror`/`onclose`, `close()`, and same-`tag` replacement).

---

## 4. Usage Example

```kotlin
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.ext.notifications.LocalNotification
import com.nexustools.genericui.ext.notifications.LocalNotificationChannel
import com.nexustools.genericui.ext.notifications.NotificationAction
import com.nexustools.genericui.ext.notifications.NotificationInteractionKind
import com.nexustools.genericui.ext.notifications.NotificationOptions
import com.nexustools.genericui.ext.notifications.Notifications
import com.nexustools.genericui.ext.notifications.NotificationsExtension

suspend fun showBuildNotification() {
    NotificationsExtension.install(
        NotificationOptions(
            defaultChannelId = "builds",
            defaultChannelName = "Build Alerts"
        )
    )
    if (!Notifications.isSupported) return

    if (Notifications.permissionStatus() != PermissionStatus.GRANTED) {
        if (Notifications.requestPermission() != PermissionStatus.GRANTED) return
    }

    Notifications.ensureChannel(
        LocalNotificationChannel(
            id = "builds",
            name = "Build Alerts",
            highImportance = true
        )
    )

    Notifications.show(
        LocalNotification(
            id = "build-101",
            title = "Build Succeeded",
            body = "Release artifacts are ready",
            channelId = "builds",
            tag = "latest-build",
            actions = listOf(NotificationAction(id = "view", title = "View", opensApp = true)),
            payload = mapOf("buildId" to "101")
        )
    ) { kind, event ->
        when (kind) {
            NotificationInteractionKind.CLICKED -> println("Clicked ${event.notificationId}")
            NotificationInteractionKind.ACTION -> println("Action ${event.actionId}")
            NotificationInteractionKind.DISMISSED -> println("Dismissed ${event.notificationId}")
        }
    }
}
```
