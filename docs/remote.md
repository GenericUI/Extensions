# `:extensions:ui:remote` — Component-Level Remote UI & Companion `:remote` Modules

> **Navigation**: [**GenericUI Root (`../../README.md`)**](../../README.md) · [**Remote UI Guide (`../../docs/remote.md`)**](../../docs/remote.md) · [**Extensions Index (`../README.md`)**](../README.md) · [**Root Extensions Guide (`../../docs/extensions.md`)**](../../docs/extensions.md) · [**`lib/knode` Architecture (`../../lib/knode/ARCHITECTURE.md`)**](../../lib/knode/ARCHITECTURE.md)

`:extensions:ui:remote` (`com.nexustools.genericui.ext.remote`) streams **real GenericUI component trees, styles, events, and `TitleCapabilities` chrome** between a `RemoteUiServer` and a `RemoteUiClient` over `knode:modules:net` and `knode:extensions:binarycodecs` (`TCP`, `TLS`, `IPC`, `WEBSOCKET`, `IN_MEMORY`). **It never transmits screenshots or pixel surfaces.**

---

## 1. Core API & SPI (`com.nexustools.genericui.ext.remote`)

| Symbol | Package | Role |
| :--- | :--- | :--- |
| **`RemoteExtension`** | `ext.remote` | Runtime marker & installer (`install()`, `isInstalled()`). |
| **`RemoteUiServer`** & **`RemoteClientSession`** | `ext.remote.server` | Accepts client connections, validates `sessionToken` and `RemoteClientCapabilitiesSnapshot`, mounts the server `Fragment` (`sessionFactory`), and streams component mutations/chrome updates. |
| **`RemoteUiClient`** & **`RemoteClientComponentFactory`** | `ext.remote.client` | Maintains the live `AbstractComponent` mirror map on the client's UI thread and forwards user events back to the server. |
| **`RemoteFragment`** & **`RemoteConnectFragment`** | `ext.remote.client` | `RemoteConnectFragment` presents a connection form inside a `FragmentHostFragment` and pushes `RemoteFragment`. Hosting `RemoteFragment` inside a main-window `FragmentHostFragment` automatically grants it native main-window control (`TitleBar`, `MenuBar`, `Navbar`, `BottomNavigationBar`, title, icon, fullscreen). |
| **`RemoteClientCapabilitiesSnapshot`** | `ext.remote.spi` | Captures `BackendTarget`, viewport size, density, `supportsSystemMenuBar`, `supportsMultipleWindows`, `supportedExtensions`, and all 26 `TitleCapabilities` flags. |
| **`RemoteComponentRegistry`**, **`RemoteServerSessionBridge`**, **`RemoteClientSessionBridge`** | `ext.remote.spi` | Extension SPI allowing graphics/media companion `:remote` modules to stream typed extension commands. |
| **`RemoteTransportKind`**, **`RemoteServerConfig`**, **`RemoteConnectConfig`**, **`RemoteTransportConnector`** | `ext.remote.protocol` / `ext.remote.transport` | Configures `TCP`, `TLS`, `IPC`, `WEBSOCKET`, or `IN_MEMORY` transports over `lib/knode`. |

---

## 2. Companion `:remote` Modules

Enabling `remote()` in `genericui { extensions { remote() } }` automatically wires companion `:remote` submodules whenever matching extensions are enabled (`RemoteExtensionContributor`):
- **`:extensions:graphics:svg:remote`** (`SvgRemoteExtension`, `RemoteSvgNativeImpl`, `SvgRemoteProxyHandler`)
- **`:extensions:graphics:canvas2d:remote`** (`Canvas2DRemoteExtension`, `RemoteCanvas2DNativeImpl`, `Canvas2DRemoteCommandEncoder`)
- **`:extensions:graphics:canvas3d:remote`** (`Canvas3DRemoteExtension`)
- **`:extensions:media:media:remote`** (`MediaRemoteExtension`)

See [**`docs/remote.md`**](../../docs/remote.md) for architecture diagrams, `TitleCapabilities` relay details, and end-to-end server/client examples.
