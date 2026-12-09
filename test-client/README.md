# A11yAdbUI Android Bridge — Standalone Protocol Test Client

A lightweight, standalone Python test client to test and validate end-to-end communication with the **A11yAdbUI Android Bridge** over ADB socket forwarding (`localabstract:a11yadbui_bridge`).

This client tests:
- `ping` and latency measurement
- `get_capabilities` capability negotiation
- `get_apps` native application listing and canonical filtering
- `get_app` single application metadata query
- `get_permissions` inspection of requested and declared permissions
- `get_icon` binary icon streaming (`FRAME_BINARY = 0x02`) in WebP and PNG formats
- `if_none_match` conditional icon caching (`not_modified: true`)
- Multiplexed asynchronous request/response correlation (`request_id`)

---

## 1. Requirements

- **Python 3.8+** (Standard library only; no external dependencies required)
- **Android Debug Bridge (`adb`)** in system PATH
- Android device or emulator with Developer Options and USB debugging enabled

---

## 2. Setup & Installation

No external pip packages are necessary. Ensure `test-client` is in your `PYTHONPATH`:

### On Windows (PowerShell):
```powershell
$env:PYTHONPATH = "C:\Users\Admin\Documents\GitHub\A11yAdbUIAndroidBridge\test-client"
```

### On Windows (Command Prompt):
```cmd
set PYTHONPATH=C:\Users\Admin\Documents\GitHub\A11yAdbUIAndroidBridge\test-client
```

### On Linux / macOS:
```bash
export PYTHONPATH="$(pwd)/test-client"
```

---

## 3. Preparing the Android Bridge

### Step 1: Check Connected Device
Verify that your Android device is recognized:
```bash
adb devices
```

### Step 2: Install and Run Bridge APK
Build and install the debug APK onto your device:
```powershell
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```
Launch the app on the device or start the bridge service:
```bash
adb shell am start -n net.tecwindow.a11yadbui.bridge/.MainActivity
```

### Step 3: Establish ADB Port Forwarding
Forward local TCP port `8765` to the Android abstract socket:
```bash
adb forward tcp:8765 localabstract:a11yadbui_bridge
```

---

## 4. CLI Commands & Usage

All commands support `--host` (default `127.0.0.1`), `--port` (default `8765`), and `--timeout` (default `10.0`).

### 4.1 Ping Test
Verifies bridge responsiveness and calculates round-trip latency:
```powershell
python -m bridge_test_client ping
```
*Output:*
```text
Connecting to 127.0.0.1:8765...
Connected.
ping: OK
  pong: true
  timestamp_ms: 1775000000000
  bridge_uptime_ms: 342010 ms
  round_trip_time: 4.12 ms
```

---

### 4.2 Query Capabilities
Inspects protocol version, API level, device locale, supported capabilities, and icon formats:
```powershell
python -m bridge_test_client capabilities
```
*Output:*
```text
--- Bridge Capabilities ---
  Protocol Version:           1
  Supported Protocol Versions: [1]
  Bridge Version:             1.0.0
  Bridge Package:             net.tecwindow.a11yadbui.bridge
  Android API Level:          34
  Device Locale:              ar-EG
  Capabilities:               apps, app_details, permissions, icons, icon_caching
  Supported Icon Formats:     webp, png
  Max Frame Size:             10485760 bytes
```

---

### 4.3 List Applications (`get_apps`)
Lists installed applications with localized labels, package names, version, and icon IDs:

```powershell
# Default: Launchable applications sorted by label ascending
python -m bridge_test_client apps

# Include system applications:
python -m bridge_test_client apps --include-system

# User applications only (limit 20):
python -m bridge_test_client apps --limit 20

# Sort by package name descending:
python -m bridge_test_client apps --sort-by package_name --sort-order desc

# Include non-launchable and disabled packages:
python -m bridge_test_client apps --all-apps
```

---

### 4.4 Get Single Application Details (`get_app`)
Retrieves comprehensive metadata for a specific package:
```powershell
python -m bridge_test_client app com.android.settings
```
*Output:*
```text
--- Application Details: Settings (com.android.settings) ---
  Package Name:       com.android.settings
  Label:              Settings
  Version Name:       14
  Version Code:       34
  Type:               SYSTEM
  Enabled:            True
  Installer:          None (Sideloaded/Preinstalled)
  Code Path:          /system/priv-app/Settings/Settings.apk
  Min SDK Version:    29
  Target SDK Version: 34
  First Installed:    2024-01-01 00:00:00
  Last Updated:       2024-03-01 00:00:00
  Icon ID:            sha256:d41d8cd98f00b204e9800998ecf8427e...
```

---

### 4.5 Inspect Application Permissions (`get_permissions`)
Retrieves requested and declared permissions, grant status, and protection levels:
```powershell
python -m bridge_test_client permissions com.google.android.youtube
```
*Output:*
```text
--- Application Permissions: com.google.android.youtube ---
  Total Requested: 18 (Granted: 14, Denied: 4)

  Requested Permissions:
    [GRANTED] [dangerous] android.permission.CAMERA
    [GRANTED] [dangerous] android.permission.RECORD_AUDIO
    [DENIED ] [dangerous] android.permission.ACCESS_FINE_LOCATION
    [GRANTED] [normal   ] android.permission.INTERNET
    [GRANTED] [normal   ] android.permission.ACCESS_NETWORK_STATE
    ...
```

---

### 4.6 Retrieve Application Icon (`get_icon`)
Streams raw binary image payload (`FRAME_BINARY = 0x02`), validates magic bytes (WebP/PNG), and saves to disk:

```powershell
# WebP icon (default, 96x96):
python -m bridge_test_client icon com.android.settings

# High-resolution WebP icon (256x256):
python -m bridge_test_client icon com.android.settings --size 256 --format webp

# PNG icon:
python -m bridge_test_client icon com.android.settings --format png --output output/settings.png
```
*Output:*
```text
Received Icon Frame:
  Request ID:        550e8400-e29b-41d4-a716-446655440000
  MIME Type:         image/webp
  Dimensions:        96x96
  Payload Size:      6223 bytes
  Icon ID:           sha256:d41d8cd98f00b204e9800998ecf8427e
  Signature Check:   [PASS] Valid WebP (RIFF/WEBP) signature detected.
  Saved to:          C:\...\output\com.android.settings_96.webp
```

---

### 4.7 Test Icon Caching (`icon-test`)
Tests conditional retrieval using `if_none_match`:
```powershell
python -m bridge_test_client icon-test com.android.settings
```
*Output:*
```text
=== Step 1: Initial Icon Retrieval for 'com.android.settings' ===
[PASS] Received binary icon (6223 bytes, icon_id=sha256:...)
 
=== Step 2: Conditional Icon Retrieval (if_none_match='sha256:...') ===
[PASS] Received 'not_modified' response: {'not_modified': True, 'icon_id': 'sha256:...'}

=== Step 3: Conditional Icon Retrieval with Mismatched Hash ===
[PASS] Correctly returned binary frame on hash mismatch (6223 bytes)

[SUCCESS] Icon retrieval and caching test passed!
```

---

### 4.8 Concurrency & Multiplexing (`test-concurrency`)
Sends multiple concurrent requests in flight on a single socket and verifies out-of-order `request_id` correlation:
```powershell
python -m bridge_test_client test-concurrency --count 20
```

---

### 4.9 Automated End-to-End Test Suite (`test-all`)
Runs the full non-destructive validation suite:
```powershell
python -m bridge_test_client test-all
```

---

## 5. Running Automated Python Tests

To run the unit test suite without needing an Android device:
```powershell
python -m unittest discover -s test-client/tests -p "test_*.py"
```

---

## 6. Troubleshooting

| Error | Cause | Solution |
|---|---|---|
| `[CONNECTION ERROR] Connection refused` | Bridge service is not running or ADB port forward missing. | Run `adb forward tcp:8765 localabstract:a11yadbui_bridge` and ensure the bridge app is running on the device. |
| `adb: error: cannot connect to daemon` | ADB server stopped. | Run `adb start-server` and verify `adb devices`. |
| `[BRIDGE ERROR] APP_NOT_FOUND` | The requested package name is not installed. | Run `python -m bridge_test_client apps` to select an installed package. |
| `[BRIDGE ERROR] ICON_NOT_FOUND` | Application has no visual icon or rasterization failed. | Normal for certain headless system components without UI activities. |
| `[FRAMING ERROR]` | Byte framing violation or socket desynchronization. | Check port forward and ensure no conflicting server is listening on port 8765. |
