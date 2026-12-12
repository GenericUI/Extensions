# `:extensions:system:notifications` & `:extensions:system:notifications:webview`

Cross-platform local OS/browser notifications KMP extension with zero extra extension dependencies (`commonMain` depends solely on `:common` and `kotlinx-coroutines-core`), paired with an optional desktop companion plugin (`:extensions:system:notifications:webview`) exposing W3C `window.Notification` inside `:extensions:ui:webview`.

See [**`extensions/docs/notifications.md`**](../../docs/notifications.md) for the complete platform matrix, public API reference, WebView companion architecture, and usage examples.

## Highlights

- **Zero Extra Extensions**: No `:extensions:system:serviceworker` or `knode` IPC dependencies in `:extensions:system:notifications`.
- **Full Native Coverage**:
  - **Apple (`macOS`, `iOS`, `iPadOS`)**: `AppleNotificationsProvider` via `UNUserNotificationCenter` (`isSupported == true`), chaining any pre-existing `UNUserNotificationCenter.delegate` so local and push notifications coexist cleanly.
  - **Desktop (`Windows`, `Gtk`, `Kde`, `Swing`)**: `DesktopNotificationsProvider` via `GenericUI.activeFactory?.createNotificationManager()`, honoring Swing headless / tray availability checks (`!GraphicsEnvironment.isHeadless() && SystemTray.isSupported()`).
  - **Android**: `AndroidNotificationsProvider` + `AndroidNotificationActionReceiver` via `NotificationManagerCompat`, `NotificationChannel` (O+), and `POST_NOTIFICATIONS` (Android 13+).
  - **Web (`js`, `wasmJs`)**: `WebNotificationsProvider` via `window.Notification` and `ServiceWorkerRegistration.showNotification(...)`.
- **Desktop WebView Companion (`:extensions:system:notifications:webview`)**: Registers `NotificationsWebViewFeaturePlugin` (`pluginId = "genericui.notifications"`) to bridge W3C `window.Notification` inside isolated `:NJS` WebView workers to host `Notifications` over IPC (respecting `capabilities.notifications`).
