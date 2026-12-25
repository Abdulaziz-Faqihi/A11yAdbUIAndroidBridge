# Security Policy

## Reporting a Vulnerability

Please do not report security vulnerabilities in public issues. Use GitHub Security Advisories or contact the maintainer privately through the repository:
- https://github.com/MesterPerfect/A11yAdbUIAndroidBridge/security/advisories/new

Include a clear description, reproduction steps, Android version, and affected commit/version.

## Security Model

- **No network permissions**: The bridge does not request `android.permission.INTERNET` and opens no TCP listening ports.
- **Local abstract socket with UID verification**: Only peers with `SHELL_UID`, `ROOT_UID`, or the bridge's own UID are accepted.
- **Exported service protection**: `BridgeService` requires `android.permission.DUMP`, which `adb shell` holds and ordinary apps cannot obtain.
- **Read-only metadata scope**: Protocol v1 exposes only public installed package metadata, icons, and permission flags. No shell execution or file transfer is exposed.
- **No app backups**: `android:allowBackup="false"`.
