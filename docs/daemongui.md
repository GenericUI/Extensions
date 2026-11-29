# `:extensions:system:daemongui` — Daemon Supervision, System Tray, IPC Bridge, Curses Attach, & Remote Management

> **Navigation**: [**GenericUI Root (`../../README.md`)**](../../README.md) · [**Extensions Index (`../README.md`)**](../README.md) · [**Root Extensions Guide (`../../docs/extensions.md`)**](../../docs/extensions.md) · [**Service Worker (`serviceworker.md`)**](serviceworker.md) · [**Remote UI (`remote.md`)**](remote.md) · [**Curses (`../../docs/curses.md`)**](../../docs/curses.md) · [**`lib/knode` Architecture (`../../lib/knode/ARCHITECTURE.md`)**](../../lib/knode/ARCHITECTURE.md)

`:extensions:system:daemongui` (`com.nexustools.genericui.ext.daemongui`) is a **Single Consolidated KMP Project** for building tray-first and headless background daemon companion applications. It combines process supervision, local `knode:extensions:ipc` management, system tray controls, schema-backed settings, live ring-buffered logs, terminal `:curses` attach, and `:extensions:ui:remote` projection into one cohesive extension.

---

## 1. Architecture & Components

```mermaid
flowchart TD
    Worker["DaemonGuiServiceWorker : ServiceWorker<br/>(Tray Lifecycle + Autostart + IPC Server)"]
    Sup["DaemonSupervisor<br/>(11 DaemonLifecycleStates + Backoff Crash Recovery + Health Loop)"]
    Bridge["DaemonIpcBridge<br/>(knode:extensions:ipc + knode:extensions:binarycodecs)"]
    UI["Built-in Fragments<br/>(DaemonDashboardFragment, DaemonSettingsFragment, DaemonLogViewerFragment)"]
    Curses["DaemonCursesSession<br/>(Headless / VT100 :curses Attach)"]
    Remote["DaemonRemoteBridge<br/>(:extensions:ui:remote RemoteUiServer Projection)"]

    Worker --> Sup
    Worker --> Bridge
    Sup <--> Bridge
    Sup --> UI
    UI --> Curses
    UI --> Remote
```

### Core Classes (`com.nexustools.genericui.ext.daemongui`)
| Symbol | Responsibility |
| :--- | :--- |
| **`DaemonGuiExtension`** | Singleton lifecycle coordinator implementing `ApplicationLifecycleExtensionHook` (`install(...)`, `isSupported`, `registerFragmentDescriptor(...)`). |
| **`DaemonGuiServiceWorker`** | `ServiceWorker` subclass integrating `DaemonSupervisor`, `DaemonIpcBridge`, and `DaemonTrayManager` (dashboard/settings/logs tray actions + `openWindowOnLaunch`). |
| **`DaemonSupervisor`** | Manages `DaemonProcessHandle` spawning/monitoring across all 11 `DaemonLifecycleState` values (`UNCONFIGURED`, `INITIALIZING`, `STARTING`, `CONNECTED_IDLE`, `RUNNING`, `PAUSED`, `DEGRADED`, `STOPPING`, `STOPPED`, `CRASHED`, `RESTARTING`), exponential-backoff crash recovery, health probes, and `DaemonLogBuffer`. |
| **`DaemonIpcBridge`** | Typed request/response & event-streaming IPC bridge over `knode:extensions:ipc` + `knode:extensions:binarycodecs` (`ping`, `status`, `get-logs`, `get-config`, `update-config`, `trigger-action`, `shutdown`), plus `InMemoryDaemonIpcTransport` for deterministic tests. |
| **`DaemonTrayManager`** | Syncs `ContextMenu` and status tooltips on the desktop system tray (`DaemonTrayMenuAction`). |
| **`DaemonDashboardFragment`**, **`DaemonSettingsFragment`**, **`DaemonLogViewerFragment`** | Ready-to-use `:common` UI fragments (with `DaemonSettingsFragment` backed by `:extensions:data:schema`). |
| **`DaemonCursesSession`** | Hosts Dashboard, Settings, and Log Viewer inside a `FragmentHostFragment` for direct `:curses` terminal attachment without GUI windows. |
| **`DaemonRemoteBridge`** | Exposes the daemon's management fragments over `:extensions:ui:remote` (`RemoteUiServer`) for remote administration. |

---

## 2. Gradle Plugin Configuration (`daemonGui { ... }`)

Enabling `daemonGui` in `build.gradle.kts` automatically enables `serviceWorker`, `schema`, and `remote`, wires `DaemonGuiExtensionContributor`, and optionally co-bundles an external pure-`knode` daemon binary (`DaemonGuiCoBundleTask`):

```kotlin
genericui {
    extensions {
        daemonGui {
            daemonBinaryProject = ":daemon"       // Optional co-bundled pure-knode daemon binary project
            daemonExecutableName = "my-daemon"
            daemonId = "my-daemon"
            daemonDisplayName = "My Daemon"
            coBundleDaemon = true
            autoStartOnLogin = false
            ipcEndpointName = "my-daemon"
            enableRemoteBridge = true
            enableCursesAttach = true
            openWindowOnLaunch = false            // Tray-first background companion UX
        }
    }
}
```
