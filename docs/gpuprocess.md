# `:extensions:graphics:gpuprocess` — Isolated Desktop `-gpu` Subprocess, Watchdog, & Recovery

> **Navigation**: [**GenericUI Root (`../../README.md`)**](../../README.md) · [**GPU Extension (`gpu.md`)**](gpu.md) · [**WebView (`../docs/webview.md`)**](webview.md) · [**WebView DevTools (`webviewdevtools.md`)**](webviewdevtools.md) · [**`lib/knode` Architecture (`../../lib/knode/ARCHITECTURE.md`)**](../../lib/knode/ARCHITECTURE.md)

`:extensions:graphics:gpuprocess` (`com.nexustools.genericui.ext.gpuprocess`) runs hardware GPU rendering and compute inside an **isolated desktop `-gpu` subprocess** communicating over `knode:extensions:ipc` + `knode:extensions:binarycodecs` with 256-bit authentication tokens, shared-surface presentation (`GpuSharedSurfaceRing`), watchdog pings, and automatic crash/TDR recovery.

---

## 1. Desktop Subprocess Architecture & Fallback Escalation

- **Native Desktop (`Windows`, `MacOS`, `Gtk`, `Kde`)**: [`GpuProcessExtensionContributor`](../../gradle-plugin/src/main/kotlin/com/nexustools/genericui/plugin/spi/GpuProcessExtensionContributor.kt) compiles a dedicated `${baseName}-gpu` (`${baseName}-gpu.exe` on Windows, macOS helper bundle) binary entering `GpuProcessMain.main(args)`.
- **Desktop JVM (`Swing`)**: Emits `<genPkg>.GeneratedSwingGpuProcessMain` inside the application JAR (controlled by `swingSubprocessMode`).
- **Crash / TDR Escalation Chain**: When `GpuProcessManager.pingWatchdog()` detects a dead worker or a TDR/crash occurs (`simulateCrash`), `GpuProcessManager` increments `epochId`, rotates the 256-bit `authToken`, broadcasts `GpuContextLostEvent` (`gpu.evt.contextLost`), and escalates cleanly down:
  `GpuProcessBackendKind.VULKAN` $\rightarrow$ `ANGLE_GLES` $\rightarrow$ `SWIFTSHADER` $\rightarrow$ `CPU_FALLBACK`.

---

## 2. Gradle Plugin Configuration (`gpuProcess { ... }`)

`gpuProcess()` is enabled automatically on desktop when `webView()` is active (unless explicitly disabled) or can be configured directly:

```kotlin
genericui {
    extensions {
        gpuProcess {
            preferHardwareVulkan = true
            allowAngleFallback = true
            allowSoftwareFallback = true
            swingSubprocessMode = true
            maxCrashRestarts = 3
            watchdogTimeoutMs = 5_000L
            enableGpuTelemetry = true
        }
    }
}
```

---

## 3. Core API (`com.nexustools.genericui.ext.gpuprocess`)

| Symbol | Role |
| :--- | :--- |
| **`GpuProcessExtension`** & **`GpuProcessConfig`** | Installs and configures the `-gpu` subprocess manager across `GenericUiExtensionRegistry`. |
| **`GpuProcessManager`** | Singleton supervisor (`ensureStarted()`, `attachClient(clientId)`, `detachClient(clientId)`, `pingWatchdog()`, `telemetrySnapshot()`, `shutdown()`). |
| **`GpuProcessClient`** & **`GpuServiceEngine`** | Host-side authenticated IPC client (`createContext()`, `notifyContextLost(...)`) and worker-side GPU command execution engine. |
| **`GpuCommandEncoder`** & **`GpuSharedSurfaceRing`** | Encodes batched GPU commands (`GpuCommandOp`) and coordinates shared zero-copy surface handles (`GpuSharedHandleMode`: DXGI / IOSurface / DMA-BUF / SHM) and dirty rectangles (`GpuDirtyRect`). |
| **`GpuProcessTelemetrySnapshot`** | Reports active `GpuExecutionMode`, `GpuProcessBackendKind`, `epochId`, `crashCount`, `restartCount`, and `degradedToCpuFallback` (also surfaced in `WebViewDevToolsFragment`'s Performance panel). |
