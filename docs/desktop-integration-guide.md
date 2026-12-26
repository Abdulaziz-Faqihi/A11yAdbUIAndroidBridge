# A11yAdbUI Android Bridge — Desktop Integration Guide

This guide is the authoritative technical reference for developers integrating the **A11yAdbUI Android Bridge** into the Windows desktop application (**A11yAdbUI**).

---

## Table of Contents

1. [A. Project Overview](#a-project-overview)
2. [B. Architecture and Connection Lifecycle](#b-architecture-and-connection-lifecycle)
3. [C. ADB Integration](#c-adb-integration)
4. [D. Protocol v1 — Exact Wire Format](#d-protocol-v1--exact-wire-format)
5. [E. Complete Action Reference](#e-complete-action-reference)
6. [F. Application Metadata and Permission Semantics](#f-application-metadata-and-permission-semantics)
7. [G. Icon Retrieval and Cache Semantics](#g-icon-retrieval-and-cache-semantics)
8. [H. Recommended Desktop Integration Architecture](#h-recommended-desktop-integration-architecture)
9. [I. Python Integration Examples](#i-python-integration-examples)
10. [J. Standalone Test Client and Verification](#j-standalone-test-client-and-verification)
11. [K. Error Handling, Security, and Operational Limitations](#k-error-handling-security-and-operational-limitations)
12. [L. Current Status and Integration Checklist](#l-current-status-and-integration-checklist)

---

## A. Project Overview

### 1. Purpose of the Android Bridge
The **A11yAdbUI Android Bridge** (`net.tecwindow.a11yadbui.bridge`) is a native Android service designed to run on target Android devices (physical hardware or emulators). It acts as an on-device accessibility and inspection agent that exposes native Android APIs directly to the Windows desktop application over standard ADB (Android Debug Bridge) port forwarding.

### 2. Relationship with A11yAdbUI
* **Windows Desktop App (`A11yAdbUI`)**: Provides the accessible graphical user interface (built with PySide6 on Windows, Linux, and macOS), accessibility tree navigation, screen-reader feedback, and workflow automation for blind and visually impaired users.
* **Android Bridge (`A11yAdbUIAndroidBridge`)**: Runs on the Android device, executing native Android framework queries (PackageManager, resources, graphics, system services) that cannot be retrieved accurately or efficiently through legacy text-based ADB shell commands (such as `pm list packages` or `dumpsys`).

### 3. Separation of Responsibilities

| Responsibility | Windows Desktop (`A11yAdbUI`) | Android Bridge (`BridgeService`) |
|---|---|---|
| **User Interface & Accessibility** | Renders desktop UI, manages screen-reader feedback, handles keyboard shortcuts. | Headless/background processing (minimal diagnostic UI). |
| **ADB Lifecycle** | Spawns ADB daemon, monitors device attachment/detachment, sets up port forwarding. | Binds to abstract Unix domain socket on the device. |
| **Metadata Extraction** | Requests structured data, updates desktop SQLite/UI cache. | Queries native `PackageManager` for localized labels, package flags, and permissions. |
| **Icon Processing** | Decodes binary WebP/PNG frames, persists disk cache on Windows, displays icons. | Loads native Drawables, rasterizes to square Bitmaps, encodes WebP/PNG, caches in memory. |
| **Data Transport** | Initiates TCP connection to `127.0.0.1:<forwarded_port>`, frames JSON/Binary requests. | Accepts local socket connections, decodes frames, dispatches to coroutine handlers. |

### 4. Currently Implemented Functionality (Phases 1–5)
* **Transport & Framing Foundation**: Abstract local socket server (`localabstract:a11yadbui_bridge`), 5-byte length-prefixed binary framing, JSON message envelopes.
* **Liveness & Latency**: `ping` action with uptime and millisecond timestamp correlation.
* **Capability Negotiation**: `get_capabilities` action exposing API level, locale, supported actions, and image formats.
* **Native Application Discovery**: `get_apps` action returning deduplicated, sorted application lists with localized labels, system/user flags, and icon IDs.
* **Detailed Application Inspection**: `get_app` action returning install paths, SDK targets, version codes, install timestamps, and installer source.
* **Visual Icon Retrieval & Caching**: `get_icon` action streaming raw binary WebP/PNG frames (`FRAME_BINARY = 0x02`), with on-device LRU caching and conditional `if_none_match` retrieval.
* **Permissions Inspection**: `get_permissions` action querying requested permissions, grant status (`REQUESTED_PERMISSION_GRANTED`), protection levels (`normal`, `dangerous`, `signature`, etc.), declared permissions, and aggregate counts.
* **Concurrent Multiplexing**: Multiple in-flight requests on a single socket correlated by `request_id`.

### 5. Security Boundaries and Explicit Non-Goals
* **No Remote Shell**: The Bridge does NOT expose arbitrary command execution, shell execution (`Runtime.getRuntime().exec`), or file system traversal outside its explicit action handlers.
* **No Network Permissions Required**: The Android application does NOT declare or require `android.permission.INTERNET`. Communication is strictly confined to local abstract domain sockets forwarded through the authenticated ADB USB/Wi-Fi tunnel.
* **Explicit Non-Goals (Not in v1)**:
  - Modifying device settings or granting permissions remotely (read-only inspection).
  - Background accessibility node tree streaming (future extension).
  - General file downloading/uploading.

---

## B. Architecture and Connection Lifecycle

### 1. Communication Path

```mermaid
flowchart LR
    subgraph Windows Host
        A["A11yAdbUI (PySide6 Client)"] -->|"TCP Socket\n(127.0.0.1:8765)"| B["ADB Host Server"]
    end
    subgraph USB / Wi-Fi Tunnel
        B -->|"ADB Protocol"| C["adbd (Android Daemon)"]
    end
    subgraph Android Device
        C -->|"Unix Domain Socket\n(localabstract:a11yadbui_bridge)"| D["LocalSocketServer"]
        D --> E["ClientSession\n(FrameReader / FrameWriter)"]
        E --> F["ActionDispatcher"]
        F --> G["ActionHandlers\n(Ping, GetApps, GetIcon, GetPermissions...)"]
        G --> H["Android Framework\n(PackageManager, Resources)"]
    end
```

### 2. Service and Socket Startup
1. The Bridge is hosted inside `net.tecwindow.a11yadbui.bridge.service.BridgeService` (declared in [`AndroidManifest.xml`](../app/src/main/AndroidManifest.xml)).
2. When `BridgeService.onCreate()` executes, it instantiates [`LocalSocketServer`](../app/src/main/java/net/tecwindow/a11yadbui/bridge/transport/LocalSocketServer.kt) and binds to the abstract socket namespace:
   ```kotlin
   val serverSocket = AndroidLocalServerSocket("a11yadbui_bridge")
   ```
3. The server starts an asynchronous accept loop running on `Dispatchers.IO`.
4. The service is started automatically by `MainActivity.onCreate()` or can be triggered via ADB intent:
   ```bash
   adb shell am start -n net.tecwindow.a11yadbui.bridge/.MainActivity
   ```

### 2a. Detecting a Startup Failure
`am start-foreground-service` and `am start` both report success as soon as Android accepts
the request. They say nothing about whether the bridge actually came up: the service can start
and then stop itself, for instance when the foreground start is not allowed or the socket name
is still held by a previous instance. A desktop client that only checks the `am` exit code will
poll `ping`, time out, and have no reason to show the user.

The bridge therefore reports a startup failure on three channels:

1. **A stable log line**, for the desktop client. On failure the service logs, at error level
   under tag `A11yBridge`:
   ```text
   BRIDGE_START_FAILED: <reason>
   ```
   Read it with:
   ```bash
   adb shell logcat -d -s A11yBridge:E | grep BRIDGE_START_FAILED
   ```
   The marker text is part of this contract (`BridgeService.FAILURE_MARKER`) and will not change
   without a note here. The `<reason>` is the exception message and is meant for a technical
   detail line, not as the whole message to the user.
2. **A dismissible notification** on the device, with the reason and an action to open the app.
   Skipped silently if the user declined the notification permission; the bridge never requires it.
3. **The app's own status line**, which screen readers announce as a polite live region.

Recommended desktop behaviour when `ping` does not answer within the startup timeout: read the
log line, show the user a plain-language explanation with the reason as a technical detail, and
suggest opening `A11yAdbUI Bridge` on the device once. Do not fail the whole app — every feature
except localized names and icons works without the bridge.

### 3. Abstract Local Socket Details
* **Socket Name**: `"a11yadbui_bridge"`
* **Namespace**: Abstract Unix domain socket (`LocalSocketAddress.Namespace.ABSTRACT`).
* **ADB Forward Specifier**: `localabstract:a11yadbui_bridge`.
* **Advantage**: Abstract sockets exist in the kernel's memory space and do not leave filesystem artifacts in `/dev/socket` or `/tmp`.

### 4. Connection Establishment & Disconnection Semantics
1. **Connecting**: The desktop opens a TCP socket to `127.0.0.1:<port>`. ADB forwards the stream to `adbd`, which connects to `localabstract:a11yadbui_bridge`.
2. **Session Creation**: `LocalSocketServer` accepts the connection and spawns a dedicated [`ClientSession`](../app/src/main/java/net/tecwindow/a11yadbui/bridge/transport/ClientSession.kt).
3. **Clean Disconnect**: When the desktop closes its TCP connection, `FrameReader` receives an `EOF` (`read() == -1`), logs clean closure, and releases session resources.
4. **Server Continuity**: Disconnecting a client does **NOT** terminate the `LocalSocketServer`. The server remains active to accept subsequent connections.
5. **Concurrent Clients**: Multiple client sessions can be active simultaneously.

### 5. Lifecycle Limitations & Process Termination
* **Service Lifetime**: `BridgeService` runs as a foreground service (`START_STICKY`, type `specialUse`) with a visible notification, so it keeps running after the app leaves the screen. Aggressive manufacturer battery management may still kill it, and the user can stop it from the notification or the app.
* **Process Termination**: If the Android app process is killed:
  - The abstract socket is immediately unregistered by the Linux kernel.
  - Active TCP connections to the ADB forwarded port will receive an immediate `RST` or `EOF`.
  - Future connection attempts to the forwarded port will fail with `ConnectionRefusedError` until the bridge process is restarted.
* **Device Reboots**: Forwarding rules in ADB daemon and the Bridge service do not persist across device reboots. The desktop client must be prepared to reinstall/restart the service and re-establish port forwards on reconnect.
* **Stop then Start**: `stop()` waits for the accept loop to leave `accept()` before returning, and `start()` retries the bind briefly, so stopping the service and starting it again immediately is safe. Without both, the second bind could fail with `Address already in use` and the service would stop itself — which the desktop only sees as `ping` never answering.

---

## C. ADB Integration

### 1. Setting Up ADB Forwarding

To establish communication between the desktop application and the Bridge on a connected device:

```powershell
# Default forwarding command (single device)
adb forward tcp:8765 localabstract:a11yadbui_bridge

# Forwarding for a specific device by serial number
adb -s <device_serial> forward tcp:8765 localabstract:a11yadbui_bridge
```

### 2. Managing ADB Forwards

| Operation | Command | Description |
|---|---|---|
| **Create Forward** | `adb -s <serial> forward tcp:<port> localabstract:a11yadbui_bridge` | Maps local TCP `<port>` on Windows to the abstract socket on the target device. |
| **List Forwards** | `adb forward --list` | Lists all active forwarding rules across connected devices. |
| **Remove Specific Forward** | `adb -s <serial> forward --remove tcp:<port>` | Removes a specific TCP forward rule. |
| **Remove All Forwards** | `adb forward --remove-all` | Clears all forwarding rules on the host. |

### 3. Port Selection & Conflict Handling
* The default recommended port is `8765`.
* **Multi-Device Scenarios**: If multiple Android devices are connected simultaneously, assign a unique local TCP port to each device (e.g. `8765` for Device 1, `8766` for Device 2).
* **Port Conflict Detection**: Before calling `adb forward`, the desktop client should verify that the target local TCP port is not already occupied by another process, or dynamically select an ephemeral available port (e.g. binding to port `0` locally, retrieving the allocated port, and forwarding that port).

### 4. Distinguishing USB vs Wireless ADB Connections
* In `adb devices -l`, devices are listed with their transport type:
  - USB devices typically show serial numbers like `RFCW10XXXXX` or `emulator-5554` with `transport_id:<id>`.
  - Wireless ADB devices show `IP:PORT` (e.g. `192.168.1.150:5555`).
* For forwarding, `adb -s <serial> forward ...` behaves identically over USB and Wi-Fi. However, wireless connections have higher latency (~10–30 ms vs ~1–3 ms over USB) and are more susceptible to transient socket drops. The client timeout should be adjusted accordingly (recommended: 10.0s for operations, 15.0s for bulk icon loading).

### 5. Launching the Bridge via ADB
If the bridge service is not running, the desktop client can start the foreground service directly over ADB without bringing the app UI to the screen (`BridgeService` is exported with `android:permission="android.permission.DUMP"`, which `adb shell` holds and regular apps cannot obtain):

```powershell
adb -s <serial> shell am start-foreground-service -n net.tecwindow.a11yadbui.bridge/.service.BridgeService
```

If needed (for example, on the first run so the user can grant notification permission), you can also launch the activity directly:

```powershell
adb -s <serial> shell am start -n net.tecwindow.a11yadbui.bridge/.MainActivity
```

---

## D. Protocol v1 — Exact Wire Format

### 1. Five-Byte Binary Framing Header
Every message sent or received across the bridge connection begins with an exact 5-byte header:

```text
 0                   1                   2                   3
 0 1 2 3 4 5 6 7 8 9 0 1 2 3 4 5 6 7 8 9 0 1 2 3 4 5 6 7 8 9 0 1
+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+
|                      Payload Length (32-bit)                  |
+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+
|   Frame Type  |
+-+-+-+-+-+-+-+-+
```

| Field | Type | Size | Endianness | Description |
|---|---|---|---|---|
| **Payload Length** | `uint32` | 4 bytes | Big-Endian (`>I`) | Number of bytes in the payload following this header. |
| **Frame Type** | `uint8` | 1 byte | Byte | `0x01` (`FRAME_JSON`) or `0x02` (`FRAME_BINARY`). |

### 2. Frame Type Constants
* `FRAME_JSON = 0x01`: Payload is a UTF-8 encoded JSON object string.
* `FRAME_BINARY = 0x02`: Payload is a structured binary frame (used for raw icon streaming).

### 3. Framing Rules and Limits
* **Maximum Frame Size**: `10,485,760` bytes (10 MiB). Frames exceeding this length are rejected immediately.
* **Minimum Payload Sizes**:
  - `FRAME_JSON`: Minimum 2 bytes (`{}`).
  - `FRAME_BINARY`: Minimum 40 bytes (header fields).
* **Zero-Length Frames**: Strictly invalid.
* **Framing Violations**: If unsupported frame types, oversized lengths, or unexpected EOF mid-frame occur, the receiving party **must close the socket immediately**. Stream resynchronization is not supported.

### 4. JSON Message Envelopes

#### Request Envelope (`FRAME_JSON = 0x01`):
```json
{
  "version": 1,
  "request_id": "550e8400-e29b-41d4-a716-446655440000",
  "type": "request",
  "action": "<action_name>",
  "payload": {}
}
```

| Field | Type | Required | Description |
|---|---|---|---|
| `version` | `integer` | Yes | Must be `1` for Protocol v1. |
| `request_id` | `string` | Yes | Unique correlation identifier (UUIDv4 string recommended). |
| `type` | `string` | Yes | Must be `"request"`. |
| `action` | `string` | Yes | Action identifier (e.g. `"ping"`, `"get_apps"`). |
| `payload` | `object` | Yes | Action parameters (can be empty object `{}`). |

#### Success Response Envelope (`FRAME_JSON = 0x01`):
```json
{
  "version": 1,
  "request_id": "550e8400-e29b-41d4-a716-446655440000",
  "type": "response",
  "action": "<action_name>",
  "success": true,
  "payload": {}
}
```

#### Error Response Envelope (`FRAME_JSON = 0x01`):
```json
{
  "version": 1,
  "request_id": "550e8400-e29b-41d4-a716-446655440000",
  "type": "response",
  "action": "<action_name>",
  "success": false,
  "error": {
    "code": "APP_NOT_FOUND",
    "message": "Application 'com.example.app' is not installed on device.",
    "details": {
      "package_name": "com.example.app"
    }
  }
}
```

### 5. Binary Icon Frame Format (`FRAME_BINARY = 0x02`)
When transferring raw icon image bytes, the bridge transmits a `FRAME_BINARY` frame to prevent Base64 overhead:

```text
Offset    Size        Type            Field
0         1 byte      uint8           requestId length (N)
1         N bytes     ASCII string    requestId
1+N       1 byte      uint8           mimeType length (M)
2+N       M bytes     ASCII string    mimeType (e.g. "image/webp", "image/png")
2+N+M     2 bytes     uint16 (BE)     width in pixels
4+N+M     2 bytes     uint16 (BE)     height in pixels
6+N+M     1 byte      uint8           iconId length (K)
7+N+M     K bytes     ASCII string    iconId (e.g. "sha256:abcd...")
7+N+M+K   Remaining   Raw bytes       Compressed image payload (WebP/PNG)
```

---

## E. Complete Action Reference

The following actions are registered in [`ActionDispatcher`](../app/src/main/java/net/tecwindow/a11yadbui/bridge/handler/ActionDispatcher.kt) and active in `BridgeService`:

---

### 1. `ping`
Verifies bridge liveness, socket responsiveness, and round-trip latency.

* **Request Payload**:
  ```json
  {
    "timestamp_ms": 1775000000000
  }
  ```
  *(Note: `timestamp_ms` is optional; if omitted, the bridge returns the current device time).*
* **Response Frame**: `FRAME_JSON`
* **Response Payload**:
  ```json
  {
    "pong": true,
    "timestamp_ms": 1775000000000,
    "bridge_uptime_ms": 342010
  }
  ```
* **Error Codes**: None expected during normal operation.

---

### 2. `get_capabilities`
Discovers bridge metadata, supported actions, image formats, and limits.

* **Request Payload**: `{}`
* **Response Frame**: `FRAME_JSON`
* **Response Payload**:
  ```json
  {
    "protocol_version": 1,
    "supported_protocol_versions": [1],
    "bridge_version": "1.0.0",
    "bridge_package": "net.tecwindow.a11yadbui.bridge",
    "android_api_level": 34,
    "device_locale": "en-US",
    "capabilities": [
      "apps",
      "app_details",
      "icons",
      "icon_caching",
      "permissions"
    ],
    "icon_formats": [
      "webp",
      "png"
    ],
    "max_frame_size": 10485760
  }
  ```
* **Error Codes**: `UNSUPPORTED_VERSION` (if client requests unsupported version).

---

### 3. `get_apps`
Discovers installed applications on the device.

* **Request Payload Parameters**:

| Field | Type | Default | Valid Values | Description |
|---|---|---|---|---|
| `include_system` | `boolean` | `true` | `true`, `false` | If `false`, filters out preinstalled and updated system packages. |
| `system_only` | `boolean` | `false` | `true`, `false` | If `true`, returns system packages only. |
| `include_disabled`| `boolean` | `true` | `true`, `false` | If `false`, filters out disabled applications. |
| `launchable_only` | `boolean` | `false` | `true`, `false` | If `true`, restricts results to apps with launcher activities. |
| `sort_by` | `string` | `"label"` | `"label"`, `"package_name"` | Primary sort key. |
| `sort_order` | `string` | `"asc"` | `"asc"`, `"desc"` | Sort direction. |

* **Request Example**:
  ```json
  {
    "include_system": false,
    "include_disabled": true,
    "launchable_only": true,
    "sort_by": "label",
    "sort_order": "asc"
  }
  ```
* **Response Frame**: `FRAME_JSON`
* **Response Payload Example**:
  ```json
  {
    "total_count": 2,
    "apps": [
      {
        "package_name": "com.android.calculator2",
        "label": "Calculator",
        "version_name": "14.0",
        "version_code": 1400,
        "is_system_app": false,
        "is_enabled": true,
        "icon_id": "sha256:7f83b1657ff1fc53b92dc18148a1d65dfc2d4b1fa3d677284addd200126d9069"
      },
      {
        "package_name": "org.mozilla.firefox",
        "label": "Firefox",
        "version_name": "124.0.1",
        "version_code": 2016010000,
        "is_system_app": false,
        "is_enabled": true,
        "icon_id": "sha256:cb2765342a3e1fc53b92dc18148a1d65dfc2d4b1fa3d677284addd200126d012"
      }
    ]
  }
  ```
* **Error Codes**: `INVALID_ARGUMENT` (on invalid field types or contradictory filter options).

---

### 4. `get_app`
Retrieves comprehensive metadata for a specific installed package.

* **Request Payload**:
  ```json
  {
    "package_name": "org.mozilla.firefox"
  }
  ```
* **Response Frame**: `FRAME_JSON`
* **Response Payload Example**:
  ```json
  {
    "package_name": "org.mozilla.firefox",
    "label": "Firefox",
    "version_name": "124.0.1",
    "version_code": 2016010000,
    "is_system_app": false,
    "is_enabled": true,
    "installer": "com.android.vending",
    "code_path": "/data/app/~~aBc123==/org.mozilla.firefox-xyz/base.apk",
    "min_sdk_version": 21,
    "target_sdk_version": 34,
    "first_install_time_ms": 1704067200000,
    "last_update_time_ms": 1709251200000,
    "icon_id": "sha256:cb2765342a3e1fc53b92dc18148a1d65dfc2d4b1fa3d677284addd200126d012"
  }
  ```
* **Error Codes**:
  - `INVALID_ARGUMENT`: Missing or empty `package_name`.
  - `APP_NOT_FOUND`: Target `package_name` is not installed on device.

---

### 5. `get_icon`
Retrieves an application's visual icon or performs conditional cache validation.

* **Request Payload Parameters**:

| Field | Type | Default | Valid Values | Description |
|---|---|---|---|---|
| `package_name` | `string` | *Required* | Non-empty string | Target package identifier. |
| `requested_size` | `integer` | `96` | `16` to `512` | Square icon dimension in pixels. |
| `preferred_format` | `string` | `"webp"` | `"webp"`, `"png"` | Target encoding format. |
| `if_none_match` | `string` | `null` | `sha256:...` hash | Cached icon hash on the client. |

* **Request Example**:
  ```json
  {
    "package_name": "org.mozilla.firefox",
    "requested_size": 96,
    "preferred_format": "webp",
    "if_none_match": "sha256:cb2765342a3e1fc53b92dc18148a1d65dfc2d4b1fa3d677284addd200126d012"
  }
  ```
* **Response Possibility 1 — Cache Hit (`if_none_match` matched)**:
  - **Frame Type**: `FRAME_JSON` (`0x01`)
  - **Payload**:
    ```json
    {
      "not_modified": true,
      "icon_id": "sha256:cb2765342a3e1fc53b92dc18148a1d65dfc2d4b1fa3d677284addd200126d012"
    }
    ```
* **Response Possibility 2 — Cache Miss / New Icon**:
  - **Frame Type**: `FRAME_BINARY` (`0x02`)
  - **Payload**: Binary icon payload containing decoded width, height, iconId, and raw image bytes.
* **Error Codes**:
  - `INVALID_ARGUMENT`: Invalid size (<16 or >512), unsupported format, or missing package name.
  - `APP_NOT_FOUND`: Package is not installed.
  - `ICON_NOT_FOUND`: Failed to load or rasterize icon drawable on device.

---

### 6. `get_permissions`
Retrieves requested and declared permissions, grant status, and protection level classification.

* **Request Payload**:
  ```json
  {
    "package_name": "org.mozilla.firefox"
  }
  ```
* **Response Frame**: `FRAME_JSON`
* **Response Payload Example**:
  ```json
  {
    "package_name": "org.mozilla.firefox",
    "total_requested": 4,
    "total_granted": 3,
    "total_denied": 1,
    "requested_permissions": [
      {
        "permission": "android.permission.CAMERA",
        "granted": true,
        "protection_level": "dangerous",
        "flags": 2
      },
      {
        "permission": "android.permission.RECORD_AUDIO",
        "granted": true,
        "protection_level": "dangerous",
        "flags": 2
      },
      {
        "permission": "android.permission.ACCESS_FINE_LOCATION",
        "granted": false,
        "protection_level": "dangerous",
        "flags": 0
      },
      {
        "permission": "android.permission.INTERNET",
        "granted": true,
        "protection_level": "normal",
        "flags": 2
      }
    ],
    "declared_permissions": []
  }
  ```
* **Error Codes**:
  - `INVALID_ARGUMENT`: Missing or empty `package_name`.
  - `APP_NOT_FOUND`: Specified package is not installed.

---

## F. Application Metadata and Permission Semantics

### 1. Application Metadata Fields

| Field Name | Type | Description |
|---|---|---|
| `package_name` | `string` | Canonical Android package name (e.g. `com.google.android.youtube`). |
| `label` | `string` | Localized human-readable application name loaded in active device locale via `pm.getApplicationLabel()`. Falls back to `package_name` if blank. |
| `version_name` | `string` | Developer-facing version string (e.g. `"1.2.3"`). |
| `version_code` | `integer` | 64-bit version code (`PackageInfoCompat.getLongVersionCode`). |
| `is_system_app`| `boolean` | `true` if `FLAG_SYSTEM` or `FLAG_UPDATED_SYSTEM_APP` is set on `ApplicationInfo`. |
| `is_enabled` | `boolean` | Current enabled state of the application (`appInfo.enabled`). |
| `icon_id` | `string` | Deterministic SHA-256 hash formatted as `"sha256:<hex>"`. |
| `installer` | `string?` | Installing package name (e.g. `"com.android.vending"`), or `null` if preinstalled or sideloaded. |
| `code_path` | `string` | Absolute filesystem path to base APK (e.g. `"/data/app/.../base.apk"`). |
| `min_sdk_version` | `integer` | Minimum supported API level (`appInfo.minSdkVersion`). |
| `target_sdk_version` | `integer` | Target API level (`appInfo.targetSdkVersion`). |
| `first_install_time_ms` | `integer` | Epoch millisecond timestamp when app was first installed. |
| `last_update_time_ms` | `integer` | Epoch millisecond timestamp when app was last updated. |

### 2. Deterministic Icon Hash (`icon_id`)
* Generated via:
  $$\text{icon\_id} = \text{"sha256:"} + \text{SHA256}(\text{packageName} + \text{versionCode} + \text{lastUpdateTimeMs})$$
* If an application is updated or reinstalled, `lastUpdateTimeMs` and/or `versionCode` changes, producing a new `icon_id` and automatically invalidating client caches.

### 3. Permission Semantics & Limitations
* **Requested Permissions**: The list of permissions declared in the target app's `AndroidManifest.xml` via `<uses-permission>`.
* **Grant Status (`granted: boolean`)**: Evaluated via bitwise check:
  ```kotlin
  val isGranted = (requestedPermissionsFlags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
  ```
* **Protection Level Categories**:
  - `"normal"`: Automatically granted at install time (e.g. `INTERNET`, `ACCESS_NETWORK_STATE`).
  - `"dangerous"`: Runtime permissions requiring explicit user approval on Android 6.0+ (e.g. `CAMERA`, `RECORD_AUDIO`, `READ_CONTACTS`).
  - `"signature"`: Granted only if signing certificates match.
  - `"signatureOrSystem"`: Pre-Android 23 privileged platform permissions.
  - `"internal"`: Reserved system-internal permissions.
  - `"unknown"`: Custom permissions whose definitions are not registered on the system.
* **Important Permission Limitations**:
  - The `granted` flag reflects standard package-level permissions.
  - **Special App Access / AppOps**: Certain special access permissions on modern Android (such as `MANAGE_EXTERNAL_STORAGE`, `SYSTEM_ALERT_WINDOW`, `SCHEDULE_EXACT_ALARM`, or Notification Listener access) are governed by `AppOpsManager` rather than basic package install flags and are not fully captured by `REQUESTED_PERMISSION_GRANTED`.
  - **Runtime Permission Revocation**: On Android 11+ (API 30+), unused apps may have runtime permissions automatically reset by the OS.

---

## G. Icon Retrieval and Cache Semantics

### 1. Rasterization & Encoding
* When `get_icon` is received with a new hash or on cache miss:
  1. The bridge loads the package's `Drawable` via `appInfo.loadIcon(pm)` (handles standard icons, Adaptive Icons, and Vector Drawables).
  2. The drawable is drawn onto an `ARGB_8888` `Bitmap` with dimensions `requestedSize × requestedSize`.
  3. The bitmap is compressed into the requested format:
     - `"webp"`: `Bitmap.CompressFormat.WEBP_LOSSY` (quality 90). Recommended default for minimal wire transfer size (~3–8 KB per icon).
     - `"png"`: `Bitmap.CompressFormat.PNG` (lossless 100).
* **On-Device Memory LRU Cache**: The bridge maintains an in-memory LRU cache of up to 200 icons keyed by `(icon_id, size, format)` to eliminate repeated rasterization overhead.

### 2. Conditional Retrieval (`if_none_match`) Protocol
1. Desktop checks its local disk cache (e.g. `%APPDATA%\tecwindow\a11yAdbUI\cache\icons\<sha256>.png` on Windows).
2. If a file for the wanted size and format is present (`icon_id` depends on neither), desktop sends `get_icon` with `if_none_match: "<icon_id>"`.
3. If the hash matches the on-device `icon_id`, the bridge returns JSON:
   ```json
   { "not_modified": true, "icon_id": "sha256:..." }
   ```
4. If the hash does not match (or app was updated), the bridge returns `FRAME_BINARY` with the fresh image bytes.
5. **Fallback Handling**: If the desktop client receives `not_modified: true` but discovers its local cache file is missing or corrupted, the client must re-issue `get_icon` without the `if_none_match` parameter to force a full binary transfer.

---

## H. Recommended Desktop Integration Architecture

For the Windows desktop application (**A11yAdbUI**), the following modular architecture is recommended:

```mermaid
flowchart TD
    subgraph UI Layer (PySide6)
        UI["Apps Tab / Accessible Widget List"]
    end
    subgraph Service & Cache Layer
        AppService["AppManagementService"]
        IconCache["DesktopIconDiskCache\n(Disk / In-Memory QPixmap)"]
    end
    subgraph Transport & Client Layer
        Client["BridgeClient\n(Async / Background Thread)"]
        AdbMgr["AdbConnectionManager\n(Port Forwarding & Lifecycle)"]
    end
    subgraph Android Endpoint
        Bridge["Android Bridge Service"]
    end

    UI --> AppService
    AppService --> IconCache
    AppService --> Client
    Client --> AdbMgr
    AdbMgr -->|"TCP Socket"| Bridge
```

### Key Responsibilities & Best Practices:

1. **Separation of I/O from UI Thread**:
   - **Critical for Accessibility**: Screen readers (NVDA, JAWS, Narrator) freeze if the Qt event loop is blocked. All socket operations (`connect`, `read`, `write`, `get_apps`, `get_icon`) **must run on a background worker thread** (via `QThread`, `QThreadPool`, or `asyncio`).
2. **AdbConnectionManager**:
   - Manages subprocess execution of `adb forward` and `adb forward --remove`.
   - Handles device selection (`-s <serial>`).
   - Polls device attachment/detachment events.
3. **DesktopIconDiskCache**:
   - Stores downloaded icon images in `%APPDATA%\tecwindow\a11yAdbUI\cache\icons\<sha256>.png` on Windows.
   - Loads cached images asynchronously into `QPixmap` / `QIcon` objects for the table/list views.
4. **Accessible Status Announcements**:
   - Announce connection state changes via accessible events (e.g. `QAccessible.updateAccessibility` or screen-reader speech cues):
     - *"Android bridge connected: 277 applications discovered."*
     - *"Bridge service unavailable. Attempting to restart..."*

---

## I. Python Integration Examples

Below are standard-library Python reference implementations designed for direct adaptation into `A11yAdbUI`.

### 1. Low-Level Frame Reader and Writer

```python
"""Low-level wire framing codecs for A11yAdbUI Bridge."""

import socket
import struct
from typing import Tuple

FRAME_JSON = 0x01
FRAME_BINARY = 0x02
HEADER_SIZE = 5
MAX_FRAME_SIZE = 10_485_760  # 10 MiB


def read_exact(sock: socket.socket, num_bytes: int) -> bytes:
    """Reads exactly num_bytes from a socket handling partial TCP chunks."""
    chunks = []
    received = 0
    while received < num_bytes:
        chunk = sock.recv(num_bytes - received)
        if not chunk:
            if received == 0:
                raise EOFError("Connection closed by bridge server.")
            raise ConnectionError(f"Unexpected EOF: expected {num_bytes} bytes, received {received}.")
        chunks.append(chunk)
        received += len(chunk)
    return b"".join(chunks)


def read_frame(sock: socket.socket) -> Tuple[int, bytes]:
    """Reads a complete 5-byte framed message."""
    header = read_exact(sock, HEADER_SIZE)
    payload_len, frame_type = struct.unpack(">IB", header)

    if payload_len == 0 or payload_len > MAX_FRAME_SIZE:
        raise ValueError(f"Invalid frame length: {payload_len}")
    if frame_type not in (FRAME_JSON, FRAME_BINARY):
        raise ValueError(f"Unsupported frame type: 0x{frame_type:02x}")

    payload = read_exact(sock, payload_len)
    return frame_type, payload


def encode_frame(frame_type: int, payload: bytes) -> bytes:
    """Encodes a payload with the 5-byte header."""
    if not payload or len(payload) > MAX_FRAME_SIZE:
        raise ValueError("Invalid payload length.")
    header = struct.pack(">IB", len(payload), frame_type)
    return header + payload
```

### 2. Decoding Binary Icon Frames

```python
"""Binary icon frame decoder."""

import struct
from dataclasses import dataclass


@dataclass
class BinaryIcon:
    request_id: str
    mime_type: str
    width: int
    height: int
    icon_id: str
    image_bytes: bytes

    @classmethod
    def decode(cls, payload: bytes) -> "BinaryIcon":
        offset = 0

        req_len = payload[offset]
        offset += 1
        request_id = payload[offset : offset + req_len].decode("ascii")
        offset += req_len

        mime_len = payload[offset]
        offset += 1
        mime_type = payload[offset : offset + mime_len].decode("ascii")
        offset += mime_len

        width, height = struct.unpack_from(">HH", payload, offset)
        offset += 4

        icon_len = payload[offset]
        offset += 1
        icon_id = payload[offset : offset + icon_len].decode("ascii")
        offset += icon_len

        image_bytes = payload[offset:]

        return cls(
            request_id=request_id,
            mime_type=mime_type,
            width=width,
            height=height,
            icon_id=icon_id,
            image_bytes=image_bytes,
        )
```

### 3. Full Synchronous Client Example

```python
"""Synchronous reference client for A11yAdbUI Desktop integration."""

import json
import socket
import uuid
from typing import Any, Dict, List, Optional


class DesktopBridgeClient:
    def __init__(self, host: str = "127.0.0.1", port: int = 8765, timeout: float = 10.0):
        self.host = host
        self.port = port
        self.timeout = timeout
        self._sock: Optional[socket.socket] = None

    def connect(self) -> None:
        sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        sock.settimeout(self.timeout)
        sock.connect((self.host, self.port))
        self._sock = sock

    def close(self) -> None:
        if self._sock:
            try:
                self._sock.shutdown(socket.SHUT_RDWR)
            except Exception:
                pass
            self._sock.close()
            self._sock = None

    def request(self, action: str, payload: Optional[Dict[str, Any]] = None) -> Any:
        if not self._sock:
            self.connect()

        req_id = str(uuid.uuid4())
        req_obj = {
            "version": 1,
            "request_id": req_id,
            "type": "request",
            "action": action,
            "payload": payload or {},
        }

        json_bytes = json.dumps(req_obj, ensure_ascii=False).encode("utf-8")
        self._sock.sendall(encode_frame(FRAME_JSON, json_bytes))

        # One request at a time, so the next frame is its response. If a read fails or times out,
        # call close(): a late response would otherwise be mistaken for the next request's.
        frame_type, frame_payload = read_frame(self._sock)

        if frame_type == FRAME_JSON:
            resp = json.loads(frame_payload.decode("utf-8"))
            if not resp.get("success"):
                err = resp.get("error", {})
                raise RuntimeError(f"[{err.get('code')}] {err.get('message')}")
            return resp.get("payload", {})
        elif frame_type == FRAME_BINARY:
            return BinaryIcon.decode(frame_payload)
        else:
            raise ValueError(f"Unknown frame type: {frame_type}")

    def get_apps(self, include_system: bool = False) -> List[Dict[str, Any]]:
        result = self.request("get_apps", {
            "include_system": include_system,
            "include_disabled": True,
            "launchable_only": True,
            "sort_by": "label",
            "sort_order": "asc",
        })
        return result.get("apps", [])

    def get_permissions(self, package_name: str) -> Dict[str, Any]:
        return self.request("get_permissions", {"package_name": package_name})
```

---

## J. Standalone Test Client and Verification

The repository contains a standalone, zero-dependency Python test client in `test-client/`.

### 1. Setup & Environment
Ensure `test-client` is in your `PYTHONPATH`:

```powershell
$env:PYTHONPATH = "$PWD\test-client"   # from the repository root
```

### 2. Available CLI Commands

| Command | Usage | Description |
|---|---|---|
| `ping` | `python -m bridge_test_client ping` | Tests bridge liveness and round-trip latency. |
| `capabilities` | `python -m bridge_test_client capabilities` | Queries API level, locale, and capabilities. |
| `apps` | `python -m bridge_test_client apps [--include-system]` | Lists installed applications. |
| `app` | `python -m bridge_test_client app <package_name>` | Shows detailed package metadata. |
| `permissions` | `python -m bridge_test_client permissions <pkg>` | Inspects requested and declared permissions. |
| `icon` | `python -m bridge_test_client icon <pkg> [--format webp]` | Downloads and validates binary icon image. |
| `icon-test` | `python -m bridge_test_client icon-test <pkg>` | Validates conditional `if_none_match` caching. |
| `test-concurrency` | `python -m bridge_test_client test-concurrency` | Sends multiplexed in-flight requests. |
| `test-all` | `python -m bridge_test_client test-all` | Runs full end-to-end device verification suite. |

### 3. Automated Test Suites & Gradle Build Commands

```powershell
# 1. Run Python Unit Tests (Mock Socket Server)
cd test-client; python -m unittest discover -v -s tests -t .; cd ..

# 2. Run Android Unit Tests
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat testDebugUnitTest

# 3. Build Debug APK & Android Lint
.\gradlew.bat assembleDebug lintDebug
```

---

## K. Error Handling, Security, and Operational Limitations

### 1. Protocol Error Code Reference

| Error Code | Meaning | Recommended Desktop Recovery |
|---|---|---|
| `INVALID_REQUEST` | Malformed JSON or invalid frame structure. | Verify serialization and schema. |
| `UNSUPPORTED_VERSION` | Client requested unsupported protocol version. | Check `get_capabilities` and downgrade if possible. |
| `UNSUPPORTED_ACTION` | Action name is not recognized. | Check `capabilities` list from `get_capabilities`. |
| `INVALID_ARGUMENT` | Missing or invalid parameters in payload. | Check field types, range constraints, and required fields. |
| `APP_NOT_FOUND` | Package is not installed on the device. | Refresh application list (`get_apps`). |
| `ICON_NOT_FOUND` | Application has no visual icon or rasterization failed. | Display generic default application icon. |
| `FRAME_TOO_LARGE` | Message exceeds 10 MiB limit. | Reduce batch sizes or pagination. |
| `TIMEOUT` | Action timed out inside the bridge. | Retry with backoff. |
| `INTERNAL_ERROR` | Unhandled exception on Android device. | Inspect Android Logcat (`adb logcat -s A11yBridge`). |

### 2. Operational Failure Modes & Solutions

1. **ADB Device Offline / Disconnected**:
   - Detect `socket.error` / `ConnectionResetError`.
   - Desktop should monitor `adb track-devices` and alert the user with screen-reader speech.
2. **Local Port Conflict**:
   - If port `8765` is in use, dynamically allocate an available local port and invoke `adb forward tcp:<new_port> localabstract:a11yadbui_bridge`.
3. **Bridge Process Termination**:
   - If the Android OS terminates `BridgeService`, subsequent connection attempts fail.
   - Desktop client detects connection refusal and automatically executes `adb shell am start -n net.tecwindow.a11yadbui.bridge/.MainActivity` to restart the service before retrying connection.
4. **Android Package Visibility (API 30+)**:
   - The Bridge queries `packageManager.getInstalledPackages(0)` from its own process context. Android 11 and later hide most packages from an app by default, so the Bridge declares `QUERY_ALL_PACKAGES`. Publishing it on Google Play would require a declaration for that permission.

---

## L. Current Status and Integration Checklist

### 1. Implementation & Validation Status

| Feature / Component | Android Implementation | Python Test Client | Real-Device Tested |
|---|---|---|---|
| **Transport & Framing (`0x01`, `0x02`)** | Complete | Complete | Verified on Hardware |
| **`ping` Action** | Complete | Complete | Verified on Hardware |
| **`get_capabilities` Action** | Complete | Complete | Verified on Hardware |
| **`get_apps` Discovery & Filtering** | Complete | Complete | Verified on Hardware (277 apps) |
| **`get_app` Metadata Query** | Complete | Complete | Verified on Hardware |
| **`get_icon` WebP & PNG Streaming** | Complete | Complete | Verified on Hardware |
| **`if_none_match` Icon Caching** | Complete | Complete | Verified on Hardware |
| **Concurrent Multiplexing** | Complete | Complete | Verified on Hardware |
| **`get_permissions` Inspection** | Complete | Complete | Automated Mock Verified |

### 2. Desktop (`A11yAdbUI`) Integration Checklist

- [ ] **Create `AdbBridgeTransport`**: Implement the 5-byte framing codec and background socket reader/writer in Python.
- [ ] **Implement `AdbForwardManager`**: Integrate ADB port forwarding lifecycle management (`adb forward`, `adb forward --remove`).
- [ ] **Implement `BridgeSession`**: Manage `request_id` correlation for asynchronous request dispatching.
- [ ] **Implement `DesktopIconCache`**: Persist downloaded WebP/PNG icons in local AppData directory and pass `if_none_match` on subsequent requests.
- [ ] **Integrate Apps Tab UI**: Bind `get_apps`, `get_app`, and `get_permissions` to the PySide6 table/list models with full screen-reader accessibility announcements.
- [ ] **Implement Auto-Reconnection & Service Launch**: If connection is refused, run `am start` via ADB to restart `BridgeService` and retry connection.
