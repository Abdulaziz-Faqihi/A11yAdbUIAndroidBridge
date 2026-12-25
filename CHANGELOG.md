# Changelog

All notable changes to **A11yAdbUI Android Bridge** are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0] - 2026-12-25

### Added
- Protocol v1 framing and multiplexing over `localabstract:a11yadbui_bridge` with peer UID verification.
- Foreground service (`BridgeService`) with persistent notification and `DUMP` permission guard.
- Actions: `ping`, `get_capabilities`, `get_apps`, `get_app`, `get_icon` (with binary frames and LRU cache), and `get_permissions`.
- Standalone Python test client (`test-client/`), CI checks, emulator tests, and release signing workflow.
- Custom A11yAdbUI bridge adaptive launcher icon and PNG mipmaps.
- Added `SECURITY.md`, `CONTRIBUTING.md`, and `CHANGELOG.md`.

### Fixed
- Return `INVALID_ARGUMENT` instead of `INTERNAL_ERROR` when `get_icon` receives a non-string `if_none_match` value.
- Propagate exceptions from `PackageManager.getInstalledPackages` instead of silently returning an empty app list.
- Recycle temporary icon bitmaps and preserve aspect ratio when rendering non-square app icons.
- Add delimiter between fields in `IconIdGenerator` (`packageName|versionCode|lastUpdateTimeMs`).
- Disable Android backup (`android:allowBackup="false"`), as the bridge stores no user data.
- Align `desktop-integration-guide.md` and `android-bridge-protocol-v1.md` with PySide6, exported `BridgeService` (`am start-foreground-service`), and desktop cache path.
