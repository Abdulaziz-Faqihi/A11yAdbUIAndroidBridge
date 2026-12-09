#!/usr/bin/env bash
# Drives the installed app over adb like the desktop client does.
# With an APK path, tests that APK. Otherwise runs the instrumented tests and tests the debug build.
set -euo pipefail

if [ $# -gt 0 ]; then
  adb install -r "$1"
else
  ./gradlew connectedDebugAndroidTest
  ./gradlew installDebug
fi

pkg=net.tecwindow.a11yadbui.bridge
adb logcat -c
trap 'adb logcat -d -s A11yBridge AndroidRuntime ActivityManager | tail -n 60' ERR

adb shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS
adb shell am start -W -n "$pkg/.MainActivity"
adb forward tcp:8765 localabstract:a11yadbui_bridge
sleep 5

export PYTHONPATH=test-client
python3 -m bridge_test_client test-all
python3 -m bridge_test_client test-concurrency --count 40
python3 -m bridge_test_client apps --system-only --limit 5

# The bridge must see every package, not only those Android shows to apps by default.
expected=$(adb shell pm list packages --user 0 | wc -l)
actual=$(python3 -c "from bridge_test_client.client import BridgeClient as C; print(C().get_apps(include_system=True, launchable_only=False)['total_count'])")
echo "Packages: pm=$expected bridge=$actual"
test "$expected" -eq "$actual"

# Android stops ordinary background services after about a minute. The bridge must outlive that.
adb shell input keyevent KEYCODE_HOME
sleep 120
python3 -m bridge_test_client test-all

# The desktop client restarts a stopped bridge through the service, without opening the app.
adb shell am force-stop "$pkg"
adb shell am start-foreground-service -n "$pkg/.service.BridgeService"
sleep 5
python3 -m bridge_test_client ping
