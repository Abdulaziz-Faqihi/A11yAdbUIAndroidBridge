# Phase 5 Design & Implementation Plan: Application Permissions Inspection (`get_permissions`)

- **Document Version**: 1.0.0
- **Status**: Approved Design & Implementation Plan
- **Target Component**: A11yAdbUI Android Bridge Companion Service & Standalone Test Client

---

## 1. Current-State Findings

The Android Bridge currently supports:
- **Phase 1 (Transport Foundation)**: `LocalServerSocket("a11yadbui_bridge")`, 5-byte length-prefixed binary framing header, JSON encoding/decoding, `ping` and `get_capabilities` actions, multiplexed session I/O with out-of-order response correlation via UUID `request_id`, client disconnect resilience.
- **Phase 2 (Application Discovery)**: Native Android `PackageManager` package enumeration (`get_apps`, `get_app`), canonical filtering (`include_system`, `include_disabled`, `launchable_only`), deterministic locale-aware label sorting with package name tie-breaking.
- **Phase 3 (Icon Retrieval & Caching)**: `get_icon`, binary icon frame streaming (`FRAME_BINARY = 0x02`), square ARGB_8888 rasterization and normalization, WebP (lossy 90%) and PNG compression, memory LRU caching, and conditional `if_none_match` / `not_modified` protocol flow.
- **Phase 4 (Standalone Test Client)**: Python Standard Library CLI test client in `test-client/` providing automated and manual validation for `ping`, `capabilities`, `apps`, `app`, `icon`, `icon-test`, `test-concurrency`, and `test-all`.
- **Validation Status**: 71 automated Kotlin tests passing, 22 Python tests passing, debug APK build (`assembleDebug`) passing, Android Lint (`lintDebug`) passing with 0 errors.

---

## 2. Selected Feature: `get_permissions`

### Technical Justification & Value
1. **Explicitly Identified in Protocol v1**: Section 20 ("Future Extension Guidelines") of `docs/android-bridge-protocol-v1.md` explicitly lists `get_permissions` as the primary example of a backward-compatible capability extension.
2. **High Accessibility Value for Screen Readers**: Users of A11yAdbUI (especially screen reader users using NVDA, JAWS, or Narrator) inspecting installed applications on their Android devices need structured, clean access to permission details (e.g. Camera, Location, Contacts, Microphone, Storage) and their runtime granted/denied states, rather than having to parse unformatted and lengthy ADB shell `dumpsys package` output.
3. **High Performance via Native APIs**: Native `PackageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)` provides immediate, structured permission arrays without shell process spawning overhead.
4. **Zero Extra Permissions Required**: Works under standard Android SDK APIs without requiring `INTERNET` or special system privileges.

---

## 3. Scope and Explicit Non-Goals

### In Scope:
- Implement `get_permissions` action in the Android Bridge.
- Query requested permissions, runtime grant status (`REQUESTED_PERMISSION_GRANTED`), and protection level (e.g., `dangerous`, `normal`, `signature`).
- Query declared permissions defined by the app itself.
- Return summary counts (`total_requested`, `total_granted`, `total_denied`).
- Advertise `"permissions"` in `get_capabilities.capabilities`.
- Update the standalone Python test client with `permissions` CLI command, automated unit tests, and integration into `test-all`.
- Maintain 100% backward compatibility with Protocol v1.

### Explicit Non-Goals:
- ❌ No permission granting or revoking (`pm grant`/`pm revoke` remain ADB shell responsibilities).
- ❌ No runtime prompt interception.
- ❌ No AppOps modification.
- ❌ No modifications to the desktop A11yAdbUI repository.

---

## 4. Protocol Specification: `get_permissions`

### 4.1 Request Payload
Action name: `get_permissions`
```json
{
  "version": 1,
  "request_id": "8f3b211a-18b0-4ecb-99d8-8c11e74a0011",
  "type": "request",
  "action": "get_permissions",
  "payload": {
    "package_name": "com.whatsapp"
  }
}
```

| Parameter | Type | Required | Description |
|---|---|---|---|
| `package_name` | `string` | **Yes** | Target Android package identifier. |

### 4.2 Response Payload (Success)
```json
{
  "version": 1,
  "request_id": "8f3b211a-18b0-4ecb-99d8-8c11e74a0011",
  "type": "response",
  "action": "get_permissions",
  "success": true,
  "payload": {
    "package_name": "com.whatsapp",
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
    "declared_permissions": [
      {
        "permission": "com.whatsapp.permission.BROADCAST",
        "protection_level": "signature"
      }
    ]
  }
}
```

### 4.3 Error Responses
- **`INVALID_ARGUMENT`**: When `package_name` is missing, blank, or not a string.
- **`APP_NOT_FOUND`**: When `package_name` is not installed on the device.
- **`INTERNAL_ERROR`**: For unexpected runtime exceptions.

---

## 5. Protocol Compatibility

- **Protocol Version**: Remains `1`.
- **Capability Advertisement**: The bridge adds `"permissions"` to `capabilities` array in `get_capabilities`.
- **Backward Compatibility**: Fully backward compatible. Clients that do not request `get_permissions` are unaffected.

---

## 6. Android API & Permission Implications

- **APIs**:
  - `packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)`
  - Bit flag check: `(pkgInfo.requestedPermissionsFlags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0`
  - Protection level resolution: `packageManager.getPermissionInfo(permissionName, 0).protectionLevel`
- **Permissions**: Zero Android manifest permissions required.

---

## 7. Architecture & File Implementation Plan

### Android Project:
1. `net.tecwindow.a11yadbui.bridge.apps.model.PermissionModels.kt`:
   - `PermissionItem(permission: String, granted: Boolean, protectionLevel: String, flags: Int)`
   - `DeclaredPermissionItem(permission: String, protectionLevel: String)`
   - `AppPermissions(packageName: String, totalRequested: Int, totalGranted: Int, totalDenied: Int, requestedPermissions: List<PermissionItem>, declaredPermissions: List<DeclaredPermissionItem>)`
2. Update `ApplicationRepository.kt`:
   - Add `suspend fun getAppPermissions(packageName: String): AppPermissions?`
3. Update `AndroidApplicationRepository.kt`:
   - Implement `getAppPermissions` using `PackageManager.GET_PERMISSIONS`.
4. Update `MockApplicationRepository.kt`:
   - Add permission fixtures and lookup for unit tests.
5. Create `net.tecwindow.a11yadbui.bridge.handler.GetPermissionsActionHandler.kt`:
   - Validates arguments, queries repository, returns `ActionExecutionResult.Json(response)`.
6. Update `DeviceInfoProvider.kt` / `AndroidDeviceInfoProvider.kt` / `MockDeviceInfoProvider.kt`:
   - Add `"permissions"` to `capabilities`.
7. Update `BridgeService.kt`:
   - Register `GetPermissionsActionHandler` in `ActionDispatcher`.
8. Tests:
   - `GetPermissionsActionHandlerTest.kt`: argument validation, missing package, found permissions.
   - `ApplicationRepositoryTest.kt`: permission extraction and counts.
   - Update `ActionDispatcherTest.kt` & `ClientSessionIntegrationTest.kt`.

### Python Test Client:
1. Update `bridge_test_client/client.py`: Add `get_permissions(package_name: str) -> dict`.
2. Update `bridge_test_client/cli.py`: Add `permissions <package_name>` command; update `test-all` to include permission inspection.
3. Update `test-client/tests/test_client.py`: Add unit test for `get_permissions`.
4. Update `test-client/README.md`: Document `python -m bridge_test_client permissions <package>`.

---

## 8. Acceptance Criteria

1. `get_permissions` returns structured requested and declared permissions with grant states and summary counts.
2. Contradictory / missing `package_name` inputs return `INVALID_ARGUMENT`.
3. Nonexistent package returns `APP_NOT_FOUND`.
4. `get_capabilities` advertises `"permissions"`.
5. All Android unit/integration tests pass (`gradlew test`).
6. Debug APK builds successfully (`gradlew assembleDebug`).
7. Android Lint passes with 0 errors (`gradlew lintDebug`).
8. Python unit tests pass (`python -m unittest discover`).
9. Clean documentation in `test-client/README.md`.
