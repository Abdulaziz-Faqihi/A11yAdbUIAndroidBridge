# Releasing the APK

The **Release** workflow builds the signed APK, tests it on an emulator and, for a version tag, publishes it as a GitHub release.

## One-time setup

Android only updates an app when the new APK is signed with the same key. Create one key, keep a backup, and never commit it:

```bash
keytool -genkeypair -storetype PKCS12 -keystore release.p12 -alias bridge -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 release.p12
```

Add these repository secrets under **Settings > Secrets and variables > Actions**:

| Secret | Value |
| --- | --- |
| `BRIDGE_KEYSTORE_BASE64` | Output of the `base64` command |
| `BRIDGE_KEYSTORE_PASSWORD` | Password of the key store |
| `BRIDGE_KEY_ALIAS` | `bridge` |

## Making a release

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts` and merge.
2. Push a matching tag, for example `git tag v1.1 && git push origin v1.1`.

To build without publishing, run the workflow from the **Actions** tab and download the `bridge-apk` artifact. Until the secrets exist, such a build is signed with a throwaway test key: `bridge.json` says `"signing": "test"`, and no later build can update it.

## Updating A11yAdbUI

Copy both released files, `a11yadbui-bridge.apk` and `bridge.json`, to `resources/android-bridge/` in A11yAdbUI. A11yAdbUI refuses to make a release with a test build. It offers the update to devices that have a lower `version_code`.
