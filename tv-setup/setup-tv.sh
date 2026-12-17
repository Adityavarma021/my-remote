#!/bin/sh
# Installs HQ Launcher on the TV and makes it the home screen.
# Usage: ./setup-tv.sh <TV-IP-address> [path-to-HQLauncher.apk]
set -e
TV="$1"
APK="${2:-HQLauncher.apk}"
if [ -z "$TV" ]; then echo "Usage: ./setup-tv.sh 192.168.1.50 [HQLauncher.apk]"; exit 1; fi

echo "Connecting to $TV (press Allow on the TV if it asks)..."
adb connect "$TV:5555"
sleep 2
adb -s "$TV:5555" install -r "$APK"

echo "Allowing Kids mode to see which app is open and to come back to the front..."
adb -s "$TV:5555" shell appops set com.adbhi.hqlauncher GET_USAGE_STATS allow
adb -s "$TV:5555" shell appops set com.adbhi.hqlauncher SYSTEM_ALERT_WINDOW allow

echo "Turning off Google's home screen (undo any time with restore-tv.sh)..."
adb -s "$TV:5555" shell pm disable-user --user 0 com.google.android.apps.tv.launcherx || true
adb -s "$TV:5555" shell pm disable-user --user 0 com.google.android.tvlauncher || true
adb -s "$TV:5555" shell pm disable-user --user 0 com.google.android.tvrecommendations || true

adb -s "$TV:5555" shell am start -a android.intent.action.MAIN -c android.intent.category.HOME
echo "Done. Press Home on the remote."
