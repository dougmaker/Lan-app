# LAN Discovered

**LAN Discovered** is a native Kotlin & Jetpack Compose Android application for importing HTML multiplayer games and their JavaScript servers, hosting local multiplayer sessions directly on an Android phone, and discovering/joining nearby hosts over Wi-Fi or a mobile hotspot using native Android Network Service Discovery (NSD) without internet access.

## Architecture Overview

- **UI & Navigation (`com.example.ui.*`)**: Material 3 Jetpack Compose UI with adaptive `NavigationBar` (phones) and `NavigationRail` (tablets/foldables), type-safe Navigation Compose (`@Serializable` routes), and a full-screen `GameArenaScreen` WebView player.
- **Project Import & Isolation (`com.example.project.*`)**:
  - Supports **Method A** (individual `index.html` + `server.js` + extra assets) and **Method B** (ZIP archive extraction with canonical Zip-Slip path traversal protection and 50 MB / 1200-entry bounds).
  - Each project is stored in its own isolated directory (`filesDir/projects/<project_id>/`) with a `.landiscovered_project.json` manifest.
  - `ProjectValidator` inspects HTML entry points, local asset references, `package.json`, `require()`/`import` dependencies, and JavaScript syntax balance before hosting.
  - Includes a built-in playable 2-player multiplayer example project: **Neon Pong LAN**.
- **Embedded JavaScript Server Runtime (`com.example.runtime.*`)**:
  - Uses **QuickJS (`io.github.dokar3:quickjs-kt`)** paired with a unified Kotlin **HTTP/1.1 + RFC 6455 WebSocket server (`DualHttpWebSocketServer`)** bound to `0.0.0.0`.
  - Why QuickJS + Kotlin networking instead of `nodejs-mobile`: `nodejs-mobile` requires NDK/C++ compilation and large per-ABI `.so` binaries (~30–50 MB per ABI) and is not distributed as a standard Maven artifact. QuickJS + Kotlin sockets supports all Android ABIs (including low-end 32-bit `armeabi-v7a` devices), provides strict project-directory `fs` sandboxing, deterministic lifecycle control (`STOPPED`, `STARTING`, `RUNNING`, `STOPPING`, `FAILED`), and immediate TCP port release on stop.
  - Supported `server.js` modules: `http`, `ws` (`WebSocket.Server`), `express` (lightweight router & `express.static`), `fs` (sandboxed), `path`, `url`, `events`, `querystring`, `buffer`, `crypto`, `util`, timers (`setTimeout`/`setInterval`), and local `./relative` or pure-JS `node_modules/` packages.
  - Untrusted code protection: Prompts for explicit user confirmation (tracked by SHA-256 hash of `server.js`) before first execution of imported projects.
- **Native LAN Discovery & Foreground Service (`com.example.network.*`, `com.example.service.*`)**:
  - Uses Android `NsdManager` on service type `_landiscovering._tcp.` with `WifiManager.MulticastLock` to advertise the real bound server port and resolve peer hosts on Wi-Fi or hotspots.
  - `LanHostService` (`foregroundServiceType="connectedDevice"`) keeps the server and NSD registration alive while playing.
  - **Offline Network Visibility Test (`OfflineVisibilityDiagnostic`)**: Runs an isolated temporary test lobby and verifies 4 distinct stages (**1. NSD Discovery**, **2. Service Resolution**, **3. TCP Socket Connect**, **4. WebSocket PING/PONG Handshake** with RTT).

## `window.AndroidLAN` Bridge API

Imported HTML games keep their own multiplayer client code and read connection info from `window.AndroidLAN`:

```javascript
// Get full connection details (host, port, mode, wsUrl, httpUrl, projectId, projectName)
const info = JSON.parse(window.AndroidLAN.getConnectionInfo());

// Or read host/mode helpers directly
const hostInfo = JSON.parse(window.AndroidLAN.getHostInfo());
const project = JSON.parse(window.AndroidLAN.getCurrentProject());
const isHost = window.AndroidLAN.isHost();

// Connect using your game's WebSocket client
const ws = new WebSocket(info.wsUrl);
```

## Building & Testing

- **Build Debug APK**: `gradle :app:assembleDebug` (output in `app/build/outputs/apk/debug/app-debug.apk`)
- **Run JVM Integration Tests**: `gradle :app:testDebugUnitTest --tests "com.example.LanDiscoveredIntegrationTest"`
- **Multi-Phone Physical Verification**: Install the debug APK on two Android phones on the same Wi-Fi network or phone hotspot to verify NSD discovery, **Test Offline Network Visibility**, and 2-player **Neon Pong LAN** gameplay.
