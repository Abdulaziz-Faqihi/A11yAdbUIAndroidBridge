# A11yAdbUI Android Bridge

The Android companion app for **A11yAdbUI**, the accessible desktop interface for ADB. It gives the
desktop app what ADB alone cannot: localized app names, app icons, app details and permissions.

The bridge listens on a local socket that the desktop reaches through `adb forward`. It needs no
network permission and accepts connections only from ADB.

## Requirements

- Android 10 (API 29) or later
- To build: JDK 21 and the Android SDK

## Build and run

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n net.tecwindow.a11yadbui.bridge/.MainActivity
adb forward tcp:8765 localabstract:a11yadbui_bridge
```

Then try it with the [test client](test-client/README.md):

```bash
cd test-client
python -m bridge_test_client test-all
```

## Tests

```bash
./gradlew testDebugUnitTest            # Kotlin unit tests
./gradlew connectedDebugAndroidTest    # on a device or emulator
cd test-client && python -m unittest discover -s tests -t .
```

## Documentation

- [Protocol specification](docs/android-bridge-protocol-v1.md)
- [Desktop integration guide](docs/desktop-integration-guide.md)
- [Releasing the APK](docs/releasing.md)
- [Test client](test-client/README.md)

## License

[GNU General Public License v3.0](LICENSE)
