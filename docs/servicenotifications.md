# `:extensions:system:servicenotifications` — Background ServiceWorker Polling Notifications

> **Navigation**: [**GenericUI Root (`../../README.md`)**](../../README.md) · [**Extensions Index (`../README.md`)**](../README.md) · [**Notifications Extension (`notifications.md`)**](notifications.md) · [**ServiceWorker Extension (`serviceworker.md`)**](serviceworker.md) · [**Push Notifications (`pushnotifications.md`)**](pushnotifications.md)

`:extensions:system:servicenotifications` (`com.nexustools.genericui.ext.servicenotifications`) provides consumer-driven background notification polling hosted inside `:extensions:system:serviceworker` (`ServiceWorkerModule` SPI) and delivered through `:extensions:system:notifications` (`NotificationProvider`).

> [!IMPORTANT]
> **Honest Platform Support — `ServiceNotificationsExtension.isSupported == false` on iOS & iPadOS**:
> `ServiceNotificationsExtension.isSupported` is `ServiceWorkerExtension.isSupported && NotificationsExtension.isSupported`. Although local notifications (`NotificationsExtension.isSupported`) are available on iOS and iPadOS, iOS and iPadOS do not permit persistent background polling Service Workers (`ServiceWorkerExtension.isSupported == false`). Therefore, on `IOS` and `IPADOS` with **zero simulation or fake timers**:
> - `ServiceNotificationsExtension.isSupported` evaluates to `false`.
> - `ServiceNotificationsExtension.registerPoller` / `registerPollerFactory` / `install` never instantiate the poller or register any `ServiceWorkerModule`.
> - `requestPollNow()`, `pause()`, `resume()`, `dismiss()`, `dismissAll()`, `getStatus()`, and `dispatchInteraction()` fail fast with [`ServiceNotificationsUnsupportedException`](../system/servicenotifications/src/commonMain/kotlin/com/nexustools/genericui/ext/servicenotifications/ServiceNotificationsUnsupportedException.kt) (`capability = "servicenotifications"`).

---

## 1. Platform Support Matrix

| Target Platform | `isSupported` | Host Worker & Delivery Stack |
| :--- | :--- | :--- |
| **Desktop** (`:windows`, `:macos`, `:gtk`, `:kde`, `:swing`) | **`true`** | Runs `PollingNotificationServiceWorkerModule` inside `ServiceWorker` (or `DefaultCompositeServiceWorker`) and dispatches native OS notifications via `NotificationsExtension.currentProvider()`. |
| **Android** (`:android`) | **`true`** | Runs inside Android foreground `ServiceWorker` and dispatches notifications via `NotificationsExtension.currentProvider()` (`NotificationManagerCompat` + `NotificationChannel` on Android O+), receiving both live callbacks and process-wake interactions via `NotificationsExtension.addInteractionListener`. |
| **Web** (`:js`, `:wasmJs`) | **`true`** | Runs inside Web Service Worker or window worker and dispatches notifications via `NotificationsExtension.currentProvider()` (`ServiceWorkerRegistration.showNotification(...)` or `window.Notification`). |
| **iOS & iPadOS** (`:ios`) | **`false`** | Explicitly unsupported (`ServiceWorkerExtension.isSupported == false`); zero simulation and fail-fast `ServiceNotificationsUnsupportedException`. |
| **Terminal TUI** (`:curses`) | **`false`** | Unsupported where `ServiceWorkerExtension` or `NotificationsExtension` lacks native support; fails fast with `ServiceNotificationsUnsupportedException`. |

---

## 2. Core API & `ServiceWorkerModule` Integration

| Symbol | Role |
| :--- | :--- |
| [`MainNotificationPoller`](../system/servicenotifications/src/commonMain/kotlin/com/nexustools/genericui/ext/servicenotifications/MainNotificationPoller.kt) | `@MainNotificationPoller(vararg val targets: AppTarget = [AppTarget.COMMON])` marks a [`NotificationPoller`](../system/servicenotifications/src/commonMain/kotlin/com/nexustools/genericui/ext/servicenotifications/NotificationPoller.kt) implementation for build-time discovery and automatic wiring. |
| [`NotificationPoller`](../system/servicenotifications/src/commonMain/kotlin/com/nexustools/genericui/ext/servicenotifications/NotificationPoller.kt) | Consumer interface with `suspend fun poll(context: NotificationPollContext): List<PolledNotification>` and interaction hooks (`onNotificationClicked`, `onNotificationAction`, `onNotificationDismissed` receiving `NotificationInteractionEvent` from `:extensions:system:notifications`). |
| [`NotificationPollContext`](../system/servicenotifications/src/commonMain/kotlin/com/nexustools/genericui/ext/servicenotifications/NotificationPollContext.kt) | Immutable snapshot (`lastCursor`, `pollSequence`, `lastSuccessfulPollEpochMs`, `isManualTrigger`, `backendTarget`, `hasSeenId(id)`) passed to `NotificationPoller.poll`. |
| [`NotificationPollingPolicy`](../system/servicenotifications/src/commonMain/kotlin/com/nexustools/genericui/ext/servicenotifications/NotificationPollingPolicy.kt) | Controls `intervalMs`, `initialDelayMs`, `minBackoffMs`, `maxBackoffMs`, `maxRetainedIds`, `autoStart`, `defaultChannelId`, and `defaultChannelName`. |
| [`PolledNotification`](../system/servicenotifications/src/commonMain/kotlin/com/nexustools/genericui/ext/servicenotifications/PolledNotification.kt) & [`PolledNotificationAction`](../system/servicenotifications/src/commonMain/kotlin/com/nexustools/genericui/ext/servicenotifications/PolledNotificationAction.kt) | Polled notification payload with `cursorToken` and `toLocalNotification()` / `toNotificationAction()` converters into `:extensions:system:notifications` models. |
| [`ServiceNotificationStatus`](../system/servicenotifications/src/commonMain/kotlin/com/nexustools/genericui/ext/servicenotifications/ServiceNotificationStatus.kt) | Snapshot of worker polling state (`isSupported`, `isRunning`, `isPaused`, `lastCursor`, `pollSequence`, `lastSuccessfulPollEpochMs`, `consecutiveFailures`, `lastError`, `seenIdCount`, `activeNotificationCount`). |
| [`PollingNotificationServiceWorkerModule`](../system/servicenotifications/src/commonMain/kotlin/com/nexustools/genericui/ext/servicenotifications/PollingNotificationServiceWorkerModule.kt) | Composable `ServiceWorkerModule` (`genericui.servicenotifications.polling`) managing the non-blocking coroutine loop, exponential backoff, `PreferenceStore` cursor & bounded LRU ID persistence, `NotificationsExtension.addInteractionListener` wake forwarding, and typed `servicenotifications.*` IPC handlers (`servicenotifications.pollNow`, `servicenotifications.pause`, `servicenotifications.resume`, `servicenotifications.dismiss`, `servicenotifications.dismissAll`, `servicenotifications.status`, `servicenotifications.statusReply`, `servicenotifications.interaction`). |
| [`ServiceNotificationsExtension`](../system/servicenotifications/src/commonMain/kotlin/com/nexustools/genericui/ext/servicenotifications/ServiceNotificationsExtension.kt) | Public coordinator (`install`, `registerPoller`, `registerPollerFactory`, `isSupported`, `requestPollNow`, `pause`, `resume`, `dismiss`, `dismissAll`, `getStatus`, `dispatchInteraction`, `resetForTesting`). Automatically registers `PollingNotificationServiceWorkerModule` in `ServiceWorkerModuleRegistry`. |

---

## 3. Usage Example

```kotlin
import com.nexustools.genericui.enums.system.AppTarget
import com.nexustools.genericui.ext.notifications.NotificationInteractionEvent
import com.nexustools.genericui.ext.servicenotifications.MainNotificationPoller
import com.nexustools.genericui.ext.servicenotifications.NotificationPollContext
import com.nexustools.genericui.ext.servicenotifications.NotificationPoller
import com.nexustools.genericui.ext.servicenotifications.NotificationPollingPolicy
import com.nexustools.genericui.ext.servicenotifications.PolledNotification
import com.nexustools.genericui.ext.servicenotifications.PolledNotificationAction
import com.nexustools.genericui.ext.servicenotifications.ServiceNotificationsExtension

@MainNotificationPoller(
    AppTarget.WINDOWS,
    AppTarget.MACOS,
    AppTarget.GTK,
    AppTarget.KDE,
    AppTarget.SWING,
    AppTarget.ANDROID,
    AppTarget.WEB
)
class InboxNotificationPoller : NotificationPoller {
    override suspend fun poll(context: NotificationPollContext): List<PolledNotification> {
        // Fetch events since context.lastCursor using KNode fetch/http
        return listOf(
            PolledNotification(
                id = "msg-101",
                title = "New Message",
                body = "Build succeeded on main",
                cursorToken = "cursor-101",
                actions = listOf(
                    PolledNotificationAction(id = "view", title = "View", opensApp = true)
                ),
                payload = mapOf("buildId" to "101")
            )
        )
    }

    override suspend fun onNotificationAction(event: NotificationInteractionEvent) {
        // Handle action button tap
    }
}

fun setupServiceNotifications() {
    if (!ServiceNotificationsExtension.isSupported) return
    ServiceNotificationsExtension.install(
        poller = InboxNotificationPoller(),
        configuredPolicy = NotificationPollingPolicy(
            intervalMs = 60_000L,
            minBackoffMs = 15_000L,
            maxBackoffMs = 900_000L
        )
    )
}
```
