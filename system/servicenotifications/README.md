# `:extensions:system:servicenotifications`

Cross-platform background polling notifications KMP extension built atop `:extensions:system:serviceworker`'s composable `ServiceWorkerModule` SPI and `:extensions:system:notifications`'s `NotificationProvider`.

See [**`extensions/docs/servicenotifications.md`**](../../docs/servicenotifications.md) for the complete architecture matrix, API reference, and usage examples.

## Highlights

- **Composable Worker Integration**: `ServiceNotificationsExtension` automatically registers `PollingNotificationServiceWorkerModule` (`genericui.servicenotifications.polling`) with `ServiceWorkerModuleRegistry`. When an app does not define a custom `@MainServiceWorker`, `ServiceWorkerExtension` instantiates `DefaultCompositeServiceWorker` automatically on supported targets.
- **Delegated Platform Delivery**: Converts `PolledNotification` and `PolledNotificationAction` payloads to `LocalNotification`, `NotificationAction`, and `LocalNotificationChannel`, delegating rendering and interaction callbacks to `:extensions:system:notifications` (`NotificationsExtension.currentProvider()`).
- **Persistent Cursor & Deduplication**: Persists `lastCursor` and a bounded LRU set of seen notification IDs (`maxRetainedIds`) via `PreferenceStore`.
- **Exponential Backoff**: Recovers gracefully from transient `NotificationPoller.poll` errors using `minBackoffMs`..`maxBackoffMs` without crashing the worker loop.
- **Typed IPC**: Exposes `servicenotifications.pollNow`, `servicenotifications.pause`, `servicenotifications.resume`, `servicenotifications.dismiss`, `servicenotifications.dismissAll`, `servicenotifications.status`, `servicenotifications.statusReply`, and `servicenotifications.interaction` on `ServiceWorkerModuleContext`.
- **Honest iOS / iPadOS Contract**: `ServiceNotificationsExtension.isSupported == false` on `IOS` and `IPADOS` (`ServiceWorkerExtension.isSupported && NotificationsExtension.isSupported`); poller factories are never invoked and imperative calls fail fast with `ServiceNotificationsUnsupportedException`.
